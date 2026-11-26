package cn.edu.dental.scheduling;

import cn.edu.dental.support.FollowupTestSupport;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.*;

class ScheduleWorkflowIT extends FollowupTestSupport {
    private static final String SCHEDULE = "/slots/{slotId}/schedule";

    @Test
    void overlappingInternalBlocksCannotHoldTheSameChair() throws Exception {
        String chair = addChair(clinicA,"01");
        addChair(clinicA,"02");
        String otherClinicChair = addChair(clinicB,"01");
        var doctorB = fixtureUser(runtimeDatabase());
        grant(doctorB,"DOCTOR",clinicA);
        var otherDoctor = success("/doctors","POST","/doctors",Map.of(
            "userId",doctorB.toString(),"displayName","示例排班医生","title","医师","enabled",true),adminToken,201);
        var otherSlot = success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",Map.of(
            "doctorId",otherDoctor.get("id").asText(),"startAt",tomorrow(9),"endAt",tomorrow(10)),managerToken,201).get("id").asText();
        String firstPath = path(slotA), secondPath = path(otherSlot);
        assertEquals(404,call("GET",firstPath,null,managerBToken,null).status());
        assertEquals(404,call("PUT",secondPath,block(chair),doctorToken,key()).status());
        assertEquals(422,call("PUT",firstPath,block(otherClinicChair),doctorToken,key()).status());
        assertEquals(422,call("PUT",firstPath,Map.of("kind","SURGERY","title","演示手术","expectedVersion",1),doctorToken,key()).status());
        assertEquals(2,success(SCHEDULE,"GET",firstPath,null,doctorToken,200).get("chairs").size());

        var gate = new CountDownLatch(1);
        List<Reply> replies;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {gate.await(); return call("PUT",firstPath,block(chair),doctorToken,key());});
            var second = pool.submit(() -> {gate.await(); return call("PUT",secondPath,block(chair),managerToken,key());});
            gate.countDown();
            replies = List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
        }
        assertEquals(List.of(200,409),replies.stream().map(Reply::status).sorted().toList());
        assertEquals("CHAIR_TIME_CONFLICT",replies.stream().filter(reply->reply.status()==409).findFirst().orElseThrow().data().get("code").asText());
        String blocked = replies.getFirst().status()==200 ? slotA : otherSlot;
        String free = blocked.equals(slotA) ? otherSlot : slotA;
        JsonNode chairs = success(SCHEDULE,"GET",path(free),null,managerToken,200).get("chairs");
        assertFalse(chairs.get(0).get("available").asBoolean());
        assertTrue(chairs.get(1).get("available").asBoolean());
        var query = "/clinics/"+clinicA+"/slots?from="+queryTime(tomorrow(8))+"&to="+queryTime(tomorrow(11));
        var publicSlots = success("/clinics/{clinicId}/slots","GET",query,null,null,200).get("items");
        assertEquals(1,publicSlots.size());
        assertEquals(free,publicSlots.get(0).get("id").asText());
        assertEquals(403,call("GET",query+"&includeScheduleBlocks=true",null,patientToken,null).status());
        assertEquals(2,success("/clinics/{clinicId}/slots","GET",query+"&includeScheduleBlocks=true",null,managerToken,200).get("total").asInt());
        assertEquals(409,call("POST","/appointments",booking(blocked,serviceA),patientToken,key()).status());
        success(SCHEDULE,"PUT",path(blocked),Map.of("kind","OPEN","expectedVersion",2),managerToken,200);
        success("/appointments","POST","/appointments",booking(blocked,serviceA),patientToken,201);
    }

    @Test
    void patientSurgerySharesChairCapacityWithNormalVisitsAndCanBeBilled() throws Exception {
        String chair = addChair(clinicA,"01"), otherChair = addChair(clinicA,"02");
        var doctorB = fixtureUser(runtimeDatabase());
        grant(doctorB,"DOCTOR",clinicA);
        String otherDoctor = success("/doctors","POST","/doctors",Map.of(
            "userId",doctorB.toString(),"displayName","示例接诊医生","title","医师","enabled",true),adminToken,201).get("id").asText();
        String otherSlot = success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",Map.of(
            "doctorId",otherDoctor,"startAt",tomorrow(9),"endAt",tomorrow(10)),managerToken,201).get("id").asText();
        String normalId = success("/appointments","POST","/appointments",booking(otherSlot,serviceA),otherToken,201).get("id").asText();
        String surgeryService = success("/clinics/{clinicId}/services","POST","/clinics/"+clinicA+"/services",Map.of(
            "name","虚构手术项目","description","用于测试","referencePrice","300.00","toothRequired",false,"enabled",true),managerToken,201).get("id").asText();
        runtimeDatabase().update("UPDATE service_item SET staff_only=true WHERE id=?",UUID.fromString(surgeryService));
        var publicServices = success("/clinics/{clinicId}/services","GET","/clinics/"+clinicA+"/services",null,null,200);
        assertEquals(1,publicServices.get("total").asInt());
        assertEquals(409,call("POST","/appointments",booking(slotA,surgeryService),patientToken,key()).status());

        String searchPath = "/slots/"+slotA+"/surgery-patients";
        var lookup = Map.of("mobile","13900000001");
        assertEquals(404,call("POST",searchPath,lookup,managerBToken,null).status());
        var matches = success("/slots/{slotId}/surgery-patients","POST",searchPath,lookup,doctorToken,200);
        assertEquals(2,matches.size());
        var body = Map.of("slotId",slotA,"serviceId",surgeryService,"patientId",patientId,
            "patientMobile","13900000001","chairId",chair,"expectedSlotVersion",1);
        assertEquals(404,call("POST","/appointments/surgery",body,patientToken,key()).status());
        var surgery = success("/appointments/surgery","POST","/appointments/surgery",body,doctorToken,201);
        String surgeryId = surgery.get("id").asText();
        var visible = success("/appointments/{appointmentId}","GET","/appointments/"+surgeryId,null,patientToken,200);
        assertEquals("SURGERY",visible.get("appointmentKind").asText());
        assertEquals("01",visible.get("chairCode").asText());
        assertEquals(404,call("GET","/appointments/"+surgeryId,null,otherToken,null).status());

        String chairsPath = "/appointments/"+normalId+"/check-in";
        var choices = success("/appointments/{appointmentId}/check-in","GET",chairsPath,null,managerToken,200);
        assertFalse(choices.get(0).get("available").asBoolean());
        assertEquals("CHAIR_TIME_CONFLICT",call("POST",chairsPath,checkIn(chair),managerToken,key()).data().get("code").asText());
        assertEquals("02",action(normalId,"check-in",checkIn(otherChair),managerToken,200).get("chairCode").asText());
        assertFalse(success(SCHEDULE,"GET",path(slotA),null,managerToken,200).get("chairs").get(1).get("available").asBoolean());

        assertEquals("01",action(surgeryId,"check-in",checkIn(chair),managerToken,200).get("chairCode").asText());
        var encounter = success("/appointments/{appointmentId}/encounter","POST","/appointments/"+surgeryId+"/encounter",
            Map.of("expectedVersion",2,"occurredAt",actualTime()),doctorToken,201);
        String encounterId = encounter.get("id").asText();
        String visit = "/encounters/"+encounterId;
        var treatment = success("/encounters/{encounterId}/treatments","POST",visit+"/treatments",Map.of(
            "serviceId",surgeryService,"toothPositions",List.of(),"quantity",1,"performedAt",actualTime(),
            "resultNote","演示手术记录","status","CONFIRMED"),doctorToken,201);
        success("/encounters/{encounterId}/complete","POST",visit+"/complete",Map.of(
            "expectedVersion",encounter.get("version").asLong()+1,"completedAt",actualTime(),
            "result",Map.of("resultType","TREATMENT","clinicalSummary","演示手术接诊已完成。")),doctorToken,200);
        assertTrue(success("/appointments/{appointmentId}/check-in","GET",chairsPath,null,managerToken,200).get(0).get("available").asBoolean());
        var line = new LinkedHashMap<String,Object>();
        line.put("treatmentRevisionId",treatment.get("currentRevision").get("id").asText());
        line.put("unitPrice","300.00");
        line.put("priceReason",null);
        var invoice = success("/invoices","POST","/invoices",Map.of("encounterId",encounterId,"items",List.of(line)),managerToken,201);
        var patientInvoice = success("/invoices/{invoiceId}","GET","/invoices/"+invoice.get("id").asText(),null,patientToken,200);
        assertEquals("300.00",patientInvoice.get("totalAmount").asText());
    }

    @Test
    void legacySurgeryBlockCanBeLinkedMovedAndCancelled() throws Exception {
        String chair = addChair(clinicA,"01");
        runtimeDatabase().update("""
            UPDATE appointment_slot SET status='CLOSED',schedule_kind='SURGERY',schedule_title='历史手术占位',chair_id=?
            WHERE id=?
            """,UUID.fromString(chair),UUID.fromString(slotA));
        var body = Map.of("slotId",slotA,"serviceId",serviceA,"patientId",patientId,"patientMobile","13900000001",
            "chairId",chair,"expectedSlotVersion",1);
        var surgery = success("/appointments/surgery","POST","/appointments/surgery",body,managerToken,201);
        String original = surgery.get("id").asText();
        assertEquals("01",slotChair(slotA));
        String newSlot = newSlot(clinicA,managerToken,10,11);
        assertEquals(422,call("POST","/appointments/"+original+"/reschedule",reschedule(newSlot,serviceA,1),patientToken,key()).status());
        var replacement = action(original,"reschedule",reschedule(newSlot,serviceA,1),doctorToken,200).get("replacement");
        assertNull(slotChair(slotA));
        assertEquals("01",slotChair(newSlot));
        action(replacement.get("id").asText(),"cancel",cancel("PATIENT",1),patientToken,200);
        assertNull(slotChair(newSlot));
    }

    @Test
    void doctorChangesServiceAndTimeWithinTheirOwnClinic() throws Exception {
        String original = book().get("id").asText();
        String alternate = success("/clinics/{clinicId}/services","POST","/clinics/"+clinicA+"/services",
            Map.of("name","演示服务更新","description","虚构预约项目","referencePrice","80.00","toothRequired",false,"enabled",true),managerToken,201)
            .get("id").asText();
        String target = newSlot(clinicA,managerToken,10,11);
        String acrossClinic = newSlot(clinicB,managerBToken,11,12);
        assertEquals(403,call("POST","/appointments/"+original+"/reschedule",reschedule(acrossClinic,serviceB,1),doctorToken,key()).status());
        var update = action(original,"reschedule",reschedule(slotA,alternate,1),doctorToken,200);
        assertEquals("RESCHEDULED",update.get("original").get("status").asText());
        String replacement = update.get("replacement").get("id").asText();
        assertEquals(alternate,update.get("replacement").get("serviceId").asText());
        assertEquals(slotA,update.get("replacement").get("slotId").asText());
        update = action(replacement,"reschedule",reschedule(target,alternate,1),doctorToken,200);
        String changed = update.get("replacement").get("id").asText();
        var visible = success("/appointments/{appointmentId}","GET","/appointments/"+changed,null,patientToken,200);
        assertEquals(target,visible.get("slotId").asText());
        assertEquals(alternate,visible.get("serviceId").asText());
    }

    private String addChair(String clinic, String code) {
        var id = UUID.randomUUID();
        runtimeDatabase().update("INSERT INTO dental_chair(id,clinic_id,code) VALUES (?,?,?)",id,UUID.fromString(clinic),code);
        return id.toString();
    }

    private static String path(String slot) { return "/slots/"+slot+"/schedule"; }

    private String slotChair(String slot) {
        return runtimeDatabase().queryForObject("""
            SELECT chair.code FROM appointment_slot s LEFT JOIN dental_chair chair ON chair.id=s.chair_id WHERE s.id=?
            """,String.class,UUID.fromString(slot));
    }

    private static Map<String,Object> block(String chair) {
        return Map.of("kind","OTHER","title","演示设备维护","chairId",chair,"expectedVersion",1);
    }

    private Map<String,Object> checkIn(String chair) {
        return Map.of("chairId",chair,"expectedVersion",1,"occurredAt",now());
    }

    private static String actualTime() {return OffsetDateTime.now(ZoneOffset.UTC).toString();}
}
