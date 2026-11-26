package cn.edu.dental.billing;
import cn.edu.dental.shared.*;
import cn.edu.dental.support.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;
class FinancialConsistencyIT extends BillingTestSupport {
 @Autowired IdempotencyExecutor operations;
 @Autowired SettlementService settlement;
 @RepeatedTest(3) void parallelRefundsCannotExceedPayment()throws Exception{
  String paid=receive(invoiceId).get("id").asText();var body=refundBody(paid,"150.00",2);var gate=new CountDownLatch(1);
  try(var pool=Executors.newFixedThreadPool(2)){
   var a=pool.submit(()->{gate.await();return call("POST","/invoices/"+invoiceId+"/refunds",body,managerToken,key());});var b=pool.submit(()->{gate.await();return call("POST","/invoices/"+invoiceId+"/refunds",body,managerToken,key());});gate.countDown();
   assertEquals(List.of(201,409),List.of(a.get().status(),b.get().status()).stream().sorted().toList());
  }
  var retry=call("POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"150.00",3),managerToken,key());assertEquals(409,retry.status());assertEquals("REFUND_EXCEEDS_RECEIPT",retry.data().get("code").asText());
  assertEquals("150.00",invoice(invoiceId).get("refundedAmount").asText());
 }
 @RepeatedTest(3) void sameKeyPaymentRetryHasOneEvent()throws Exception{
  var body=receiptBody(1);String key=key();var gate=new CountDownLatch(1);
  try(var pool=Executors.newFixedThreadPool(2)){
   var a=pool.submit(()->{gate.await();return call("POST","/invoices/"+invoiceId+"/receipts",body,managerToken,key);});var b=pool.submit(()->{gate.await();return call("POST","/invoices/"+invoiceId+"/receipts",body,managerToken,key);});gate.countDown();var one=a.get();var two=b.get();
   assertEquals(201,one.status());assertEquals(201,two.status());assertEquals(one.data().get("id"),two.data().get("id"));
  }
  assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM receipt",Integer.class));assertEquals("200.00",invoice(invoiceId).get("receivedAmount").asText());
 }
 private Map<String,Object> moveBody(String target,String paid,String refunded,long sourceVersion){
  var receipt=Map.of("localId","new-paid","type","RECEIPT","invoiceId",target,"amount","200.00","occurredAt",OffsetDateTime.now().minusSeconds(1).toString(),"method","CASH","methodNote","虚构归属更正");
  var refund=Map.of("localId","new-refund","type","REFUND","invoiceId",target,"amount","50.00","occurredAt",OffsetDateTime.now().toString(),"refundReason","保留虚构真实退费","receiptReplacementLocalId","new-paid");
  return Map.of("reason","原线下流水误关联账单","invoiceVersions",List.of(version(invoiceId,sourceVersion),version(target,1)),"changes",List.of(change("RECEIPT",paid,receipt),change("REFUND",refunded,refund)));
 }
 @Test void receiptAndAssociatedRefundMoveTogetherOrRemainUnchanged()throws Exception{
  String target=open(treatmentB,"200.00").get("id").asText(),paid=receive(invoiceId).get("id").asText();
  String refunded=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"50.00",2),managerToken,201).get("id").asText();
  var missing=Map.of("reason","漏退费不得提交","invoiceVersions",List.of(version(invoiceId,3)),"changes",List.of(change("RECEIPT",paid,null)));
  assertEquals(409,call("POST","/financial-corrections",missing,managerToken,key()).status());assertEquals("150.00",new java.math.BigDecimal(invoice(invoiceId).get("receivedAmount").asText()).subtract(new java.math.BigDecimal(invoice(invoiceId).get("refundedAmount").asText())).toPlainString());
  var correction=success("/financial-corrections","POST","/financial-corrections",moveBody(target,paid,refunded,3),managerToken,201);
  assertEquals(2,correction.get("links").size());assertEquals("PENDING",invoice(invoiceId).get("settlementStatus").asText());assertEquals("PARTIALLY_REFUNDED",invoice(target).get("settlementStatus").asText());
  assertEquals("200.00",invoice(target).get("receivedAmount").asText());assertEquals("50.00",invoice(target).get("refundedAmount").asText());
  assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM receipt",Integer.class));assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM refund",Integer.class));
 }
 @Test void failedReplacementReferenceRollsBackInvalidationsAndNewEvents()throws Exception{
  String target=open(treatmentB,"200.00").get("id").asText(),paid=receive(invoiceId).get("id").asText();
  String refunded=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"50.00",2),managerToken,201).get("id").asText();
  var body=new HashMap<String,Object>(moveBody(target,paid,refunded,3));var bad=Map.of("localId","bad-refund","type","REFUND","invoiceId",target,"amount","50.00","occurredAt",OffsetDateTime.now().toString(),"refundReason","虚构退款","receiptReplacementLocalId","missing");
  var goodReceipt=Map.of("localId","new-paid","type","RECEIPT","invoiceId",target,"amount","200.00","occurredAt",OffsetDateTime.now().minusSeconds(1).toString(),"method","CASH","methodNote","");
  body.put("changes",List.of(change("RECEIPT",paid,goodReceipt),change("REFUND",refunded,bad)));assertEquals(409,call("POST","/financial-corrections",body,managerToken,key()).status());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM correction_group",Integer.class));assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM receipt WHERE valid",Integer.class));assertEquals("PARTIALLY_REFUNDED",invoice(invoiceId).get("settlementStatus").asText());assertEquals("PENDING",invoice(target).get("settlementStatus").asText());
 }
 @Test void settlementFailureAndDatabaseChecksPreserveOriginalFacts()throws Exception{
  UUID id=UUID.fromString(invoiceId);var body=new BillingModels.ReceiptRequest("200.00","CASH","",OffsetDateTime.now(),1L);
  assertThrows(IllegalStateException.class,()->operations.execute(managerA,"invoice:receipt:"+id,UUID.randomUUID(),body,()->{settlement.receive(managerA,id,body,UUID.randomUUID());throw new IllegalStateException("injected before commit");}));
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM receipt",Integer.class));assertEquals(1,invoice(invoiceId).get("version").asInt());
  assertThrows(DataAccessException.class,()->runtimeDatabase().update("INSERT INTO receipt(id,invoice_id,clinic_id,amount,method,method_note,occurred_at,actor_id) VALUES (?,?,?,100,'CASH','',clock_timestamp()-interval '1 second',?)",UUID.randomUUID(),id,UUID.fromString(clinicA),managerA));
  assertThrows(DataAccessException.class,()->runtimeDatabase().update("UPDATE invoice SET total_amount=100 WHERE id=?",id));
 }
 @Test void movingMoneyAcrossClinicsRequiresBothManagerGrants()throws Exception{
  String slot=newSlot(clinicB,managerBToken,10,11),a=success("/appointments","POST","/appointments",booking(slot,serviceB),patientToken,201).get("id").asText();
  action(a,"check-in",Map.of("occurredAt",now(),"expectedVersion",1),managerBToken,200);
  String encounter=success("/appointments/{appointmentId}/encounter","POST","/appointments/"+a+"/encounter",Map.of("occurredAt",OffsetDateTime.now().toString(),"expectedVersion",2),doctorToken,201).get("id").asText();
  var t=success("/encounters/{encounterId}/treatments","POST","/encounters/"+encounter+"/treatments",Map.of("serviceId",serviceB,"toothPositions",List.of(),"quantity",1,"performedAt",OffsetDateTime.now().toString(),"resultNote","虚构乙店治疗","status","CONFIRMED"),doctorToken,201);
  success("/encounters/{encounterId}/complete","POST","/encounters/"+encounter+"/complete",Map.of("result",Map.of("resultType","TREATMENT","clinicalSummary","乙店虚构摘要"),"completedAt",OffsetDateTime.now().toString(),"expectedVersion",2),doctorToken,200);
  var priced=new HashMap<String,Object>(item(t,"200.00"));priced.put("priceReason","课程乙店收费说明");
  String target=success("/invoices","POST","/invoices",Map.of("encounterId",encounter,"items",List.of(priced)),managerBToken,201).get("id").asText();
  String paid=receive(invoiceId).get("id").asText(),refunded=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"50.00",2),managerToken,201).get("id").asText();
  assertEquals(404,call("POST","/financial-corrections",moveBody(target,paid,refunded,3),managerToken,key()).status());
  assertEquals("PARTIALLY_REFUNDED",invoice(invoiceId).get("settlementStatus").asText());assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM correction_group",Integer.class));
  grant(managerA,"CLINIC_MANAGER",clinicB);
  success("/financial-corrections","POST","/financial-corrections",moveBody(target,paid,refunded,3),managerToken,201);assertEquals("50.00",invoice(target).get("refundedAmount").asText());
 }
 @Test void correctionThatWouldExceedReceiptPreservesOriginalRefund()throws Exception{
  String paid=receive(invoiceId).get("id").asText(),refunded=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"50.00",2),managerToken,201).get("id").asText();
  var replacement=Map.of("localId","refund-over-limit","type","REFUND","invoiceId",invoiceId,"amount","250.00","occurredAt",OffsetDateTime.now().toString(),"refundReason","虚构错误替代","receiptId",paid);
  var body=Map.of("reason","验证失败回滚","invoiceVersions",List.of(version(invoiceId,3)),"changes",List.of(change("REFUND",refunded,replacement)));
  var response=call("POST","/financial-corrections",body,managerToken,key());assertEquals(409,response.status());assertEquals("50.00",invoice(invoiceId).get("refundedAmount").asText());assertEquals(3,invoice(invoiceId).get("version").asInt());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM correction_group",Integer.class));
 }
}
