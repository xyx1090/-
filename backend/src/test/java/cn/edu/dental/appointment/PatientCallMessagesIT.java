package cn.edu.dental.appointment;

import cn.edu.dental.shared.BusinessClock;
import cn.edu.dental.support.BookingTestSupport;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PatientCallMessagesIT extends BookingTestSupport {
    private static final String INBOX = "/me/patient/call-messages";

    @Test
    void calledPatientReceivesMessageAndReadStatusStaysPrivate() throws Exception {
        var db = runtimeDatabase();
        UUID slot = UUID.randomUUID(), appointment = UUID.randomUUID(), arrival = UUID.randomUUID();
        var start = LocalDate.now(BusinessClock.ZONE).atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var occurred = OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1);
        db.update("""
            INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by)
            VALUES (?,?,?,?,?,'OPEN',?)
            """,slot,UUID.fromString(clinicA),UUID.fromString(doctor),start,start.plusMinutes(15),managerA);
        db.update("""
            INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,
                reference_price_snapshot,start_at,end_at,status)
            SELECT ?,s.id,s.clinic_id,s.doctor_id,?,v.id,v.name,v.reference_price,s.start_at,s.end_at,'CHECKED_IN'
            FROM appointment_slot s JOIN service_item v ON v.id=? WHERE s.id=?
            """,appointment,UUID.fromString(patientId),UUID.fromString(serviceA),slot);
        db.update("""
            INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id)
            VALUES (?,?,'CHECKED_IN','BOOKED','CHECKED_IN',?,?)
            """,arrival,appointment,occurred,managerA);

        var called = call("POST","/doctor-queue/call",Map.of("appointmentId",appointment.toString(),
            "clinicId",clinicA),doctorToken,null);
        assertEquals(200,called.status());
        var inbox = success(INBOX,"GET",INBOX,null,patientToken,200);
        var message = inbox.get("items").get(0);
        assertEquals(1,inbox.get("unread").asInt());
        assertEquals(appointment.toString(),message.get("appointmentId").asText());
        assertEquals(called.data().get("number").asInt(),message.get("number").asInt());
        assertTrue(message.get("active").asBoolean());
        assertFalse(message.get("read").asBoolean());
        String unified = "/me/patient/messages";
        var copied = success(unified,"GET",unified,null,patientToken,200).get("items").get(0);
        assertEquals("CALL",copied.get("type").asText());
        assertEquals(message.get("id").asText(),copied.get("id").asText());

        String read = INBOX+"/"+message.get("id").asText()+"/read";
        assertEquals(0,success(INBOX,"GET",INBOX,null,otherToken,200).get("total").asInt());
        assertEquals(404,call("PUT",read,null,otherToken,null).status());
        assertEquals(204,call("PUT",unified+"/"+message.get("id").asText()+"/read",null,patientToken,null).status());
        assertEquals(204,call("PUT",read,null,patientToken,null).status());
        var opened = success(INBOX,"GET",INBOX,null,patientToken,200);
        assertEquals(0,opened.get("unread").asInt());
        assertTrue(opened.get("items").get(0).get("read").asBoolean());

        success("/appointments/{appointmentId}/corrections","POST","/appointments/"+appointment+"/corrections",
            Map.of("originalEventId",arrival.toString(),"targetStatus","BOOKED","occurredAt",occurred.toString(),
                "reason","核对演示签到","expectedVersion",2),managerToken,200);
        assertEquals(0,success(INBOX,"GET",INBOX,null,patientToken,200).get("total").asInt());
    }
}
