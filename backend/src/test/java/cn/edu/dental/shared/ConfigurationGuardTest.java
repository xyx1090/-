package cn.edu.dental.shared;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class ConfigurationGuardTest {
    private MockEnvironment local() {
        var e = new MockEnvironment();
        e.setActiveProfiles("dev");
        e.setProperty("server.address", "127.0.0.1");
        e.setProperty("dental.business-zone", "Asia/Shanghai");
        e.setProperty("spring.datasource.password", "synthetic-test-credential");
        return e;
    }
    @Test void localExplicitFakeIdentityMayStart() {
        var e = local(); e.setProperty("dental.dev-auth-enabled", "true");
        assertDoesNotThrow(() -> new ConfigurationGuard(e).run(null));
    }
    @Test void mixedProductionProfileMustRejectFakeIdentity() {
        var e = local(); e.setActiveProfiles("dev", "prod");
        e.setProperty("dental.dev-auth-enabled", "true");
        assertThrows(IllegalStateException.class, () -> new ConfigurationGuard(e).run(null));
    }
    @Test void publicBindingMustRejectFakeIdentity() {
        var e = local(); e.setProperty("server.address", "0.0.0.0");
        e.setProperty("dental.dev-auth-enabled", "true");
        assertThrows(IllegalStateException.class, () -> new ConfigurationGuard(e).run(null));
    }
    @Test void sharedEnvironmentRequiresWechatCredentials() {
        var e = local(); e.setActiveProfiles("stage");
        e.setProperty("spring.datasource.url","jdbc:postgresql://127.0.0.1:5432/dental_stage");
        e.setProperty("spring.datasource.username","dental_stage_app");
        assertThrows(IllegalStateException.class, () -> new ConfigurationGuard(e).run(null));
    }
    @Test void productionCannotAccidentallyUseDevelopmentDatabase() {
        var e=local();e.setActiveProfiles("prod");
        e.setProperty("dental.wechat.app-id","test-app");e.setProperty("dental.wechat.app-secret","synthetic-secret");
        e.setProperty("spring.datasource.url","jdbc:postgresql://127.0.0.1:5432/dental_dev");
        e.setProperty("spring.datasource.username","dental_dev_app");
        assertThrows(IllegalStateException.class, () -> new ConfigurationGuard(e).run(null));
    }
    @Test void correctlySeparatedSharedConfigurationPasses() {
        var e=local();e.setActiveProfiles("stage");
        e.setProperty("dental.wechat.app-id","test-app");e.setProperty("dental.wechat.app-secret","synthetic-secret");
        e.setProperty("spring.datasource.url","jdbc:postgresql://127.0.0.1:5432/dental_stage?currentSchema=dental");
        e.setProperty("spring.datasource.username","dental_stage_app");
        assertDoesNotThrow(() -> new ConfigurationGuard(e).run(null));
    }
    @Test void applicationMustNotRunSchemaMigration() {
        var e = local(); e.setProperty("spring.flyway.enabled", "true");
        assertThrows(IllegalStateException.class, () -> new ConfigurationGuard(e).run(null));
    }
}
