package cn.edu.dental.appointment;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.scheduling.SlotService;
import cn.edu.dental.shared.*;
import java.util.UUID;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.ActionModels.*;
import static cn.edu.dental.appointment.BookingModels.Appointment;
@Service
public class RescheduleService {
 private final AppointmentTransitionService flow;private final BookingService booking;private final AppointmentRepository repo;
 private final SlotService slots;
 private final RoleGrantService roles;
 public RescheduleService(AppointmentTransitionService flow,BookingService booking,AppointmentRepository repo,SlotService slots,RoleGrantService roles){
  this.flow=flow;this.booking=booking;this.repo=repo;this.slots=slots;this.roles=roles;
 }
 public UUID move(UUID actor,UUID id,RescheduleRequest body,UUID request){
  UUID target=ApiValidation.uuid(body.targetSlotId()),service=ApiValidation.uuid(body.targetServiceId());
  var a=flow.lock(actor,id,target);
  boolean patient=flow.own(actor,a);
  boolean manager=roles.has(actor,"CLINIC_MANAGER",a.clinicId());
  boolean doctor=!manager && roles.assignedDoctor(actor,a.doctorId(),a.clinicId());
  if (manager || (!patient && !doctor)) flow.manager(actor,a);
  flow.booked(a);ApiValidation.version(body.expectedVersion(),a.version());flow.beforeStart(a);
  if (a.surgery() && !manager && !doctor) throw ApiException.invalid("请联系诊所调整手术预约。");
  if ((!patient && doctor) || a.surgery()) {
   var destination=slots.get(target,false);
   if (!a.clinicId().equals(destination.clinicId()) || (!manager && !a.doctorId().equals(destination.doctorId()))) {
    throw ApiException.forbidden();
   }
  }
  if (target.equals(a.slotId()) && (service.equals(a.serviceId()) || (!manager && !doctor))) {
   throw ApiException.invalid("请选择新的时段或调整预约项目。");
  }
  flow.state(a,"RESCHEDULED");UUID next=booking.createLocked(actor,a.patientId(),target,service,id,request,a.surgery()?a.chairId():null);
  repo.jdbc().update("INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,reason_text,details) VALUES (?,?,'RESCHEDULED','BOOKED','RESCHEDULED',?,?,?,jsonb_build_object('replacementId',?::text))",UUID.randomUUID(),id,flow.now(),actor,body.reason().strip(),next.toString());
  flow.audited(actor,a,"APPOINTMENT_RESCHEDULED",request);return id;
 }
 public void authorize(UUID actor,Appointment appointment) {
  if (!flow.own(actor,appointment) && !roles.assignedDoctor(actor,appointment.doctorId(),appointment.clinicId())) {
   flow.manager(actor,appointment);
  }
 }
 public RescheduleResult result(UUID actor,UUID original){var a=repo.get(actor,original);authorize(actor,a);return new RescheduleResult(a,repo.replacement(original));}
}
