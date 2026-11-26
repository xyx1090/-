package cn.edu.dental.appointment;

import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.BusinessClock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DoctorQueueService {
    public record Entry(UUID id, UUID clinicId, String clinicName, String patientName, String serviceName,
                        OffsetDateTime startAt, String status, Integer number, UUID encounterId) {
        boolean active() { return status.equals("IN_TREATMENT") || status.equals("CALLED"); }
    }

    private final AppointmentRepository appointments;
    private final AppointmentTransitionService flow;
    private final RoleGrantService roles;
    private final BusinessClock clock;

    DoctorQueueService(AppointmentRepository appointments, AppointmentTransitionService flow, RoleGrantService roles, BusinessClock clock) {
        this.appointments = appointments;
        this.flow = flow;
        this.roles = roles;
        this.clock = clock;
    }

    public void lock(UUID actor) {
        appointments.jdbc().query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
            rs -> {}, "dental:doctor-queue:" + actor);
    }

    private LocalDate today() { return clock.now().atZone(BusinessClock.ZONE).toLocalDate(); }

    @Transactional(readOnly = true)
    public List<Entry> today(UUID actor) { return entries(actor, today()); }

    private List<Entry> entries(UUID actor, LocalDate day) {
        if (!Boolean.TRUE.equals(appointments.jdbc().queryForObject("""
            SELECT EXISTS(SELECT 1 FROM doctor d JOIN role_grant g ON g.user_id=d.user_id
              WHERE d.user_id=? AND d.enabled AND g.role='DOCTOR' AND g.revoked_at IS NULL)
            """, Boolean.class, actor))) throw ApiException.forbidden();
        var from = day.atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        return appointments.jdbc().query("""
            SELECT a.id,a.clinic_id,c.name,p.name,a.service_name_snapshot,a.start_at,
                CASE WHEN a.status='CHECKED_IN' AND called.number IS NOT NULL THEN 'CALLED' ELSE a.status END AS queue_status,
                called.number,e.id AS encounter_id
            FROM appointment a JOIN doctor d ON d.id=a.doctor_id JOIN patient p ON p.id=a.patient_id
            JOIN clinic c ON c.id=a.clinic_id LEFT JOIN encounter e ON e.appointment_id=a.id
            LEFT JOIN LATERAL (
                SELECT (ce.details->>'number')::integer AS number
                FROM appointment_event ce JOIN appointment_event arrival
                  ON arrival.appointment_id=a.id AND arrival.id::text=ce.details->>'checkInEventId'
                WHERE ce.appointment_id=a.id AND ce.event_type='CALLED' AND ce.valid
                    AND arrival.event_type='CHECKED_IN' AND arrival.valid
                ORDER BY ce.recorded_at DESC,ce.id DESC LIMIT 1
            ) called ON true
            WHERE d.user_id=? AND d.enabled AND a.start_at>=? AND a.start_at<?
              AND EXISTS(SELECT 1 FROM role_grant g WHERE g.user_id=d.user_id AND g.clinic_id=a.clinic_id
                AND g.role='DOCTOR' AND g.revoked_at IS NULL)
            ORDER BY a.start_at,a.id
            """, (row, n) -> new Entry(row.getObject(1, UUID.class),row.getObject(2, UUID.class),row.getString(3),
                row.getString(4),row.getString(5),row.getObject(6, OffsetDateTime.class),row.getString(7),
                row.getObject(8, Integer.class),row.getObject(9, UUID.class)), actor, from, from.plusDays(1));
    }

    @Transactional(timeout = 10)
    public Entry call(UUID actor, UUID expected, UUID clinic, UUID request) {
        lock(actor);
        LocalDate day = today();
        List<Entry> rows = entries(actor, day);
        var active = rows.stream().filter(Entry::active).findFirst();
        if (active.isPresent()) {
            if (active.get().id().equals(expected) && active.get().status().equals("CALLED")) return active.get();
            throw ApiException.conflict("请先处理当前叫号或接诊。");
        }
        var next = rows.stream().filter(row -> row.status().equals("CHECKED_IN") && (clinic == null || row.clinicId().equals(clinic)))
            .findFirst().filter(row -> row.id().equals(expected))
            .orElseThrow(() -> ApiException.conflict("候诊名单已更新，请刷新后再叫号。"));
        var appointment = flow.lock(actor, next.id(), null);
        roles.doctorAssignment(appointment.doctorId(), appointment.clinicId());
        if (!appointment.status().equals("CHECKED_IN")) throw ApiException.conflict("候诊名单已更新，请刷新后再叫号。");
        var db = appointments.jdbc();
        var checkIn = db.queryForList("""
            SELECT id FROM appointment_event WHERE appointment_id=? AND event_type='CHECKED_IN' AND valid
            ORDER BY recorded_at DESC,id DESC LIMIT 1
            """, UUID.class, appointment.id()).stream().findFirst()
            .orElseThrow(() -> ApiException.conflict("缺少有效签到，无法叫号。"));
        // Include earlier calls even if an arrival was corrected or a clinic assignment changed.
        Integer number = db.queryForObject("""
            SELECT COALESCE(MAX((event.details->>'number')::integer),0)+1 FROM appointment_event event
            JOIN appointment a ON a.id=event.appointment_id
            WHERE event.event_type='CALLED' AND a.doctor_id=? AND (a.start_at AT TIME ZONE 'Asia/Shanghai')::date=?
            """, Integer.class, appointment.doctorId(), day);
        db.update("""
            INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,details)
            VALUES (?,?,'CALLED','CHECKED_IN','CHECKED_IN',?,?,jsonb_build_object('number',?::integer,'checkInEventId',?::text))
            """, UUID.randomUUID(),appointment.id(),flow.now(),actor,number,checkIn.toString());
        flow.touch(appointment);
        flow.audited(actor,appointment,"APPOINTMENT_CALLED",request);
        return new Entry(next.id(),next.clinicId(),next.clinicName(),next.patientName(),next.serviceName(),
            next.startAt(),"CALLED",number,next.encounterId());
    }

    public void requireNoOtherCall(UUID actor, BookingModels.Appointment target) {
        LocalDate day = today();
        if (!target.startAt().atZoneSameInstant(BusinessClock.ZONE).toLocalDate().equals(day)) return;
        if (entries(actor, day).stream().anyMatch(row -> row.status().equals("CALLED") && !row.id().equals(target.id()))) {
            throw ApiException.conflict("请先接诊已叫号的患者。");
        }
    }
}
