package cn.edu.dental.support;

import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import tools.jackson.databind.JsonNode;

public abstract class BookingTestSupport extends CatalogTestSupport {
    protected UUID patientUser,otherUser;
    protected String patientToken,otherToken,doctorToken,patientId,slotA;
    @BeforeEach void prepareBooking() throws Exception {
        patientUser=fixtureUser(runtimeDatabase());otherUser=fixtureUser(runtimeDatabase());
        patientToken=sessions.issue(patientUser).accessToken();otherToken=sessions.issue(otherUser).accessToken();doctorToken=sessions.issue(doctorUser).accessToken();
        var body=json.readTree(getClass().getResourceAsStream("/fixtures/us2.json"));
        patientId=success("/me/patient","PUT","/me/patient",body,patientToken,200).get("id").asText();
        success("/me/patient","PUT","/me/patient",body,otherToken,200);
        slotA=newSlot(clinicA,managerToken,9,10);
    }
    protected String newSlot(String clinic,String token,int start,int end)throws Exception {
        return success("/clinics/{clinicId}/slots","POST","/clinics/"+clinic+"/slots",slot(tomorrow(start),tomorrow(end)),token,201).get("id").asText();
    }
    protected Map<String,Object> booking(String slot,String service){return Map.of("slotId",slot,"serviceId",service);}
    protected JsonNode book()throws Exception{return success("/appointments","POST","/appointments",booking(slotA,serviceA),patientToken,201);}
}
