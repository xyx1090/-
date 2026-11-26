package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import cn.edu.dental.support.NativePostgresTestSupport;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.NONE)
class BootstrapSeedIT extends NativePostgresTestSupport {
    @Autowired AdminBootstrap bootstrap;
    @Autowired DemoSeedRunner seed;
    @BeforeEach void reset(){resetFixtures();}
    @Test void bootstrapRequiresMatchingKnownUserAndCannotRepeat() {
        UUID user=fixtureUser(runtimeDatabase());
        assertThrows(ApiException.class,()->bootstrap.initialize(user,UUID.randomUUID()));
        bootstrap.initialize(user,user);
        assertThrows(ApiException.class,()->bootstrap.initialize(user,user));
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM role_grant WHERE role='CHAIN_ADMIN' AND revoked_at IS NULL",Integer.class));
    }
    @Test void concurrentBootstrapCanCreateOnlyOneAdministrator() throws Exception {
        var db=runtimeDatabase();UUID a=fixtureUser(db),b=fixtureUser(db);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);var jobs=new ArrayList<Future<Boolean>>();
            for(UUID user:List.of(a,b))jobs.add(pool.submit(()->{gate.await();try{bootstrap.initialize(user,user);return true;}catch(ApiException e){return false;}}));
            gate.countDown();int success=0;for(var job:jobs)if(job.get(10,TimeUnit.SECONDS))success++;
            assertEquals(1,success);
        }
    }
    @Test void demoSeedIsRepeatableAndDoesNotOverwriteDirectoryEdits() {
        var users=seed.seed("US1");var db=runtimeDatabase();
        assertEquals(57,users.size());
        db.update("UPDATE clinic SET name='已人工编辑' WHERE id=(SELECT id FROM clinic ORDER BY id LIMIT 1)");
        assertEquals(users,seed.seed("US1"));
        assertEquals(2,db.queryForObject("SELECT count(*) FROM clinic",Integer.class));
        assertEquals(4,db.queryForObject("SELECT count(*) FROM doctor",Integer.class));
        assertEquals(57,db.queryForObject("SELECT count(*) FROM app_user",Integer.class));
        assertEquals(1,db.queryForObject("SELECT count(*) FROM clinic WHERE name='已人工编辑'",Integer.class));
    }
}
