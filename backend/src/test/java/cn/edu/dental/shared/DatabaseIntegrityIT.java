package cn.edu.dental.shared;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.support.NativePostgresTestSupport;
import java.nio.file.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseIntegrityIT extends NativePostgresTestSupport {
    @Test void auditIsAppendOnlyAndFailureRollsBackBusinessWrite() {
        var jdbc=runtimeDatabase();var user=fixtureUser(jdbc);
        var manager=new DataSourceTransactionManager(jdbc.getDataSource());
        var audit=new AuditService(jdbc,JsonMapper.builder().build(),manager);
        var request=UUID.randomUUID();
        new TransactionTemplate(manager).executeWithoutResult(s -> audit.success(user,"TEST","user",user,null,request,List.of("enabled")));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE request_id=?",Integer.class,request));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM audit_event WHERE request_id=?",request));
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE audit_event SET outcome='FAILURE' WHERE request_id=?",request));
        assertThrows(DataAccessException.class, () -> new TransactionTemplate(manager).executeWithoutResult(s -> {
            jdbc.update("UPDATE app_user SET enabled=false WHERE id=?",user);
            audit.success(UUID.randomUUID(),"TEST","user",user,null,UUID.randomUUID(),List.of("enabled"));
        }));
        assertTrue(jdbc.queryForObject("SELECT enabled FROM app_user WHERE id=?",Boolean.class,user));
    }
    @Test void denialAuditSurvivesOuterRollback() {
        var jdbc=runtimeDatabase();var user=fixtureUser(jdbc);var request=UUID.randomUUID();
        var manager=new DataSourceTransactionManager(jdbc.getDataSource());
        var audit=new AuditService(jdbc,JsonMapper.builder().build(),manager);
        new TransactionTemplate(manager).executeWithoutResult(s -> { audit.denied(user,request,"FORBIDDEN");s.setRollbackOnly(); });
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE request_id=? AND outcome='DENIED'",Integer.class,request));
    }
    @Test void migrationChecksumRejectsChangedScriptWithoutChangingDatabase(@TempDir Path directory) throws Exception {
        for(String file:List.of("V001__identity.sql","V002__operations_audit.sql")) {
            String text=Files.readString(Path.of("src/main/resources/db/migration",file));
            if(file.startsWith("V001")) text+="\nSELECT 123;\n";
            Files.writeString(directory.resolve(file),text);
        }
        var flyway=Flyway.configure().dataSource(testUrl(),"dental_test_migrator",setting("DENTAL_TEST_MIGRATOR_PASSWORD"))
                .defaultSchema("dental").schemas("dental").cleanDisabled(true).locations("filesystem:"+directory.toAbsolutePath()).load();
        var result=flyway.validateWithResult();
        assertFalse(result.validationSuccessful);
        assertTrue(result.invalidMigrations.stream().anyMatch(m -> m.errorDetails.errorMessage.contains("checksum")));
        assertThrows(RuntimeException.class,flyway::clean);
    }
}
