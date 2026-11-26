package cn.edu.dental.support;

import cn.edu.dental.identity.SessionService;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class CatalogTestSupport extends NativePostgresTestSupport {
    @Value("${local.server.port}") protected int port;
    @Autowired protected SessionService sessions;
    protected final ObjectMapper json=JsonMapper.builder().build();
    private final HttpClient http=HttpClient.newHttpClient();
    protected UUID admin,managerA,managerB,doctorUser;
    protected String adminToken,managerToken,managerBToken,clinicA,clinicB,doctor,serviceA,serviceB,managerGrant;
    protected record Reply(int status,String body) { public JsonNode data() { return JsonMapper.builder().build().readTree(body); } }
    @BeforeEach protected void prepareCatalog() throws Exception {
        resetFixtures();
        var db=runtimeDatabase();admin=fixtureUser(db);managerA=fixtureUser(db);managerB=fixtureUser(db);doctorUser=fixtureUser(db);
        db.update("INSERT INTO role_grant(id,user_id,role,clinic_id,granted_by) VALUES (?,?,'CHAIN_ADMIN',NULL,?)",UUID.randomUUID(),admin,admin);
        adminToken=sessions.issue(admin).accessToken();managerToken=sessions.issue(managerA).accessToken();managerBToken=sessions.issue(managerB).accessToken();
        var fixture=json.readTree(getClass().getResourceAsStream("/fixtures/us1.json"));
        clinicA=success("/clinics","POST","/clinics",fixture.get("clinics").get(0),adminToken,201).get("id").asText();
        clinicB=success("/clinics","POST","/clinics",fixture.get("clinics").get(1),adminToken,201).get("id").asText();
        managerGrant=grant(managerA,"CLINIC_MANAGER",clinicA).get("id").asText();grant(managerB,"CLINIC_MANAGER",clinicB);
        grant(doctorUser,"DOCTOR",clinicA);grant(doctorUser,"DOCTOR",clinicB);
        doctor=success("/doctors","POST","/doctors",Map.of("userId",doctorUser.toString(),"displayName","示例医生","title","医师","enabled",true),adminToken,201).get("id").asText();
        serviceA=success("/clinics/{clinicId}/services","POST","/clinics/"+clinicA+"/services",fixture.get("service"),managerToken,201).get("id").asText();
        serviceB=success("/clinics/{clinicId}/services","POST","/clinics/"+clinicB+"/services",fixture.get("service"),managerBToken,201).get("id").asText();
    }
    protected JsonNode grant(UUID user,String role,String clinic) throws Exception {
        var body=new LinkedHashMap<String,Object>();body.put("userId",user.toString());body.put("role",role);body.put("clinicId",clinic);
        return success("/role-grants","POST","/role-grants",body,adminToken,201);
    }
    protected Reply call(String method,String path,Object body,String token,String key) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(10)).header("Content-Type","application/json");
        if(token!=null)request.header("Authorization","Bearer "+token);
        if(key!=null)request.header("Idempotency-Key",key);
        var response=http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(),response.body());
    }
    protected JsonNode success(String contract,String method,String path,Object body,String token,int status) throws Exception {
        var reply=call(method,path,body,token,"GET".equals(method)?null:UUID.randomUUID().toString());
        assertEquals(status,reply.status(),"endpoint "+method+" "+contract);
        OpenApiContractSupport.response(contract,method.toLowerCase(),status,reply.body());return reply.data();
    }
    protected Map<String,Object> slot(String start,String end) { return Map.of("doctorId",doctor,"startAt",start,"endAt",end); }
    protected String tomorrow(int hour) { return LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(2).atTime(hour,0).atOffset(ZoneOffset.ofHours(8)).toString(); }
    protected String queryTime(String time) { return URLEncoder.encode(time,java.nio.charset.StandardCharsets.UTF_8); }
}
