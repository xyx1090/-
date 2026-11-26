package cn.edu.dental.appointment;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.billing.PatientBilling;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.scheduling.BookingPolicy;
import cn.edu.dental.scheduling.SlotService;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.BookingModels.*;

@Service
public class BookingService {
 private final PatientService patients;private final AppointmentRepository repo;private final SlotService slots;private final RoleGrantService roles;private final BusinessClock clock;private final AuditService audit;
 private final BookingPolicy booking;
 private final PatientBilling bills;
 public BookingService(PatientService patients,AppointmentRepository repo,SlotService slots,RoleGrantService roles,BusinessClock clock,AuditService audit,BookingPolicy booking,PatientBilling bills){this.patients=patients;this.repo=repo;this.slots=slots;this.roles=roles;this.clock=clock;this.audit=audit;this.booking=booking;this.bills=bills;}
 public UUID create(UUID actor,AppointmentCreate body,UUID request){
  UUID slotId=ApiValidation.uuid(body.slotId()),serviceId=ApiValidation.uuid(body.serviceId());
  var patient=patients.mine(actor,true);return createLocked(actor,patient.id(),slotId,serviceId,null,request);
 }
 public List<SurgeryPatient> surgeryPatients(UUID actor, UUID slotId, String mobile) {
  var slot = slots.authorizedScheduleSlot(actor,slotId);
  if (!slot.startAt().toInstant().isAfter(clock.now()) || (!slot.available() && !"SURGERY".equals(slot.scheduleKind()))) {
   throw ApiException.conflict("请先选择可安排手术的时段。");
  }
  if (!mobile.matches("1[0-9]{10}")) throw ApiException.invalid("请输入患者登记的完整手机号。");
  return repo.jdbc().query("""
   SELECT p.id,p.name FROM patient p JOIN app_user u ON u.id=p.user_id
   WHERE p.mobile=? AND u.enabled ORDER BY p.name,p.id LIMIT 12
   """,(row,n) -> new SurgeryPatient(row.getObject("id",UUID.class),row.getString("name")),mobile);
 }
 public UUID createSurgery(UUID actor, SurgeryCreate body, UUID request) {
  UUID slotId = ApiValidation.uuid(body.slotId()), patientId = ApiValidation.uuid(body.patientId());
  slots.authorizedScheduleSlot(actor,slotId);
  if (repo.jdbc().queryForList("""
   SELECT p.id FROM patient p JOIN app_user u ON u.id=p.user_id WHERE p.id=? AND p.mobile=? AND u.enabled FOR UPDATE OF p
   """,UUID.class,patientId,body.patientMobile()).isEmpty()) throw ApiException.missing();
  var slot = slots.get(slotId,true);
  ApiValidation.version(body.expectedSlotVersion(),slot.version());
  if ("SURGERY".equals(slot.scheduleKind()) && !repo.occupied(slotId)) {
   repo.jdbc().update("""
    UPDATE appointment_slot SET status='OPEN',schedule_kind=NULL,schedule_title=NULL,chair_id=NULL WHERE id=?
    """,slotId);
  }
  return createLocked(actor,patientId,slotId,ApiValidation.uuid(body.serviceId()),null,request,ApiValidation.uuid(body.chairId()));
 }
 // Caller has locked the patient, then all affected slots in UUID order.
 UUID createLocked(UUID actor,UUID patientId,UUID slotId,UUID serviceId,UUID previous,UUID request){
  return createLocked(actor,patientId,slotId,serviceId,previous,request,null);
 }
 UUID createLocked(UUID actor,UUID patientId,UUID slotId,UUID serviceId,UUID previous,UUID request,UUID surgeryChair){
  var slot=slots.get(slotId,true);
  var db=repo.jdbc();
  var clinic=db.queryForList("SELECT id FROM clinic WHERE id=? AND enabled FOR SHARE",UUID.class,slot.clinicId());
  var services=db.query("SELECT * FROM service_item WHERE id=? AND clinic_id=? AND enabled AND (? OR NOT staff_only) FOR SHARE",
      ClinicRepository.SERVICE,serviceId,slot.clinicId(),surgeryChair!=null);
  if(clinic.isEmpty() || services.isEmpty())throw new ApiException(409,"SLOT_UNAVAILABLE","门店或所选服务已停止预约，请重新选择");
  try {roles.doctorAssignment(slot.doctorId(),slot.clinicId());}catch(ApiException e){throw new ApiException(409,"SLOT_UNAVAILABLE","医生已停止在该门店接诊，请重新选择");}
  if(!slot.startAt().toInstant().isAfter(clock.now()))throw new ApiException(409,"CUTOFF_PASSED","号源已过开始时间，请重新选择");
  if(!slot.status().equals("OPEN") || repo.occupied(slotId))throw new ApiException(409,"SLOT_UNAVAILABLE","号源已被预约或停止开放，请选择其他时间");
  if (!booking.inWindow(slot.clinicId(),slot.doctorId(),slot.startAt(),slot.endAt())) {
   throw new ApiException(409,"SLOT_UNAVAILABLE","该时段超出门店营业时间或已经停诊，请重新选择。");
  }
  booking.requireFit(slot,services.getFirst());
  if (surgeryChair!=null) slots.requireChair(slot,surgeryChair);
  if(db.queryForObject("SELECT EXISTS(SELECT 1 FROM appointment WHERE patient_id=? AND status IN "+AppointmentRepository.OCCUPY+" AND tstzrange(start_at,end_at,'[)') && tstzrange(?::timestamptz,?::timestamptz,'[)'))",Boolean.class,patientId,slot.startAt(),slot.endAt()))throw new ApiException(409,"PATIENT_TIME_CONFLICT","您已有重叠时间的预约，请先调整已有安排");
  UUID id=UUID.randomUUID();var service=services.getFirst();
  db.update("""
   INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,reference_price_snapshot,start_at,end_at,status,rescheduled_from_id,appointment_kind,chair_id)
   VALUES (?,?,?,?,?,?,?,?,?,?,'BOOKED',?,?,?)
   """,id,slotId,slot.clinicId(),slot.doctorId(),patientId,serviceId,service.name(),Money.amount(service.referencePrice()),slot.startAt(),slot.endAt(),previous,surgeryChair==null?"STANDARD":"SURGERY",surgeryChair);
  bills.register(id,previous);
  db.update("INSERT INTO appointment_event(id,appointment_id,event_type,to_status,occurred_at,actor_id) VALUES (?,?,'CREATED','BOOKED',?,?)",UUID.randomUUID(),id,clock.timestamp(),actor);
  audit.success(actor,surgeryChair==null?"APPOINTMENT_CREATED":"SURGERY_APPOINTMENT_CREATED","appointment",id,slot.clinicId(),request,List.of("slotId","serviceId","status","appointmentKind","chairId"));return id;
 }
}
