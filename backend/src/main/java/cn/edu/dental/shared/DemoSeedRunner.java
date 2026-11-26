package cn.edu.dental.shared;

import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static cn.edu.dental.clinic.CatalogModels.*;

@Component
public class DemoSeedRunner {
    private static final Map<String,String> STAFF_NAMES = Map.of(
        "chain-admin","周明远","manager-1","林雅宁","manager-2","许文清");
    private static final List<String> DOCTOR_NAMES = List.of("陈知行","李清禾","赵明轩","周若岚");
    private final ClinicRepository repo;private final RoleGrantService roles;private final CatalogService catalog;private final AdminBootstrap bootstrap;
    private final Environment env;private final TransactionTemplate tx;
    private final cn.edu.dental.audit.AuditService audit;
    private final FullDemoSeedRunner full;
    private final BookingDemoSeedRunner booking;
    private final MaterialDemoSeedRunner materials;
    public DemoSeedRunner(ClinicRepository repo,RoleGrantService roles,CatalogService catalog,AdminBootstrap bootstrap,Environment env,PlatformTransactionManager manager,cn.edu.dental.audit.AuditService audit,FullDemoSeedRunner full,BookingDemoSeedRunner booking,MaterialDemoSeedRunner materials) {
        this.repo=repo;this.roles=roles;this.catalog=catalog;this.bootstrap=bootstrap;this.env=env;this.tx=new TransactionTemplate(manager);this.audit=audit;this.full=full;this.booking=booking;this.materials=materials;
    }
    static UUID stable(String name) { return UUID.nameUUIDFromBytes(("dental-demo-v1:"+name).getBytes(StandardCharsets.UTF_8)); }
    private UUID user(String identity) {
        String name = STAFF_NAMES.get(identity);
        var existing = repo.jdbc().queryForList("SELECT id FROM app_user WHERE wechat_app_id='local-demo' AND wechat_openid=?",UUID.class,identity);
        if (!existing.isEmpty()) {
            UUID id = existing.getFirst();
            if (name != null) repo.jdbc().update("UPDATE app_user SET staff_display_name=?,updated_at=clock_timestamp() WHERE id=? AND staff_display_name IS NULL",name,id);
            return id;
        }
        UUID id = stable(identity);
        repo.jdbc().update("INSERT INTO app_user(id,wechat_app_id,wechat_openid,staff_display_name) VALUES (?,'local-demo',?,?)",id,identity,name);
        return id;
    }
    public Map<String,UUID> seed(String story) {
        return seed(story, null, "DentalBooking123!", "DentalBooking123!");
    }
    public Map<String,UUID> seedStage(UUID existingAdmin, String staffPassword, String patientPassword) {
        if (staffPassword == null || patientPassword == null || staffPassword.length() < 16 || patientPassword.length() < 16 ||
            staffPassword.equals(patientPassword) || staffPassword.equals("DentalBooking123!") || patientPassword.equals("DentalBooking123!")) {
            throw ApiException.invalid("请输入两个不同的演示密码，每个至少 16 个字符。");
        }
        return seed("Teaching", Objects.requireNonNull(existingAdmin), staffPassword, patientPassword);
    }
    private Map<String,UUID> seed(String story, UUID existingAdmin, String staffPassword, String patientPassword) {
        if(!Set.of("US1","Full","Booking","Teaching").contains(story))throw ApiException.invalid("请选择 US1、Full、Booking 或 Teaching 演示数据");
        boolean teaching = "Teaching".equals(story), bookingOnly = "Booking".equals(story);
        boolean stage = existingAdmin != null;
        var profiles=Arrays.asList(env.getActiveProfiles().length==0?env.getDefaultProfiles():env.getActiveProfiles());
        if (profiles.contains("prod") || (stage ? !profiles.contains("stage") :
                profiles.contains("stage") || profiles.stream().noneMatch(Set.of("dev","test")::contains))) throw ApiException.forbidden();
        if(!Set.of("127.0.0.1","::1").contains(env.getProperty("server.address","")))throw ApiException.forbidden();
        String database = stage ? "stage" : "(dev|test)";
        if ((bookingOnly || teaching) && !env.getProperty("spring.datasource.url", "").matches(
                "jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/dental_" + database + "(\\?currentSchema=dental)?")) {
            throw ApiException.forbidden();
        }
        return tx.execute(status -> {
            roles.mutationLock();UUID admin=stage ? existingAdmin : user("chain-admin");
            if (stage) roles.admin(admin);
            else if (!roles.has(admin,"CHAIN_ADMIN",null)) bootstrap.initialize(admin,admin);
            var result=new LinkedHashMap<String,UUID>();result.put("chain-admin",admin);
            for(int i=1;i<=2;i++) {
                UUID clinic=stable("clinic-"+i),manager=user("manager-"+i);result.put("manager-"+i,manager);
                if(repo.jdbc().queryForObject("SELECT count(*) FROM clinic WHERE id=?",Integer.class,clinic)==0) {
                    // Stable fixture IDs support later story seeding without changing existing records.
                    repo.jdbc().update("INSERT INTO clinic(id,name,address,contact_phone,business_hours_text,enabled) VALUES (?,?,?,?,?,true)",clinic,"演示"+(i==1?"甲":"乙")+"诊所","虚拟教学地址 "+i+" 号","010-0000000"+i,"09:00—18:00");
                    audit.success(admin,"DEMO_CLINIC_CREATED","clinic",clinic,clinic,UUID.randomUUID(),List.of("name","address"));
                }
                if(!roles.has(manager,"CLINIC_MANAGER",clinic))roles.create(admin,new GrantCreate(manager.toString(),"CLINIC_MANAGER",clinic.toString()),UUID.randomUUID());
                if(repo.jdbc().queryForObject("SELECT count(*) FROM service_item WHERE clinic_id=?",Integer.class,clinic)==0)catalog.createService(manager,clinic,new ServiceCreate("示例洁牙","仅用于课程演示","100.00",false,true),UUID.randomUUID());
                for(int j=1;j<=2;j++) {
                    int n=(i-1)*2+j;UUID doctorUser=user("doctor-"+n);result.put("doctor-"+n,doctorUser);
                    if(!roles.has(doctorUser,"DOCTOR",clinic))roles.create(admin,new GrantCreate(doctorUser.toString(),"DOCTOR",clinic.toString()),UUID.randomUUID());
                    String doctorName = DOCTOR_NAMES.get(n-1);
                    var doctorIds = repo.jdbc().queryForList("SELECT id FROM doctor WHERE user_id=?",UUID.class,doctorUser);
                    if (doctorIds.isEmpty()) {
                        catalog.createDoctor(admin,new DoctorCreate(doctorUser.toString(),doctorName,"医师",true),UUID.randomUUID());
                    } else {
                        var doctor = repo.doctor(doctorIds.getFirst(),false);
                        if (doctor.displayName().equals("示例医生"+n)) {
                            catalog.updateDoctor(admin,doctor.id(),new DoctorUpdate(doctorName,doctor.title(),doctor.enabled(),doctor.version()),UUID.randomUUID());
                        }
                    }
                }
            }
            if (!bookingOnly) {
                for(int i=1;i<=50;i++)result.put("patient-"+i,user("patient-"+i));
                if(teaching || "Full".equals(story))full.seed(result);
            }
            if (teaching || bookingOnly) {
                result.put("booking-patient", user("booking-patient"));
                booking.seed(result, staffPassword, patientPassword);
            }
            if (teaching) {
                if (!stage) booking.bindWebAccount(admin, "dental-demo-admin", staffPassword);
                booking.bindWebAccount(result.get("manager-1"), "dental-demo-manager-1", staffPassword);
                booking.bindWebAccount(result.get("manager-2"), "dental-demo-manager-2", staffPassword);
                booking.bindWebAccount(result.get("patient-29"), "dental-history-demo", patientPassword);
                materials.seed(result);
            }
            return result;
        });
    }
}
