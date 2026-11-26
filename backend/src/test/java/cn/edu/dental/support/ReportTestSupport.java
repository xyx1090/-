package cn.edu.dental.support;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
public abstract class ReportTestSupport extends CatalogTestSupport {
 @Autowired protected JdbcTemplate reportDb;
 @Autowired PlatformTransactionManager transactionManager;
 protected UUID reportPatient,reportUser,reportEncounter,reportTreatment,reportRevision,reportInvoice,reportReceipt,reportRefund;
 protected String reportPatientToken,doctorToken;
 @BeforeEach void historicalReportFixtures(){
  reportUser=fixtureUser(reportDb);reportPatient=UUID.randomUUID();reportPatientToken=sessions.issue(reportUser).accessToken();doctorToken=sessions.issue(doctorUser).accessToken();
  reportDb.update("INSERT INTO patient(id,user_id,name,mobile,self_note) VALUES (?,?,'报表虚构患者','13900000999','不应导出的患者备注')",reportPatient,reportUser);
  new TransactionTemplate(transactionManager).executeWithoutResult(tx->{
   var old=new ArrayList<UUID>();for(int i=0;i<100;i++){
    String status=i<10?"PATIENT_CANCELLED":i<15?"CLINIC_CANCELLED":i<30?"RESCHEDULED":i==30?"COMPLETED":i==31?"CHECKED_IN":i<35?"NO_SHOW":"BOOKED";
    var start=OffsetDateTime.parse("2026-01-01T10:00:00+08:00").plusHours(i*2L);UUID appointment=historicalAppointment(UUID.fromString(clinicA),UUID.fromString(serviceA),start,status,null);old.add(appointment);
    if(!status.equals("BOOKED")){
     var at=status.endsWith("CANCELLED")?start.minusHours(1):status.equals("NO_SHOW")?start.plusHours(1):status.equals("RESCHEDULED")?start.minusHours(1):start.minusMinutes(5);
     String type=status.equals("COMPLETED")||status.equals("CHECKED_IN")?"CHECKED_IN":status;
     reportDb.update("INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,reason_code,reason_text) VALUES (?,? ,?,'BOOKED',?,?,?,?,?)",UUID.randomUUID(),appointment,type,type.equals("CHECKED_IN")?"CHECKED_IN":status,at,managerA,status.equals("PATIENT_CANCELLED")?"SCHEDULE_CONFLICT":status.equals("CLINIC_CANCELLED")?"CLINIC_UNAVAILABLE":null,status.endsWith("CANCELLED")?"不应导出的取消叙述":null);
    }
   }
   for(int i=0;i<15;i++)historicalAppointment(UUID.fromString(clinicB),UUID.fromString(serviceB),OffsetDateTime.parse("2026-01-20T10:00:00+08:00").plusHours(i*2L),"BOOKED",old.get(15+i));
   var started=OffsetDateTime.parse("2026-01-01T10:00:00+08:00").plusHours(60);reportEncounter=UUID.randomUUID();reportTreatment=UUID.randomUUID();reportRevision=UUID.randomUUID();UUID result=UUID.randomUUID();
   reportDb.update("INSERT INTO encounter(id,appointment_id,clinic_id,patient_id,doctor_id,status,started_at) VALUES (?,?,?,?,?,'IN_PROGRESS',?)",reportEncounter,old.get(30),UUID.fromString(clinicA),reportPatient,UUID.fromString(doctor),started);
   reportDb.update("INSERT INTO treatment(id,encounter_id,current_revision_id,created_at) VALUES (?,?,?,?)",reportTreatment,reportEncounter,reportRevision,started.plusMinutes(10));
   reportDb.update("INSERT INTO treatment_revision(id,treatment_id,revision_no,service_id,service_name_snapshot,tooth_required_snapshot,tooth_positions,quantity,performed_at,performer_id,result_note,status,created_by,created_at) VALUES (?,?,1,?,'示例洁牙',false,'{}',2,?,?,'仅医生可见临床记录','CONFIRMED',?,?)",reportRevision,reportTreatment,UUID.fromString(serviceA),started.plusMinutes(10),UUID.fromString(doctor),doctorUser,started.plusMinutes(11));
   reportDb.update("INSERT INTO encounter_revision(id,encounter_id,revision_no,result_type,clinical_summary,created_by,created_at) VALUES (?,?,1,'TREATMENT','不应导出的诊断叙述',?,?)",result,reportEncounter,doctorUser,started.plusMinutes(20));
   reportDb.update("UPDATE encounter SET status='COMPLETED',completed_at=?,current_revision_id=?,version=2 WHERE id=?",started.plusMinutes(20),result,reportEncounter);
   reportInvoice=UUID.randomUUID();UUID item=UUID.randomUUID();reportReceipt=UUID.randomUUID();reportRefund=UUID.randomUUID();
   reportDb.update("INSERT INTO invoice(id,encounter_id,clinic_id,patient_id,document_status,total_amount,version,confirmed_by,confirmed_at) VALUES (?,?,?,?,'CONFIRMED',1000,3,?,?)",reportInvoice,reportEncounter,UUID.fromString(clinicA),reportPatient,managerA,OffsetDateTime.parse("2026-03-31T20:00:00+08:00"));
   reportDb.update("INSERT INTO invoice_item(id,invoice_id,treatment_id,treatment_revision_id,service_name_snapshot,unit_price,quantity,amount,price_reason) VALUES (?,?,?,?,'示例洁牙',500,2,1000,'人工核对金额样例')",item,reportInvoice,reportTreatment,reportRevision);
   reportDb.update("INSERT INTO treatment_charge_claim(treatment_id,invoice_item_id,invoice_id) VALUES (?,?,?)",reportTreatment,item,reportInvoice);
   reportDb.update("INSERT INTO receipt(id,invoice_id,clinic_id,amount,method,method_note,occurred_at,actor_id) VALUES (?,?,?,1000,'CASH','季度边界样例',?,?)",reportReceipt,reportInvoice,UUID.fromString(clinicA),OffsetDateTime.parse("2026-03-31T23:59:59+08:00"),managerA);
   reportDb.update("INSERT INTO refund(id,receipt_id,invoice_id,clinic_id,amount,reason,occurred_at,actor_id) VALUES (?,?,?,?,100,'跨期真实退费',?,?)",reportRefund,reportReceipt,reportInvoice,UUID.fromString(clinicA),OffsetDateTime.parse("2026-04-01T00:00:00+08:00"),managerA);
  });
 }
 protected UUID historicalAppointment(UUID clinic,UUID service,OffsetDateTime start,String status,UUID previous){
  UUID slot=UUID.randomUUID(),id=UUID.randomUUID();reportDb.update("INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by) VALUES (?,?,?,?,?,'OPEN',?)",slot,clinic,UUID.fromString(doctor),start,start.plusHours(1),managerA);
  reportDb.update("INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,reference_price_snapshot,start_at,end_at,status,rescheduled_from_id,created_at) VALUES (?,?,?,?,?,?,'示例洁牙',100,?,?,?,?,?)",id,slot,clinic,UUID.fromString(doctor),reportPatient,service,start,start.plusHours(1),status,previous,start.minusDays(1));
  reportDb.update("INSERT INTO appointment_event(id,appointment_id,event_type,to_status,occurred_at,actor_id) VALUES (?,?,'CREATED','BOOKED',?,?)",UUID.randomUUID(),id,start.minusDays(1),reportUser);return id;
 }
 protected String query(String clinics,int quarter){return "?clinicIds="+clinics+"&year=2026&quarter="+quarter;}
}
