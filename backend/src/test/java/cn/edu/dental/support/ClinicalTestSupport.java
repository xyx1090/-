package cn.edu.dental.support;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import tools.jackson.databind.JsonNode;
public abstract class ClinicalTestSupport extends FollowupTestSupport {
 protected String appointmentId,encounterId,actualService;
 @BeforeEach void prepareClinical()throws Exception{
  appointmentId=book().get("id").asText();
  action(appointmentId,"check-in",Map.of("occurredAt",now(),"expectedVersion",1),managerToken,200);
  encounterId=success("/appointments/{appointmentId}/encounter","POST","/appointments/"+appointmentId+"/encounter",Map.of("occurredAt",OffsetDateTime.now(ZoneOffset.UTC).toString(),"expectedVersion",2),doctorToken,201).get("id").asText();
  actualService=success("/clinics/{clinicId}/services","POST","/clinics/"+clinicA+"/services",Map.of("name","虚构补牙项目","description","仅用于课程","referencePrice","200.00","toothRequired",true,"enabled",true),managerToken,201).get("id").asText();
 }
 protected Map<String,Object> treatment(String status){return Map.of("serviceId",actualService,"toothPositions",List.of("16"),"quantity",1,"performedAt",OffsetDateTime.now(ZoneOffset.UTC).toString(),"resultNote","课程虚构处理结果","status",status);}
 protected JsonNode addTreatment(String status)throws Exception{return success("/encounters/{encounterId}/treatments","POST","/encounters/"+encounterId+"/treatments",treatment(status),doctorToken,201);}
 protected JsonNode encounter()throws Exception{return success("/encounters/{encounterId}","GET","/encounters/"+encounterId,null,doctorToken,200);}
 protected JsonNode complete(String type)throws Exception{
  var sample=json.readTree(getClass().getResourceAsStream("/fixtures/us4.json"));
  return success("/encounters/{encounterId}/complete","POST","/encounters/"+encounterId+"/complete",Map.of("result",Map.of("resultType",type,"clinicalSummary",sample.get("clinicalSummary").asText()),"completedAt",OffsetDateTime.now(ZoneOffset.UTC).toString(),"expectedVersion",encounter().get("version").asLong()),doctorToken,200);
 }
}
