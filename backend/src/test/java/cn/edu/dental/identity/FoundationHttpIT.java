package cn.edu.dental.identity;

import cn.edu.dental.shared.ApiException;
import cn.edu.dental.support.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(FoundationHttpIT.TestLogin.class)
class FoundationHttpIT extends NativePostgresTestSupport {
    @Value("${local.server.port}") int port;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    @TestConfiguration static class TestLogin {
        @Bean @Primary WechatClient testWechat() {
            return code -> {
                if(code.equals("fixture-unavailable")) throw new org.springframework.dao.DataAccessResourceFailureException("synthetic database failure, not for client");
                if(!code.startsWith("fixture-")) throw new ApiException(401,"WECHAT_LOGIN_FAILED","登录凭证无效");
                return new WechatClient.Identity("test-http",code);
            };
        }
    }
    private HttpResponse<String> call(String method,String path,String body,String token) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/v1"+path)).timeout(Duration.ofSeconds(8));
        if(token!=null) b.header("Authorization","Bearer "+token);
        b.header("Content-Type","application/json");
        return http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void healthAndUnauthenticatedContract() throws Exception {
        var health=call("GET","/health",null,null);
        assertEquals(200,health.statusCode());OpenApiContractSupport.response("/health","get",200,health.body());
        var denied=call("GET","/me",null,null);
        assertEquals(401,denied.statusCode());OpenApiContractSupport.response("/me","get",401,denied.body());
        assertEquals("no-store",denied.headers().firstValue("Cache-Control").orElseThrow());
    }
    @Test void loginMeLookupAndLogout() throws Exception {
        var login=call("POST","/auth/wechat/login","{\"code\":\"fixture-"+UUID.randomUUID()+"\"}",null);
        assertEquals(200,login.statusCode());OpenApiContractSupport.response("/auth/wechat/login","post",200,login.body());
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM audit_event WHERE request_id=? AND action='SESSION_CREATED'",Integer.class,UUID.fromString(login.headers().firstValue("X-Request-Id").orElseThrow())));
        String token=JsonMapper.builder().build().readTree(login.body()).get("accessToken").asText();
        var me=call("GET","/me",null,token);
        assertEquals(200,me.statusCode());OpenApiContractSupport.response("/me","get",200,me.body());
        assertFalse(me.body().contains("openid"));assertFalse(me.body().contains("session_key"));
        String key=UUID.randomUUID().toString();
        var lookup=call("GET","/operations/"+key+"?scope=test",null,token);
        assertEquals(200,lookup.statusCode());OpenApiContractSupport.response("/operations/{operationKey}","get",200,lookup.body());
        assertTrue(lookup.body().contains("UNKNOWN"));
        var logout=call("DELETE","/auth/session",null,token);
        assertEquals(204,logout.statusCode());assertTrue(logout.body().isEmpty());
        assertEquals(401,call("GET","/me",null,token).statusCode());
    }
    @Test void invalidCodeAndClientIdentityCannotCreateUser() throws Exception {
        var db=runtimeDatabase();int before=db.queryForObject("SELECT count(*) FROM app_user WHERE wechat_app_id='test-http'",Integer.class);
        var invalid=call("POST","/auth/wechat/login","{\"code\":\"invalid\"}",null);
        assertEquals(401,invalid.statusCode());OpenApiContractSupport.response("/auth/wechat/login","post",401,invalid.body());
        var forged=call("POST","/auth/wechat/login","{\"code\":\"fixture-forged\",\"openid\":\"chosen-by-client\"}",null);
        assertEquals(422,forged.statusCode());
        assertEquals(before,db.queryForObject("SELECT count(*) FROM app_user WHERE wechat_app_id='test-http'",Integer.class));
        assertEquals(401,call("POST","/dev/session","{}",null).statusCode());
    }
    @Test void infrastructureErrorsDoNotLeakInternalDetails() throws Exception {
        var response=call("POST","/auth/wechat/login","{\"code\":\"fixture-unavailable\"}",null);
        assertEquals(503,response.statusCode());
        OpenApiContractSupport.response("/auth/wechat/login","post",503,response.body());
        assertFalse(response.body().contains("synthetic"));
        assertFalse(response.body().contains("Exception"));
    }
}
