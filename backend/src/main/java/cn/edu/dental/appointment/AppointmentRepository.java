package cn.edu.dental.appointment;
import cn.edu.dental.clinic.*;
import cn.edu.dental.scheduling.SlotOccupancyPort;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import static cn.edu.dental.appointment.BookingModels.*;

@Repository
public class AppointmentRepository implements SlotOccupancyPort {
 public interface EncounterLink { UUID encounterId(UUID appointment); }
 public static final String OCCUPY="('BOOKED','CHECKED_IN','IN_TREATMENT','COMPLETED')";
 private final JdbcTemplate jdbc;private final List<EncounterLink> encounters;
 public AppointmentRepository(JdbcTemplate jdbc,List<EncounterLink> encounters){this.jdbc=jdbc;this.encounters=encounters;}
 public JdbcTemplate jdbc(){return jdbc;}
 private static final String STAFF="EXISTS (SELECT 1 FROM role_grant g WHERE g.user_id=? AND g.clinic_id=a.clinic_id AND g.revoked_at IS NULL AND (g.role='CLINIC_MANAGER' OR (g.role='DOCTOR' AND d.user_id=g.user_id AND d.enabled)))";
 private static final String VISIBLE="(p.user_id=? OR "+STAFF+")";
 private static final String COLUMNS="SELECT a.*,c.name AS clinic_name,d.display_name AS doctor_name,chair.code AS chair_code";
 private static final String FROM=" FROM appointment a JOIN patient p ON p.id=a.patient_id JOIN doctor d ON d.id=a.doctor_id JOIN clinic c ON c.id=a.clinic_id LEFT JOIN dental_chair chair ON chair.id=a.chair_id";
 private RescheduleLink link(UUID id){if(id==null)return null;return ClinicRepository.one(jdbc.query("SELECT a.id,a.clinic_id,c.name,a.start_at,a.end_at FROM appointment a JOIN clinic c ON c.id=a.clinic_id WHERE a.id=?",(r,n)->new RescheduleLink(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getObject(4,OffsetDateTime.class),r.getObject(5,OffsetDateTime.class)),id));}
 private RowMapper<Appointment> mapper(){return (r,n)->{
  UUID id=r.getObject("id",UUID.class);
  var next=jdbc.queryForList("SELECT id FROM appointment WHERE rescheduled_from_id=?",UUID.class,id);
  return new Appointment(id,r.getObject("clinic_id",UUID.class),r.getObject("doctor_id",UUID.class),r.getString("clinic_name"),r.getString("doctor_name"),r.getObject("patient_id",UUID.class),r.getObject("slot_id",UUID.class),r.getObject("service_id",UUID.class),r.getString("service_name_snapshot"),r.getBigDecimal("reference_price_snapshot").toPlainString(),r.getObject("start_at",OffsetDateTime.class),r.getObject("end_at",OffsetDateTime.class),r.getString("status"),r.getString("confirmation_status"),r.getObject("confirmed_at",OffsetDateTime.class),r.getString("confirmation_source"),link(r.getObject("rescheduled_from_id",UUID.class)),next.isEmpty()?null:link(next.getFirst()),r.getLong("version"),encounters.isEmpty()?null:encounters.getFirst().encounterId(id),
      r.getString("appointment_kind"),r.getObject("chair_id",UUID.class),r.getString("chair_code"));
 };}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Appointment get(UUID actor,UUID id){return ClinicRepository.one(jdbc.query(COLUMNS+FROM+" WHERE a.id=? AND "+VISIBLE,mapper(),id,actor,actor));}
 // Package-private projection for a specifically authorized reschedule result, never a general read endpoint.
 Appointment replacement(UUID original){return ClinicRepository.one(jdbc.query(COLUMNS+FROM+" WHERE a.rescheduled_from_id=?",mapper(),original));}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<Appointment> list(UUID actor,String scope,UUID clinic,OffsetDateTime from,OffsetDateTime to,String status,int page,int size){
  ClinicRepository.page(page,size);
  if(!Set.of("SELF","STAFF").contains(scope))throw ApiException.invalid("请选择本人或员工预约范围");
  if(from!=null && to!=null && !to.isAfter(from))throw ApiException.invalid("查询结束时间必须晚于开始时间");
  if(status!=null && !Set.of("BOOKED","CHECKED_IN","IN_TREATMENT","COMPLETED","PATIENT_CANCELLED","CLINIC_CANCELLED","RESCHEDULED","NO_SHOW").contains(status))throw ApiException.invalid("预约状态不正确");
  if(scope.equals("STAFF") && jdbc.queryForObject("SELECT count(*) FROM role_grant WHERE user_id=? AND role IN ('CLINIC_MANAGER','DOCTOR') AND revoked_at IS NULL",Integer.class,actor)==0)throw ApiException.forbidden();
  String where=" WHERE "+(scope.equals("SELF")?"p.user_id=?":STAFF)+" AND (?::uuid IS NULL OR a.clinic_id=?) AND (?::timestamptz IS NULL OR a.start_at>=?) AND (?::timestamptz IS NULL OR a.start_at<?) AND (?::text IS NULL OR a.status=?)";
  Object[] args={actor,clinic,clinic,from,from,to,to,status,status};
  long count=jdbc.queryForObject("SELECT count(*)"+FROM+where,Long.class,args);
  var pageArgs=new ArrayList<>(Arrays.asList(args));pageArgs.add(size);pageArgs.add((long)page*size);
  return new CatalogModels.Page<>(jdbc.query(COLUMNS+FROM+where+" ORDER BY a.start_at,a.id LIMIT ? OFFSET ?",mapper(),pageArgs.toArray()),page,size,count);
 }
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<Event> events(UUID actor,UUID id,int page,int size){
  get(actor,id);ClinicRepository.page(page,size);
  var items=jdbc.query("SELECT * FROM appointment_event WHERE appointment_id=? ORDER BY recorded_at,id LIMIT ? OFFSET ?",(r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("event_type"),r.getString("from_status"),r.getString("to_status"),r.getObject("occurred_at",OffsetDateTime.class),r.getObject("recorded_at",OffsetDateTime.class),r.getObject("actor_id",UUID.class),r.getString("reason_code"),r.getString("reason_text"),r.getObject("corrects_event_id",UUID.class),r.getBoolean("valid")),id,size,(long)page*size);
  return new CatalogModels.Page<>(items,page,size,jdbc.queryForObject("SELECT count(*) FROM appointment_event WHERE appointment_id=?",Long.class,id));
 }
 @Override public boolean hasHistory(UUID slot){return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM appointment WHERE slot_id=?)",Boolean.class,slot);}
 @Override public boolean occupied(UUID slot){return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM appointment WHERE slot_id=? AND status IN "+OCCUPY+")",Boolean.class,slot);}
 @Override public String occupiedSql(String alias){if(!alias.matches("[a-z]+"))throw new IllegalArgumentException();return "EXISTS(SELECT 1 FROM appointment occupied WHERE occupied.slot_id="+alias+".id AND occupied.status IN "+OCCUPY+")";}
}



