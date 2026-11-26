package cn.edu.dental.contract;
import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class US4ContractIT extends ClinicalTestSupport {
 @Test void allClinicalOperationsUseAuthorizedContractProjections()throws Exception{
  var t=addTreatment("CONFIRMED");String tid=t.get("id").asText();
  var revised=new HashMap<String,Object>(treatment("CONFIRMED"));revised.put("reason","修正课程示例记录");revised.put("expectedVersion",1);revised.put("quantity",2);
  success("/treatments/{treatmentId}/revisions","POST","/treatments/"+tid+"/revisions",revised,doctorToken,201);
  success("/treatments/{treatmentId}/revisions","GET","/treatments/"+tid+"/revisions",null,patientToken,200);
  success("/encounters","GET","/encounters?scope=SELF",null,patientToken,200);success("/encounters","GET","/encounters?scope=STAFF",null,doctorToken,200);
  success("/encounters/{encounterId}/billable-treatments","GET","/encounters/"+encounterId+"/billable-treatments",null,managerToken,200);
  var completed=complete("TREATMENT");
  success("/encounters/{encounterId}/revisions","POST","/encounters/"+encounterId+"/revisions",Map.of("result",Map.of("resultType","TREATMENT","clinicalSummary","课程修订摘要"),"reason","补充课程记录","expectedVersion",completed.get("version").asLong()),doctorToken,201);
  success("/encounters/{encounterId}/revisions","GET","/encounters/"+encounterId+"/revisions",null,patientToken,200);
 }
 @Test void toothTimeReasonAndAccessValidationRejectInvalidWrites()throws Exception{
  for(var teeth:List.of(List.of(),List.of("16","16"),List.of(" "))){var body=new HashMap<String,Object>(treatment("CONFIRMED"));body.put("toothPositions",teeth);assertEquals(422,call("POST","/encounters/"+encounterId+"/treatments",body,doctorToken,key()).status());}
  assertEquals(404,call("GET","/encounters/"+encounterId,null,managerToken,null).status());
  assertEquals(404,call("GET","/encounters/"+encounterId,null,adminToken,null).status());
  assertEquals(404,call("GET","/encounters/"+encounterId,null,otherToken,null).status());
  assertTrue(Set.of(403,404).contains(call("POST","/encounters/"+encounterId+"/treatments",treatment("CONFIRMED"),patientToken,key()).status()));
  assertEquals(0,runtimeDatabase().queryForObject("SELECT count(*) FROM treatment",Integer.class));
 }
}

