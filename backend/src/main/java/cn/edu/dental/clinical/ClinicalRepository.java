package cn.edu.dental.clinical;
import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import static cn.edu.dental.clinical.ClinicalModels.*;
@Repository
public class ClinicalRepository {
 private final JdbcTemplate jdbc;private final RoleGrantService roles;private final List<BillingReviewPort> billing;
 public ClinicalRepository(JdbcTemplate jdbc,RoleGrantService roles,List<BillingReviewPort> billing){this.jdbc=jdbc;this.roles=roles;this.billing=billing;}
 public JdbcTemplate jdbc(){return jdbc;}
 private static final String FROM=" FROM encounter e JOIN patient p ON p.id=e.patient_id JOIN doctor d ON d.id=e.doctor_id";
 private static final String DOCTOR="(d.user_id=? AND d.enabled AND EXISTS(SELECT 1 FROM role_grant g WHERE g.user_id=d.user_id AND g.clinic_id=e.clinic_id AND g.role='DOCTOR' AND g.revoked_at IS NULL))";
 private static final String VISIBLE="(p.user_id=? OR "+DOCTOR+")";
 private static UUID id(ResultSet r,String field)throws SQLException{return r.getObject(field,UUID.class);}
 private static OffsetDateTime time(ResultSet r,String field)throws SQLException{return r.getObject(field,OffsetDateTime.class);}
 public static final RowMapper<TreatmentRevision> REVISION=(r,n)->new TreatmentRevision(id(r,"id"),id(r,"treatment_id"),r.getInt("revision_no"),id(r,"service_id"),r.getString("service_name_snapshot"),r.getBoolean("tooth_required_snapshot"),List.of((String[])r.getArray("tooth_positions").getArray()),r.getInt("quantity"),time(r,"performed_at"),id(r,"performer_id"),r.getString("result_note"),r.getString("status"),r.getString("reason"),id(r,"supersedes_id"),time(r,"created_at"),id(r,"created_by"));
 public static final RowMapper<EncounterRevision> RESULT=(r,n)->new EncounterRevision(id(r,"id"),r.getInt("revision_no"),new EncounterResult(r.getString("result_type"),r.getString("clinical_summary")),r.getString("reason"),time(r,"created_at"),id(r,"created_by"),id(r,"supersedes_id"));
 Treatment rawTreatment(UUID id){return ClinicRepository.one(jdbc.query("SELECT * FROM treatment WHERE id=?",(r,n)->new Treatment(id(r,"id"),id(r,"encounter_id"),r.getLong("version"),ClinicRepository.one(jdbc.query("SELECT * FROM treatment_revision WHERE id=?",REVISION,id(r,"current_revision_id")))),id));}
 private RowMapper<Encounter> mapper(){return (r,n)->{
  UUID encounter=id(r,"id"),revision=id(r,"current_revision_id");var treatments=jdbc.queryForList("SELECT id FROM treatment WHERE encounter_id=? ORDER BY created_at,id",UUID.class,encounter).stream().map(this::rawTreatment).toList();
  return new Encounter(encounter,id(r,"appointment_id"),id(r,"clinic_id"),id(r,"patient_id"),id(r,"doctor_id"),r.getString("status"),time(r,"started_at"),time(r,"completed_at"),revision==null?null:ClinicRepository.one(jdbc.query("SELECT * FROM encounter_revision WHERE id=?",RESULT,revision)),treatments,r.getLong("version"));
 };}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Encounter get(UUID actor,UUID id){return ClinicRepository.one(jdbc.query("SELECT e.*"+FROM+" WHERE e.id=? AND "+VISIBLE,mapper(),id,actor,actor));}
 public void doctor(UUID actor,Encounter e){
  if(jdbc.queryForList("SELECT id FROM doctor WHERE id=? AND user_id=?",UUID.class,e.doctorId(),actor).isEmpty())throw ApiException.forbidden();
  roles.doctorAssignment(e.doctorId(),e.clinicId());
 }
 public Encounter lockDoctor(UUID actor,UUID id){var e=get(actor,id);jdbc.queryForList("SELECT id FROM encounter WHERE id=? FOR UPDATE",UUID.class,id);e=get(actor,id);doctor(actor,e);jdbc.queryForList("SELECT id FROM treatment WHERE encounter_id=? ORDER BY id FOR UPDATE",UUID.class,id);return e;}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Treatment treatment(UUID actor,UUID id){var ids=jdbc.queryForList("SELECT encounter_id FROM treatment WHERE id=?",UUID.class,id);if(ids.isEmpty())throw ApiException.missing();get(actor,ids.getFirst());return rawTreatment(id);}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<Encounter> list(UUID actor,String scope,UUID clinic,int page,int size){
  ClinicRepository.page(page,size);if(!Set.of("SELF","STAFF").contains(scope))throw ApiException.invalid("就诊范围不正确");
  if(scope.equals("STAFF") && jdbc.queryForObject("SELECT count(*) FROM role_grant WHERE user_id=? AND role='DOCTOR' AND revoked_at IS NULL",Integer.class,actor)==0)throw ApiException.forbidden();
  String where=" WHERE "+(scope.equals("SELF")?"p.user_id=?":DOCTOR)+" AND (?::uuid IS NULL OR e.clinic_id=?)";
  return new CatalogModels.Page<>(jdbc.query("SELECT e.*"+FROM+where+" ORDER BY e.started_at DESC,e.id LIMIT ? OFFSET ?",mapper(),actor,clinic,clinic,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*)"+FROM+where,Long.class,actor,clinic,clinic));
 }
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<TreatmentRevision> treatmentHistory(UUID actor,UUID id,int page,int size){treatment(actor,id);ClinicRepository.page(page,size);return new CatalogModels.Page<>(jdbc.query("SELECT * FROM treatment_revision WHERE treatment_id=? ORDER BY revision_no LIMIT ? OFFSET ?",REVISION,id,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM treatment_revision WHERE treatment_id=?",Long.class,id));}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<EncounterRevision> resultHistory(UUID actor,UUID id,int page,int size){get(actor,id);ClinicRepository.page(page,size);return new CatalogModels.Page<>(jdbc.query("SELECT * FROM encounter_revision WHERE encounter_id=? ORDER BY revision_no LIMIT ? OFFSET ?",RESULT,id,size,(long)page*size),page,size,jdbc.queryForObject("SELECT count(*) FROM encounter_revision WHERE encounter_id=?",Long.class,id));}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<BillableTreatment> billable(UUID actor,UUID id,UUID invoice,int page,int size){
  ClinicRepository.page(page,size);var clinics=jdbc.queryForList("SELECT e.clinic_id FROM encounter e JOIN role_grant g ON g.clinic_id=e.clinic_id WHERE e.id=? AND g.user_id=? AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL",UUID.class,id,actor);if(clinics.isEmpty())throw ApiException.missing();roles.manager(actor,clinics.getFirst());
  if(invoice!=null && (billing.isEmpty() || jdbc.queryForObject("SELECT count(*) FROM invoice WHERE id=? AND encounter_id=?",Integer.class,invoice,id)!=1))throw ApiException.missing();
  String from=" FROM treatment t JOIN treatment_revision r ON r.id=t.current_revision_id JOIN service_item s ON s.id=r.service_id WHERE t.encounter_id=? AND r.status='CONFIRMED'";
  for(var port:billing)from+=" AND ("+port.billableSql("t",invoice)+")";
  var rows=jdbc.query("SELECT t.id,r.id AS revision_id,r.service_name_snapshot,r.quantity,s.reference_price,r.performed_at"+from+" ORDER BY r.performed_at,t.id LIMIT ? OFFSET ?",(r,n)->new BillableTreatment(id(r,"id"),id(r,"revision_id"),r.getString("service_name_snapshot"),r.getInt("quantity"),r.getBigDecimal("reference_price").toPlainString(),time(r,"performed_at")),id,size,(long)page*size);
  return new CatalogModels.Page<>(rows,page,size,jdbc.queryForObject("SELECT count(*)"+from,Long.class,id));
 }
 public void reviewTreatment(UUID actor,UUID encounter,UUID treatment,String reason,UUID request){for(var port:billing)port.treatmentChanged(actor,encounter,treatment,reason,request);}
 public void reviewResult(UUID actor,UUID encounter,String reason,UUID request){for(var port:billing)port.resultChanged(actor,encounter,reason,request);}
}

