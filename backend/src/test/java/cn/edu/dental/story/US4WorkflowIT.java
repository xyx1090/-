package cn.edu.dental.story;
import cn.edu.dental.support.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;
class US4WorkflowIT extends ClinicalTestSupport {
 @Test void actualTreatmentDiffersFromBookedServiceAndHistoryRemainsImmutable()throws Exception{
  var created=addTreatment("CONFIRMED");String tid=created.get("id").asText();
  var body=new HashMap<String,Object>(treatment("CONFIRMED"));body.put("quantity",2);body.put("reason","更正实际数量");body.put("expectedVersion",1);
  success("/treatments/{treatmentId}/revisions","POST","/treatments/"+tid+"/revisions",body,doctorToken,201);
  var revisions=success("/treatments/{treatmentId}/revisions","GET","/treatments/"+tid+"/revisions",null,patientToken,200).get("items");assertEquals(2,revisions.size());
  assertEquals(1,runtimeDatabase().queryForObject("SELECT quantity FROM treatment_revision WHERE treatment_id=? AND revision_no=1",Integer.class,UUID.fromString(tid)));
  assertEquals(UUID.fromString(serviceA),runtimeDatabase().queryForObject("SELECT service_id FROM appointment WHERE id=?",UUID.class,UUID.fromString(appointmentId)));
  assertThrows(DataAccessException.class,()->runtimeDatabase().update("UPDATE treatment_revision SET result_note='overwrite' WHERE treatment_id=?",UUID.fromString(tid)));
  var billable=success("/encounters/{encounterId}/billable-treatments","GET","/encounters/"+encounterId+"/billable-treatments",null,managerToken,200);
  assertFalse(billable.toString().contains("resultNote"));assertFalse(billable.toString().contains("clinicalSummary"));assertFalse(billable.toString().contains("toothPositions"));
  complete("TREATMENT");assertEquals(409,call("POST","/appointments/"+appointmentId+"/cancel",cancel("PATIENT",99),patientToken,key()).status());
 }
 @Test void consultationCompletesWithoutInventingTreatmentOrCharges()throws Exception{
  var result=complete("CONSULTATION_ONLY");assertEquals("COMPLETED",result.get("status").asText());assertEquals(0,result.get("treatments").size());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM treatment",Integer.class));
  assertEquals(0,success("/encounters/{encounterId}/billable-treatments","GET","/encounters/"+encounterId+"/billable-treatments",null,managerToken,200).get("total").asInt());
 }
 @Test void draftPreventsCompletionAndFirstRevisionFailureRollsBack()throws Exception{
  var invalid=new HashMap<String,Object>(treatment("CONFIRMED"));invalid.put("performedAt",OffsetDateTime.now().plusDays(1).toString());assertEquals(422,call("POST","/encounters/"+encounterId+"/treatments",invalid,doctorToken,key()).status());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM treatment",Integer.class));assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM treatment_revision",Integer.class));
  addTreatment("DRAFT");var body=Map.of("result",Map.of("resultType","CONSULTATION_ONLY","clinicalSummary","课程示例"),"completedAt",OffsetDateTime.now().toString(),"expectedVersion",encounter().get("version").asLong());
  assertEquals(409,call("POST","/encounters/"+encounterId+"/complete",body,doctorToken,key()).status());assertEquals("IN_PROGRESS",encounter().get("status").asText());
 }
 @Test void finalMistakenTreatmentCanBeVoidedTogetherWithResultCorrection()throws Exception{
  var t=addTreatment("CONFIRMED");complete("TREATMENT");
  var body=new HashMap<String,Object>(treatment("CONFIRMED"));body.put("performedAt",t.get("currentRevision").get("performedAt").asText());body.put("status","VOIDED");body.put("reason","核实为误登记治疗");body.put("expectedVersion",1);
  assertEquals(409,call("POST","/treatments/"+t.get("id").asText()+"/revisions",body,doctorToken,key()).status());
  body.put("encounterResult",Map.of("resultType","NO_TREATMENT","clinicalSummary","核实本次未实际实施治疗"));
  body.put("expectedEncounterVersion",encounter().get("version").asLong());
  body.put("expectedEncounterVersion",0);assertEquals(422,call("POST","/treatments/"+t.get("id").asText()+"/revisions",body,doctorToken,key()).status());
  body.put("expectedEncounterVersion",1);assertEquals(409,call("POST","/treatments/"+t.get("id").asText()+"/revisions",body,doctorToken,key()).status());
  body.put("expectedEncounterVersion",encounter().get("version").asLong());
  success("/treatments/{treatmentId}/revisions","POST","/treatments/"+t.get("id").asText()+"/revisions",body,doctorToken,201);
  var e=encounter();assertEquals("NO_TREATMENT",e.get("result").get("result").get("resultType").asText());assertEquals(2,e.get("result").get("revisionNo").asInt());
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM treatment_revision",Integer.class));
 }
 @Test void compositePointerCannotReferenceAnotherTreatmentsRevision()throws Exception{
  var first=addTreatment("CONFIRMED");var second=addTreatment("CONFIRMED");
  UUID id=UUID.fromString(first.get("id").asText()),revision=UUID.fromString(second.get("currentRevision").get("id").asText());
  assertThrows(DataAccessException.class,()->runtimeDatabase().update("UPDATE treatment SET current_revision_id=? WHERE id=?",revision,id));
  assertEquals(UUID.fromString(first.get("currentRevision").get("id").asText()),runtimeDatabase().queryForObject("SELECT current_revision_id FROM treatment WHERE id=?",UUID.class,id));
 }
 @Test void disablingClinicPreservesCareForAssignedDoctorButNotPublicDirectory()throws Exception{
  var input=new HashMap<String,Object>();var original=json.readTree(getClass().getResourceAsStream("/fixtures/us1.json")).get("clinics").get(0);
  for(String field:List.of("name","address","contactPhone","businessHoursText"))input.put(field,original.get(field).asText());input.put("enabled",false);input.put("expectedVersion",1);
  success("/clinics/{clinicId}","PUT","/clinics/"+clinicA,input,adminToken,200);
  assertEquals(404,call("GET","/clinics/"+clinicA+"/services",null,null,null).status());
  assertEquals(404,call("GET","/clinics/"+clinicA+"/services",null,managerBToken,null).status());
  success("/clinics/{clinicId}/services","GET","/clinics/"+clinicA+"/services",null,doctorToken,200);
  addTreatment("CONFIRMED");complete("TREATMENT");
 }
 @Test void revokingDoctorDeniesClinicalReadAndOriginalWriteReplay()throws Exception{
  String key=key();var body=treatment("CONFIRMED");assertEquals(201,call("POST","/encounters/"+encounterId+"/treatments",body,doctorToken,key).status());
  UUID grant=runtimeDatabase().queryForObject("SELECT id FROM role_grant WHERE user_id=? AND clinic_id=? AND role='DOCTOR' AND revoked_at IS NULL",UUID.class,doctorUser,UUID.fromString(clinicA));
  success("/role-grants/{grantId}/revoke","POST","/role-grants/"+grant+"/revoke",Map.of("reason","课程撤权验证"),adminToken,200);
  assertEquals(404,call("GET","/encounters/"+encounterId,null,doctorToken,null).status());assertEquals(404,call("POST","/encounters/"+encounterId+"/treatments",body,doctorToken,key).status());
  success("/encounters/{encounterId}","GET","/encounters/"+encounterId,null,patientToken,200);
 }
 @Test void concurrentHistoryReadsDoNotExhaustTheSmallConnectionPool()throws Exception{
  addTreatment("CONFIRMED");addTreatment("CONFIRMED");var gate=new java.util.concurrent.CountDownLatch(1);
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(6)){
   var tasks=new ArrayList<java.util.concurrent.Future<Reply>>();
   for(int i=0;i<6;i++)tasks.add(pool.submit(()->{gate.await();return call("GET","/encounters?scope=SELF",null,patientToken,null);}));
   gate.countDown();for(var task:tasks){var response=task.get(10,java.util.concurrent.TimeUnit.SECONDS);assertEquals(200,response.status());assertEquals(2,response.data().get("items").get(0).get("treatments").size());}
  }
 }
}

