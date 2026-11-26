package cn.edu.dental.appointment;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.BookingModels.*;
import static cn.edu.dental.appointment.ActionModels.*;
@Service
public class AppointmentTransitionService {
 private final AppointmentRepository repo;private final PatientService patients;private final RoleGrantService roles;private final BusinessClock clock;private final AuditService audit;
 public AppointmentTransitionService(AppointmentRepository repo,PatientService patients,RoleGrantService roles,BusinessClock clock,AuditService audit){this.repo=repo;this.patients=patients;this.roles=roles;this.clock=clock;this.audit=audit;}
 public boolean own(UUID actor,Appointment a){return a.patientId().equals(patients.patientId(actor));}
 public void manager(UUID actor,Appointment a){roles.manager(actor,a.clinicId());}
 public void ownerOrManager(UUID actor,Appointment a){if(!own(actor,a))manager(actor,a);}
 public Appointment lock(UUID actor,UUID id,UUID extraSlot){
  var old=repo.get(actor,id);var db=repo.jdbc();
  db.queryForList("SELECT id FROM patient WHERE id=? FOR UPDATE",UUID.class,old.patientId());
  var slots=new TreeSet<UUID>(Comparator.comparing(UUID::toString));slots.add(old.slotId());if(extraSlot!=null)slots.add(extraSlot);
  for(UUID slot:slots)if(db.queryForList("SELECT id FROM appointment_slot WHERE id=? FOR UPDATE",UUID.class,slot).isEmpty())throw ApiException.missing();
  db.queryForList("SELECT id FROM appointment WHERE id=? FOR UPDATE",UUID.class,id);
  return repo.get(actor,id);
 }
 public void booked(Appointment a){if(!a.status().equals("BOOKED"))throw new ApiException(409,"INVALID_TRANSITION","当前预约状态不允许此操作");}
 public void beforeStart(Appointment a){if(!a.startAt().toInstant().isAfter(clock.now()))throw new ApiException(409,"CUTOFF_PASSED","预约已开始，请联系诊所处理");}
 public OffsetDateTime actual(OffsetDateTime time){return clock.actual(time);}
 public OffsetDateTime now(){return clock.timestamp();}
 public void state(Appointment a,String status){
  repo.jdbc().update("""
   UPDATE appointment SET status=?,version=version+1,updated_at=clock_timestamp(),
   chair_id=CASE WHEN ?='BOOKED' AND appointment_kind='STANDARD' THEN NULL ELSE chair_id END WHERE id=?
   """,status,status,a.id());
 }
 public void touch(Appointment a){repo.jdbc().update("UPDATE appointment SET version=version+1,updated_at=clock_timestamp() WHERE id=?",a.id());}
 public UUID event(UUID actor,Appointment a,String type,String to,OffsetDateTime at,String reasonCode,String reason,UUID corrects){
  UUID id=UUID.randomUUID();repo.jdbc().update("INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,reason_code,reason_text,corrects_event_id) VALUES (?,?,?,?,?,?,?,?,?,?)",id,a.id(),type,a.status(),to,at,actor,reasonCode,reason,corrects);return id;
 }
 public void audited(UUID actor,Appointment a,String action,UUID request){
  audit.success(actor,action,"appointment",a.id(),a.clinicId(),request,
      action.equals("APPOINTMENT_CHECKED_IN")?List.of("status","chairId","version"):List.of("status","confirmationStatus","version"));
 }
 public UUID cancel(UUID actor,UUID id,CancellationRequest body,UUID request){
  var a=lock(actor,id,null);boolean self=own(actor,a) && body.type().equals("PATIENT");
  if(!self)manager(actor,a);var at=self?now():actual(body.occurredAt());String target=body.type()+"_CANCELLED";
  if(a.status().equals(target))return id;
  booked(a);ApiValidation.version(body.expectedVersion(),a.version());if(self)beforeStart(a);
  state(a,target);event(actor,a,target,target,at,body.reasonCode(),body.reason().strip(),null);audited(actor,a,"APPOINTMENT_CANCELLED",request);return id;
 }
 public UUID confirm(UUID actor,UUID id,ConfirmationRequest body,UUID request){
  var a=lock(actor,id,null);boolean self=body.source().equals("PATIENT_SELF");
  if(self){if(!own(actor,a))throw ApiException.forbidden();}else manager(actor,a);
  booked(a);beforeStart(a);var at=self?now():actual(body.occurredAt());
  if(a.confirmationStatus().equals("CONFIRMED"))return id;
  ApiValidation.version(body.expectedVersion(),a.version());confirmation(actor,a,body.source(),at);touch(a);audited(actor,a,"APPOINTMENT_CONFIRMED",request);return id;
 }
 public void confirmation(UUID actor,Appointment a,String source,OffsetDateTime at){
  if(a.confirmationStatus().equals("CONFIRMED"))return;
  repo.jdbc().update("UPDATE appointment SET confirmation_status='CONFIRMED',confirmed_at=?,confirmation_source=? WHERE id=?",at,source,a.id());
  repo.jdbc().update("INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,details) VALUES (?,?,'CONFIRMED',?,?,?,?,jsonb_build_object('source',?::text))",UUID.randomUUID(),a.id(),a.status(),a.status(),at,actor,source);
 }
}
