package cn.edu.dental.reporting;
import cn.edu.dental.support.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
class QuarterReconciliationIT extends ReportTestSupport {
 @Autowired QuarterReportService reports;
 @Autowired PlatformTransactionManager transactions;
 @Test void independentlyPreparedExpectedValuesMatchBothQuartersAndExport()throws Exception{
  var expected=json.readTree(getClass().getResourceAsStream("/fixtures/quarter-expected.json"));
  for(int quarter:List.of(1,2)){
   var actual=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,quarter),null,managerToken,200).get("summary");var target=expected.get(quarter==1?"clinicA":"quarter2");
   for(var entry:target.properties()){if(entry.getKey().equals("treatmentQuantity"))assertEquals(entry.getValue().asLong(),actual.get("treatments").get(0).get("quantity").asLong());else assertEquals(entry.getValue(),actual.get(entry.getKey()),entry.getKey());}
  }
  var exported=success("/reports/quarterly/exports","POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA,clinicB),"year",2026,"quarter",1),adminToken,201);
  assertEquals(117,exported.get("rowCount").asInt());assertEquals(exported.get("rowCount").asInt(),exported.get("details").size());
  var content=new LinkedHashMap<String,Object>();content.put("report",exported.get("report"));content.put("details",exported.get("details"));
  String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(content).getBytes(StandardCharsets.UTF_8)));
  assertEquals(digest,exported.get("contentHash").asText());
  assertEquals(digest,reportDb.queryForObject("SELECT content_hash FROM export_record WHERE id=?",String.class,UUID.fromString(exported.get("exportId").asText())).trim());
 }
 @Test void financialCorrectionAndCurrentTreatmentRevisionRecomputeFacts()throws Exception{
  var reason=new LinkedHashMap<String,Object>();reason.put("type","REFUND");reason.put("originalId",reportRefund.toString());reason.put("replacement",null);
  success("/financial-corrections","POST","/financial-corrections",Map.of("reason","核实为虚构误退费登记","invoiceVersions",List.of(Map.of("invoiceId",reportInvoice.toString(),"expectedVersion",3)),"changes",List.of(reason)),managerToken,201);
  assertEquals("0.00",success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,2),null,managerToken,200).get("summary").get("netReceivedAmount").asText());
  var performed=reportDb.queryForObject("SELECT performed_at FROM treatment_revision WHERE id=?",OffsetDateTime.class,reportRevision);
  success("/treatments/{treatmentId}/revisions","POST","/treatments/"+reportTreatment+"/revisions",Map.of("serviceId",serviceA,"toothPositions",List.of(),"quantity",3,"performedAt",performed.toString(),"resultNote","仅医生可见新修订","status","CONFIRMED","reason","核实实际数量","expectedVersion",1),doctorToken,201);
  var report=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200).get("summary");assertEquals(3,report.get("treatments").get(0).get("quantity").asInt());assertEquals("1000.00",report.get("receivedAmount").asText());
 }
 @Test void plannedStartAndBeijingBoundaryAssignAppointmentsExactlyOnce()throws Exception{
  new TransactionTemplate(transactions).executeWithoutResult(tx->{historicalAppointment(UUID.fromString(clinicA),UUID.fromString(serviceA),OffsetDateTime.parse("2026-03-31T23:30:00+08:00"),"BOOKED",null);historicalAppointment(UUID.fromString(clinicA),UUID.fromString(serviceA),OffsetDateTime.parse("2026-04-01T00:30:00+08:00"),"BOOKED",null);});
  var q1=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200);
  var q2=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,2),null,managerToken,200);
  assertEquals(101,q1.get("summary").get("appointmentCount").asInt());assertEquals(1,q2.get("summary").get("appointmentCount").asInt());
  assertEquals(OffsetDateTime.parse("2026-04-01T00:00:00+08:00").toInstant(),OffsetDateTime.parse(q1.get("periodEndExclusive").asText()).toInstant());
 }
 @Test void exportAndSuccessAuditRollbackTogether(){
  assertThrows(IllegalStateException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{reports.export(admin,new ReportModels.ExportRequest(List.of(clinicA),2026,1),UUID.randomUUID());throw new IllegalStateException("injected before commit");}));
  assertEquals(0,reportDb.queryForObject("SELECT count(*) FROM export_record",Integer.class));assertEquals(0,reportDb.queryForObject("SELECT count(*) FROM audit_event WHERE action='QUARTER_EXPORTED'",Integer.class));
 }
 @Test void exportSummaryAndDetailsKeepOneSnapshotWhileAnotherTransactionChangesFacts()throws Exception{
  UUID appointment=reportDb.queryForObject("SELECT id FROM appointment WHERE status='PATIENT_CANCELLED' ORDER BY id LIMIT 1",UUID.class);
  try(var connection=Objects.requireNonNull(reportDb.getDataSource()).getConnection();var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
   connection.setAutoCommit(false);var writer=new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection,true));writer.execute("LOCK TABLE treatment IN ACCESS EXCLUSIVE MODE");
   var exported=pool.submit(()->call("POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA),"year",2026,"quarter",1),adminToken,UUID.randomUUID().toString()));
   boolean waiting=false;long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
   while(System.nanoTime()<deadline){if(reportDb.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND usename=current_user AND wait_event_type='Lock'",Integer.class)>0){waiting=true;break;}Thread.sleep(10);}
   writer.update("UPDATE appointment SET status='CLINIC_CANCELLED',version=version+1 WHERE id=?",appointment);connection.commit();assertTrue(waiting,"export must have taken its snapshot before the writer committed");
   var response=exported.get(10,java.util.concurrent.TimeUnit.SECONDS);assertEquals(201,response.status());assertEquals(10,response.data().get("report").get("summary").get("patientCancellationCount").asInt());
   long cancelled=0;for(var row:response.data().get("details"))if(row.get("kind").asText().equals("APPOINTMENT") && row.get("status").asText().equals("PATIENT_CANCELLED"))cancelled++;assertEquals(10,cancelled);
   assertEquals(9,success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200).get("summary").get("patientCancellationCount").asInt());
  }
 }
}
