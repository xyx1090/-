package cn.edu.dental.contract;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US3ContractIT extends FollowupTestSupport {
 @Test void contactsConfirmationAttendanceAndCorrectionMatchContracts()throws Exception {
  String id=bookForContactQueue();
  assertEquals(1,success("/contact-queue","GET","/contact-queue?clinicId="+clinicA,null,managerToken,200).get("total").asInt());
  action(id,"contacts",contact("UNREACHABLE",1),managerToken,201);
  success("/appointments/{appointmentId}/contacts","GET","/appointments/"+id+"/contacts",null,managerToken,200);
  action(id,"confirm",confirm("PATIENT_SELF",2),patientToken,200);
  action(id,"check-in",Map.of("occurredAt",now(),"expectedVersion",3),managerToken,200);
  var events=success("/appointments/{appointmentId}/events","GET","/appointments/"+id+"/events",null,managerToken,200).get("items");
  String event=null;for(var row:events)if(row.get("type").asText().equals("CHECKED_IN"))event=row.get("id").asText();assertNotNull(event);
  action(id,"corrections",Map.of("originalEventId",event,"targetStatus","BOOKED","occurredAt",now(),"reason","误签到核实","expectedVersion",4),managerToken,200);
 }
 @Test void rescheduleCancelAndNoShowMatchContracts()throws Exception {
  String id=book().get("id").asText(),target=newSlot(clinicB,managerBToken,10,11);
  var replacement=action(id,"reschedule",reschedule(target,serviceB,1),patientToken,200).get("replacement");
  action(replacement.get("id").asText(),"cancel",cancel("PATIENT",1),patientToken,200);
  action(pastAppointment(),"no-show",Map.of("occurredAt",now(),"reason","已核实未到店","expectedVersion",1),managerToken,200);
 }
 @Test void actionInputsAndRolesAreValidated()throws Exception {
  String id=book().get("id").asText();
  for(String token:List.of(patientToken,doctorToken,adminToken))assertTrue(Set.of(403,404).contains(call("GET","/contact-queue?clinicId="+clinicA,null,token,null).status()));
  assertTrue(Set.of(403,404).contains(call("POST","/appointments/"+id+"/cancel",cancel("CLINIC",1),patientToken,key()).status()));
  var invalid=new HashMap<String,Object>(cancel("PATIENT",1));invalid.put("reason"," ");assertEquals(422,call("POST","/appointments/"+id+"/cancel",invalid,patientToken,key()).status());
  assertEquals(422,call("POST","/appointments/"+id+"/confirm",Map.of("source","GUESSED","occurredAt",now(),"expectedVersion",1),patientToken,key()).status());
  assertEquals(404,call("GET","/appointments/"+id+"/contacts",null,managerBToken,null).status());
 }
}
