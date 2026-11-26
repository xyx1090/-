package cn.edu.dental.story;
import cn.edu.dental.support.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US6WorkflowIT extends ReportTestSupport {
 @Test void cancellationDenominatorIncludesOldReschedulesAndTotalsUseCounts()throws Exception{
  var a=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200).get("summary");
  assertEquals(100,a.get("appointmentCount").asInt());assertEquals(10,a.get("patientCancellationCount").asInt());assertEquals(5,a.get("clinicCancellationCount").asInt());assertEquals(15,a.get("rescheduleCount").asInt());assertEquals("10.00",a.get("cancellationRate").asText());assertEquals(2,a.get("arrivalCount").asInt());
  var all=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1)+"&clinicIds="+clinicB,null,adminToken,200).get("summary");assertEquals(115,all.get("appointmentCount").asInt());assertEquals("8.70",all.get("cancellationRate").asText());
 }
 @Test void financialQuarterUsesActualTimesAndZeroDenominatorIsNull()throws Exception{
  var q1=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200).get("summary");assertEquals("1000.00",q1.get("netReceivedAmount").asText());
  var q2=success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,2),null,managerToken,200).get("summary");assertEquals(0,q2.get("appointmentCount").asInt());assertTrue(q2.get("cancellationRate").isNull());assertEquals("-100.00",q2.get("netReceivedAmount").asText());
 }
}
