package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile({"dev","test"})
@ConditionalOnProperty(name="dental.dev-auth-enabled",havingValue="true")
public class DevSessionController {
    public record DemoRequest(String identity) {}
    private final SessionService sessions;
    private final AccessScope scope;
    public DevSessionController(SessionService sessions,AccessScope scope) { this.sessions=sessions;this.scope=scope; }
    @PostMapping("/api/v1/dev/session") IdentityController.LoginResult login(@RequestBody DemoRequest request,HttpServletRequest http) {
        if(!Set.of("127.0.0.1","::1","0:0:0:0:0:0:0:1").contains(http.getRemoteAddr())) throw ApiException.forbidden();
        if(request.identity()==null || !request.identity().matches("[A-Za-z0-9_-]{1,80}")) throw ApiException.invalid("演示身份格式不正确");
        var token=sessions.login("local-demo",request.identity());
        return new IdentityController.LoginResult(token.accessToken(),"Bearer",token.expiresAt(),scope.current(token.userId()));
    }
}
