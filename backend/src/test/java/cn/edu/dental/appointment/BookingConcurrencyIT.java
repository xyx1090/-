package cn.edu.dental.appointment;
import cn.edu.dental.support.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

class BookingConcurrencyIT extends BookingTestSupport {
 private List<Reply> race(String tokenA,Map<String,Object> a,String keyA,String tokenB,Map<String,Object> b,String keyB)throws Exception {
  var start=new CountDownLatch(1);
  try(var pool=Executors.newFixedThreadPool(2)){
   var one=pool.submit(()->{start.await();return call("POST","/appointments",a,tokenA,keyA);});
   var two=pool.submit(()->{start.await();return call("POST","/appointments",b,tokenB,keyB);});
   start.countDown();return List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS));
  }
 }
 @RepeatedTest(10) void lastSlotHasExactlyOneWinner()throws Exception {
  var replies=race(patientToken,booking(slotA,serviceA),UUID.randomUUID().toString(),otherToken,booking(slotA,serviceA),UUID.randomUUID().toString());
  assertEquals(List.of(201,409),replies.stream().map(Reply::status).sorted().toList());
  assertEquals("SLOT_UNAVAILABLE",replies.stream().filter(r->r.status()==409).findFirst().orElseThrow().data().get("code").asText());
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
 }
 @RepeatedTest(5) void samePatientCannotBookOverlappingStores()throws Exception {
  grant(otherUser,"DOCTOR",clinicB);
  var second=success("/doctors","POST","/doctors",Map.of("userId",otherUser.toString(),"displayName","另一示例医生","title","医师","enabled",true),adminToken,201);
  var slotB=success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicB+"/slots",Map.of("doctorId",second.get("id").asText(),"startAt",tomorrow(9),"endAt",tomorrow(10)),managerBToken,201).get("id").asText();
  var replies=race(patientToken,booking(slotA,serviceA),UUID.randomUUID().toString(),patientToken,booking(slotB,serviceB),UUID.randomUUID().toString());
  assertEquals(List.of(201,409),replies.stream().map(Reply::status).sorted().toList());
  assertEquals("PATIENT_TIME_CONFLICT",replies.stream().filter(r->r.status()==409).findFirst().orElseThrow().data().get("code").asText());
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
 }
 @RepeatedTest(5) void concurrentSameKeyHasOneFactAndOneEvent()throws Exception {
  String key=UUID.randomUUID().toString();var replies=race(patientToken,booking(slotA,serviceA),key,patientToken,booking(slotA,serviceA),key);
  assertEquals(List.of(201,201),replies.stream().map(Reply::status).toList());assertEquals(replies.get(0).data().get("id"),replies.get(1).data().get("id"));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM idempotent_operation WHERE operation_scope='appointment:create'",Integer.class));
 }
 @Test void historicalSlotCannotMoveOrRetireAndDisablingKeepsBooking()throws Exception {
  var a=book();String id=a.get("id").asText();
  for(var input:List.of(Map.of("startAt",tomorrow(10),"endAt",tomorrow(11),"status","OPEN","expectedVersion",1),Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","RETIRED","expectedVersion",1)))assertEquals(409,call("PUT","/slots/"+slotA,input,managerToken,UUID.randomUUID().toString()).status());
  success("/slots/{slotId}","PUT","/slots/"+slotA,Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","CLOSED","expectedVersion",1),managerToken,200);
  success("/services/{serviceId}","PUT","/services/"+serviceA,Map.of("name","停用服务","description","","referencePrice","555.00","toothRequired",false,"enabled",false,"expectedVersion",1),managerToken,200);
  var kept=success("/appointments/{appointmentId}","GET","/appointments/"+id,null,patientToken,200);
  assertEquals("BOOKED",kept.get("status").asText());assertEquals(a.get("referencePriceSnapshot"),kept.get("referencePriceSnapshot"));
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
 }
 @Test void bookingRechecksDisabledServiceAfterWaitingForItsLock()throws Exception {
  try(var connection=Objects.requireNonNull(runtimeDatabase().getDataSource()).getConnection();var pool=Executors.newSingleThreadExecutor()){
   connection.setAutoCommit(false);var locked=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
   locked.update("UPDATE service_item SET enabled=false WHERE id=?",UUID.fromString(serviceA));
   var future=pool.submit(()->call("POST","/appointments",booking(slotA,serviceA),patientToken,UUID.randomUUID().toString()));
   boolean waiting=false;long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
   while(System.nanoTime()<deadline){if(runtimeDatabase().queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND usename=current_user AND wait_event_type='Lock'",Integer.class)>0){waiting=true;break;}Thread.sleep(10);}
   connection.commit();assertTrue(waiting,"booking must actually wait for the directory row lock");
   var result=future.get(10,TimeUnit.SECONDS);assertEquals(409,result.status());assertEquals("SLOT_UNAVAILABLE",result.data().get("code").asText());
   assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
   assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_event",Integer.class));
  }
 }
 @Test void expiredSlotIsRejectedAndSameMobileDoesNotMergePatients()throws Exception {
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM patient WHERE mobile='13900000001'",Integer.class));
  runtimeDatabase().update("UPDATE appointment_slot SET start_at=clock_timestamp()-interval '2 hours',end_at=clock_timestamp()-interval '1 hour' WHERE id=?",UUID.fromString(slotA));
  var result=call("POST","/appointments",booking(slotA,serviceA),patientToken,UUID.randomUUID().toString());assertEquals(409,result.status());assertEquals("CUTOFF_PASSED",result.data().get("code").asText());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment",Integer.class));
 }
}
