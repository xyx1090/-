package cn.edu.dental.support;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

public abstract class NativePostgresTestSupport {
    protected static String setting(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("缺少集成测试配置：" + key);
        return value;
    }
    public static String testUrl() {
        String url = setting("DENTAL_TEST_URL");
        if (!url.matches("jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/dental_test")) {
            throw new IllegalStateException("测试仅允许本机 dental_test，拒绝开发或远端数据库");
        }
        return url;
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry props) {
        props.add("spring.datasource.url", () -> testUrl() + "?currentSchema=dental");
        props.add("spring.datasource.username", () -> "dental_test_app");
        props.add("spring.datasource.password", () -> setting("DENTAL_TEST_APP_PASSWORD"));
        props.add("spring.profiles.active", () -> "test");
        props.add("server.address", () -> "127.0.0.1");
    }
    @BeforeAll static void migrateTestDatabase() {
        Flyway.configure().dataSource(testUrl(), "dental_test_migrator", setting("DENTAL_TEST_MIGRATOR_PASSWORD"))
                .defaultSchema("dental").schemas("dental").createSchemas(false).cleanDisabled(true)
                .validateOnMigrate(true).load().migrate();
    }
    protected static JdbcTemplate runtimeDatabase() {
        return new JdbcTemplate(new DriverManagerDataSource(testUrl() + "?currentSchema=dental", "dental_test_app", setting("DENTAL_TEST_APP_PASSWORD")));
    }
    protected static UUID fixtureUser(JdbcTemplate jdbc) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO app_user(id,wechat_app_id,wechat_openid) VALUES (?,?,?)", id, "fixture", id.toString());
        return id;
    }
    protected static void resetFixtures() {
        // Only isolated test fixtures are cleared; never accept an arbitrary database or schema.
        var db=new JdbcTemplate(new DriverManagerDataSource(testUrl(),"dental_test_migrator",setting("DENTAL_TEST_MIGRATOR_PASSWORD")));
        String marker=db.queryForObject("SELECT shobj_description(oid,'pg_database') FROM pg_database WHERE datname=current_database()",String.class);
        if(!"chain-dental-managed-test-v1".equals(marker)) throw new IllegalStateException("拒绝清理非受管测试库");
        var tables=db.queryForList("SELECT tablename FROM pg_tables WHERE schemaname='dental' AND tablename<>'flyway_schema_history'",String.class);
        if(tables.stream().anyMatch(t -> !t.matches("[a-z_]+"))) throw new IllegalStateException("异常测试表名称");
        if(!tables.isEmpty()) db.execute("TRUNCATE "+String.join(",",tables.stream().map(t -> "dental."+t).toList()));
    }
}
