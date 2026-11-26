package cn.edu.dental.clinical;
import cn.edu.dental.appointment.*;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.clinical.ClinicalModels.*;
@Service
public class EncounterService {
 private final ClinicalRepository repo;private final AppointmentRepository appointments;private final AppointmentTransitionService flow;private final RoleGrantService roles;private final BusinessClock clock;private final AuditService audit;private final DoctorQueueService queue;
 public EncounterService(ClinicalRepository repo,AppointmentRepository appointments,AppointmentTransitionService flow,RoleGrantService roles,BusinessClock clock,AuditService audit,DoctorQueueService queue){this.repo=repo;this.appointments=appointments;this.flow=flow;this.roles=roles;this.clock=clock;this.audit=audit;this.queue=queue;}
 public UUID start(UUID actor,UUID appointment,ActionModels.TransitionRequest body,UUID request){
  queue.lock(actor);
  var a=flow.lock(actor,appointment,null);var db=repo.jdbc();
  if(db.queryForList("SELECT id FROM doctor WHERE id=? AND user_id=?",UUID.class,a.doctorId(),actor).isEmpty())throw ApiException.forbidden();
  roles.doctorAssignment(a.doctorId(),a.clinicId());
  if(a.encounterId()!=null)return a.encounterId();
  if(!a.status().equals("CHECKED_IN"))throw new ApiException(409,"INVALID_TRANSITION","须先由主管登记真实签到再开始接诊");
  queue.requireNoOtherCall(actor,a);
  ApiValidation.version(body.expectedVersion(),a.version());var at=clock.actual(body.occurredAt());
  var checked=db.queryForObject("SELECT max(occurred_at) FROM appointment_event WHERE appointment_id=? AND event_type='CHECKED_IN' AND valid",OffsetDateTime.class,appointment);
  if(checked==null || at.isBefore(checked))throw ApiException.invalid("接诊时间不得早于有效签到时间");
  UUID id=UUID.randomUUID();db.update("INSERT INTO encounter(id,appointment_id,clinic_id,patient_id,doctor_id,status,started_at) VALUES (?,?,?,?,?,'IN_PROGRESS',?)",id,appointment,a.clinicId(),a.patientId(),a.doctorId(),at);
  flow.state(a,"IN_TREATMENT");flow.event(actor,a,"ENCOUNTER_STARTED","IN_TREATMENT",at,null,null,null);
  audit.success(actor,"ENCOUNTER_STARTED","encounter",id,a.clinicId(),request,List.of("status","startedAt"));return id;
 }
 public void validateResult(Encounter e,EncounterResult result,OffsetDateTime completed){
  int confirmed=0;
  for(var treatment:e.treatments()){
   var revision=treatment.currentRevision();
   if(revision.status().equals("DRAFT"))throw new ApiException(409,"INVALID_TRANSITION","请先确认或作废所有治疗草稿");
   if(revision.status().equals("CONFIRMED")){confirmed++;if(revision.performedAt().isAfter(completed))throw ApiException.invalid("完成时间不得早于实际治疗执行时间");}
  }
  if(result.resultType().equals("TREATMENT")!=(confirmed>0))throw new ApiException(409,"INVALID_TRANSITION","就诊结果须与当前有效的实际治疗一致");
 }
 public UUID appendResult(UUID actor,Encounter e,EncounterResult result,String reason){
  UUID id=UUID.randomUUID();var previous=e.result();
  repo.jdbc().update("INSERT INTO encounter_revision(id,encounter_id,revision_no,result_type,clinical_summary,reason,created_by,supersedes_id) VALUES (?,?,?,?,?,?,?,?)",id,e.id(),previous==null?1:previous.revisionNo()+1,result.resultType(),result.clinicalSummary().strip(),reason,actor,previous==null?null:previous.id());return id;
 }
 public UUID complete(UUID actor,UUID id,CompleteEncounter body,UUID request){
  var e=repo.lockDoctor(actor,id);
  if(e.status().equals("COMPLETED"))return id;
  ApiValidation.version(body.expectedVersion(),e.version());var at=clock.actual(body.completedAt());
  if(at.isBefore(e.startedAt()))throw ApiException.invalid("完成时间不得早于开始接诊时间");
  validateResult(e,body.result(),at);UUID revision=appendResult(actor,e,body.result(),null);
  repo.jdbc().update("UPDATE encounter SET status='COMPLETED',completed_at=?,current_revision_id=?,version=version+1 WHERE id=?",at,revision,id);
  var a=appointments.get(actor,e.appointmentId());flow.state(a,"COMPLETED");flow.event(actor,a,"ENCOUNTER_COMPLETED","COMPLETED",at,null,null,null);
  audit.success(actor,"ENCOUNTER_COMPLETED","encounter",id,e.clinicId(),request,List.of("status","result","completedAt"));return id;
 }
 public UUID revise(UUID actor,UUID id,ReviseEncounter body,UUID request){
  var e=repo.lockDoctor(actor,id);ApiValidation.version(body.expectedVersion(),e.version());
  if(!e.status().equals("COMPLETED"))throw new ApiException(409,"INVALID_TRANSITION","尚未完成的就诊请先确认结束结果");
  validateResult(e,body.result(),e.completedAt());UUID revision=appendResult(actor,e,body.result(),body.reason().strip());
  repo.jdbc().update("UPDATE encounter SET current_revision_id=?,version=version+1 WHERE id=?",revision,id);
  repo.reviewResult(actor,id,body.reason().strip(),request);
  audit.success(actor,"ENCOUNTER_RESULT_REVISED","encounter",id,e.clinicId(),request,List.of("result"));return id;
 }
}
