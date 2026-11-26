package cn.edu.dental.appointment;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.appointment.BookingModels.*;

@Service
public class PatientService implements ClinicRepository.PatientIdentity {
 private final JdbcTemplate jdbc;private final AuditService audit;
 public PatientService(JdbcTemplate jdbc,AuditService audit){this.jdbc=jdbc;this.audit=audit;}
 public static final RowMapper<Patient> PATIENT=(r,n)->new Patient(r.getObject("id",UUID.class),r.getObject("user_id",UUID.class),r.getString("name"),r.getString("mobile"),r.getString("self_note"),r.getLong("version"));
 @Override public UUID patientId(UUID user){var ids=jdbc.queryForList("SELECT id FROM patient WHERE user_id=?",UUID.class,user);return ids.isEmpty()?null:ids.getFirst();}
 public Patient mine(UUID actor,boolean lock){return ClinicRepository.one(jdbc.query("SELECT * FROM patient WHERE user_id=?"+(lock?" FOR UPDATE":""),PATIENT,actor));}
 public Patient save(UUID actor,PatientWrite body,UUID request){
  jdbc.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE",UUID.class,actor);
  UUID id=patientId(actor);
  if(id==null){ApiValidation.version(body.expectedVersion(),0);id=UUID.randomUUID();jdbc.update("INSERT INTO patient(id,user_id,name,mobile,self_note) VALUES (?,?,?,?,?)",id,actor,body.name(),body.mobile(),body.selfNote());}
  else {
   Patient old=mine(actor,true);ApiValidation.version(body.expectedVersion(),old.version());
   if (!old.mobile().equals(body.mobile()) && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM web_credential WHERE user_id=?)",Boolean.class,actor)))
    throw ApiException.invalid("使用账号密码登录的患者如需更换联系手机号，请联系诊所。");
   jdbc.update("UPDATE patient SET name=?,mobile=?,self_note=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",body.name(),body.mobile(),body.selfNote(),id);
  }
  audit.success(actor,"PATIENT_SAVED","patient",id,null,request,List.of("name","mobile","selfNote"));return mine(actor,false);
 }
 public PatientSummary summary(UUID patient){var row=ClinicRepository.one(jdbc.query("SELECT * FROM patient WHERE id=?",PATIENT,patient));return new PatientSummary(row.id(),row.name(),row.mobile(),row.selfNote());}
}
