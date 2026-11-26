package cn.edu.dental.support;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import tools.jackson.databind.JsonNode;
public abstract class BillingTestSupport extends ClinicalTestSupport {
 protected JsonNode treatmentA,treatmentB;protected String invoiceId;
 @BeforeEach void prepareBilling()throws Exception{treatmentA=addTreatment("CONFIRMED");treatmentB=addTreatment("CONFIRMED");complete("TREATMENT");invoiceId=open(treatmentA,"200.00").get("id").asText();}
 protected Map<String,Object> item(JsonNode t,String price){var row=new LinkedHashMap<String,Object>();row.put("treatmentRevisionId",t.get("currentRevision").get("id").asText());row.put("unitPrice",price);row.put("priceReason",price.equals("200.00")?null:"课程示例调价");return row;}
 protected JsonNode open(JsonNode t,String price)throws Exception{return success("/invoices","POST","/invoices",Map.of("encounterId",encounterId,"items",List.of(item(t,price))),managerToken,201);}
 protected JsonNode invoice(String id)throws Exception{return success("/invoices/{invoiceId}","GET","/invoices/"+id,null,managerToken,200);}
 protected Map<String,Object> receiptBody(long version){return Map.of("amount","200.00","method","CASH","methodNote","课程虚构线下登记","occurredAt",OffsetDateTime.now().toString(),"expectedInvoiceVersion",version);}
 protected JsonNode receive(String id)throws Exception{return success("/invoices/{invoiceId}/receipts","POST","/invoices/"+id+"/receipts",receiptBody(invoice(id).get("version").asLong()),managerToken,201);}
 protected Map<String,Object> refundBody(String receipt,String amount,long version){return Map.of("receiptId",receipt,"amount",amount,"reason","课程虚构真实退费","occurredAt",OffsetDateTime.now().toString(),"expectedInvoiceVersion",version);}
 protected Map<String,Object> change(String type,String id,Object replacement){var value=new LinkedHashMap<String,Object>();value.put("type",type);value.put("originalId",id);value.put("replacement",replacement);return value;}
 protected Map<String,Object> version(String id,long expected){return Map.of("invoiceId",id,"expectedVersion",expected);}
}
