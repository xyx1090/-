package cn.edu.dental.material;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.AccessScope;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ApiValidation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MaterialRequestService implements AccessScope.ResourcePolicy {
    public record Item(String code, String name, String unit) {}
    public record Line(String code, String name, String unit, int quantity) {}
    public record LineInput(@NotNull @Pattern(regexp="[A-Z0-9-]{1,32}") String code,
                            @NotNull @Min(1) @Max(9999) Integer quantity) {}
    public record Save(@NotNull UUID clinicId, @NotNull @Pattern(regexp="NORMAL|URGENT") String priority,
                       @NotNull @Size(max=500) String purpose, @NotNull Boolean submit,
                       @NotNull @Min(0) Long expectedVersion,
                       @NotNull @Size(min=1,max=30) List<@NotNull @Valid LineInput> lines) {}
    public record Review(@NotNull @Pattern(regexp="APPROVED|REJECTED") String decision,
                         @NotNull @Size(max=500) String note, @NotNull @Min(1) Long expectedVersion) {}
    public record RequestRow(UUID id, long requestNo, UUID clinicId, String clinicName, UUID doctorId,
                             String doctorName, String priority, String purpose, String status, long version,
                             OffsetDateTime updatedAt, OffsetDateTime submittedAt, OffsetDateTime reviewedAt,
                             String reviewNote, int itemCount) {}
    public record Detail(RequestRow request, List<Line> lines) {}

    private static final String FROM = """
         FROM material_request r JOIN clinic c ON c.id=r.clinic_id JOIN doctor d ON d.id=r.doctor_id
        """;
    private static final String SELECT = """
        SELECT r.*, c.name AS clinic_name, d.display_name AS doctor_name,
            (SELECT count(*) FROM material_request_line l WHERE l.request_id=r.id) AS item_count
        """;
    private static final String OWNER = """
        (d.user_id=? AND d.enabled AND EXISTS (SELECT 1 FROM role_grant g WHERE g.user_id=d.user_id
            AND g.clinic_id=r.clinic_id AND g.role='DOCTOR' AND g.revoked_at IS NULL))
        """;
    private static final String MANAGER = """
        (r.status <> 'DRAFT' AND EXISTS (SELECT 1 FROM role_grant g WHERE g.user_id=?
            AND g.clinic_id=r.clinic_id AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL))
        """;
    private static final RowMapper<Item> ITEM = (r,n) -> new Item(r.getString("code"),r.getString("name"),r.getString("unit"));
    private static final RowMapper<RequestRow> REQUEST = (r,n) -> new RequestRow(ClinicRepository.id(r,"id"),r.getLong("request_no"),
        ClinicRepository.id(r,"clinic_id"),r.getString("clinic_name"),ClinicRepository.id(r,"doctor_id"),r.getString("doctor_name"),
        r.getString("priority"),r.getString("purpose"),r.getString("status"),r.getLong("version"),time(r,"updated_at"),
        time(r,"submitted_at"),time(r,"reviewed_at"),r.getString("review_note"),r.getInt("item_count"));

    private final JdbcTemplate db;
    private final RoleGrantService roles;
    private final AuditService audit;

    MaterialRequestService(JdbcTemplate db, RoleGrantService roles, AuditService audit) {
        this.db = db;
        this.roles = roles;
        this.audit = audit;
    }

    private static OffsetDateTime time(ResultSet r, String name) throws SQLException {
        return r.getObject(name,OffsetDateTime.class);
    }

    List<Item> items(UUID actor) {
        requireRole(actor,false);
        return db.query("SELECT code,name,unit FROM material_item WHERE enabled ORDER BY code",ITEM);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<RequestRow> list(UUID actor, String scope, UUID clinic, int page, int size) {
        ClinicRepository.page(page,size);
        boolean manager = "CLINIC".equals(scope);
        if (!manager && !"SELF".equals(scope)) throw ApiException.invalid("请选择本人或本门店的物料申请范围。");
        requireRole(actor,manager);
        String where = " WHERE " + (manager ? MANAGER : OWNER) + " AND (?::uuid IS NULL OR r.clinic_id=?)";
        return new Page<>(db.query(SELECT + FROM + where + " ORDER BY r.updated_at DESC,r.id LIMIT ? OFFSET ?",
            REQUEST,actor,clinic,clinic,size,(long)page*size),page,size,
            db.queryForObject("SELECT count(*)" + FROM + where,Long.class,actor,clinic,clinic));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail detail(UUID actor, UUID id) {
        var request = ClinicRepository.one(db.query(SELECT + FROM + " WHERE r.id=? AND (" + OWNER + " OR " + MANAGER + ")",
            REQUEST,id,actor,actor));
        var lines = db.query("""
            SELECT item_code,item_name,unit,quantity FROM material_request_line WHERE request_id=? ORDER BY item_code
            """,(r,n) -> new Line(r.getString(1),r.getString(2),r.getString(3),r.getInt(4)),id);
        return new Detail(request,lines);
    }

    UUID save(UUID actor, UUID id, Save input, UUID requestId) {
        boolean creating = id == null;
        if (creating) ApiValidation.version(input.expectedVersion(),0);
        RequestRow previous = creating ? null : scoped(actor,id,false,true);
        if (previous != null) {
            if (!previous.clinicId().equals(input.clinicId())) throw ApiException.invalid("已有申请的收货门店不可变更。");
            ApiValidation.version(input.expectedVersion(),previous.version());
            if (!List.of("DRAFT","REJECTED").contains(previous.status())) throw ApiException.conflict("当前申请状态不可编辑。");
        }
        UUID doctor = doctor(actor,input.clinicId());
        var enabled = db.queryForList("SELECT enabled FROM clinic WHERE id=? FOR SHARE",Boolean.class,input.clinicId());
        if (!Boolean.TRUE.equals(ClinicRepository.one(enabled))) throw ApiException.conflict("门店已停用。");
        String purpose = input.purpose().strip();
        if (input.submit() && purpose.isEmpty()) throw ApiException.invalid("提交前请填写申领用途。");
        if (input.lines().stream().map(LineInput::code).distinct().count()!=input.lines().size()) {
            throw ApiException.invalid("同种物料只允许填写一次。");
        }

        List<Line> lines = input.lines().stream().sorted(java.util.Comparator.comparing(LineInput::code)).map(line -> {
            var catalog = db.query("SELECT code,name,unit FROM material_item WHERE code=? AND enabled FOR SHARE",ITEM,line.code());
            if (catalog.isEmpty()) throw ApiException.invalid("物料 " + line.code() + " 已停用或不存在。");
            var item = catalog.getFirst();
            return new Line(item.code(),item.name(),item.unit(),line.quantity());
        }).toList();
        UUID key = creating ? UUID.randomUUID() : id;
        String status = input.submit() ? "SUBMITTED" : "DRAFT";
        if (creating) {
            db.update("""
                INSERT INTO material_request(id,clinic_id,doctor_id,priority,purpose,status,submitted_at)
                VALUES (?,?,?,?,?,?,CASE WHEN ? THEN clock_timestamp() END)
                """,key,input.clinicId(),doctor,input.priority(),purpose,status,input.submit());
        } else {
            db.update("""
                UPDATE material_request SET priority=?,purpose=?,status=?,version=version+1,
                  updated_at=clock_timestamp(),submitted_at=CASE WHEN ? THEN clock_timestamp() END,
                  reviewed_at=NULL,reviewed_by=NULL,review_note=NULL WHERE id=?
                """,input.priority(),purpose,status,input.submit(),key);
            db.update("DELETE FROM material_request_line WHERE request_id=?",key);
        }
        db.batchUpdate("""
            INSERT INTO material_request_line(request_id,item_code,item_name,unit,quantity) VALUES (?,?,?,?,?)
            """, lines.stream().map(line -> new Object[]{key,line.code(),line.name(),line.unit(),line.quantity()}).toList());
        audit.success(actor,input.submit() ? "MATERIAL_REQUEST_SUBMITTED" : "MATERIAL_REQUEST_DRAFT_SAVED",
            "material-request",key,input.clinicId(),requestId,List.of("status","priority","purpose","items"));
        return key;
    }

    UUID review(UUID actor, UUID id, Review input, UUID requestId) {
        var row = scoped(actor,id,true,true);
        roles.manager(actor,row.clinicId());
        ApiValidation.version(input.expectedVersion(),row.version());
        if (!row.status().equals("SUBMITTED")) throw ApiException.conflict("只有待审批申请可以审核。");
        String note = input.note().strip();
        if (input.decision().equals("REJECTED") && note.isEmpty()) throw ApiException.invalid("驳回申请需填写原因。");
        db.update("""
            UPDATE material_request SET status=?,review_note=?,reviewed_by=?,reviewed_at=clock_timestamp(),
              updated_at=clock_timestamp(),version=version+1 WHERE id=?
            """,input.decision(),note,actor,id);
        audit.success(actor,"MATERIAL_REQUEST_" + input.decision(),"material-request",id,row.clinicId(),requestId,List.of("status","reviewNote"));
        return id;
    }

    private RequestRow scoped(UUID actor, UUID id, boolean manager, boolean lock) {
        return ClinicRepository.one(db.query(SELECT + FROM + " WHERE r.id=? AND " + (manager ? MANAGER : OWNER)
            + (lock ? " FOR UPDATE OF r" : ""),REQUEST,id,actor));
    }

    private UUID doctor(UUID actor, UUID clinic) {
        var doctors = db.queryForList("SELECT id FROM doctor WHERE user_id=? AND enabled",UUID.class,actor);
        if (doctors.isEmpty() || !roles.has(actor,"DOCTOR",clinic)) throw ApiException.forbidden();
        UUID doctor = doctors.getFirst();
        roles.doctorAssignment(doctor,clinic);
        return doctor;
    }

    private void requireRole(UUID actor, boolean manager) {
        String sql = manager
            ? "SELECT EXISTS(SELECT 1 FROM role_grant WHERE user_id=? AND role='CLINIC_MANAGER' AND revoked_at IS NULL)"
            : """
              SELECT EXISTS(SELECT 1 FROM doctor d JOIN role_grant g ON g.user_id=d.user_id
                WHERE d.user_id=? AND d.enabled AND g.role='DOCTOR' AND g.revoked_at IS NULL)
              """;
        if (!Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,actor))) throw ApiException.forbidden();
    }

    @Override public boolean supports(String type) { return "material-request".equals(type); }

    @Override public void require(UUID actor, String scope, AccessScope.ResourceRef ref) {
        scoped(actor,ref.id(),scope.startsWith("material:review:"),false);
    }
}
