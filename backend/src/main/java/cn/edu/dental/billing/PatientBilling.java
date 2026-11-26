package cn.edu.dental.billing;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.AccessScope;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.BusinessClock;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static cn.edu.dental.billing.BillingRepository.id;
import static cn.edu.dental.billing.BillingRepository.money;
import static cn.edu.dental.billing.BillingRepository.time;

@Service
public class PatientBilling implements AccessScope.ResourcePolicy {
    public static final String RESOURCE = "patient-charge";
    public record Bill(UUID id, String kind, UUID appointmentId, String title, String clinicName,
                       String totalAmount, String receivedAmount, String refundedAmount, String status,
                       boolean payable, boolean reimbursable, OffsetDateTime createdAt, OffsetDateTime paidAt, long version) {}
    public record Reimbursement(UUID id, String title, String clinicName, String patientName, String amount,
                                boolean demo, OffsetDateTime paidAt, OffsetDateTime issuedAt) {}
    private record Payment(UUID appointmentId, UUID encounterId, UUID clinicId, long version, OffsetDateTime paidAt) {}

    private static final Set<String> KINDS = Set.of("REGISTRATION","TREATMENT_PLAN","INVOICE");
    private static final Set<String> STATUSES = Set.of("PENDING","PAID","PARTIALLY_REFUNDED","REFUNDED","CANCELLED","NO_PAYMENT_DUE");
    private static final String CONFIRMED_INVOICE = "SELECT 1 FROM invoice i WHERE i.encounter_id=q.encounter_id AND i.document_status='CONFIRMED'";
    private static final String CHARGES = """
        SELECT q.id,q.kind,a.id AS appointment_id,
            CASE q.kind WHEN 'REGISTRATION' THEN '挂号费' ELSE '治疗方案费用' END AS title,
            c.name AS clinic_name,p.name AS patient_name,q.total AS total_amount,
            CASE WHEN q.paid_at IS NULL THEN 0::numeric(12,2) ELSE q.total END AS received_amount,
            0::numeric(12,2) AS refunded_amount,
            CASE WHEN q.paid_at IS NOT NULL THEN 'PAID'
                 WHEN a.status IN ('PATIENT_CANCELLED','CLINIC_CANCELLED','RESCHEDULED','NO_SHOW') THEN 'CANCELLED'
                 WHEN q.total=0 THEN 'NO_PAYMENT_DUE' ELSE 'PENDING' END AS status,
            q.updated_at AS created_at,q.paid_at,q.version
        FROM patient_charge q JOIN appointment a ON a.id=q.appointment_id JOIN patient p ON p.id=a.patient_id
        JOIN clinic c ON c.id=coalesce(q.paid_clinic_id,a.clinic_id)
        WHERE p.user_id=? AND (q.kind='REGISTRATION' OR q.paid_at IS NOT NULL OR (q.total>0 AND NOT EXISTS (
        """ + CONFIRMED_INVOICE + ")))";
    private static final String INVOICES = """
        SELECT i.id,'INVOICE' AS kind,e.appointment_id,'诊疗账单' AS title,c.name AS clinic_name,p.name AS patient_name,
            i.total_amount,coalesce(pay.amount,0.00) AS received_amount,coalesce(ref.amount,0.00) AS refunded_amount,
            CASE WHEN i.document_status='VOIDED' THEN 'CANCELLED' WHEN i.total_amount=0 THEN 'NO_PAYMENT_DUE'
                 WHEN pay.amount IS NULL THEN 'PENDING' WHEN ref.amount=pay.amount THEN 'REFUNDED'
                 WHEN ref.amount>0 THEN 'PARTIALLY_REFUNDED' ELSE 'PAID' END AS status,
            i.confirmed_at AS created_at,pay.paid_at,i.version
        FROM invoice i JOIN patient p ON p.id=i.patient_id JOIN encounter e ON e.id=i.encounter_id
        JOIN clinic c ON c.id=i.clinic_id
        LEFT JOIN LATERAL (SELECT sum(amount) AS amount,max(occurred_at) AS paid_at
            FROM receipt WHERE invoice_id=i.id AND valid) pay ON true
        LEFT JOIN LATERAL (SELECT sum(amount) AS amount FROM refund WHERE invoice_id=i.id AND valid) ref ON true
        WHERE p.user_id=?
        """;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final BusinessClock clock;

