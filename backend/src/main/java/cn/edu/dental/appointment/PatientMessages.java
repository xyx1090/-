package cn.edu.dental.appointment;

import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.BusinessClock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientMessages {
    public record Message(UUID id, String type, UUID appointmentId, UUID billId, String clinicName, String doctorName,
                          Integer number, String amount, OffsetDateTime sentAt, boolean active, boolean read) {}
    public record Inbox(List<Message> items, long total, long unread) {}
    private record Totals(long total, long unread) {}

    private static final String SOURCE = """
        WITH messages AS (
            SELECT ce.id,'CALL' AS type,a.id AS appointment_id,NULL::uuid AS bill_id,c.name AS clinic_name,
                d.display_name AS doctor_name,(ce.details->>'number')::int AS number,NULL::numeric AS amount,
                ce.occurred_at AS sent_at,(a.status='CHECKED_IN' AND a.start_at>=? AND a.start_at<?) AS active,
                opened.event_id IS NOT NULL AS read
        """+PatientCallMessages.SOURCE+"""
            UNION ALL
            SELECT n.id,'BILL',a.id,q.id,c.name,NULL,NULL,n.amount,n.sent_at,
                q.paid_at IS NULL AND q.total=n.amount AND n.sent_at>=q.updated_at AND NOT EXISTS (
                    SELECT 1 FROM invoice i WHERE i.encounter_id=q.encounter_id AND i.document_status='CONFIRMED'
                ), n.read_at IS NOT NULL
            FROM patient_bill_notice n JOIN patient_charge q ON q.id=n.charge_id JOIN appointment a ON a.id=q.appointment_id
            JOIN clinic c ON c.id=a.clinic_id JOIN patient p ON p.id=a.patient_id WHERE p.user_id=?
        )
        """;
    private final JdbcTemplate jdbc;
    private final BusinessClock clock;
    private final PatientCallMessages calls;

    PatientMessages(JdbcTemplate jdbc, BusinessClock clock, PatientCallMessages calls) {
        this.jdbc=jdbc;
        this.clock=clock;
        this.calls=calls;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Inbox list(UUID actor, int page, int size) {
        ClinicRepository.page(page,size);
        var day = clock.now().atZone(BusinessClock.ZONE).toLocalDate().atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var items = jdbc.query(SOURCE+"SELECT * FROM messages ORDER BY sent_at DESC,id DESC LIMIT ? OFFSET ?",
            (r,n) -> new Message(r.getObject("id",UUID.class),r.getString("type"),r.getObject("appointment_id",UUID.class),
                r.getObject("bill_id",UUID.class),r.getString("clinic_name"),r.getString("doctor_name"),
                r.getObject("number",Integer.class),r.getString("amount"),r.getObject("sent_at",OffsetDateTime.class),
                r.getBoolean("active"),r.getBoolean("read")),day,day.plusDays(1),actor,actor,size,(long)page*size);
        var totals = jdbc.queryForObject(SOURCE+"SELECT count(*),count(*) FILTER (WHERE NOT read) FROM messages",
            (r,n)->new Totals(r.getLong(1),r.getLong(2)),day,day.plusDays(1),actor,actor);
        return new Inbox(items,totals.total(),totals.unread());
    }

    @Transactional
    public void markRead(UUID actor, UUID message) {
        if (jdbc.update("""
            UPDATE patient_bill_notice n SET read_at=coalesce(n.read_at,clock_timestamp())
            FROM patient_charge q JOIN appointment a ON a.id=q.appointment_id JOIN patient p ON p.id=a.patient_id
            WHERE n.id=? AND n.charge_id=q.id AND p.user_id=?
            """,message,actor)==0) calls.markRead(actor,message);
    }
}
