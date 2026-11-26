package cn.edu.dental.contract;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US5ContractIT extends BillingTestSupport {
 @Test void invoiceReceiptRefundAndCorrectionContracts()throws Exception{
  success("/invoices","GET","/invoices?scope=SELF",null,patientToken,200);success("/invoices","GET","/invoices?scope=STAFF",null,managerToken,200);
  var receipt=receive(invoiceId);var refund=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(receipt.get("id").asText(),"50.00",2),managerToken,201);
  var body=Map.of("reason","虚构录入错误撤销","invoiceVersions",List.of(version(invoiceId,3)),"changes",List.of(change("REFUND",refund.get("id").asText(),null),change("RECEIPT",receipt.get("id").asText(),null)));
  var correction=success("/financial-corrections","POST","/financial-corrections",body,managerToken,201);
  success("/financial-corrections/{correctionId}","GET","/financial-corrections/"+correction.get("id").asText(),null,managerToken,200);
  assertEquals("PENDING",invoice(invoiceId).get("settlementStatus").asText());
 }
 @Test void voidReplaceAndReviewContracts()throws Exception{
  success("/invoices/{invoiceId}/review","POST","/invoices/"+invoiceId+"/review",Map.of("decision","KEEP_EXISTING","reason","核对课程示例","expectedVersion",1),managerToken,200);
  var old=invoice(invoiceId);var replacement=success("/invoices/{invoiceId}/replace","POST","/invoices/"+invoiceId+"/replace",Map.of("items",List.of(item(treatmentA,"150.00")),"reason","调整未收款示例","expectedVersion",old.get("version").asLong()),managerToken,201);
  success("/invoices/{invoiceId}/void","POST","/invoices/"+replacement.get("id").asText()+"/void",Map.of("reason","误开课程账单","expectedVersion",1),managerToken,200);
 }
 @Test void patientsCannotRecordPaymentOrReadOthersFinancialData()throws Exception{
  for(String token:List.of(otherToken,doctorToken,adminToken))assertEquals(404,call("GET","/invoices/"+invoiceId,null,token,null).status());
  assertTrue(Set.of(403,404).contains(call("POST","/invoices/"+invoiceId+"/receipts",receiptBody(1),patientToken,key()).status()));
  var invalid=new HashMap<String,Object>(receiptBody(1));invalid.put("amount","10.001");assertEquals(422,call("POST","/invoices/"+invoiceId+"/receipts",invalid,managerToken,key()).status());
 }
 @Test void optionalReplacementFieldsCannotBeExplicitNull()throws Exception{
  String paid=receive(invoiceId).get("id").asText(),refunded=success("/invoices/{invoiceId}/refunds","POST","/invoices/"+invoiceId+"/refunds",refundBody(paid,"50.00",2),managerToken,201).get("id").asText();
  var replacement=new LinkedHashMap<String,Object>();replacement.put("localId","refund-null-field");replacement.put("type","REFUND");replacement.put("invoiceId",invoiceId);replacement.put("amount","50.00");replacement.put("occurredAt",java.time.OffsetDateTime.now().toString());replacement.put("receiptId",paid);replacement.put("refundReason","虚构退款");replacement.put("method",null);
  var body=Map.of("reason","校验显式空字段","invoiceVersions",List.of(version(invoiceId,3)),"changes",List.of(change("REFUND",refunded,replacement)));
  assertEquals(422,call("POST","/financial-corrections",body,managerToken,key()).status());
 }
}
