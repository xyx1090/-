package cn.edu.dental.story;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US3WorkflowIT extends FollowupTestSupport {
 @Test void unreachableKeepsQueueAndExplicitAnswerConfirmsAtomically()throws Exception {
  String id=bookForContactQueue();action(id,"contacts",contact("UNREACHABLE",1),managerToken,201);
  assertEquals(1,success("/contact-queue","GET","/contact-queue?clinicId="+clinicA,null,managerToken,200).get("total").asInt());
  action(id,"contacts",contact("CONFIRMED",2),managerToken,201);
  assertEquals(0,success("/contact-queue","GET","/contact-queue?clinicId="+clinicA,null,managerToken,200).get("total").asInt());
  var a=success("/appointments/{appointmentId}","GET","/appointments/"+id,null,patientToken,200);assertEquals("CONFIRMED",a.get("confirmationStatus").asText());assertEquals("STAFF_EXPLICIT_RESPONSE",a.get("confirmationSource").asText());
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM contact_log",Integer.class));
 }
 @Test void failedMoveKeepsOriginalAndSuccessfulCrossStoreMoveHasLimitedReplay()throws Exception {
  String id=book().get("id").asText(),target=newSlot(clinicB,managerBToken,10,11);
  success("/appointments","POST","/appointments",booking(target,serviceB),otherToken,201);
  assertEquals(409,call("POST","/appointments/"+id+"/reschedule",reschedule(target,serviceB,1),patientToken,key()).status());
  assertEquals("BOOKED",success("/appointments/{appointmentId}","GET","/appointments/"+id,null,patientToken,200).get("status").asText());
  String free=newSlot(clinicB,managerBToken,11,12),key=key();var body=reschedule(free,serviceB,1);
  var move=call("POST","/appointments/"+id+"/reschedule",body,managerToken,key);assertEquals(200,move.status());
  String replacement=move.data().get("replacement").get("id").asText();assertEquals("RESCHEDULED",move.data().get("original").get("status").asText());
  assertEquals(200,call("POST","/appointments/"+id+"/reschedule",body,managerToken,key).status());
  assertEquals(404,call("GET","/appointments/"+replacement+"/patient-summary",null,managerToken,null).status());
  success("/role-grants/{grantId}/revoke","POST","/role-grants/"+managerGrant+"/revoke",Map.of("reason","撤权测试"),adminToken,200);
  assertTrue(Set.of(403,404).contains(call("POST","/appointments/"+id+"/reschedule",body,managerToken,key).status()));
 }
 @Test void duplicateCancellationDoesNotCreateSecondFactAndFreesSlot()throws Exception {
  String id=book().get("id").asText();action(id,"cancel",cancel("PATIENT",1),patientToken,200);action(id,"cancel",cancel("PATIENT",1),patientToken,200);
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event WHERE event_type='PATIENT_CANCELLED'",Integer.class));
  success("/appointments","POST","/appointments",booking(slotA,serviceA),otherToken,201);
 }
 @Test void lateSelfActionsFailButManagerCanRecordActualCancellation()throws Exception {
  String id=pastAppointment();assertEquals(409,call("POST","/appointments/"+id+"/cancel",cancel("PATIENT",1),patientToken,key()).status());
  String target=newSlot(clinicB,managerBToken,10,11);assertEquals(409,call("POST","/appointments/"+id+"/reschedule",reschedule(target,serviceB,1),patientToken,key()).status());
  var cancelled=action(id,"cancel",cancel("CLINIC",1),managerToken,200);assertEquals("CLINIC_CANCELLED",cancelled.get("status").asText());
 }
}
