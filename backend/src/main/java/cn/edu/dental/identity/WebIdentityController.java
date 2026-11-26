package cn.edu.dental.identity;

import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ErrorResponses;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class WebIdentityController {
    static final String COOKIE = "dental_web_session";
    static final String HEADER = "X-Dental-Web";

    public record Login(String username, String password) {
        @Override public String toString() { return "WebLogin[redacted]"; }
    }
    @JsonIgnoreProperties("code")
    public record Registration(String username, String password, String name, String mobile) {
        @Override public String toString() { return "WebRegistration[redacted]"; }
    }
    public record Status(AccessScope.Me me, WebAccounts.StaffIdentity staffIdentity) {}
    record DemoPassword(String password) {
        @Override public String toString() { return "DemoPassword[redacted]"; }
    }

    private final WebAccounts accounts;
    private final AccessScope scope;
    private final SessionService sessions;
    private final ErrorResponses errors;
    private final boolean secure;
    private final HashMap<String, Integer> attempts = new HashMap<>();
    private long currentWindow;

    public WebIdentityController(WebAccounts accounts, AccessScope scope, SessionService sessions, ErrorResponses errors,
                                 @Value("${dental.web-cookie-secure:true}") boolean secure) {
        this.accounts = accounts;
        this.scope = scope;
        this.sessions = sessions;
        this.errors = errors;
        this.secure = secure;
    }

    @GetMapping("/web/session")
    Status status(HttpServletRequest request) {
        var actor = (SessionService.Actor) request.getAttribute(ErrorResponses.ACTOR);
        return actor == null ? new Status(null,null) : status(actor.userId());
    }

    @PostMapping("/web/login")
    ResponseEntity<Status> login(@RequestBody Login body, HttpServletRequest request) {
        limit(request, body.username());
        return response(accounts.login(body.username(), body.password(), true));
    }

    @GetMapping("/web/demo-accounts")
    List<WebAccounts.DemoStaffAccount> demoAccounts() {
        return accounts.demoStaffAccounts(null);
    }

    @PostMapping("/web/demo-accounts")
    List<WebAccounts.DemoStaffAccount> verifyDemoPassword(@RequestBody DemoPassword body, HttpServletRequest request) {
        limit(request, "demo-accounts:preview");
        var password = body.password();
        if (password == null || password.length() < 12 || password.length() > 128) {
            throw ApiException.invalid("请输入本环境的演示员工密码。");
        }
        var demoAccounts = accounts.demoStaffAccounts(password);
        if (demoAccounts.stream().noneMatch(WebAccounts.DemoStaffAccount::passwordMatched)) {
            throw new ApiException(401, "WEB_LOGIN_FAILED", "演示员工密码不正确。");
        }
        return demoAccounts;
    }

    @PostMapping("/patient/login")
    IdentityController.LoginResult patientLogin(@RequestBody Login body, HttpServletRequest request) {
        limit(request, body.username());
        return patientResponse(accounts.login(body.username(), body.password(), false));
    }

    @PostMapping("/patient/register")
    IdentityController.LoginResult register(@RequestBody Registration body, HttpServletRequest request) {
        limit(request, body.username());
        UUID requestId = errors.requestId(request);
        return patientResponse(accounts.register(body.username(), body.password(), body.name(), body.mobile(), requestId));
    }

    @DeleteMapping("/web/session")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        var actor = (SessionService.Actor) request.getAttribute(ErrorResponses.ACTOR);
        if (actor != null) sessions.revoke(actor);
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    private ResponseEntity<Status> response(SessionService.Token token) {
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie(token.accessToken(), Duration.ofHours(24)))
            .body(status(token.userId()));
    }

    private Status status(UUID userId) {
        var me = scope.current(userId);
        return new Status(me,accounts.staffIdentity(me));
    }

    private IdentityController.LoginResult patientResponse(SessionService.Token token) {
        return new IdentityController.LoginResult(token.accessToken(), "Bearer", token.expiresAt(), scope.current(token.userId()));
    }

    private String cookie(String token, Duration age) {
        return ResponseCookie.from(COOKIE, token)
            .httpOnly(true).secure(secure).sameSite("Strict").path("/api/v1")
            .maxAge(age).build().toString();
    }

    private synchronized void limit(HttpServletRequest request, String username) {
        long window = System.currentTimeMillis() / 60_000;
        if (window != currentWindow) {
            attempts.clear();
            currentWindow = window;
        }
        String name = username == null || username.length() > 32 ? "" : username.strip().toLowerCase(java.util.Locale.ROOT);
        // Only use the direct peer or a peer address established by the server. Do not trust client forwarding headers.
        int total = attempts.merge("total", 1, Integer::sum);
        if (total > 120 || attempts.merge("peer:" + request.getRemoteAddr(), 1, Integer::sum) > 90 ||
            attempts.merge("account:" + name, 1, Integer::sum) > 8) {
            throw new ApiException(429, "WEB_AUTH_RATE_LIMIT", "尝试次数过多，请稍后再试。");
        }
    }
}
