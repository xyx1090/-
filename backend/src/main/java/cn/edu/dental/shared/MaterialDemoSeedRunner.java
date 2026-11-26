package cn.edu.dental.shared;

import cn.edu.dental.audit.AuditService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class MaterialDemoSeedRunner {
    private final JdbcTemplate db;
    private final AuditService audit;

    MaterialDemoSeedRunner(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    void seed(Map<String,UUID> users) {
        db.update("""
            INSERT INTO material_item(code,name,unit) VALUES
                ('DC-001','一次性检查手套','盒'),('DC-002','口腔隔离膜','卷'),('DC-003','一次性吸唾管','包'),
                ('DC-004','一次性口镜','盒'),('DC-005','复合树脂','支'),('DC-006','无菌护理包','包')
            ON CONFLICT(code) DO NOTHING
            """);
        for (int branch=1; branch<=2; branch++) {
            UUID clinic = DemoSeedRunner.stable("clinic-"+branch);
            UUID applicant = users.get("doctor-"+(2*branch-1));
            UUID id = DemoSeedRunner.stable("material-request-"+branch);
            int added = db.update("""
                INSERT INTO material_request(id,clinic_id,doctor_id,priority,purpose,status,submitted_at)
                SELECT ?,c.id,d.id,'NORMAL','课程示例：补充近期诊疗所需物料','SUBMITTED',clock_timestamp()
                FROM doctor d CROSS JOIN clinic c WHERE d.user_id=? AND d.enabled AND c.id=? AND c.enabled
                ON CONFLICT(id) DO NOTHING
                """,id,applicant,clinic);
            if (added == 0) continue;
            db.update("""
                INSERT INTO material_request_line(request_id,item_code,item_name,unit,quantity)
                SELECT ?,code,name,unit,CASE WHEN code='DC-003' THEN 12 ELSE 10 END
                FROM material_item WHERE code IN ('DC-003','DC-006')
                """,id);
            audit.success(applicant,"MATERIAL_REQUEST_SUBMITTED","material-request",id,clinic,
                UUID.randomUUID(),List.of("status","items"));
        }
    }
}
