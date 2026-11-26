package cn.edu.dental.shared;

import java.util.Map;
import java.util.Set;
import org.flywaydb.core.Flyway;

/** Independent process entry; never starts the HTTP application. */
public final class MigrationRunner {
    private MigrationRunner() {}
    public static void run(Map<String, String> env) {
        String stage = env.getOrDefault("DENTAL_MIGRATION_ENV", "");
        if (!Set.of("dev", "test", "stage", "prod").contains(stage)) {
            throw new IllegalArgumentException("需要明确指定迁移环境");
        }
        String url = required(env, "DENTAL_MIGRATION_URL");
        String user = required(env, "DENTAL_MIGRATION_USER");
        if (!user.equals("dental_" + stage + "_migrator")) {
            throw new IllegalArgumentException("迁移必须使用对应环境的独立迁移账号");
        }
        if (!url.matches("jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/dental_" + stage)) {
            throw new IllegalArgumentException("迁移必须在数据库所在 Windows 主机执行，环境与库名必须一致");
        }
        Flyway flyway = Flyway.configure().dataSource(url, user, required(env, "DENTAL_MIGRATION_PASSWORD"))
                .defaultSchema("dental").schemas("dental").createSchemas(false)
                .locations("classpath:db/migration").cleanDisabled(true)
                .baselineOnMigrate(false).validateOnMigrate(true).load();
        flyway.migrate();
        flyway.validate();
    }
    private static String required(Map<String, String> env, String key) {
        String value = env.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("缺少配置：" + key);
        return value;
    }
}
