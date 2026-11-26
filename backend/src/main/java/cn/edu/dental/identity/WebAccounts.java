package cn.edu.dental.identity;

import cn.edu.dental.appointment.PatientService;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.BusinessClock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static cn.edu.dental.appointment.BookingModels.PatientWrite;

@Service
public class WebAccounts {
    private record Credential(UUID userId, String hash) {}
    public record StaffIdentity(String role, String name) {}
    private record DemoStaffCredential(String username, StaffIdentity identity, String hash) {}
    record DemoStaffAccount(String username, String label, String name, boolean passwordMatched) {}
    private final JdbcTemplate jdbc;
    private final BusinessClock clock;
    private final PatientService patients;
    private final SessionService sessions;
    private final AuditService audit;
    private final AccessScope scope;
    private final Pbkdf2PasswordEncoder encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public WebAccounts(JdbcTemplate jdbc, BusinessClock clock, PatientService patients, SessionService sessions,
                       AuditService audit, AccessScope scope) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.patients = patients;
        this.sessions = sessions;
        this.audit = audit;
        this.scope = scope;
    }

    @Transactional
    public SessionService.Token login(String account, String password, boolean staff) {
        if (account == null || account.length() > 32 || password == null || password.length() > 128)
            throw rejected();
        var credentials = jdbc.query(
            "SELECT user_id,password_hash FROM web_credential WHERE username=? FOR SHARE",
            (row, index) -> new Credential(row.getObject(1, UUID.class), row.getString(2)),
            account.strip().toLowerCase(Locale.ROOT));
        var credential = credentials.isEmpty() ? null : credentials.getFirst();
        if (!encoder.matches(password, credential == null ? dummyHash : credential.hash()) || credential == null)
            throw rejected();
        var identity = scope.current(credential.userId());
        if (staff && !identity.staff())
            throw new ApiException(403, "PATIENT_MINIPROGRAM_REQUIRED", "请在 Dental Cloud 微信小程序登录患者账号。");
        if (!staff && (identity.staff() || identity.patientId() == null)) throw rejected();
        return sessions.issue(credential.userId());
    }

    List<DemoStaffAccount> demoStaffAccounts(String password) {
        var credentials = jdbc.query("""
            SELECT w.username, demo.role, membership.clinic_name, w.password_hash,
                COALESCE(d.display_name,u.staff_display_name) AS staff_name
            FROM (VALUES
                (1, 'chain-admin', 'dental-demo-admin', 'CHAIN_ADMIN'),
                (2, 'manager-1', 'dental-demo-manager-1', 'CLINIC_MANAGER'),
                (3, 'manager-2', 'dental-demo-manager-2', 'CLINIC_MANAGER'),
                (4, 'doctor-1', 'dental-booking-doctor-1', 'DOCTOR'),
                (5, 'doctor-2', 'dental-booking-doctor-2', 'DOCTOR'),
                (6, 'doctor-3', 'dental-booking-doctor-3', 'DOCTOR'),
                (7, 'doctor-4', 'dental-booking-doctor-4', 'DOCTOR')
            ) AS demo(ordering, identity, username, role)
            JOIN app_user u ON u.wechat_app_id='local-demo' AND u.wechat_openid=demo.identity AND u.enabled
            JOIN web_credential w ON w.user_id=u.id AND w.username=demo.username
            LEFT JOIN doctor d ON d.user_id=u.id AND d.enabled AND demo.role='DOCTOR'
            JOIN LATERAL (
                SELECT CASE WHEN count(*) = 1 THEN min(c.name) END AS clinic_name
                FROM role_grant g LEFT JOIN clinic c ON c.id=g.clinic_id
                WHERE g.user_id=u.id AND g.role=demo.role AND g.revoked_at IS NULL
                HAVING count(*) > 0
            ) membership ON true
            WHERE demo.role<>'DOCTOR' OR d.id IS NOT NULL
            ORDER BY demo.ordering
            """, (row, index) -> new DemoStaffCredential(row.getString("username"),
                identity(row.getString("role"),row.getString("clinic_name"),row.getString("staff_name")),
                row.getString("password_hash")));
        return credentials.stream().map(account -> new DemoStaffAccount(account.username(),account.identity().role(),account.identity().name(),
            password != null && encoder.matches(password, account.hash()))).toList();
    }

    StaffIdentity staffIdentity(AccessScope.Me me) {
        if (!me.staff()) return null;
        var grants = me.grants().stream().filter(grant -> grant.revokedAt() == null).toList();
        var managed = grants.stream().filter(grant -> grant.role().equals("CLINIC_MANAGER")).toList();
        String role = !managed.isEmpty() ? "CLINIC_MANAGER" :
            grants.stream().anyMatch(grant -> grant.role().equals("CHAIN_ADMIN")) ? "CHAIN_ADMIN" : "DOCTOR";
        String clinic = managed.size() == 1
            ? jdbc.queryForObject("SELECT name FROM clinic WHERE id=?",String.class,managed.getFirst().clinicId())
            : null;
        String name = jdbc.queryForObject("""
            SELECT COALESCE(CASE WHEN ? THEN d.display_name END,u.staff_display_name,d.display_name,p.name)
            FROM app_user u LEFT JOIN doctor d ON d.user_id=u.id AND d.enabled
            LEFT JOIN patient p ON p.user_id=u.id WHERE u.id=?
            """,String.class,role.equals("DOCTOR"),me.userId());
        return identity(role,clinic,name);
    }

    private static StaffIdentity identity(String role, String clinic, String name) {
        String label = switch (role) {
            case "CHAIN_ADMIN" -> "连锁管理员";
            case "CLINIC_MANAGER" -> clinic == null ? "门店经理" : clinic + "经理";
            default -> "医生";
        };
        return new StaffIdentity(label,name == null ? "姓名未登记" : name);
    }

    @Transactional
    public SessionService.Token register(String account, String password, String name, String mobile, UUID request) {
        String username = username(account);
        if (name == null || name.strip().isEmpty() || name.strip().length() > 50)
            throw ApiException.invalid("姓名需要 1 至 50 个字符。");
        if (mobile == null || !mobile.matches("1[0-9]{10}")) throw ApiException.invalid("请输入有效手机号。");

        String hash = passwordHash(password);
        UUID user = UUID.randomUUID();
        jdbc.update("INSERT INTO app_user(id,wechat_app_id,wechat_openid) VALUES (?,'web-account',?)", user, user.toString());
        createCredential(username, user, hash);
        patients.save(user, new PatientWrite(name.strip(), mobile, "", 0L), request);
        return sessions.issue(user);
    }

    @Transactional
    public void bind(String account, UUID user, String password) {
        String username = username(account);
        if (jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id=? AND enabled", Integer.class, user) != 1)
            throw ApiException.missing();
        createCredential(username, user, passwordHash(password));
        audit.success(user, "WEB_CREDENTIAL_CREATED", "user", user, null, UUID.randomUUID(), List.of("username"));
    }

    @Transactional
    public void reset(String account, String password) {
        var updated = jdbc.query("UPDATE web_credential SET password_hash=? WHERE username=? RETURNING user_id",
            (row, index) -> row.getObject(1, UUID.class), passwordHash(password), username(account));
        if (updated.isEmpty()) throw ApiException.missing();
        UUID user = updated.getFirst();
        var now = clock.timestamp();
        jdbc.update("UPDATE auth_session SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL AND created_at<=?", now, user, now);
        audit.success(user, "WEB_PASSWORD_RESET", "user", user, null, UUID.randomUUID(), List.of("password"));
    }

    private void createCredential(String username, UUID user, String hash) {
        if (jdbc.update("INSERT INTO web_credential(username,user_id,password_hash) VALUES (?,?,?) ON CONFLICT DO NOTHING",
            username, user, hash) != 1) throw ApiException.conflict("账号已存在或该身份已绑定。");
    }

    private static String username(String value) {
        if (value == null || !value.strip().matches("[A-Za-z0-9_.-]{4,32}"))
            throw ApiException.invalid("账号需要 4 至 32 位字母、数字、点、下划线或短横线。");
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private String passwordHash(String password) {
        if (password == null || password.length() < 12 || password.length() > 128 || password.isBlank())
            throw ApiException.invalid("密码需要 12 至 128 个字符。");
        return encoder.encode(password);
    }

    private static ApiException rejected() {
        return new ApiException(401, "WEB_LOGIN_FAILED", "账号或密码不正确。");
    }
}
