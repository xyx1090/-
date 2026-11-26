package cn.edu.dental.appointment;

import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.BusinessClock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientCallMessages {
    public record Message(UUID id, UUID appointmentId, String clinicName, String doctorName,
                          int number, OffsetDateTime calledAt, boolean active, boolean read) {}
    public record Inbox(List<Message> items, long total, long unread) {}
    private record Totals(long total, long unread) {}

    static final String SOURCE = """
        FROM appointment_event ce
        JOIN appointment a ON a.id=ce.appointment_id
        JOIN patient p ON p.id=a.patient_id
        JOIN clinic c ON c.id=a.clinic_id
        JOIN doctor d ON d.id=a.doctor_id
        JOIN appointment_event arrival ON arrival.appointment_id=a.id
            AND arrival.id::text=ce.details->>'checkInEventId'
            AND arrival.event_type='CHECKED_IN' AND arrival.valid
        LEFT JOIN patient_call_read opened ON opened.event_id=ce.id
        WHERE p.user_id=? AND ce.event_type='CALLED' AND ce.valid
        """;
    private final JdbcTemplate jdbc;
    private final BusinessClock clock;

    PatientCallMessages(JdbcTemplate jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Inbox list(UUID actor, int page, int size) {
        ClinicRepository.page(page,size);
        var today = clock.now().atZone(BusinessClock.ZONE).toLocalDate().atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var items = jdbc.query("""
            SELECT ce.id,a.id,c.name,d.display_name,(ce.details->>'number')::int,ce.occurred_at,
                (a.status='CHECKED_IN' AND a.start_at>=? AND a.start_at<?),opened.event_id IS NOT NULL
            """+SOURCE+" ORDER BY ce.occurred_at DESC,ce.id DESC LIMIT ? OFFSET ?",
            (r,n)->new Message(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),
                r.getInt(5),r.getObject(6,OffsetDateTime.class),r.getBoolean(7),r.getBoolean(8)),
            today,today.plusDays(1),actor,size,(long)page*size);
        var totals = jdbc.queryForObject("SELECT count(*),count(*) FILTER (WHERE opened.event_id IS NULL) "+SOURCE,
            (r,n)->new Totals(r.getLong(1),r.getLong(2)),actor);
        return new Inbox(items,totals.total(),totals.unread());
    }

    @Transactional
    public void markRead(UUID actor, UUID id) {
        boolean own = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 "+SOURCE+" AND ce.id=?)",
            Boolean.class,actor,id));
        if (!own) throw ApiException.missing();
        jdbc.update("INSERT INTO patient_call_read(event_id) VALUES (?) ON CONFLICT DO NOTHING",id);
    }
}
