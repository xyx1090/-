package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import cn.edu.dental.audit.AuditService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SessionService {
    public record Actor(UUID userId, UUID sessionId) {}
    public record Token(String accessToken, OffsetDateTime expiresAt, UUID userId) {
        @Override public String toString() { return "Token[redacted]"; }
    }
    private final JdbcTemplate jdbc;
    private final BusinessClock clock;
    private final TransactionTemplate tx;
    private final AuditService audit;
    private final SecureRandom random = new SecureRandom();
    public SessionService(JdbcTemplate jdbc, BusinessClock clock, PlatformTransactionManager manager, AuditService audit) {
        this.jdbc = jdbc; this.clock = clock; this.tx = new TransactionTemplate(manager); this.audit=audit;
    }
    public Token login(String appId, String openid) {
        return tx.execute(status -> {
            UUID candidate = UUID.randomUUID();
            jdbc.update("INSERT INTO app_user(id,wechat_app_id,wechat_openid) VALUES (?,?,?) ON CONFLICT(wechat_app_id,wechat_openid) DO NOTHING", candidate, appId, openid);
            UUID user = jdbc.queryForObject("SELECT id FROM app_user WHERE wechat_app_id=? AND wechat_openid=?", UUID.class, appId, openid);
            return issue(user);
        });
    }
    public Token issue(UUID user) {
        return tx.execute(status -> {
            var enabled = jdbc.query("SELECT enabled FROM app_user WHERE id=? FOR SHARE", (rs,n) -> rs.getBoolean(1), user);
            if (enabled.isEmpty() || !enabled.getFirst()) throw ApiException.unauthorized();
            byte[] bytes = new byte[32]; random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            var now = clock.timestamp();
            var expiry = now.plusHours(24);
            UUID session=UUID.randomUUID();
            jdbc.update("INSERT INTO auth_session(id,user_id,token_hash,created_at,expires_at) VALUES (?,?,?,?,?)", session, user, hash(token), now, expiry);
            audit.success(user,"SESSION_CREATED","session",session,null,requestId(),List.of());
            return new Token(token, expiry, user);
        });
    }
    public Actor authenticate(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw ApiException.unauthorized();
        var actors = jdbc.query("SELECT s.id,s.user_id FROM auth_session s JOIN app_user u ON u.id=s.user_id WHERE s.token_hash=? AND s.revoked_at IS NULL AND s.expires_at>? AND u.enabled", (rs,n) -> new Actor(rs.getObject("user_id",UUID.class),rs.getObject("id",UUID.class)), hash(token), clock.timestamp());
        if (actors.size()!=1) throw ApiException.unauthorized();
        return actors.getFirst();
    }
    public void revoke(Actor actor) {
        tx.executeWithoutResult(status -> {
            int changed=jdbc.update("UPDATE auth_session SET revoked_at=? WHERE id=? AND user_id=? AND revoked_at IS NULL", clock.timestamp(), actor.sessionId(), actor.userId());
            if(changed==1) audit.success(actor.userId(),"SESSION_REVOKED","session",actor.sessionId(),null,requestId(),List.of("revokedAt"));
        });
    }
    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    private static UUID requestId() {
        var attributes=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if(attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet) {
            Object id=servlet.getRequest().getAttribute(ErrorResponses.REQUEST_ID);
            if(id instanceof UUID uuid) return uuid;
        }
        return UUID.randomUUID();
    }
}
