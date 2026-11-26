package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import java.time.OffsetDateTime;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class IdentityController {
    public record LoginRequest(String code) {}
    public record LoginResult(String accessToken,String tokenType,OffsetDateTime expiresAt,AccessScope.Me me) {
        @Override public String toString() { return "LoginResult[redacted]"; }
    }
    private final WechatClient wechat;
    private final SessionService sessions;
    private final AccessScope scope;
    private final IdempotencyExecutor operations;
    public IdentityController(WechatClient wechat,SessionService sessions,AccessScope scope,IdempotencyExecutor operations) {
        this.wechat=wechat;this.sessions=sessions;this.scope=scope;this.operations=operations;
    }
    @PostMapping("/auth/wechat/login") LoginResult login(@RequestBody LoginRequest request) {
        var identity=wechat.exchange(ApiValidation.text(request.code(),1,256));
        var token=sessions.login(identity.appId(),identity.openid());
        return new LoginResult(token.accessToken(),"Bearer",token.expiresAt(),scope.current(token.userId()));
    }
    @GetMapping("/me") AccessScope.Me me(HttpServletRequest request) { return scope.current(actor(request).userId()); }
    @DeleteMapping("/auth/session") ResponseEntity<Void> logout(HttpServletRequest request) {
        sessions.revoke(actor(request));return ResponseEntity.noContent().build();
    }
    @GetMapping("/operations/{operationKey}") IdempotencyExecutor.Lookup lookup(HttpServletRequest request,@PathVariable String operationKey,@RequestParam String scope) {
        return operations.lookup(actor(request).userId(),ApiValidation.text(scope,1,300),ApiValidation.uuid(operationKey));
    }
    public static SessionService.Actor actor(HttpServletRequest request) {
        var actor=(SessionService.Actor)request.getAttribute(ErrorResponses.ACTOR);
        if(actor==null) throw ApiException.unauthorized();return actor;
    }
}
