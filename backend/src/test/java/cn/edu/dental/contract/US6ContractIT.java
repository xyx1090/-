package cn.edu.dental.contract;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US6ContractIT extends ReportTestSupport {
 @Test void allReportingOperationsFollowWhitelistedContracts()throws Exception{
  success("/reports/quarterly","GET","/reports/quarterly"+query(clinicA,1),null,managerToken,200);
  for(String kind:List.of("APPOINTMENT","TREATMENT","RECEIPT","REFUND"))success("/reports/quarterly/details","GET","/reports/quarterly/details"+query(clinicA,1)+"&kind="+kind,null,managerToken,200);
  var result=success("/reports/quarterly/exports","POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA,clinicB),"year",2026,"quarter",1),adminToken,201);
  for(String forbidden:List.of("13900000999","报表虚构患者","不应导出","仅医生可见","clinicalSummary","resultNote","mobile","wechatOpenid"))assertFalse(result.toString().contains(forbidden));
 }
 @Test void scopeCannotSilentlyDropUnauthorizedClinics()throws Exception{
  assertEquals(403,call("GET","/reports/quarterly"+query(clinicA,1)+"&clinicIds="+clinicB,null,managerToken,null).status());
  for(String token:List.of(doctorToken,reportPatientToken))assertEquals(403,call("GET","/reports/quarterly"+query(clinicA,1),null,token,null).status());
  assertEquals(422,call("GET","/reports/quarterly"+query(clinicA,0),null,adminToken,null).status());
  assertEquals(422,call("GET","/reports/quarterly"+query(clinicA,1)+"&clinicIds="+clinicA,null,adminToken,null).status());
 }
}
