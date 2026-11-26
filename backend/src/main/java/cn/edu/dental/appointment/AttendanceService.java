package cn.edu.dental.appointment;
import cn.edu.dental.clinic.CatalogModels.ChairAvailability;
import cn.edu.dental.scheduling.SlotService;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.ActionModels.*;
@Service
public class AttendanceService {
 private final AppointmentTransitionService flow;private final AppointmentRepository repo;private final SlotService slots;
 public AttendanceService(AppointmentTransitionService flow,AppointmentRepository repo,SlotService slots){this.flow=flow;this.repo=repo;this.slots=slots;}
 public List<ChairAvailability> checkInChairs(UUID actor,UUID id) {
  var appointment=repo.get(actor,id);
  flow.manager(actor,appointment);
  return slots.availableChairs(slots.get(appointment.slotId(),false));
 }
 public UUID checkIn(UUID actor,UUID id,CheckInRequest body,UUID request){
  var a=flow.lock(actor,id,null);flow.manager(actor,a);var at=flow.actual(body.occurredAt());
  if(a.status().equals("CHECKED_IN"))return id;
  flow.booked(a);ApiValidation.version(body.expectedVersion(),a.version());
  if(!at.isBefore(a.endAt()))throw new ApiException(409,"CUTOFF_PASSED","原时段已结束，新到店请另约号源；历史签到需填写真实到达时间");
  var slot=slots.get(a.slotId(),false);
  UUID chair=body.chairId()==null ? null : ApiValidation.uuid(body.chairId());
  if (a.surgery()) {
   if (chair!=null && !chair.equals(a.chairId())) throw ApiException.invalid("请使用手术预约已分配的牙椅。");
   chair=a.chairId();
  } else if (chair!=null) {
   slots.requireChair(slot,chair);
  } else {
   var choices=slots.availableChairs(slot);
   if (!choices.isEmpty()) {
    chair=choices.stream().filter(ChairAvailability::available).findFirst().orElseThrow(
        () -> new ApiException(409,"CHAIR_TIME_CONFLICT","本时段没有可用牙椅，请调整预约。")).id();
    slots.requireChair(slot,chair);
   }
  }
  repo.jdbc().update("""
   UPDATE appointment SET status='CHECKED_IN',chair_id=?,version=version+1,updated_at=clock_timestamp() WHERE id=?
   """,chair,id);
  flow.event(actor,a,"CHECKED_IN","CHECKED_IN",at,null,null,null);flow.audited(actor,a,"APPOINTMENT_CHECKED_IN",request);return id;
 }
 public UUID noShow(UUID actor,UUID id,NoShowRequest body,UUID request){
  var a=flow.lock(actor,id,null);flow.manager(actor,a);var at=flow.actual(body.occurredAt());
  if(a.status().equals("NO_SHOW"))return id;
  flow.booked(a);ApiValidation.version(body.expectedVersion(),a.version());
  if(at.isBefore(a.endAt()))throw ApiException.invalid("号源结束后才能核实爽约");
  flow.state(a,"NO_SHOW");flow.event(actor,a,"NO_SHOW","NO_SHOW",at,null,body.reason().strip(),null);flow.audited(actor,a,"APPOINTMENT_NO_SHOW",request);return id;
 }
 public UUID correct(UUID actor,UUID id,AppointmentCorrection body,UUID request){
  var a=flow.lock(actor,id,null);flow.manager(actor,a);ApiValidation.version(body.expectedVersion(),a.version());var at=flow.actual(body.occurredAt());UUID event=ApiValidation.uuid(body.originalEventId());
  if(a.encounterId()!=null)throw new ApiException(409,"INVALID_TRANSITION","已接诊记录不能直接回退签到");
  boolean back=a.status().equals("CHECKED_IN") && body.targetStatus().equals("BOOKED");
  boolean arrival=a.status().equals("NO_SHOW") && body.targetStatus().equals("CHECKED_IN");
  if(!back && !arrival)throw new ApiException(409,"INVALID_TRANSITION","仅允许更正误签到或有真实到达依据的误爽约");
  var events=repo.jdbc().queryForList("SELECT id FROM appointment_event WHERE id=? AND appointment_id=? AND valid AND event_type=? AND to_status=? FOR UPDATE",UUID.class,event,id,back?"CHECKED_IN":"NO_SHOW",a.status());
  if(events.isEmpty())throw ApiException.missing();
  if(arrival){
   if(!at.isBefore(a.endAt()))throw ApiException.invalid("必须填写原时段结束前的实际到达时间");
   if(repo.jdbc().queryForObject("SELECT EXISTS(SELECT 1 FROM appointment WHERE id<>? AND status IN "+AppointmentRepository.OCCUPY+" AND (slot_id=? OR (patient_id=? AND tstzrange(start_at,end_at,'[)') && tstzrange(?::timestamptz,?::timestamptz,'[)'))))",Boolean.class,id,a.slotId(),a.patientId(),a.startAt(),a.endAt()))throw new ApiException(409,"SLOT_UNAVAILABLE","恢复签到会与现有预约冲突，请核查记录");
  }
  repo.jdbc().update("UPDATE appointment_event SET valid=false WHERE id=?",event);
  flow.state(a,body.targetStatus());flow.event(actor,a,arrival?"CHECKED_IN":"ATTENDANCE_CORRECTED",body.targetStatus(),at,null,body.reason().strip(),event);flow.audited(actor,a,"ATTENDANCE_CORRECTED",request);return id;
 }
}
