package cn.edu.dental.reporting;
import java.math.*;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import static cn.edu.dental.reporting.ReportModels.*;
@Repository
public class QuarterReportRepository {
 private final JdbcTemplate jdbc;
 public QuarterReportRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public JdbcTemplate jdbc(){return jdbc;}
 private String ids(List<UUID> clinics){return "{"+String.join(",",clinics.stream().map(UUID::toString).toList())+"}";}
 private Object[] args(List<UUID> clinics,Period period){return new Object[]{ids(clinics),period.start(),period.end()};}
 private String range(String clinic,String time){return clinic+"=ANY(?::uuid[]) AND "+time+">=? AND "+time+"<?";}
 public Map<String,Object> summary(List<UUID> clinics,Period period){
  var values=jdbc.queryForMap("SELECT count(*) AS total,count(*) FILTER(WHERE status='PATIENT_CANCELLED') AS patient,count(*) FILTER(WHERE status='CLINIC_CANCELLED') AS clinic,count(*) FILTER(WHERE status='RESCHEDULED') AS moved,count(*) FILTER(WHERE status='NO_SHOW') AS absent,count(*) FILTER(WHERE EXISTS(SELECT 1 FROM appointment_event event WHERE event.appointment_id=a.id AND event.event_type='CHECKED_IN' AND event.valid)) AS arrived FROM appointment a WHERE "+range("a.clinic_id","a.start_at"),args(clinics,period));
  long total=((Number)values.get("total")).longValue(),cancelled=((Number)values.get("patient")).longValue();
  String rate=total==0?null:BigDecimal.valueOf(cancelled).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total),2,RoundingMode.HALF_UP).toPlainString();
  var reasons=jdbc.query("SELECT CASE a.status WHEN 'PATIENT_CANCELLED' THEN 'PATIENT' ELSE 'CLINIC' END AS type,coalesce(reason.reason_code,'OTHER') AS code,count(*) AS number FROM appointment a LEFT JOIN LATERAL(SELECT reason_code FROM appointment_event ev WHERE ev.appointment_id=a.id AND ev.valid AND ev.event_type=a.status ORDER BY ev.recorded_at DESC,ev.id DESC LIMIT 1) reason ON true WHERE "+range("a.clinic_id","a.start_at")+" AND a.status IN ('PATIENT_CANCELLED','CLINIC_CANCELLED') GROUP BY a.status,coalesce(reason.reason_code,'OTHER') ORDER BY a.status,code",(r,n)->object("type",r.getString("type"),"reasonCode",r.getString("code"),"count",r.getLong("number")),args(clinics,period));
  var treatments=jdbc.query("SELECT r.service_id,r.service_name_snapshot,sum(r.quantity) AS quantity FROM treatment t JOIN treatment_revision r ON r.id=t.current_revision_id JOIN encounter e ON e.id=t.encounter_id WHERE r.status='CONFIRMED' AND "+range("e.clinic_id","r.performed_at")+" GROUP BY r.service_id,r.service_name_snapshot ORDER BY r.service_id,r.service_name_snapshot",(r,n)->object("serviceId",r.getObject("service_id",UUID.class),"serviceName",r.getString("service_name_snapshot"),"quantity",r.getLong("quantity")),args(clinics,period));
  BigDecimal paid=money("receipt",clinics,period),returned=money("refund",clinics,period);
  return object("appointmentCount",total,"patientCancellationCount",cancelled,"clinicCancellationCount",values.get("clinic"),"rescheduleCount",values.get("moved"),"noShowCount",values.get("absent"),"arrivalCount",values.get("arrived"),"cancellationRate",rate,"receivedAmount",paid.toPlainString(),"refundedAmount",returned.toPlainString(),"netReceivedAmount",paid.subtract(returned).toPlainString(),"reasons",reasons,"treatments",treatments);
 }
 private BigDecimal money(String table,List<UUID> clinics,Period period){return jdbc.queryForObject("SELECT coalesce(sum(amount),0) FROM "+table+" WHERE valid AND "+range("clinic_id","occurred_at"),BigDecimal.class,args(clinics,period)).setScale(2);}
 private record DetailQuery(String select,String from,String condition){}
 private DetailQuery query(String kind){return switch(kind){
  case "APPOINTMENT"->new DetailQuery("a.id AS record_id,a.clinic_id,a.start_at AS actual,a.status,a.id AS appointment_id,(SELECT ev.reason_code FROM appointment_event ev WHERE ev.appointment_id=a.id AND ev.valid AND ev.event_type=a.status ORDER BY ev.recorded_at DESC,ev.id DESC LIMIT 1) AS reason_code","appointment a",range("a.clinic_id","a.start_at"));
  case "TREATMENT"->new DetailQuery("r.id AS record_id,e.clinic_id,r.performed_at AS actual,r.status,e.appointment_id,r.service_id,r.quantity","treatment t JOIN treatment_revision r ON r.id=t.current_revision_id JOIN encounter e ON e.id=t.encounter_id","r.status='CONFIRMED' AND "+range("e.clinic_id","r.performed_at"));
  case "RECEIPT"->new DetailQuery("id AS record_id,clinic_id,occurred_at AS actual,'VALID' AS status,invoice_id,amount","receipt","valid AND "+range("clinic_id","occurred_at"));
  case "REFUND"->new DetailQuery("id AS record_id,clinic_id,occurred_at AS actual,'VALID' AS status,invoice_id,receipt_id,amount","refund","valid AND "+range("clinic_id","occurred_at"));
  default->throw cn.edu.dental.shared.ApiException.invalid("指标明细类型不正确");};}
 private RowMapper<Map<String,Object>> mapper(String kind){return (r,n)->{
  var row=object("kind",kind,"recordId",r.getObject("record_id",UUID.class),"clinicId",r.getObject("clinic_id",UUID.class),"occurredAt",r.getObject("actual",OffsetDateTime.class),"status",r.getString("status"));
  if(kind.equals("APPOINTMENT")){row.put("appointmentId",r.getObject("appointment_id",UUID.class));if(r.getString("reason_code")!=null)row.put("reasonCode",r.getString("reason_code"));}
  else if(kind.equals("TREATMENT"))row.putAll(object("appointmentId",r.getObject("appointment_id",UUID.class),"serviceId",r.getObject("service_id",UUID.class),"quantity",r.getLong("quantity")));
  else {row.putAll(object("invoiceId",r.getObject("invoice_id",UUID.class),"amount",r.getBigDecimal("amount").toPlainString()));if(kind.equals("REFUND"))row.put("relatedReceiptId",r.getObject("receipt_id",UUID.class));}return row;
 };}
 public List<Map<String,Object>> details(List<UUID> clinics,Period period,String kind,Integer page,Integer size){var q=query(kind);var params=new ArrayList<>(Arrays.asList(args(clinics,period)));String pagination="";if(page!=null){pagination=" LIMIT ? OFFSET ?";params.add(size);params.add((long)page*size);}return jdbc.query("SELECT "+q.select()+" FROM "+q.from()+" WHERE "+q.condition()+" ORDER BY actual,record_id"+pagination,mapper(kind),params.toArray());}
 public long count(List<UUID> clinics,Period period,String kind){var q=query(kind);return jdbc.queryForObject("SELECT count(*) FROM "+q.from()+" WHERE "+q.condition(),Long.class,args(clinics,period));}
}
