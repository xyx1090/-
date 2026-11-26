package cn.edu.dental.billing;

import cn.edu.dental.shared.BusinessClock;
import cn.edu.dental.support.ClinicalTestSupport;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

class PatientBillingIT extends ClinicalTestSupport {
    private static final String BILLS = "/me/patient/bills";
    private static final String MESSAGES = "/me/patient/messages";

    @Test void registrationPaymentAndReimbursementArePrivateAndFollowReschedule() throws Exception {
        var booking = success("/appointments","POST","/appointments",
            booking(newSlot(clinicA,managerToken,11,12),serviceA),otherToken,201);
        String appointment = booking.get("id").asText();
        var doctorAppointments = success("/appointments","GET","/appointments?scope=STAFF&clinicId="+clinicA+"&status=BOOKED",null,doctorToken,200);
        assertTrue(doctorAppointments.get("items").values().stream().anyMatch(row -> appointment.equals(row.get("id").asText())));
        var patientSummary = call("GET","/appointments/"+appointment+"/patient-summary",null,doctorToken,null);
        assertEquals(200,patientSummary.status());
        assertFalse(patientSummary.data().get("name").asText().isBlank());
        LocalDate today = LocalDate.now(BusinessClock.ZONE);
        assertTrue(dashboard(clinicA,today,managerToken).get("demoPayments").isEmpty());
        assertTrue(dashboard(clinicA+","+clinicB,today,adminToken).get("demoPayments").isEmpty());
        var revenue = dashboard(clinicA,today,managerToken).get("revenue");
        var fee = bills(otherToken,"appointmentId="+appointment).getFirst();
        assertEquals("10.00",fee.get("totalAmount").asText());
        String id = fee.get("id").asText();
        String payPath = BILLS+"/"+id+"/pay";
        assertEquals("PENDING",fee.get("status").asText());
        assertEquals(404,call("POST",payPath,Map.of("expectedVersion",1),patientToken,key()).status());
        String issuePath = BILLS+"/"+id+"/reimbursement?kind=REGISTRATION";
        assertEquals(409,call("PUT",issuePath,null,otherToken,null).status());
        String paymentKey = key();
        var paid = call("POST",payPath,Map.of("expectedVersion",1),otherToken,paymentKey);
        assertEquals(200,paid.status());
        assertEquals("PAID",paid.data().get("status").asText());
        assertEquals(200,call("POST",payPath,Map.of("expectedVersion",1),otherToken,paymentKey).status());
        assertEquals(200,call("POST",payPath,Map.of("expectedVersion",1),otherToken,key()).status());
        var managerDashboard = dashboard(clinicA,today,managerToken);
        var payments = managerDashboard.get("demoPayments");
        assertEquals(1,payments.size());
        assertEquals(clinicA,payments.get(0).get("clinicId").asText());
        assertEquals(today.toString(),payments.get(0).get("day").asText());
        assertEquals(1,payments.get(0).get("count").asInt());
        assertEquals(10.0,payments.get(0).get("amount").asDouble());
        assertEquals(payments,dashboard(clinicA+","+clinicB,today,adminToken).get("demoPayments"));
        assertTrue(dashboard(clinicB,today,managerBToken).get("demoPayments").isEmpty());
        assertEquals(payments,dashboard(clinicA,today.plusDays(7),managerToken).get("demoPayments"));
        assertEquals(revenue,managerDashboard.get("revenue"));
        var receipt = success(BILLS+"/{id}/reimbursement","PUT",issuePath,null,otherToken,200);
        assertEquals("10.00",receipt.get("amount").asText());
        assertTrue(receipt.get("demo").asBoolean());
        assertEquals(receipt,success(BILLS+"/{id}/reimbursement","PUT",issuePath,null,otherToken,200));
        assertEquals(404,call("PUT",issuePath,null,patientToken,null).status());
        var replacement = action(appointment,"reschedule",reschedule(newSlot(clinicB,managerBToken,12,13),serviceB,1),otherToken,200)
            .get("replacement");
        assertTrue(bills(otherToken,"appointmentId="+appointment).isEmpty());
        var moved = bills(otherToken,"appointmentId="+replacement.get("id").asText()).getFirst();
        assertEquals(id,moved.get("id").asText());
        assertEquals("PAID",moved.get("status").asText());
        assertEquals(payments,dashboard(clinicA+","+clinicB,today,adminToken).get("demoPayments"));
        action(replacement.get("id").asText(),"cancel",cancel("PATIENT",1),otherToken,200);
        assertEquals("PAID",bills(otherToken,"status=PAID").getFirst().get("status").asText());
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM patient_reimbursement",Integer.class));
    }

