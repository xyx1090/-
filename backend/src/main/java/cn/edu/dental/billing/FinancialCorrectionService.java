package cn.edu.dental.billing;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import static cn.edu.dental.billing.BillingModels.*;
@Service
public class FinancialCorrectionService {
 private final BillingRepository repo;private final SettlementService settlement;private final AuditService audit;private final ObjectMapper json;
 public FinancialCorrectionService(BillingRepository repo,SettlementService settlement,AuditService audit,ObjectMapper json){this.repo=repo;this.settlement=settlement;this.audit=audit;this.json=json;}
 private ApiException invalid(String message){return new ApiException(409,"FINANCIAL_CORRECTION_INVALID",message);}
 public UUID correct(UUID actor,FinancialCorrectionRequest body,UUID key,UUID request){
  var involved=new TreeSet<UUID>(Comparator.comparing(UUID::toString));var originals=new HashMap<String,Map<String,Object>>();var replacements=new HashMap<String,UUID>();var replacementTypes=new HashMap<String,String>();
  for(var change:body.changes()){
   if(change==null)throw ApiException.invalid("更正明细不能为空");UUID id=ApiValidation.uuid(change.originalId());String identity=change.type()+":"+id;
   if(originals.putIfAbsent(identity,repo.financial(change.type(),id))!=null)throw ApiException.invalid("同一原流水不能在组内重复更正");
   involved.add((UUID)originals.get(identity).get("invoiceId"));var replacement=change.replacement();
   if(replacement!=null){
    if(!replacement.type().equals(change.type()))throw invalid("替代流水必须保持原事件类型");
    if(replacements.putIfAbsent(replacement.localId(),UUID.randomUUID())!=null)throw ApiException.invalid("替代流水的临时编号不可重复");
    replacementTypes.put(replacement.localId(),replacement.type());involved.add(ApiValidation.uuid(replacement.invoiceId()));
    if(replacement.type().equals("RECEIPT") && (replacement.receiptId()!=null || replacement.receiptReplacementLocalId()!=null))throw ApiException.invalid("替代收款不能指定关联收款");
    if(replacement.type().equals("REFUND") && ((replacement.receiptId()==null)==(replacement.receiptReplacementLocalId()==null)))throw ApiException.invalid("替代退费须且只能指定一种关联收款");
   }
  }
  var versions=new HashMap<UUID,Long>();for(var version:body.invoiceVersions()){if(version==null || versions.putIfAbsent(ApiValidation.uuid(version.invoiceId()),version.expectedVersion())!=null)throw ApiException.invalid("账单版本不可重复或缺失");}
  if(!versions.keySet().equals(involved))throw invalid("请列全原始及目标账单的版本，不能遗漏或额外添加");
  var headers=new HashMap<UUID,BillingRepository.Header>();for(UUID id:involved){var h=repo.lock(actor,id);ApiValidation.version(versions.get(id),h.version());headers.put(id,h);}
  var order=new ArrayList<>(body.changes());order.sort(Comparator.comparing(FinancialChange::type).thenComparing(FinancialChange::originalId));
  for(var change:order){
   UUID id=ApiValidation.uuid(change.originalId());String table=BillingRepository.table(change.type());repo.jdbc().queryForList("SELECT id FROM "+table+" WHERE id=? FOR UPDATE",UUID.class,id);
   var original=repo.financial(change.type(),id);if(!Boolean.TRUE.equals(original.get("valid")))throw invalid("原流水已被更正，请重新核对");originals.put(change.type()+":"+id,original);
   if(change.type().equals("RECEIPT"))for(UUID refund:repo.jdbc().queryForList("SELECT id FROM refund WHERE receipt_id=? AND valid ORDER BY id FOR UPDATE",UUID.class,id))if(!originals.containsKey("REFUND:"+refund))throw invalid("原收款有关联有效退费，必须在同组处理所有关联退费");
  }
  UUID group=UUID.randomUUID();var metadata=BillingRepository.object("changes",body.changes(),"invoiceIds",involved);
  repo.jdbc().update("INSERT INTO correction_group(id,actor_id,reason,operation_key,result) VALUES (?,?,?,?,?::jsonb)",group,actor,body.reason().strip(),key,json.writeValueAsString(metadata));
  var before=new HashMap<String,String>();
  for(var change:order){UUID id=ApiValidation.uuid(change.originalId());String table=BillingRepository.table(change.type());before.put(change.type()+":"+id,repo.jdbc().queryForObject("SELECT to_jsonb(event)::text FROM "+table+" event WHERE id=?",String.class,id));repo.jdbc().update("UPDATE "+table+" SET valid=false,revoked_at=clock_timestamp(),correction_group_id=? WHERE id=?",group,id);}
  for(String type:List.of("RECEIPT","REFUND"))for(var change:body.changes()){
   var r=change.replacement();if(r==null || !r.type().equals(type))continue;var h=headers.get(ApiValidation.uuid(r.invoiceId()));UUID id=replacements.get(r.localId());
   if(type.equals("RECEIPT"))settlement.insertReceipt(actor,h,id,r.amount(),r.method(),r.methodNote(),r.occurredAt(),group);
   else {UUID receipt;
    if(r.receiptId()!=null)receipt=ApiValidation.uuid(r.receiptId());
    else {if(!"RECEIPT".equals(replacementTypes.get(r.receiptReplacementLocalId())))throw invalid("替代退费引用的临时收款不存在");receipt=replacements.get(r.receiptReplacementLocalId());}
    settlement.insertRefund(actor,h,id,receipt,r.amount(),r.refundReason(),r.occurredAt(),group);
   }
  }
  for(var change:body.changes()){
   UUID original=ApiValidation.uuid(change.originalId());var r=change.replacement();UUID replacement=r==null?null:replacements.get(r.localId());String after=replacement==null?"null":repo.jdbc().queryForObject("SELECT to_jsonb(event)::text FROM "+BillingRepository.table(change.type())+" event WHERE id=?",String.class,replacement);
   repo.jdbc().update("INSERT INTO correction_link(id,group_id,entity_type,original_id,replacement_id,replacement_local_id,before_values,after_values) VALUES (?,?,?,?,?,?,?::jsonb,?::jsonb)",UUID.randomUUID(),group,change.type(),original,replacement,r==null?null:r.localId(),before.get(change.type()+":"+original),after);
  }
  for(UUID id:involved){repo.touch(id);audit.success(actor,"FINANCIAL_CORRECTION_COMMITTED","invoice",id,headers.get(id).clinicId(),request,List.of("receipts","refunds","version"));}
  return group;
 }
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Map<String,Object> get(UUID actor,UUID id){
  var row=ClinicRepository.one(repo.jdbc().query("SELECT * FROM correction_group WHERE id=?",(r,n)->BillingRepository.object("id",r.getObject("id",UUID.class),"reason",r.getString("reason"),"recordedAt",BillingRepository.time(r,"recorded_at"),"actorId",r.getObject("actor_id",UUID.class),"metadata",json.readTree(r.getString("result"))),id));
  var metadata=(tools.jackson.databind.JsonNode)row.remove("metadata");var invoices=new ArrayList<Map<String,Object>>();
  for(var value:metadata.get("invoiceIds")){UUID invoice=ApiValidation.uuid(value.asText());repo.manager(actor,repo.header(invoice));invoices.add(repo.get(actor,invoice));}
  row.put("changes",metadata.get("changes"));row.put("invoices",invoices);
  row.put("links",repo.jdbc().query("SELECT * FROM correction_link WHERE group_id=? ORDER BY id",(r,n)->BillingRepository.object("type",r.getString("entity_type"),"originalId",r.getObject("original_id",UUID.class),"replacementId",r.getObject("replacement_id",UUID.class),"replacementLocalId",r.getString("replacement_local_id")),id));return row;
 }
}

