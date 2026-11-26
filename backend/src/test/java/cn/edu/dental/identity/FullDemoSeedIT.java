package cn.edu.dental.identity;
import cn.edu.dental.shared.*;
import cn.edu.dental.support.NativePostgresTestSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.NONE)
class FullDemoSeedIT extends NativePostgresTestSupport {
 @Autowired DemoSeedRunner seed;
 @Test void fullSeedHasFixedScaleHistoryMoneyAndPreservesEditsOnRepeat() throws Exception {
  resetFixtures();var expected=JsonMapper.builder().build().readTree(getClass().getResourceAsStream("/fixtures/full-demo.json"));
  var users=seed.seed("Full");var db=runtimeDatabase();
  for(String table:new String[]{"clinic","doctor","patient","appointment","encounter","treatment","invoice","receipt","refund"}) {
   String key=switch(table){case "clinic"->"clinics";case "doctor"->"doctors";case "patient"->"patients";default->table+"s";};
   assertEquals(expected.get(key).asInt(),db.queryForObject("SELECT count(*) FROM "+table,Integer.class),table);
  }
  var fields=expected.get("statuses").properties();for(var field:fields) assertEquals(field.getValue().asInt(),db.queryForObject("SELECT count(*) FROM appointment WHERE status=?",Integer.class,field.getKey()));
  assertEquals(99,db.queryForObject("SELECT count(*) FROM appointment WHERE start_at>='2026-01-01T00:00+08' AND start_at<'2026-04-01T00:00+08'",Integer.class));
  assertEquals(20,db.queryForObject("SELECT count(*) FROM appointment a JOIN appointment old ON old.id=a.rescheduled_from_id WHERE old.patient_id=a.patient_id AND old.clinic_id<>a.clinic_id",Integer.class));
  assertEquals(expected.get("paid").asText(),db.queryForObject("SELECT sum(amount)::text FROM receipt WHERE valid",String.class));
  assertEquals(expected.get("refunded").asText(),db.queryForObject("SELECT sum(amount)::text FROM refund WHERE valid",String.class));
  db.update("UPDATE patient SET self_note='保留人工修改' WHERE user_id=?",users.get("patient-1"));
  int audits=db.queryForObject("SELECT count(*) FROM audit_event",Integer.class);
  assertEquals(users,seed.seed("Full"));assertEquals(200,db.queryForObject("SELECT count(*) FROM appointment",Integer.class));
  assertEquals(audits,db.queryForObject("SELECT count(*) FROM audit_event",Integer.class));
  assertEquals("保留人工修改",db.queryForObject("SELECT self_note FROM patient WHERE user_id=?",String.class,users.get("patient-1")));
 }
}
