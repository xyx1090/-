package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import cn.edu.dental.support.NativePostgresTestSupport;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class FoundationIT extends NativePostgresTestSupport {
    private final JdbcTemplate jdbc = runtimeDatabase();
    private final BusinessClock clock = new BusinessClock(Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), ZoneOffset.UTC));
    private final DataSourceTransactionManager manager = new DataSourceTransactionManager(jdbc.getDataSource());
    private final AccessScope scope = new AccessScope(List.of(), List.of());
    private cn.edu.dental.audit.AuditService audit() { return new cn.edu.dental.audit.AuditService(jdbc,JsonMapper.builder().build(),manager); }
    private SessionService sessions() { return new SessionService(jdbc, clock, manager,audit()); }
    private IdempotencyExecutor operations() { return new IdempotencyExecutor(jdbc, manager, JsonMapper.builder().build(), scope); }

    @Test void tokensAreHashedDistinctAndRevocable() {
        UUID user = fixtureUser(jdbc);
        var service = sessions();
        var a = service.issue(user);
        var b = service.issue(user);
        assertEquals(2,jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE actor_id=? AND action='SESSION_CREATED'",Integer.class,user));
        assertNotEquals(a.accessToken(), b.accessToken());
        assertEquals(32, Base64.getUrlDecoder().decode(a.accessToken()).length);
        assertEquals(user, service.authenticate(a.accessToken()).userId());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE token_hash=?", Integer.class, a.accessToken()));
        service.revoke(service.authenticate(a.accessToken()));
        assertThrows(ApiException.class, () -> service.authenticate(a.accessToken()));
        assertEquals(user, service.authenticate(b.accessToken()).userId());
        jdbc.update("UPDATE app_user SET enabled=false WHERE id=?", user);
        assertThrows(ApiException.class, () -> service.authenticate(b.accessToken()));
    }
    @Test void absoluteExpiryIsEnforced() {
        UUID user = fixtureUser(jdbc);
        var token = sessions().issue(user);
        var later = new SessionService(jdbc, new BusinessClock(Clock.offset(Clock.fixed(clock.now(), ZoneOffset.UTC), Duration.ofHours(24))), manager,audit());
        assertThrows(ApiException.class, () -> later.authenticate(token.accessToken()));
    }
    @Test void concurrentRetriesCommitOneBusinessAction() throws Exception {
        UUID user = fixtureUser(jdbc), key = UUID.randomUUID();
        var executor = operations();
        var calls = new AtomicInteger();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<Future<IdempotencyExecutor.Result>>();
            for (int i=0;i<8;i++) futures.add(pool.submit(() -> {
                start.await();
                return executor.execute(user, "test:create", key, Map.of("value",1), () -> {
                    calls.incrementAndGet();
                    return new IdempotencyExecutor.Result(201, List.of(new AccessScope.ResourceRef("user", user)));
                });
            }));
            start.countDown();
            for (var future:futures) assertEquals(201, future.get(10, TimeUnit.SECONDS).status());
        }
        assertEquals(1, calls.get());
        assertEquals("COMMITTED", executor.lookup(user,"test:create",key).state());
        assertEquals("UNKNOWN", executor.lookup(fixtureUser(jdbc),"test:create",key).state());
        assertThrows(ApiException.class, () -> executor.execute(user,"test:create",key, Map.of("value",2), () -> { throw new AssertionError(); }));
    }
    @Test void failedBusinessWriteRollsBackAndDoesNotReserveKey() {
        UUID user = fixtureUser(jdbc), key = UUID.randomUUID();
        var executor = operations();
        assertThrows(IllegalStateException.class, () -> executor.execute(user,"test:rollback",key, Map.of(), () -> {
            jdbc.update("UPDATE app_user SET enabled=false WHERE id=?", user);
            throw new IllegalStateException("synthetic failure");
        }));
        assertTrue(jdbc.queryForObject("SELECT enabled FROM app_user WHERE id=?", Boolean.class, user));
        assertEquals("UNKNOWN", executor.lookup(user,"test:rollback",key).state());
    }
    @Test void replayAndLookupCheckCurrentResourceAccess() {
        UUID user = fixtureUser(jdbc), key = UUID.randomUUID();
        var allow = new java.util.concurrent.atomic.AtomicBoolean(true);
        AccessScope.ResourcePolicy policy = new AccessScope.ResourcePolicy() {
            public boolean supports(String type) { return type.equals("probe"); }
            public void require(UUID actor, String operationScope, AccessScope.ResourceRef ref) { assertEquals("test:access",operationScope); if (!allow.get()) throw ApiException.missing(); }
        };
        var executor = new IdempotencyExecutor(jdbc, manager, JsonMapper.builder().build(), new AccessScope(List.of(),List.of(policy)));
        executor.execute(user,"test:access",key,Map.of(), () -> new IdempotencyExecutor.Result(200,List.of(new AccessScope.ResourceRef("probe",UUID.randomUUID()))));
        allow.set(false);
        assertThrows(ApiException.class, () -> executor.lookup(user,"test:access",key));
        assertThrows(ApiException.class, () -> executor.execute(user,"test:access",key,Map.of(), () -> {throw new AssertionError();}));
    }
    @Test void busyOperationHasBoundedWaitAndNoSecondAction() throws Exception {
        UUID user=fixtureUser(jdbc),key=UUID.randomUUID();
        try(var connection=jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try(var lock=connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?,0))")) {
                lock.setString(1,user+":test:busy:"+key);lock.execute();
            }
            long started=System.nanoTime();
            var failure=assertThrows(ApiException.class, () -> operations().execute(user,"test:busy",key,Map.of(), () -> {throw new AssertionError("busy operation executed");}));
            assertEquals("OPERATION_IN_PROGRESS",failure.code());
            assertTrue(Duration.ofNanos(System.nanoTime()-started).toSeconds()<5);
            connection.rollback();
        }
        assertEquals("UNKNOWN",operations().lookup(user,"test:busy",key).state());
    }
}
