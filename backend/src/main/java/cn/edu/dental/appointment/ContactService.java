package cn.edu.dental.appointment;
import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.ActionModels.*;
@Service
public class ContactService {
 private final AppointmentTransitionService flow;private final AppointmentRepository repo;private final PatientService patients;private final RoleGrantService roles;
 public ContactService(AppointmentTransitionService flow,AppointmentRepository repo,PatientService patients,RoleGrantService roles){this.flow=flow;this.repo=repo;this.patients=patients;this.roles=roles;}
 private static final RowMapper<Contact> CONTACT=(r,n)->new Contact(r.getObject("id",UUID.class),r.getObject("appointment_id",UUID.class),r.getObject("actor_id",UUID.class),r.getString("channel"),r.getString("outcome"),r.getObject("occurred_at",OffsetDateTime.class),r.getObject("recorded_at",OffsetDateTime.class),r.getString("note")==null?"":r.getString("note"));
 public Contact get(UUID actor,UUID id){
  var ids=repo.jdbc().queryForList("SELECT appointment_id FROM contact_log WHERE id=?",UUID.class,id);if(ids.isEmpty())throw ApiException.missing();
  var a=repo.get(actor,ids.getFirst());flow.manager(actor,a);return ClinicRepository.one(repo.jdbc().query("SELECT * FROM contact_log WHERE id=?",CONTACT,id));
 }
 public UUID add(UUID actor,UUID id,ContactRequest body,UUID request){
  var a=flow.lock(actor,id,null);flow.manager(actor,a);flow.booked(a);ApiValidation.version(body.expectedVersion(),a.version());var at=flow.actual(body.occurredAt());
  if(body.outcome().equals("CONFIRMED")){flow.beforeStart(a);flow.confirmation(actor,a,"STAFF_EXPLICIT_RESPONSE",at);}
  UUID contact=UUID.randomUUID();repo.jdbc().update("INSERT INTO contact_log(id,appointment_id,actor_id,occurred_at,channel,outcome,note) VALUES (?,?,?,?,?,?,?)",contact,id,actor,at,body.channel(),body.outcome(),body.note());
  flow.touch(a);flow.event(actor,a,"CONTACT_RECORDED",a.status(),at,null,null,null);flow.audited(actor,a,"CONTACT_RECORDED",request);return contact;
 }
 public CatalogModels.Page<Contact> list(UUID actor,UUID id,int page,int size){
  var a=repo.get(actor,id);flow.manager(actor,a);ClinicRepository.page(page,size);
  var rows=repo.jdbc().query("SELECT * FROM contact_log WHERE appointment_id=? ORDER BY occurred_at DESC,recorded_at DESC,id LIMIT ? OFFSET ?",CONTACT,id,size,(long)page*size);
  return new CatalogModels.Page<>(rows,page,size,repo.jdbc().queryForObject("SELECT count(*) FROM contact_log WHERE appointment_id=?",Long.class,id));
 }
 public CatalogModels.Page<ContactQueueItem> queue(UUID actor,UUID clinic,int page,int size){
  roles.manager(actor,clinic);ClinicRepository.page(page,size);var now=flow.now();var end=now.plusHours(24);
  String where=" WHERE clinic_id=? AND status='BOOKED' AND confirmation_status='UNCONFIRMED' AND start_at>? AND start_at<=?";
  var ids=repo.jdbc().queryForList("SELECT id FROM appointment"+where+" ORDER BY start_at,id LIMIT ? OFFSET ?",UUID.class,clinic,now,end,size,(long)page*size);
  var rows=new ArrayList<ContactQueueItem>();for(UUID id:ids){var a=repo.get(actor,id);flow.manager(actor,a);var recent=repo.jdbc().query("SELECT * FROM contact_log WHERE appointment_id=? ORDER BY occurred_at DESC,recorded_at DESC,id LIMIT 1",CONTACT,id);rows.add(new ContactQueueItem(a,patients.summary(a.patientId()),recent.isEmpty()?null:recent.getFirst()));}
  return new CatalogModels.Page<>(rows,page,size,repo.jdbc().queryForObject("SELECT count(*) FROM appointment"+where,Long.class,clinic,now,end));
 }
}
