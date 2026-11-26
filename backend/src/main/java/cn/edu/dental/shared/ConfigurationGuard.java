package cn.edu.dental.shared;

import java.util.Arrays;
import java.util.Set;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public final class ConfigurationGuard implements ApplicationRunner {
    private final Environment env;
    public ConfigurationGuard(Environment env) { this.env = env; }
    @jakarta.annotation.PostConstruct public void validateBeforeServerStarts() { run(null); }
    @Override public void run(ApplicationArguments args) {
        String[] profiles = env.getActiveProfiles().length == 0 ? env.getDefaultProfiles() : env.getActiveProfiles();
        boolean shared = Arrays.stream(profiles).anyMatch(Set.of("stage", "prod")::contains);
        boolean local = !shared && Arrays.stream(profiles).anyMatch(Set.of("dev", "test")::contains);
        boolean fake = env.getProperty("dental.dev-auth-enabled", Boolean.class, false);
        String bind = env.getProperty("server.address", "");
        if (fake && (!local || !Set.of("127.0.0.1", "::1").contains(bind))) {
            throw new IllegalStateException("模拟身份只允许 dev/test 且监听回环地址");
        }
        if (!"Asia/Shanghai".equals(env.getProperty("dental.business-zone"))) {
            throw new IllegalStateException("业务时区必须为 Asia/Shanghai");
        }
        if (env.getProperty("spring.flyway.enabled", Boolean.class, false)) {
            throw new IllegalStateException("应用启动不得执行迁移，请运行独立迁移命令");
        }
        if (env.getProperty("spring.datasource.password", "").isBlank()) {
            throw new IllegalStateException("缺少数据库运行凭据，请使用本地私有配置");
        }
        if (shared) {
            if (!env.getProperty("dental.web-cookie-secure", Boolean.class, true))
                throw new IllegalStateException("共享环境的网页登录必须使用 HTTPS Cookie");
            String target=Arrays.asList(profiles).contains("prod")?"prod":"stage";
            if (!env.getProperty("spring.datasource.username", "").equals("dental_"+target+"_app")
                    || !env.getProperty("spring.datasource.url", "").matches("jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/dental_"+target+"(?:\\?currentSchema=dental)?")) {
                throw new IllegalStateException("共享环境必须显式配置对应环境的数据库及独立运行账号");
            }
        }
        if (shared && (env.getProperty("dental.wechat.app-id", "").isBlank()
                || env.getProperty("dental.wechat.app-secret", "").isBlank())) {
            throw new IllegalStateException("共享环境需要真实微信登录配置");
        }
    }
}
