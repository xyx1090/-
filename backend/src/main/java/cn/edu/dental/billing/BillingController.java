package cn.edu.dental.billing;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.identity.*;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.util.function.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.billing.BillingModels.*;
@RestController
@RequestMapping("/api/v1")
public class BillingController {
 private final BillingRepository repo;private final InvoiceService invoices;private final InvoiceReviewService reviews;private final SettlementService settlement;private final FinancialCorrectionService corrections;private final IdempotencyExecutor operations;private final AccessScope access;private final ErrorResponses errors;
 private final tools.jackson.databind.ObjectMapper json;private final jakarta.validation.Validator validator;
 public BillingController(BillingRepository repo,InvoiceService invoices,InvoiceReviewService reviews,SettlementService settlement,FinancialCorrectionService corrections,IdempotencyExecutor operations,AccessScope access,ErrorResponses errors,tools.jackson.databind.ObjectMapper json,jakarta.validation.Validator validator){this.repo=repo;this.invoices=invoices;this.reviews=reviews;this.settlement=settlement;this.corrections=corrections;this.operations=operations;this.access=access;this.errors=errors;this.json=json;this.validator=validator;}
 private UUID actor(HttpServletRequest req){return IdentityController.actor(req).userId();}
 private ResponseEntity<Map<String,Object>> write(HttpServletRequest req,String key,String scope,Object body,String type,int status,Supplier<UUID> action,Function<UUID,Map<String,Object>> read){var result=operations.execute(actor(req),scope,ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(status,List.of(new AccessScope.ResourceRef(type,action.get()))));var ref=result.resources().getFirst();access.require(actor(req),scope,ref);return ResponseEntity.status(result.status()).body(read.apply(ref.id()));}
 @PostMapping("/invoices") ResponseEntity<Map<String,Object>> create(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody InvoiceCreate body){return write(req,key,"invoice:create",body,"invoice",201,()->invoices.create(actor(req),body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @GetMapping("/invoices") Page<Map<String,Object>> list(HttpServletRequest req,@RequestParam String scope,@RequestParam(required=false)String clinicId,@RequestParam(required=false)String appointmentId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.list(actor(req),scope,clinicId==null?null:ApiValidation.uuid(clinicId),appointmentId==null?null:ApiValidation.uuid(appointmentId),page,size);}
 @GetMapping("/invoices/{id}") Map<String,Object> get(HttpServletRequest req,@PathVariable String id){return repo.get(actor(req),ApiValidation.uuid(id));}
 @PostMapping("/invoices/{id}/void") ResponseEntity<Map<String,Object>> voidInvoice(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody InvoiceVoid body){UUID target=ApiValidation.uuid(id);return write(req,key,"invoice:void:"+target,body,"invoice",200,()->invoices.voidInvoice(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/invoices/{id}/replace") ResponseEntity<Map<String,Object>> replace(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody InvoiceReplace body){UUID target=ApiValidation.uuid(id);return write(req,key,"invoice:replace:"+target,body,"invoice",201,()->invoices.replace(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/invoices/{id}/review") ResponseEntity<Map<String,Object>> review(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody InvoiceReview body){UUID target=ApiValidation.uuid(id);return write(req,key,"invoice:review:"+target,body,"invoice",200,()->reviews.review(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/invoices/{id}/receipts") ResponseEntity<Map<String,Object>> receive(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ReceiptRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"invoice:receipt:"+target,body,"receipt",201,()->settlement.receive(actor(req),target,body,errors.requestId(req)),i->repo.event(actor(req),"RECEIPT",i));}
 @PostMapping("/invoices/{id}/refunds") ResponseEntity<Map<String,Object>> refund(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RefundRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"invoice:refund:"+target,body,"refund",201,()->settlement.refund(actor(req),target,body,errors.requestId(req)),i->repo.event(actor(req),"REFUND",i));}
 @PostMapping("/financial-corrections") ResponseEntity<Map<String,Object>> correct(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@RequestBody tools.jackson.databind.JsonNode raw){
  if(raw==null || !raw.isObject())throw ApiException.invalid("财务更正需提交完整对象");
  if(raw.path("changes").isArray())for(var change:raw.get("changes")){var replacement=change.get("replacement");if(replacement!=null && replacement.isObject())for(var field:replacement.properties())if(field.getValue().isNull())throw ApiException.invalid("替代流水可选字段应省略，不能填写空值");}
  FinancialCorrectionRequest body;try{body=json.treeToValue(raw,FinancialCorrectionRequest.class);}catch(RuntimeException e){throw ApiException.invalid("财务更正字段不符合要求");}
  if(!validator.validate(body).isEmpty())throw ApiException.invalid("财务更正字段不符合要求");
  return write(req,key,"finance:correct",body,"correction",201,()->corrections.correct(actor(req),body,ApiValidation.uuid(key),errors.requestId(req)),i->corrections.get(actor(req),i));
 }
 @GetMapping("/financial-corrections/{id}") Map<String,Object> correction(HttpServletRequest req,@PathVariable String id){return corrections.get(actor(req),ApiValidation.uuid(id));}
}
