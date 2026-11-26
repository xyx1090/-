package cn.edu.dental.security;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AuthorizationMatrixIT extends ReportTestSupport {
 private void rejected(String method,String path,Object body,String token,int...allowed)throws Exception{
  var result=call(method,path,body,token,method.equals("GET")?null:UUID.randomUUID().toString());
  assertTrue(Arrays.stream(allowed).anyMatch(s->s==result.status()),method+" "+path+" returned "+result.status());
  for(String secret:List.of("13900000999","报表虚构患者","仅医生可见","不应导出"))assertFalse(result.body().contains(secret));
 }
 @Test void matrixOfTwentyFourCrossRoleObjectScopeAndInjectionDenials()throws Exception{
  String outsider=sessions.issue(fixtureUser(reportDb)).accessToken();
  String appointment=reportDb.queryForObject("SELECT appointment_id::text FROM encounter WHERE id=?",String.class,reportEncounter);
  String clinical="/encounters/"+reportEncounter,invoice="/invoices/"+reportInvoice;
  rejected("GET",clinical,null,null,401); // 01 no session
  rejected("GET",clinical,null,outsider,404); // 02 other patient
  rejected("GET",clinical,null,managerToken,403,404); // 03 manager narrative
  rejected("GET",clinical,null,adminToken,403,404); // 04 chain administrator narrative
  rejected("GET",clinical+"/revisions",null,managerToken,403,404); // 05 narrative history
  rejected("GET","/treatments/"+reportTreatment+"/revisions",null,managerToken,403,404); // 06 treatment history
  rejected("GET",invoice,null,outsider,404); // 07 other patient invoice
  rejected("GET",invoice,null,adminToken,403,404); // 08 chain invoice
  rejected("GET",invoice,null,doctorToken,403,404); // 09 doctor invoice
  rejected("GET",invoice,null,managerBToken,404); // 10 other clinic invoice
  rejected("GET","/appointments/"+appointment,null,outsider,404); // 11 guess appointment
  rejected("GET","/appointments/"+appointment+"/patient-summary",null,managerBToken,404); // 12 contact identity
  rejected("GET","/appointments/"+appointment+"/contacts",null,managerBToken,404); // 13 contact history
  rejected("GET","/reports/quarterly"+query(clinicA,1),null,outsider,403); // 14 patient report
  rejected("GET","/reports/quarterly"+query(clinicA,1),null,doctorToken,403); // 15 doctor report
  rejected("GET","/reports/quarterly"+query(clinicA,1)+"&clinicIds="+clinicB,null,managerToken,403); // 16 mixed scope
  rejected("POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA,clinicB),"year",2026,"quarter",1),managerToken,403); // 17 mixed export
  rejected("POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA),"year",2026,"quarter",1,"includePatients",true),adminToken,422); // 18 injected private projection
  rejected("GET","/audit-events",null,outsider,403); // 19 patient audit
  rejected("GET","/audit-events",null,doctorToken,403); // 20 doctor audit
  rejected("GET","/audit-events?clinicId="+clinicB,null,managerToken,404); // 21 other clinic audit
  rejected("GET","/audit-events?entityId=%27%20OR%201%3D1",null,adminToken,422); // 22 malformed entity
  rejected("GET","/audit-events?size=101",null,adminToken,422); // 23 bounded pagination
  rejected("GET","/encounters/"+UUID.randomUUID(),null,reportPatientToken,404); // 24 unknown clinical object
  assertEquals(0,reportDb.queryForObject("SELECT count(*) FROM export_record",Integer.class));
 }
 @Test void auditContractScopesAndExportWhitelistContainNoPrivateValues()throws Exception{
  var manager=success("/audit-events","GET","/audit-events?size=100",null,managerToken,200);
  for(var row:manager.get("items"))assertEquals(clinicA,row.get("clinicId").asText());
  var admin=success("/audit-events","GET","/audit-events?size=100",null,adminToken,200);
  assertTrue(admin.get("total").asLong()>manager.get("total").asLong());
  var export=success("/reports/quarterly/exports","POST","/reports/quarterly/exports",Map.of("clinicIds",List.of(clinicA),"year",2026,"quarter",1),managerToken,201);
  String audited=success("/audit-events","GET","/audit-events?size=100",null,adminToken,200).toString();
  for(String privateValue:List.of("13900000999","报表虚构患者","仅医生可见","不应导出","clinicalSummary","resultNote","accessToken")){assertFalse(audited.contains(privateValue));assertFalse(export.toString().contains(privateValue));}
  assertTrue(reportDb.queryForObject("SELECT count(*) FROM audit_event WHERE action='AUDIT_QUERIED'",Integer.class)>=3);
 }
 @Test void revokedGrantRejectsOldSessionSuccessfulReplayAndRecoveryLookup()throws Exception{
  String key=UUID.randomUUID().toString(),path="/clinics/"+clinicA+"/services";
  var body=Map.of("name","撤权回放样例","description","虚构服务","referencePrice","1.00","toothRequired",false,"enabled",true);
  assertEquals(201,call("POST",path,body,managerToken,key).status());
  assertEquals(200,call("POST","/role-grants/"+managerGrant+"/revoke",Map.of("reason","权限矩阵撤权"),adminToken,UUID.randomUUID().toString()).status());
  rejected("GET","/audit-events",null,managerToken,403);
  var replay=call("POST",path,body,managerToken,key);assertTrue(replay.status()==403||replay.status()==404);
  String scope=java.net.URLEncoder.encode("service:create:"+clinicA,java.nio.charset.StandardCharsets.UTF_8);
  rejected("GET","/operations/"+key+"?scope="+scope,null,managerToken,403,404);
  assertEquals(1,reportDb.queryForObject("SELECT count(*) FROM service_item WHERE name='撤权回放样例'",Integer.class));
 }
}
