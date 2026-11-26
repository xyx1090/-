package cn.edu.dental.contract;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class US2ContractIT extends BookingTestSupport {
    @Test void allSevenPatientAndAppointmentOperationsMatchContracts()throws Exception {
        success("/me/patient","GET","/me/patient",null,patientToken,200);
        var a=book();String path="/appointments/"+a.get("id").asText();
        success("/appointments","GET","/appointments?scope=SELF",null,patientToken,200);
        success("/appointments/{appointmentId}","GET",path,null,patientToken,200);
        success("/appointments/{appointmentId}/patient-summary","GET",path+"/patient-summary",null,doctorToken,200);
        var events=success("/appointments/{appointmentId}/events","GET",path+"/events",null,patientToken,200);
        assertEquals("CREATED",events.get("items").get(0).get("type").asText());
        assertEquals(1,success("/appointments","GET","/appointments?scope=STAFF",null,doctorToken,200).get("total").asInt());
    }
    @Test void invalidFieldsAndMissingScopeAreRejectedWithoutChangingProfile()throws Exception {
        for(var body:List.of(Map.of("name"," ","mobile","13900000001","selfNote","","expectedVersion",1),Map.of("name","甲","mobile","bad","selfNote","","expectedVersion",1),Map.of("name","甲","mobile","13900000001","selfNote","","expectedVersion",1,"userId",otherUser.toString()))) {
            var response=call("PUT","/me/patient",body,patientToken,UUID.randomUUID().toString());assertEquals(422,response.status());
            OpenApiContractSupport.response("/me/patient","put",422,response.body());
        }
        assertEquals(1,success("/me/patient","GET","/me/patient",null,patientToken,200).get("version").asInt());
        assertEquals(422,call("GET","/appointments?scope=ALL",null,patientToken,null).status());
        assertEquals(422,call("GET","/appointments",null,patientToken,null).status());
        assertEquals(401,call("GET","/me/patient",null,null,null).status());
        assertEquals(422,call("POST","/appointments",booking(slotA,serviceA),patientToken,"bad-key").status());
    }
}
