package cn.edu.dental.billing;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.billing.BillingModels.*;
@Service
public class InvoiceService {
 private final BillingRepository repo;private final AuditService audit;private final PatientBilling patientBilling;
 public InvoiceService(BillingRepository repo,AuditService audit,PatientBilling patientBilling){this.repo=repo;this.audit=audit;this.patientBilling=patientBilling;}
 private record Line(UUID id,UUID treatment,UUID revision,String name,BigDecimal price,int quantity,BigDecimal amount,String reason){}
 public UUID create(UUID actor,InvoiceCreate body,UUID request){UUID encounter=ApiValidation.uuid(body.encounterId());repo.chargeLock(actor,encounter);return createLocked(actor,encounter,body.items(),null,request);}
 private UUID createLocked(UUID actor,UUID encounter,List<InvoiceItemInput> items,UUID replaces,UUID request){
  patientBilling.preventDuplicateInvoice(encounter);
  var owner=ClinicRepository.one(repo.jdbc().query("SELECT clinic_id,patient_id FROM encounter WHERE id=?",(r,n)->List.of(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),encounter));
  var lines=new ArrayList<Line>();var used=new HashSet<UUID>();BigDecimal total=new BigDecimal("0.00");
  for(var item:items){
   if(item==null)throw ApiException.invalid("账单明细不能为空");UUID revision=ApiValidation.uuid(item.treatmentRevisionId());
   var facts=repo.jdbc().query("SELECT t.id,r.service_name_snapshot,r.quantity,s.reference_price FROM treatment t JOIN treatment_revision r ON r.id=t.current_revision_id JOIN service_item s ON s.id=r.service_id WHERE t.encounter_id=? AND r.id=? AND r.status='CONFIRMED'",(r,n)->BillingRepository.object("id",r.getObject(1,UUID.class),"name",r.getString(2),"quantity",r.getInt(3),"reference",r.getBigDecimal(4)),encounter,revision);
   if(facts.isEmpty())throw new ApiException(409,"BILLING_CONFLICT","收费项目须是本次就诊当前确认的实际治疗");
   var fact=facts.getFirst();UUID treatment=(UUID)fact.get("id");
   if(!used.add(treatment) || repo.jdbc().queryForObject("SELECT count(*) FROM treatment_charge_claim WHERE treatment_id=?",Integer.class,treatment)>0)throw new ApiException(409,"BILLING_CONFLICT","该实际治疗已被有效账单收费，请勿重复开账");
   BigDecimal price=Money.amount(item.unitPrice());String reason=item.priceReason()==null?null:item.priceReason().strip();
   if(price.compareTo((BigDecimal)fact.get("reference"))!=0 && (reason==null || reason.isBlank()))throw ApiException.invalid("收费单价与参考价不同时须说明原因");
   int quantity=(Integer)fact.get("quantity");BigDecimal amount=Money.bounded(price.multiply(BigDecimal.valueOf(quantity)));total=Money.bounded(total.add(amount));
   lines.add(new Line(UUID.randomUUID(),treatment,revision,(String)fact.get("name"),price,quantity,amount,reason));
  }
  UUID id=UUID.randomUUID();repo.jdbc().update("INSERT INTO invoice(id,encounter_id,clinic_id,patient_id,document_status,total_amount,replaces_invoice_id,confirmed_by) VALUES (?,?,?,?,'CONFIRMED',?,?,?)",id,encounter,owner.get(0),owner.get(1),total,replaces,actor);
  for(var line:lines){repo.jdbc().update("INSERT INTO invoice_item(id,invoice_id,treatment_id,treatment_revision_id,service_name_snapshot,unit_price,quantity,amount,price_reason) VALUES (?,?,?,?,?,?,?,?,?)",line.id(),id,line.treatment(),line.revision(),line.name(),line.price(),line.quantity(),line.amount(),line.reason());repo.jdbc().update("INSERT INTO treatment_charge_claim(treatment_id,invoice_item_id,invoice_id) VALUES (?,?,?)",line.treatment(),line.id(),id);}
  audit.success(actor,"INVOICE_CREATED","invoice",id,owner.get(0),request,List.of("items","totalAmount"));return id;
 }
 private void voidLocked(UUID actor,BillingRepository.Header h,String reason,UUID request){
  if(!h.status().equals("CONFIRMED"))throw new ApiException(409,"INVALID_TRANSITION","账单已作废");
  if(repo.jdbc().queryForObject("SELECT count(*) FROM receipt WHERE invoice_id=? AND valid",Integer.class,h.id())>0)throw new ApiException(409,"BILLING_CONFLICT","已有有效收款的账单不能作废重开，请按真实情况办理退费或录入更正");
  repo.jdbc().update("DELETE FROM treatment_charge_claim WHERE invoice_id=?",h.id());repo.jdbc().update("UPDATE invoice SET document_status='VOIDED',voided_at=clock_timestamp(),void_reason=?,version=version+1 WHERE id=?",reason,h.id());
  audit.success(actor,"INVOICE_VOIDED","invoice",h.id(),h.clinicId(),request,List.of("documentStatus","voidReason"));
 }
 public UUID voidInvoice(UUID actor,UUID id,InvoiceVoid body,UUID request){var h=repo.header(id);repo.chargeLock(actor,h.encounterId());h=repo.lock(actor,id);if(h.status().equals("VOIDED"))return id;ApiValidation.version(body.expectedVersion(),h.version());voidLocked(actor,h,body.reason().strip(),request);return id;}
 public UUID replace(UUID actor,UUID id,InvoiceReplace body,UUID request){var h=repo.header(id);repo.chargeLock(actor,h.encounterId());h=repo.lock(actor,id);ApiValidation.version(body.expectedVersion(),h.version());voidLocked(actor,h,body.reason().strip(),request);return createLocked(actor,h.encounterId(),body.items(),id,request);}
}
