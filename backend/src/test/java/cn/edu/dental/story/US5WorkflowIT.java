package cn.edu.dental.story;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US5WorkflowIT extends BillingTestSupport {
 @Test void priceSnapshotsAndCurrentTreatmentReviewAreIndependent()throws Exception{
  var revision=new HashMap<String,Object>(treatment("CONFIRMED"));revision.put("performedAt",treatmentA.get("currentRevision").get("performedAt").asText());revision.put("resultNote","课程处理结果更正");revision.put("reason","临床叙述仅患者和医生可见");revision.put("expectedVersion",1);
  success("/treatments/{treatmentId}/revisions","POST","/treatments/"+treatmentA.get("id").asText()+"/revisions",revision,doctorToken,201);
  var current=invoice(invoiceId);assertTrue(current.get("needsReview").asBoolean());assertEquals("200.00",current.get("totalAmount").asText());
  assertFalse(current.toString().contains("临床叙述仅患者和医生可见"));
  var replacementChoices=success("/encounters/{encounterId}/billable-treatments","GET","/encounters/"+encounterId+"/billable-treatments?invoiceId="+invoiceId,null,managerToken,200);
  assertEquals(2,replacementChoices.get("total").asInt());
  assertEquals(409,call("POST","/invoices/"+invoiceId+"/receipts",receiptBody(current.get("version").asLong()),managerToken,key()).status());
  success("/invoices/{invoiceId}/review","POST","/invoices/"+invoiceId+"/review",Map.of("decision","KEEP_EXISTING","reason","核实保留原收费","expectedVersion",current.get("version").asLong()),managerToken,200);receive(invoiceId);
  assertEquals("PAID",invoice(invoiceId).get("settlementStatus").asText());
 }
 @Test void zeroInvoiceHasNoPaymentAndDuplicateChargeIsRejected()throws Exception{
  String zero=open(treatmentB,"0.00").get("id").asText();assertEquals("NO_PAYMENT_DUE",invoice(zero).get("settlementStatus").asText());
  assertEquals(409,call("POST","/invoices/"+zero+"/receipts",receiptBody(1),managerToken,key()).status());
  assertEquals(409,call("POST","/invoices",Map.of("encounterId",encounterId,"items",List.of(item(treatmentA,"200.00"))),managerToken,key()).status());
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM receipt",Integer.class));
 }
 @Test void changingCatalogPriceDoesNotRewriteAnExistingInvoice()throws Exception{
  var before=invoice(invoiceId).get("items").get(0);
  success("/services/{serviceId}","PUT","/services/"+actualService,Map.of("name","后续目录名称","description","","referencePrice","999.00","toothRequired",true,"enabled",true,"expectedVersion",1),managerToken,200);
  var after=invoice(invoiceId).get("items").get(0);assertEquals(before.get("serviceNameSnapshot"),after.get("serviceNameSnapshot"));assertEquals(before.get("unitPrice"),after.get("unitPrice"));assertEquals(before.get("quantity"),after.get("quantity"));assertEquals(before.get("amount"),after.get("amount"));
 }
 @Test void repeatedRefundKeyCannotCreateAnotherRefund()throws Exception{
  String receipt=receive(invoiceId).get("id").asText(),key=key();var body=refundBody(receipt,"50.00",2);
  var first=call("POST","/invoices/"+invoiceId+"/refunds",body,managerToken,key);var replay=call("POST","/invoices/"+invoiceId+"/refunds",body,managerToken,key);
  assertEquals(201,first.status());assertEquals(201,replay.status());assertEquals(first.data().get("id"),replay.data().get("id"));assertEquals("50.00",invoice(invoiceId).get("refundedAmount").asText());
 }
}
