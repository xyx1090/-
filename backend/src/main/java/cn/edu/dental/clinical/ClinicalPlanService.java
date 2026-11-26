package cn.edu.dental.clinical;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.billing.PatientBilling;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class ClinicalPlanService {
    private static final String TOOTH = "(?:[1-4][1-8]|[5-8][1-5])";
    public record Tooth(@Pattern(regexp=TOOTH) @NotNull String number,
                        @Pattern(regexp="observe|plan|done") @NotNull String state,
                        @NotNull @Size(max=5) List<@NotNull @Pattern(regexp="M|D|O|B|L") String> faces,
                        @NotNull @Size(max=200) String note) {}
    public record Session(@NotNull @Size(max=80) String label, LocalDate date,
                          @Min(1) @Max(1440) Integer minutes, @NotNull @Size(max=13) String fee) {}
    public record Item(@NotBlank @Size(max=100) String name,
                       @NotNull @Size(max=52) List<@NotNull @Pattern(regexp=TOOTH) String> teeth,
                       @NotNull @Size(min=1,max=8) List<@NotNull @Valid Session> sessions) {}
    public record Content(@NotNull @Size(max=100) String title, @NotNull @Size(max=240) String diagnosis,
                          @NotNull @Size(max=4000) String summary, @NotNull @Size(max=1200) String instructions,
                          LocalDate followUpDate, @NotNull @Size(max=52) List<@NotNull @Valid Tooth> teeth,
                          @NotNull @Size(max=30) List<@NotNull @Valid Item> items) {}
    public record Save(@NotNull @Min(0) Long expectedVersion, @NotNull Boolean publish,
                       @NotNull @Valid Content content, @NotNull @Size(max=1200) String clinicianNote) {}
    public record Published(Content content, OffsetDateTime publishedAt) {}
    public record Editor(long version, Content content, String clinicianNote, boolean published, OffsetDateTime publishedAt) {}
    public record PlanRow(UUID encounterId, UUID appointmentId, String patientName, String clinicName, String doctorName,
                          String title, String status, String encounterStatus, OffsetDateTime startedAt, OffsetDateTime updatedAt) {}
    private record Revision(long version, Content content, String clinicianNote, boolean published, OffsetDateTime createdAt) {}

    private final ClinicalRepository clinical;
    private final AuditService audit;
    private final ObjectMapper json;
    private final PatientBilling bills;

    ClinicalPlanService(ClinicalRepository clinical, AuditService audit, ObjectMapper json, PatientBilling bills) {
        this.clinical = clinical;
        this.audit = audit;
        this.json = json;
        this.bills = bills;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<PlanRow> list(UUID actor, String scope, UUID clinic, String patientName, int page, int size) {
        ClinicRepository.page(page,size);
        String name = ApiValidation.text(patientName,0,50);
        boolean manager = "CLINIC".equals(scope);
        if (!manager && !"SELF".equals(scope)) throw ApiException.invalid("请选择本人或本门店的治疗方案范围。");
        String role = manager ? "CLINIC_MANAGER" : "DOCTOR";
        var db = clinical.jdbc();
        if (!Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM role_grant WHERE user_id=? AND role=? AND revoked_at IS NULL)
            """,Boolean.class,actor,role))) throw ApiException.forbidden();
        String source = """
            FROM encounter e JOIN patient p ON p.id=e.patient_id
            JOIN clinic c ON c.id=e.clinic_id JOIN doctor d ON d.id=e.doctor_id
            LEFT JOIN LATERAL (
                SELECT content,published,created_at FROM treatment_plan_revision t
                WHERE t.encounter_id=e.id ORDER BY t.revision_no DESC LIMIT 1
            ) plan ON true
            WHERE EXISTS(SELECT 1 FROM role_grant g WHERE g.user_id=? AND g.role=?
                AND g.clinic_id=e.clinic_id AND g.revoked_at IS NULL)
              AND (? OR (d.user_id=? AND d.enabled))
              AND (?::uuid IS NULL OR e.clinic_id=?)
              AND strpos(p.name,?)>0
              AND (NOT ? OR plan.created_at IS NOT NULL OR e.status='IN_PROGRESS')
            """;
        var items = db.query("""
            SELECT e.id,e.appointment_id,p.name,c.name,d.display_name,
                CASE WHEN ? THEN NULL ELSE plan.content->>'title' END,
                CASE WHEN plan.created_at IS NULL THEN 'UNSTARTED' WHEN plan.published THEN 'PUBLISHED' ELSE 'DRAFT' END,
                e.status,e.started_at,COALESCE(plan.created_at,e.started_at) AS touched_at
            """ + source + " ORDER BY touched_at DESC,e.id LIMIT ? OFFSET ?",
            (r,n) -> new PlanRow(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),
                r.getString(5),r.getString(6),r.getString(7),r.getString(8),r.getObject(9,OffsetDateTime.class),r.getObject(10,OffsetDateTime.class)),
            manager,actor,role,manager,actor,clinic,clinic,name,manager,size,(long)page*size);
        return new Page<>(items,page,size,db.queryForObject("SELECT count(*) " + source,Long.class,actor,role,manager,actor,clinic,clinic,name,manager));
    }

    @Transactional
    public Editor editor(UUID actor, UUID encounterId) {
        var encounter = clinical.get(actor, encounterId);
        clinical.doctor(actor, encounter);
        var latest = revision(encounterId, false);
        var published = latest != null && latest.published() ? latest : revision(encounterId, true);
        return latest == null ? new Editor(0,null,"",false,null) :
            new Editor(latest.version(),latest.content(),latest.clinicianNote(),latest.published(),published == null ? null : published.createdAt());
    }

    @Transactional(readOnly = true)
    public Published published(UUID actor, UUID encounterId) {
        clinical.get(actor, encounterId);
        var result = revision(encounterId, true);
        if (result == null) throw ApiException.missing();
        return new Published(result.content(), result.createdAt());
    }

    UUID save(UUID actor, UUID encounterId, Save body, UUID request) {
        var encounter = clinical.lockDoctor(actor, encounterId);
        var content = body.content();
        if (body.publish() && (content.title().isBlank() || content.diagnosis().isBlank() || content.summary().isBlank())) {
            throw ApiException.invalid("发布前请填写方案名称、诊断结论和方案说明。");
        }
        if (content.teeth().stream().map(Tooth::number).distinct().count() != content.teeth().size()) {
            throw ApiException.invalid("牙位记录存在重复项。");
        }
        var total = content.items().stream().flatMap(item -> item.sessions().stream())
            .map(session -> Money.amount(session.fee())).reduce(BigDecimal.ZERO, BigDecimal::add);
        Money.bounded(total);
        var latest = revision(encounterId, false);
        long version = latest == null ? 0 : latest.version();
        ApiValidation.version(body.expectedVersion(), version);
        clinical.jdbc().update("""
            INSERT INTO treatment_plan_revision(encounter_id,revision_no,content,clinician_note,published,created_by)
            VALUES (?,?,?::jsonb,?,?,?)
            """, encounterId,version+1,json.writeValueAsString(content),body.clinicianNote().strip(),body.publish(),actor);
        if (body.publish()) bills.publishPlan(encounter.appointmentId(),encounterId,version+1,total);
        audit.success(actor,body.publish() ? "TREATMENT_PLAN_PUBLISHED" : "TREATMENT_PLAN_SAVED",
            "encounter",encounterId,encounter.clinicId(),request,List.of("revisionNo","published"));
        return encounterId;
    }

    private Revision revision(UUID id, boolean publishedOnly) {
        return clinical.jdbc().query("""
            SELECT revision_no,content,clinician_note,published,created_at FROM treatment_plan_revision
            WHERE encounter_id=? AND (NOT ? OR published)
            ORDER BY revision_no DESC LIMIT 1
            """, (r,n) -> new Revision(r.getLong(1),json.readValue(r.getString(2),Content.class),r.getString(3),
                r.getBoolean(4),r.getObject(5,OffsetDateTime.class)), id,publishedOnly).stream().findFirst().orElse(null);
    }
}
