package cn.edu.dental.story;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class US2WorkflowIT extends BookingTestSupport {
    @Test void snapshotsSurviveDirectoryChangesAndPrivateRecordsStayScoped()throws Exception {
        var a=book();String path="/appointments/"+a.get("id").asText();
        success("/services/{serviceId}","PUT","/services/"+serviceA,Map.of("name","新服务名","description","","referencePrice","999.00","toothRequired",false,"enabled",false,"expectedVersion",1),managerToken,200);
        var unchanged=success("/appointments/{appointmentId}","GET",path,null,patientToken,200);
        assertFalse(unchanged.get("clinicName").asText().isBlank());assertEquals("示例医生",unchanged.get("doctorName").asText());
        assertEquals(a.get("serviceNameSnapshot"),unchanged.get("serviceNameSnapshot"));assertEquals(a.get("referencePriceSnapshot"),unchanged.get("referencePriceSnapshot"));
        var publicSlots=success("/clinics/{clinicId}/slots","GET","/clinics/"+clinicA+"/slots?from="+queryTime(tomorrow(8))+"&to="+queryTime(tomorrow(12)),null,null,200);
        assertEquals(0,publicSlots.get("total").asInt());
        for(String token:List.of(otherToken,managerBToken,adminToken))for(String suffix:List.of("","/patient-summary","/events"))assertEquals(404,call("GET",path+suffix,null,token,null).status());
        assertEquals(0,success("/appointments","GET","/appointments?scope=SELF",null,otherToken,200).get("total").asInt());
        assertEquals(403,call("GET","/appointments?scope=STAFF",null,adminToken,null).status());
        success("/role-grants/{grantId}/revoke","POST","/role-grants/"+managerGrant+"/revoke",Map.of("reason","测试撤权"),adminToken,200);
        assertEquals(404,call("GET",path,null,managerToken,null).status());
    }
    @Test void sameKeyRetriesCreateOneBookingAndOneEvent()throws Exception {
        String key=UUID.randomUUID().toString();var body=booking(slotA,serviceA);
        var first=call("POST","/appointments",body,patientToken,key);var replay=call("POST","/appointments",body,patientToken,key);
        assertEquals(201,first.status());assertEquals(201,replay.status());assertEquals(first.data().get("id"),replay.data().get("id"));
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
        assertEquals(409,call("POST","/appointments",booking(slotA,serviceB),patientToken,key).status());
    }
    @Test void unavailableSlotAndWrongStoreServiceLeaveNoAppointment()throws Exception {
        assertEquals(409,call("POST","/appointments",booking(slotA,serviceB),patientToken,UUID.randomUUID().toString()).status());
        success("/slots/{slotId}","PUT","/slots/"+slotA,Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","CLOSED","expectedVersion",1),managerToken,200);
        var reply=call("POST","/appointments",booking(slotA,serviceA),patientToken,UUID.randomUUID().toString());assertEquals(409,reply.status());assertEquals("SLOT_UNAVAILABLE",reply.data().get("code").asText());
        assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
    }
    @Test void staffRolesCannotBeCombinedAcrossStoresToReadUnassignedPatients()throws Exception {
        grant(doctorUser,"CLINIC_MANAGER",clinicB);grant(otherUser,"DOCTOR",clinicA);
        var second=success("/doctors","POST","/doctors",Map.of("userId",otherUser.toString(),"displayName","另一医生","title","医师","enabled",true),adminToken,201);
        var newSlot=success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",Map.of("doctorId",second.get("id").asText(),"startAt",tomorrow(10),"endAt",tomorrow(11)),managerToken,201);
        var appointment=success("/appointments","POST","/appointments",booking(newSlot.get("id").asText(),serviceA),patientToken,201);
        assertEquals(404,call("GET","/appointments/"+appointment.get("id").asText()+"/patient-summary",null,doctorToken,null).status());
        assertEquals(0,success("/appointments","GET","/appointments?scope=STAFF",null,doctorToken,200).get("total").asInt());
    }
}
