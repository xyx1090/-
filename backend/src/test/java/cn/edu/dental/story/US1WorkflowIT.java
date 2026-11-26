package cn.edu.dental.story;

import cn.edu.dental.support.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class US1WorkflowIT extends CatalogTestSupport {
    @Test void managerIsolationAndCurrentGrantRevocation() throws Exception {
        var body=Map.of("name","服务调整","description","","referencePrice","99.00","toothRequired",false,"enabled",true,"expectedVersion",1);
        assertEquals(404,call("PUT","/services/"+serviceB,body,managerToken,UUID.randomUUID().toString()).status());
        assertEquals(403,call("PUT","/services/"+serviceA,body,adminToken,UUID.randomUUID().toString()).status());
        String key=UUID.randomUUID().toString();
        assertEquals(200,call("PUT","/services/"+serviceA,body,managerToken,key).status());
        assertEquals(200,call("PUT","/services/"+serviceA,body,managerToken,key).status());
        assertEquals(2,runtimeDatabase().queryForObject("SELECT version FROM service_item WHERE id=?",Integer.class,UUID.fromString(serviceA)));
        success("/role-grants/{grantId}/revoke","POST","/role-grants/"+managerGrant+"/revoke",Map.of("reason","离任"),adminToken,200);
        assertTrue(Set.of(403,404).contains(call("PUT","/services/"+serviceA,body,managerToken,key).status()));
        assertEquals(0,success("/me","GET","/me",null,managerToken,200).get("grants").size());
    }
    @Test void overlappingDoctorSlotsAreRejectedAcrossClinicsAndAdjacentAllowed() throws Exception {
        success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",slot(tomorrow(9),tomorrow(10)),managerToken,201);
        var overlap=call("POST","/clinics/"+clinicB+"/slots",slot(tomorrow(9),tomorrow(10)),managerBToken,UUID.randomUUID().toString());
        assertEquals(409,overlap.status());assertEquals("DOCTOR_TIME_CONFLICT",overlap.data().get("code").asText());
        success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicB+"/slots",slot(tomorrow(10),tomorrow(11)),managerBToken,201);
        assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_slot",Integer.class));
    }
    @Test void lastAdministratorCannotBeRevokedAndVersionFailurePreservesData() throws Exception {
        String id=runtimeDatabase().queryForObject("SELECT id::text FROM role_grant WHERE user_id=? AND role='CHAIN_ADMIN'",String.class,admin);
        assertEquals(409,call("POST","/role-grants/"+id+"/revoke",Map.of("reason","测试"),adminToken,UUID.randomUUID().toString()).status());
        var wrong=Map.of("name","不能保存","description","","referencePrice","1.00","toothRequired",false,"enabled",true,"expectedVersion",99);
        assertEquals(409,call("PUT","/services/"+serviceA,wrong,managerToken,UUID.randomUUID().toString()).status());
        assertEquals("100.00",runtimeDatabase().queryForObject("SELECT reference_price::text FROM service_item WHERE id=?",String.class,UUID.fromString(serviceA)));
    }
    @Test void simultaneousCrossClinicSchedulingHasOneWinner() throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var a=pool.submit(()->{gate.await();return call("POST","/clinics/"+clinicA+"/slots",slot(tomorrow(9),tomorrow(10)),managerToken,UUID.randomUUID().toString()).status();});
            var b=pool.submit(()->{gate.await();return call("POST","/clinics/"+clinicB+"/slots",slot(tomorrow(9),tomorrow(10)),managerBToken,UUID.randomUUID().toString()).status();});
            gate.countDown();var statuses=new ArrayList<>(List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS)));Collections.sort(statuses);
            assertEquals(List.of(201,409),statuses);
        }
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_slot",Integer.class));
    }
    @Test void closingStillReservesDoctorTimeButRetiringUnusedSlotReleasesIt() throws Exception {
        var slot=success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",slot(tomorrow(9),tomorrow(10)),managerToken,201);
        String path="/slots/"+slot.get("id").asText();
        success("/slots/{slotId}","PUT",path,Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","CLOSED","expectedVersion",1),managerToken,200);
        assertEquals(409,call("POST","/clinics/"+clinicB+"/slots",slot(tomorrow(9),tomorrow(10)),managerBToken,UUID.randomUUID().toString()).status());
        success("/slots/{slotId}","PUT",path,Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","RETIRED","expectedVersion",2),managerToken,200);
        success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicB+"/slots",slot(tomorrow(9),tomorrow(10)),managerBToken,201);
        assertEquals(2,runtimeDatabase().queryForObject("SELECT count(*) FROM appointment_slot",Integer.class));
    }
    @Test void concurrentAdministratorRevocationsKeepOneEffectiveAdministrator() throws Exception {
        UUID other=fixtureUser(runtimeDatabase());String otherGrant=grant(other,"CHAIN_ADMIN",null).get("id").asText();
        String ownGrant=runtimeDatabase().queryForObject("SELECT id::text FROM role_grant WHERE user_id=? AND role='CHAIN_ADMIN'",String.class,admin);
        String otherToken=sessions.issue(other).accessToken();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var a=pool.submit(()->{gate.await();return call("POST","/role-grants/"+otherGrant+"/revoke",Map.of("reason","并发测试"),adminToken,UUID.randomUUID().toString()).status();});
            var b=pool.submit(()->{gate.await();return call("POST","/role-grants/"+ownGrant+"/revoke",Map.of("reason","并发测试"),otherToken,UUID.randomUUID().toString()).status();});
            gate.countDown();var statuses=List.of(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            assertEquals(1,statuses.stream().filter(s->s==200).count());
            assertTrue(statuses.stream().allMatch(s->Set.of(200,403,409).contains(s)));
        }
        assertEquals(1,runtimeDatabase().queryForObject("SELECT count(*) FROM role_grant WHERE role='CHAIN_ADMIN' AND revoked_at IS NULL",Integer.class));
    }
    @Test void databaseRejectsSpecialMoneyValuesAndRuntimeCannotRewriteMigrationHistory() {
        var db=runtimeDatabase();
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE service_item SET reference_price='NaN' WHERE id=?",UUID.fromString(serviceA)));
        assertEquals("100.00",db.queryForObject("SELECT reference_price::text FROM service_item WHERE id=?",String.class,UUID.fromString(serviceA)));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("UPDATE flyway_schema_history SET description=description WHERE installed_rank=1"));
    }
}