    public PatientBilling(JdbcTemplate jdbc, AuditService audit, BusinessClock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    // Runs inside the booking transaction, including rescheduling.
    public void register(UUID appointment, UUID previous) {
        if (previous!=null && jdbc.update("""
            UPDATE patient_charge SET appointment_id=?,version=version+1
            WHERE appointment_id=? AND kind='REGISTRATION'
            """,appointment,previous)==1) return;
        jdbc.update("""
            INSERT INTO patient_charge(appointment_id,kind,total)
            SELECT a.id,'REGISTRATION',c.registration_fee FROM appointment a JOIN clinic c ON c.id=a.clinic_id WHERE a.id=?
            """,appointment);
    }

    // Publishing and issuing an encounter invoice both hold the encounter lock.
    public void publishPlan(UUID appointment, UUID encounter, long revision, BigDecimal total) {
        var changed = jdbc.queryForList("""
            INSERT INTO patient_charge AS q(appointment_id,encounter_id,plan_revision,kind,total)
            VALUES (?,?,?,'TREATMENT_PLAN',?)
            ON CONFLICT (encounter_id) WHERE kind='TREATMENT_PLAN' DO UPDATE SET
                total=excluded.total, plan_revision=excluded.plan_revision, version=q.version+1, updated_at=clock_timestamp()
            WHERE q.paid_at IS NULL AND q.total<>excluded.total
            RETURNING id
            """,UUID.class,appointment,encounter,revision,total);
        if (total.signum()>0 && !changed.isEmpty()) {
            jdbc.update("""
                INSERT INTO patient_bill_notice(charge_id,amount)
                SELECT q.id,q.total FROM patient_charge q WHERE q.id=? AND NOT EXISTS (
                """+CONFIRMED_INVOICE+")",changed.getFirst());
        }
    }

    public void preventDuplicateInvoice(UUID encounter) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM patient_charge WHERE encounter_id=? AND paid_at IS NOT NULL)
            """,Boolean.class,encounter))) {
            throw new ApiException(409,"BILLING_CONFLICT","此就诊的治疗方案已在小程序完成演示缴费，请勿重复收费。");
        }
    }

    private static boolean reimbursable(ResultSet row) throws SQLException {
        return Set.of("PAID","PARTIALLY_REFUNDED").contains(row.getString("status"))
            && row.getBigDecimal("received_amount").compareTo(row.getBigDecimal("refunded_amount"))>0;
    }

    private static Bill bill(ResultSet row) throws SQLException {
        String kind = row.getString("kind");
        String status = row.getString("status");
        return new Bill(id(row,"id"),kind,id(row,"appointment_id"),row.getString("title"),row.getString("clinic_name"),
            money(row,"total_amount"),money(row,"received_amount"),money(row,"refunded_amount"),status,
            status.equals("PENDING") && !kind.equals("INVOICE"),reimbursable(row),time(row,"created_at"),
            time(row,"paid_at"),row.getLong("version"));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page<Bill> list(UUID actor, UUID appointment, String kind, String status, int page, int size) {
        ClinicRepository.page(page,size);
        if ((kind!=null && !KINDS.contains(kind)) || (status!=null && !STATUSES.contains(status))) {
            throw ApiException.invalid("账单类型或状态不正确。");
        }
        String source = " FROM ("+CHARGES+" UNION ALL "+INVOICES+") bills WHERE "
            +"(?::uuid IS NULL OR appointment_id=?) AND (?::text IS NULL OR kind=?)"
            +" AND (?::text IS NULL OR status=? OR (?='PAID' AND status='PARTIALLY_REFUNDED'))";
        var items = jdbc.query("SELECT *"+source+" ORDER BY greatest(created_at,paid_at) DESC,id LIMIT ? OFFSET ?",
            (row,n)->bill(row),actor,actor,appointment,appointment,kind,kind,status,status,status,size,(long)page*size);
        long count = jdbc.queryForObject("SELECT count(*)"+source,Long.class,
            actor,actor,appointment,appointment,kind,kind,status,status,status);
        return new Page<>(items,page,size,count);
    }

    public Bill charge(UUID actor, UUID charge) {
        return ClinicRepository.one(jdbc.query("SELECT * FROM ("+CHARGES+") q WHERE id=?",
            (row,n)->bill(row),actor,charge));
    }

    @Override public boolean supports(String type) { return RESOURCE.equals(type); }
    @Override public void require(UUID actor, String scope, AccessScope.ResourceRef resource) { payment(actor,resource.id(),false); }

    private Payment payment(UUID actor, UUID charge, boolean lock) {
        return ClinicRepository.one(jdbc.query("""
            SELECT a.id,q.encounter_id,a.clinic_id,q.version,q.paid_at
            FROM patient_charge q JOIN appointment a ON a.id=q.appointment_id JOIN patient p ON p.id=a.patient_id
            WHERE q.id=? AND p.user_id=?
            """+(lock?" FOR UPDATE OF q":""),(r,n)->new Payment(r.getObject(1,UUID.class),id(r,"encounter_id"),
                id(r,"clinic_id"),r.getLong("version"),time(r,"paid_at")),charge,actor));
    }

    public UUID pay(UUID actor, UUID charge, long expectedVersion, UUID request) {
        var before = payment(actor,charge,false);
        lockBillSource(before.encounterId()==null?"appointment":"encounter",before.encounterId()==null?before.appointmentId():before.encounterId());
        var current = payment(actor,charge,true);
        if (current.paidAt()!=null) return charge;
        ApiValidation.version(expectedVersion,current.version());
        if (!current.appointmentId().equals(before.appointmentId()) || !charge(actor,charge).payable()) {
            throw new ApiException(409,"BILLING_CONFLICT","账单已更新或已停止缴费，请刷新后查看。");
        }
        jdbc.update("""
            UPDATE patient_charge SET paid_at=?,paid_clinic_id=?,version=version+1 WHERE id=?
            """,clock.timestamp(),current.clinicId(),charge);
        audit.success(actor,"PATIENT_DEMO_PAYMENT","patient-charge",charge,current.clinicId(),request,List.of("paidAt"));
        return charge;
    }

    private void lockBillSource(String table, UUID id) {
        jdbc.queryForList("SELECT id FROM "+table+" WHERE id=? FOR UPDATE",UUID.class,id);
    }

    @Transactional
    public Reimbursement issue(UUID actor, UUID id, String kind) {
        if (!KINDS.contains(kind)) throw ApiException.invalid("账单类型不正确。");
        boolean invoice = "INVOICE".equals(kind);
        if (invoice) {
            ClinicRepository.one(jdbc.query("""
                SELECT i.id FROM invoice i JOIN patient p ON p.id=i.patient_id
                WHERE i.id=? AND p.user_id=? FOR UPDATE OF i
                """,(r,n)->r.getObject(1,UUID.class),id,actor));
        } else {
            payment(actor,id,true);
        }
        String source = " FROM ("+(invoice?INVOICES:CHARGES)+") bill WHERE id=? AND kind=?"
            +" AND status IN ('PAID','PARTIALLY_REFUNDED') AND received_amount>refunded_amount";
        jdbc.update("""
            INSERT INTO patient_reimbursement(charge_id,invoice_id,amount,title,patient_name,clinic_name,paid_at)
            SELECT ?,?,received_amount-refunded_amount,title,patient_name,clinic_name,paid_at
            """+source+" ON CONFLICT DO NOTHING",invoice?null:id,invoice?id:null,actor,id,kind);
        var records = jdbc.query("""
            SELECT r.* FROM patient_reimbursement r JOIN (
              SELECT received_amount-refunded_amount AS net
            """+source+"""
            ) latest ON r.amount=latest.net
            WHERE r.charge_id IS NOT DISTINCT FROM ?::uuid AND r.invoice_id IS NOT DISTINCT FROM ?::uuid
            """,(r,n)->new Reimbursement(id(r,"id"),r.getString("title"),r.getString("clinic_name"),
                r.getString("patient_name"),money(r,"amount"),!invoice,time(r,"paid_at"),time(r,"issued_at")),
            actor,id,kind,invoice?null:id,invoice?id:null);
        if (records.isEmpty()) throw new ApiException(409,"BILLING_CONFLICT","该账单当前没有可开具报销单的实付金额。");
        return records.getFirst();
    }
}
