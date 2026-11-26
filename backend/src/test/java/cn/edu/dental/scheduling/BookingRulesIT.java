package cn.edu.dental.scheduling;

import cn.edu.dental.shared.BusinessClock;
import cn.edu.dental.support.BookingTestSupport;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BookingRulesIT extends BookingTestSupport {
    private String prefix() { return "/clinics/"+clinicA; }
    private String rulePath() { return "/services/"+serviceA+"/booking-rule"; }

    @Test void appointmentUsesTheSameDurationAndDoctorFiltersAsThePublicCatalog() throws Exception {
        UUID anotherUser=fixtureUser(runtimeDatabase());
        grant(anotherUser,"DOCTOR",clinicA);
        String anotherDoctor=success("/doctors","POST","/doctors",Map.of("userId",anotherUser.toString(),
            "displayName","第二位医生","title","医师","enabled",true),adminToken,201).get("id").asText();
        String shortSlot=success("/clinics/{clinicId}/slots","POST",prefix()+"/slots",
            slot(tomorrow(10),OffsetDateTime.parse(tomorrow(10)).plusMinutes(30).toString()),managerToken,201).get("id").asText();
        String otherSlot=success("/clinics/{clinicId}/slots","POST",prefix()+"/slots",
            Map.of("doctorId",anotherDoctor,"startAt",tomorrow(10),"endAt",tomorrow(11)),managerToken,201).get("id").asText();
        var change=Map.of("allDoctors",false,"doctorIds",List.of(doctor),"durationMinutes",45,"expectedVersion",1);
        assertEquals(404,call("PUT",rulePath(),change,managerBToken,UUID.randomUUID().toString()).status());
        success("/services/{serviceId}/booking-rule","PUT",rulePath(),change,managerToken,200);
        var rule=success("/services/{serviceId}/booking-rule","GET",rulePath(),null,managerToken,200);
        assertEquals(45,rule.get("service").get("durationMinutes").asInt());
        assertEquals(doctor,rule.get("doctorIds").get(0).asText());
        var roster=success("/clinics/{clinicId}/doctors","GET",prefix()+"/doctors?serviceId="+serviceA,null,null,200);
        assertEquals(1,roster.size());
        assertEquals(doctor,roster.get(0).get("id").asText());
        assertEquals(1,querySlots(tomorrow(9),tomorrow(12)));
        for (String rejected : List.of(shortSlot,otherSlot)) {
            var reply = call("POST","/appointments",booking(rejected,serviceA),patientToken,UUID.randomUUID().toString());
            assertEquals(409,reply.status());
            assertEquals("SLOT_UNAVAILABLE",reply.data().get("code").asText());
        }
        book();
        assertEquals(422,call("POST",prefix()+"/slots",slot(tomorrow(22),tomorrow(23)),managerToken,UUID.randomUUID().toString()).status());
    }

    @Test void closingAndCopyingRespectExistingBookingsAndCanBeRetried() throws Exception {
        String closure=prefix()+"/booking-closures/";
        String tomorrow=tomorrow(9).substring(0,10);
        String path=closure+tomorrow+"?doctorId="+doctor+"&closed=";
        assertEquals(204,call("PUT",path+"true",null,managerToken,null).status());
        assertEquals(0,querySlots(tomorrow(9),tomorrow(11)));
        var closures=success("/clinics/{clinicId}/booking-closures","GET",
            closure.substring(0,closure.length()-1)+"?from="+tomorrow+"&to="+tomorrow,null,managerToken,200);
        assertEquals(doctor,closures.get(0).get("doctorId").asText());
        assertEquals(204,call("PUT",path+"false",null,managerToken,null).status());
        assertEquals(1,querySlots(tomorrow(9),tomorrow(11)));
        book();
        assertEquals(409,call("PUT",path+"true",null,managerToken,null).status());

        String pauseSlot=newSlot(clinicA,managerToken,11,12);
        var pause=Map.of("startAt",tomorrow(11),"endAt",tomorrow(12),"status","CLOSED","expectedVersion",1);
        success("/slots/{slotId}","PUT","/slots/"+pauseSlot,pause,managerToken,200);
        assertEquals(0,querySlots(tomorrow(11),tomorrow(13)));
        var resume=Map.of("startAt",tomorrow(11),"endAt",tomorrow(12),"status","OPEN","expectedVersion",2);
        success("/slots/{slotId}","PUT","/slots/"+pauseSlot,resume,managerToken,200);
        assertEquals(1,querySlots(tomorrow(11),tomorrow(13)));

        var target=LocalDate.now(BusinessClock.ZONE).plusWeeks(3).with(DayOfWeek.MONDAY);
        var source=target.minusWeeks(1).atTime(14,0).atZone(BusinessClock.ZONE).toOffsetDateTime();
        success("/clinics/{clinicId}/slots","POST",prefix()+"/slots",slot(source.toString(),source.plusHours(1).toString()),managerToken,201);
        var copy=Map.of("targetWeek",target.plusDays(2).toString(),"doctorId",doctor);
        var copied=success("/clinics/{clinicId}/slots/copy-week","POST",prefix()+"/slots/copy-week",copy,managerToken,200);
        assertEquals(1,copied.get("added").asInt());
        var repeated=success("/clinics/{clinicId}/slots/copy-week","POST",prefix()+"/slots/copy-week",copy,managerToken,200);
        assertEquals(0,repeated.get("added").asInt());
        assertEquals(1,repeated.get("skipped").asInt());
        assertEquals(1,querySlots(source.plusWeeks(1).toString(),source.plusWeeks(1).plusHours(2).toString()));
    }

    private int querySlots(String start,String end) throws Exception {
        return success("/clinics/{clinicId}/slots","GET",prefix()+"/slots?serviceId="+serviceA+
            "&from="+queryTime(start)+"&to="+queryTime(end),null,null,200).get("items").size();
    }
}
