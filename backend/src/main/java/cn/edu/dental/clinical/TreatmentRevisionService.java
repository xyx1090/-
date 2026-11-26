package cn.edu.dental.clinical;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.*;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import static cn.edu.dental.clinical.ClinicalModels.*;
@Service
public class TreatmentRevisionService {
 private final ClinicalRepository repo;private final EncounterService encounters;private final BusinessClock clock;private final AuditService audit;private final ObjectMapper json;
 public TreatmentRevisionService(ClinicalRepository repo,EncounterService encounters,BusinessClock clock,AuditService audit,ObjectMapper json){this.repo=repo;this.encounters=encounters;this.clock=clock;this.audit=audit;this.json=json;}
 private UUID insert(UUID id,UUID actor,Encounter e,UUID treatment,int number,UUID serviceId,List<String> teeth,int quantity,OffsetDateTime performed,String note,String status,String reason,TreatmentRevision old){
  var services=repo.jdbc().query("SELECT * FROM service_item WHERE id=? AND clinic_id=? FOR SHARE",ClinicRepository.SERVICE,serviceId,e.clinicId());
  if(services.isEmpty())throw ApiException.missing();var service=services.getFirst();boolean same=old!=null && old.serviceId().equals(serviceId);
  if(!same && !service.enabled())throw ApiException.invalid("该服务已停用，请选择有效的实际项目");
  boolean toothRequired=same?old.toothRequiredSnapshot():service.toothRequired();
  if(new HashSet<>(teeth).size()!=teeth.size() || (toothRequired && teeth.isEmpty()))throw ApiException.invalid("请填写适用牙位，牙位不得重复");
  var at=clock.actual(performed);if(at.isBefore(e.startedAt()) || (e.completedAt()!=null && at.isAfter(e.completedAt())))throw ApiException.invalid("治疗执行时间必须处于本次实际就诊期间");
  repo.jdbc().update("INSERT INTO treatment_revision(id,treatment_id,revision_no,service_id,service_name_snapshot,tooth_required_snapshot,tooth_positions,quantity,performed_at,performer_id,result_note,status,reason,created_by,supersedes_id) VALUES (?,?,?,?,?,?,ARRAY(SELECT jsonb_array_elements_text(?::jsonb)),?,?,?,?,?,?,?,?)",id,treatment,number,serviceId,same?old.serviceNameSnapshot():service.name(),toothRequired,json.writeValueAsString(teeth),quantity,at,e.doctorId(),note.strip(),status,reason,actor,old==null?null:old.id());return id;
 }
 public UUID create(UUID actor,UUID encounter,TreatmentCreate body,UUID request){
  var e=repo.lockDoctor(actor,encounter);if(!e.status().equals("IN_PROGRESS"))throw new ApiException(409,"INVALID_TRANSITION","新增治疗仅允许在接诊期间登记");
  UUID treatment=UUID.randomUUID(),revision=UUID.randomUUID();
  // Header and its initial revision are one transaction; the composite FK is checked at commit.
  repo.jdbc().update("INSERT INTO treatment(id,encounter_id,current_revision_id) VALUES (?,?,?)",treatment,encounter,revision);
  insert(revision,actor,e,treatment,1,ApiValidation.uuid(body.serviceId()),body.toothPositions(),body.quantity(),body.performedAt(),body.resultNote(),body.status(),null,null);
  repo.jdbc().update("UPDATE encounter SET version=version+1 WHERE id=?",encounter);
  audit.success(actor,"TREATMENT_CREATED","treatment",treatment,e.clinicId(),request,List.of("currentRevision"));return treatment;
 }
 public UUID revise(UUID actor,UUID id,TreatmentRevise body,UUID request){
  var visible=repo.treatment(actor,id);var e=repo.lockDoctor(actor,visible.encounterId());var old=repo.treatment(actor,id);ApiValidation.version(body.expectedVersion(),old.version());
  if(!old.currentRevision().status().equals("DRAFT") && body.status().equals("DRAFT"))throw new ApiException(409,"INVALID_TRANSITION","已确认或作废治疗不能退回草稿");
  if(!e.status().equals("COMPLETED") && body.encounterResult()!=null)throw ApiException.invalid("同步结果修订只用于已完成就诊");
  if(body.encounterResult()!=null){if(body.expectedEncounterVersion()==null)throw ApiException.invalid("同步更正需提供就诊预期版本");ApiValidation.version(body.expectedEncounterVersion(),e.version());}
  UUID revision=insert(UUID.randomUUID(),actor,e,id,old.currentRevision().revisionNo()+1,ApiValidation.uuid(body.serviceId()),body.toothPositions(),body.quantity(),body.performedAt(),body.resultNote(),body.status(),body.reason().strip(),old.currentRevision());
  repo.jdbc().update("UPDATE treatment SET current_revision_id=?,version=version+1 WHERE id=?",revision,id);
  if(e.status().equals("COMPLETED")){
   var updated=repo.get(actor,e.id());var result=body.encounterResult()==null?e.result().result():body.encounterResult();encounters.validateResult(updated,result,e.completedAt());
   if(body.encounterResult()!=null){UUID next=encounters.appendResult(actor,e,result,body.reason().strip());repo.jdbc().update("UPDATE encounter SET current_revision_id=? WHERE id=?",next,e.id());repo.reviewResult(actor,e.id(),body.reason().strip(),request);}
  }
  repo.jdbc().update("UPDATE encounter SET version=version+1 WHERE id=?",e.id());repo.reviewTreatment(actor,e.id(),id,body.reason().strip(),request);
  audit.success(actor,"TREATMENT_REVISED","treatment",id,e.clinicId(),request,List.of("currentRevision"));return id;
 }
}