    @Test void publishedPlansNotifyOnlyThePatientAndPendingAmountTracksRevisions() throws Exception {
        savePlan(0,false,"120.00");
        assertTrue(bills(patientToken,"kind=TREATMENT_PLAN").isEmpty());
        assertEquals(0,inbox(patientToken).get("unread").asInt());
        savePlan(1,true,"120.00");
        var first = bills(patientToken,"kind=TREATMENT_PLAN&status=PENDING").getFirst();
        String id = first.get("id").asText();
        var alert = inbox(patientToken).get("items").get(0);
        assertEquals(id,alert.get("billId").asText());
        assertEquals("120.00",alert.get("amount").asText());
        assertEquals(0,inbox(otherToken).get("total").asInt());
        String read = MESSAGES+"/"+alert.get("id").asText()+"/read";
        assertEquals(404,call("PUT",read,null,otherToken,null).status());
        assertEquals(204,call("PUT",read,null,patientToken,null).status());
        assertEquals(0,inbox(patientToken).get("unread").asInt());
        savePlan(2,true,"135.00");
        var updated = bills(patientToken,"kind=TREATMENT_PLAN&status=PENDING");
        assertEquals(1,updated.size());
        assertEquals(id,updated.getFirst().get("id").asText());
        assertEquals("135.00",updated.getFirst().get("totalAmount").asText());
        String path = BILLS+"/"+id+"/pay";
        assertEquals(409,call("POST",path,Map.of("expectedVersion",first.get("version").asLong()),patientToken,key()).status());
        var paid = success(BILLS+"/{id}/pay","POST",path,Map.of("expectedVersion",updated.getFirst().get("version").asLong()),patientToken,200);
        assertEquals("135.00",paid.get("receivedAmount").asText());
        savePlan(3,true,"180.00");
        assertEquals("135.00",bills(patientToken,"kind=TREATMENT_PLAN&status=PAID").getFirst().get("totalAmount").asText());
        assertEquals(2,inbox(patientToken).get("total").asInt());
        var treatment = addTreatment("CONFIRMED");
        assertEquals(409,call("POST","/invoices",invoiceBody(treatment),managerToken,key()).status());
    }

    @Test void confirmedClinicInvoiceTakesPrecedenceAndIssuerUsesNetReceipts() throws Exception {
        savePlan(0,true,"155.00");
        String planBill = bills(patientToken,"kind=TREATMENT_PLAN").getFirst().get("id").asText();
        var invoice = success("/invoices","POST","/invoices",invoiceBody(addTreatment("CONFIRMED")),managerToken,201);
        String id = invoice.get("id").asText();
        assertTrue(bills(patientToken,"kind=TREATMENT_PLAN").isEmpty());
        assertFalse(bills(patientToken,"kind=INVOICE&status=PENDING").getFirst().get("payable").asBoolean());
        assertFalse(inbox(patientToken).get("items").get(0).get("active").asBoolean());
        assertEquals(404,call("POST",BILLS+"/"+planBill+"/pay",Map.of("expectedVersion",1),patientToken,key()).status());
        var receipt = success("/invoices/{invoiceId}/receipts","POST","/invoices/"+id+"/receipts",
            Map.of("amount","200.00","method","CASH","methodNote","虚构课程缴费","occurredAt",OffsetDateTime.now().toString(),
                "expectedInvoiceVersion",1),managerToken,201);
        success("/invoices/{invoiceId}/refunds","POST","/invoices/"+id+"/refunds",
            Map.of("receiptId",receipt.get("id").asText(),"amount","20.00","reason","虚构课程退费","occurredAt",OffsetDateTime.now().toString(),
                "expectedInvoiceVersion",2),managerToken,201);
        var modified = bills(patientToken,"kind=INVOICE&status=PAID").getFirst();
        assertEquals("PARTIALLY_REFUNDED",modified.get("status").asText());
        assertEquals("20.00",modified.get("refundedAmount").asText());
        var document = success(BILLS+"/{id}/reimbursement","PUT",BILLS+"/"+id+"/reimbursement?kind=INVOICE",null,patientToken,200);
        assertFalse(document.get("demo").asBoolean());
        assertEquals("180.00",document.get("amount").asText());
    }

    private List<JsonNode> bills(String token, String query) throws Exception {
        return List.copyOf(success(BILLS,"GET",BILLS+"?"+query,null,token,200).get("items").values());
    }

    private JsonNode dashboard(String clinics, LocalDate date, String token) throws Exception {
        var response = call("GET","/reports/dashboard?clinicIds="+clinics+"&date="+date,null,token,null);
        assertEquals(200,response.status(),response.body());
        return response.data();
    }

    private JsonNode inbox(String token) throws Exception { return success(MESSAGES,"GET",MESSAGES,null,token,200); }

    private void savePlan(int version, boolean publish, String amount) throws Exception {
        var content = Map.of("title","演示方案","diagnosis","示例诊断","summary","示例说明","instructions","",
            "teeth",List.of(),"items",List.of(Map.of("name","虚构治疗","teeth",List.of(),
                "sessions",List.of(Map.of("label","首次","fee",amount)))));
        var result = call("PUT","/encounters/"+encounterId+"/plan",
            Map.of("expectedVersion",version,"publish",publish,"content",content,"clinicianNote",""),doctorToken,key());
        assertEquals(200,result.status(),result.body());
    }

    private Map<String,Object> invoiceBody(JsonNode treatment) {
        var item = new java.util.LinkedHashMap<String,Object>();
        item.put("treatmentRevisionId",treatment.get("currentRevision").get("id").asText());
        item.put("unitPrice","200.00");
        item.put("priceReason",null);
        return Map.of("encounterId",encounterId,"items",List.of(item));
    }
}
