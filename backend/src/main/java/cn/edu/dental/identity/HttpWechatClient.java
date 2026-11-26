package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public final class HttpWechatClient implements WechatClient {
    private final String appId, secret;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    public HttpWechatClient(Environment env, ObjectMapper json) {
        this.appId=env.getProperty("dental.wechat.app-id","");
        this.secret=env.getProperty("dental.wechat.app-secret",""); this.json=json;
    }
    @Override public Identity exchange(String code) {
        code=ApiValidation.text(code,1,256);
        if(appId.isBlank() || secret.isBlank()) throw unavailable();
        // Never log this URI, the response, or exception messages containing the request URI.
        URI uri=URI.create("https://api.weixin.qq.com/sns/jscode2session?appid="+encode(appId)+"&secret="+encode(secret)+"&js_code="+encode(code)+"&grant_type=authorization_code");
        try {
            var response=http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
            try(var input=response.body()) {
                if(response.statusCode()!=200) throw unavailable();
                byte[] body=input.readNBytes(16385);
                if(body.length>16384) throw unavailable();
                var data=json.readTree(body);
                if(data==null || !data.isObject()) throw unavailable();
                int error=data.path("errcode").asInt(0);
                if(error==45011) throw new ApiException(429,"RATE_LIMITED","登录请求过于频繁，请稍后重试");
                if(error==-1) throw unavailable();
                if(error!=0) throw new ApiException(401,"WECHAT_LOGIN_FAILED","微信登录凭证无效，请重新登录");
                String openid=data.path("openid").asText("");
                if(openid.isBlank() || openid.length()>200 || data.path("session_key").asText("").isBlank()) throw unavailable();
                return new Identity(appId,openid);
            }
        } catch(ApiException e) { throw e; }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw unavailable(); }
        catch(Exception e) { throw unavailable(); }
    }
    private static String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
    private static ApiException unavailable() { return new ApiException(503,"TEMPORARILY_UNAVAILABLE","微信登录暂时不可用，请稍后重试"); }
}
