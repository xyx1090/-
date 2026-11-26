package cn.edu.dental.appointment;
import cn.edu.dental.shared.*;
import cn.edu.dental.support.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;
class AppointmentConsistencyIT extends FollowupTestSupport {
 @Autowired IdempotencyExecutor operations;
 @Autowired RescheduleService reschedules;
 private List<Reply> race(String pathA,Object bodyA,String tokenA,String pathB,Object bodyB,String tokenB)throws Exception{
  var gate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){
   var one=pool.submit(()->{gate.await();return call("POST",pathA,bodyA,tokenA,key());});
   var two=pool.submit(()->{gate.await();return call("POST",pathB,bodyB,tokenB,key());});gate.countDown();return List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS));
  }
 }
 @RepeatedTest(3) void concurrentDifferentKeyCancellationHasOneValidEvent()throws Exception{
  String id=book().get("id").asText(),path="/appointments/"+id+"/cancel";
  assertEquals(List.of(200,200),race(path,cancel("PATIENT",1),patientToken,path,cancel("PATIENT",1),patientToken).stream().map(Reply::status).toList());
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event WHERE event_type='PATIENT_CANCELLED'",Integer.class));
  success("/appointments","POST","/appointments",booking(slotA,serviceA),otherToken,201);
 }
 @RepeatedTest(3) void twoPatientsCannotSwapIntoEachOthersOccupiedSlots()throws Exception{
  String a=book().get("id").asText(),slotB=newSlot(clinicB,managerBToken,10,11);
  String b=success("/appointments","POST","/appointments",booking(slotB,serviceB),otherToken,201).get("id").asText();
  var replies=race("/appointments/"+a+"/reschedule",reschedule(slotB,serviceB,1),patientToken,"/appointments/"+b+"/reschedule",reschedule(slotA,serviceA,1),otherToken);
  assertEquals(List.of(409,409),replies.stream().map(Reply::status).toList());
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment WHERE status='BOOKED'",Integer.class));
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
 }
 @RepeatedTest(3) void injectedFailureAfterReplacementCreationRollsBackEverything()throws Exception{
  UUID id=UUID.fromString(book().get("id").asText());String target=newSlot(clinicB,managerBToken,10,11);UUID key=UUID.randomUUID();
  var body=new ActionModels.RescheduleRequest(target,serviceB,"故障回滚测试",1L);
  assertThrows(IllegalStateException.class,()->operations.execute(patientUser,"appointment:reschedule:"+id,key,body,()->{reschedules.move(patientUser,id,body,UUID.randomUUID());throw new IllegalStateException("injected before commit");}));
  assertEquals("BOOKED",runtimeDatabase().queryForObject("SELECT status FROM appointment WHERE id=?",String.class,id));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM idempotent_operation WHERE key=?",Integer.class,key));
  success("/appointments","POST","/appointments",booking(target,serviceB),otherToken,201);
 }
 @Test void cutoffIsRecheckedAfterWaitingForPatientLock()throws Exception{
  var db=runtimeDatabase();UUID slot=UUID.randomUUID(),id=UUID.randomUUID();var start=OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(1);
  db.update("INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by) VALUES (?,?,?,?,?,'OPEN',?)",slot,UUID.fromString(clinicA),UUID.fromString(doctor),start,start.plusMinutes(30),managerA);
  db.update("INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,reference_price_snapshot,start_at,end_at,status) SELECT ?,s.id,s.clinic_id,s.doctor_id,?,v.id,v.name,v.reference_price,s.start_at,s.end_at,'BOOKED' FROM appointment_slot s JOIN service_item v ON v.id=? WHERE s.id=?",id,UUID.fromString(patientId),UUID.fromString(serviceA),slot);
  try(var connection=Objects.requireNonNull(db.getDataSource()).getConnection();var pool=Executors.newSingleThreadExecutor()){
   connection.setAutoCommit(false);new JdbcTemplate(new SingleConnectionDataSource(connection,true)).queryForList("SELECT id FROM patient WHERE id=? FOR UPDATE",UUID.class,UUID.fromString(patientId));
   var request=pool.submit(()->call("POST","/appointments/"+id+"/cancel",cancel("PATIENT",1),patientToken,key()));
   // Wait only until just after cutoff; avoid reaching the service's 2-second lock timeout.
   long delay=Duration.between(Instant.now(),start.toInstant()).toMillis()+30;if(delay>0)Thread.sleep(delay);
   connection.commit();var reply=request.get(10,TimeUnit.SECONDS);assertEquals(409,reply.status());assertEquals("CUTOFF_PASSED",reply.data().get("code").asText());
   assertEquals("BOOKED",db.queryForObject("SELECT status FROM appointment WHERE id=?",String.class,id));
  }
 }
 @Test void noShowCorrectionKeepsOriginalEventAndDoesNotPermitCurrentLateArrival()throws Exception{
  String id=pastAppointment();action(id,"no-show",Map.of("occurredAt",now(),"reason","核实未到店","expectedVersion",1),managerToken,200);
  var event=runtimeDatabase().queryForObject("SELECT id FROM appointment_event WHERE appointment_id=? AND event_type='NO_SHOW'",UUID.class,UUID.fromString(id));
  var invalid=Map.of("originalEventId",event.toString(),"targetStatus","CHECKED_IN","occurredAt",now(),"reason","更正测试","expectedVersion",2);
  assertEquals(422,call("POST","/appointments/"+id+"/corrections",invalid,managerToken,key()).status());
  var valid=new HashMap<String,Object>(invalid);valid.put("occurredAt",OffsetDateTime.now(ZoneOffset.UTC).minusHours(2).minusMinutes(30).toString());
  action(id,"corrections",valid,managerToken,200);
  assertEquals(false,runtimeDatabase().queryForObject("SELECT valid FROM appointment_event WHERE id=?",Boolean.class,event));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event WHERE appointment_id=? AND event_type='CHECKED_IN' AND valid",Integer.class,UUID.fromString(id)));
 }
}
