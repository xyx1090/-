package cn.edu.dental.shared;

import cn.edu.dental.appointment.PatientService;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.WebAccounts;
import cn.edu.dental.scheduling.BookingPolicy;
import cn.edu.dental.scheduling.SlotService;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import static cn.edu.dental.appointment.BookingModels.PatientWrite;
import static cn.edu.dental.clinic.CatalogModels.SlotCreate;

/** Runs inside the guarded demo seed transaction. */
@Component
class BookingDemoSeedRunner {
    private record DemoService(String key, String name, String price, boolean toothRequired, boolean staffOnly, int minutes, boolean restricted) {}

    private static final List<DemoService> SERVICES = List.of(
        new DemoService("exam", "演示口腔检查", "60.00", false,false,15,false),
        new DemoService("cleaning", "演示超声波洁牙", "158.00", false,false,30,false),
        new DemoService("filling", "演示树脂补牙", "220.00", true,false,45,true),
        new DemoService("surgery", "演示口腔手术", "300.00", true,true,60,true));
    private static final List<LocalTime> FIRST_DOCTOR = List.of(
        LocalTime.of(9, 0), LocalTime.of(10, 30), LocalTime.of(14, 0), LocalTime.of(15, 30));
    private static final List<LocalTime> SECOND_DOCTOR = List.of(
        LocalTime.of(9, 30), LocalTime.of(11, 0), LocalTime.of(14, 30), LocalTime.of(16, 0));

    private final ClinicRepository repo;
    private final SlotService slots;
    private final PatientService patients;
    private final WebAccounts accounts;
    private final AuditService audit;
    private final BusinessClock clock;
    private final BookingPolicy policy;

    BookingDemoSeedRunner(ClinicRepository repo, SlotService slots, PatientService patients, WebAccounts accounts,
                          AuditService audit, BusinessClock clock, BookingPolicy policy) {
        this.repo = repo;
        this.slots = slots;
        this.patients = patients;
        this.accounts = accounts;
        this.audit = audit;
        this.clock = clock;
        this.policy = policy;
    }

    void seed(Map<String, UUID> users, String staffPassword, String patientPassword) {
        UUID patient = users.get("booking-patient");
        if (patients.patientId(patient) == null) {
            patients.save(patient, new PatientWrite("虚构预约演示患者", "19900009901", "课程演示资料", 0L), UUID.randomUUID());
        }
        bindWebAccount(patient, "dental-booking-demo", patientPassword);

        var now = clock.now().atZone(BusinessClock.ZONE).toOffsetDateTime();
        for (int branch = 1; branch <= 2; branch++) {
            UUID clinic = DemoSeedRunner.stable("clinic-" + branch);
            if (!repo.clinic(clinic, true).enabled()) continue;
            UUID manager = users.get("manager-" + branch);
            for (String code : List.of("01","02","03")) {
                repo.jdbc().update("""
                    INSERT INTO dental_chair(id,clinic_id,code) VALUES (?,?,?)
                    ON CONFLICT (clinic_id,code) DO NOTHING
                    """,DemoSeedRunner.stable("chair-"+branch+"-"+code),clinic,code);
            }
            for (var service : SERVICES) {
                UUID id = DemoSeedRunner.stable("booking-service-" + branch + "-" + service.key());
                int added = repo.jdbc().update("""
                    INSERT INTO service_item(id,clinic_id,name,description,reference_price,tooth_required,enabled,staff_only)
                    VALUES (?,?,?,'虚构项目，仅供预约演示',?,?,true,?) ON CONFLICT (id) DO NOTHING
                    """, id, clinic, service.name(), new BigDecimal(service.price()), service.toothRequired(),service.staffOnly());
                if (added == 1) audit.success(manager, "SERVICE_CREATED", "service", id, clinic, UUID.randomUUID(), List.of("name", "referencePrice"));
            }
            UUID leadDoctor = null;
            for (int position = 1; position <= 2; position++) {
                int number = (branch - 1) * 2 + position;
                UUID user = users.get("doctor-" + number);
                var doctors = repo.jdbc().queryForList("""
                    SELECT d.id FROM doctor d JOIN app_user u ON u.id=d.user_id
                    JOIN role_grant g ON g.user_id=u.id AND g.clinic_id=? AND g.role='DOCTOR' AND g.revoked_at IS NULL
                    WHERE d.user_id=? AND d.enabled AND u.enabled FOR SHARE OF d,u,g
                    """, UUID.class, clinic, user);
                if (doctors.isEmpty()) continue;
                bindWebAccount(user, "dental-booking-doctor-" + number, staffPassword);
                UUID doctor = doctors.getFirst();
                if (position==1) leadDoctor = doctor;
                var times = position == 1 ? FIRST_DOCTOR : SECOND_DOCTOR;
                for (int day = 0; day <= 7; day++) {
                    var date=now.toLocalDate().plusDays(day);
                    for (LocalTime time : times) {
                        var start = date.atTime(time).atZone(BusinessClock.ZONE).toOffsetDateTime();
                        ensureSlot(manager, clinic, doctor, start, start.plusMinutes(30));
                    }
                    if (position==1) {
                        var filling=date.atTime(11,45).atZone(BusinessClock.ZONE).toOffsetDateTime();
                        var surgery=date.atTime(16,15).atZone(BusinessClock.ZONE).toOffsetDateTime();
                        ensureSlot(manager,clinic,doctor,filling,filling.plusMinutes(45));
                        ensureSlot(manager,clinic,doctor,surgery,surgery.plusHours(1));
                    }
                }
            }
            for (var service : SERVICES) {
                if (service.restricted() && leadDoctor==null) continue;
                UUID id = DemoSeedRunner.stable("booking-service-" + branch + "-" + service.key());
                int changed=repo.jdbc().update("""
                    UPDATE service_item SET duration_minutes=?,restrict_doctors=?,booking_rule_configured=true,
                        version=version+1,updated_at=clock_timestamp() WHERE id=? AND NOT booking_rule_configured
                    """,service.minutes(),service.restricted(),id);
                if (changed==1 && service.restricted()) repo.jdbc().update("""
                    INSERT INTO service_doctor(service_id,clinic_id,doctor_id) VALUES (?,?,?) ON CONFLICT DO NOTHING
                    """,id,clinic,leadDoctor);
            }
        }
    }

    private void ensureSlot(UUID manager, UUID clinic, UUID doctor, OffsetDateTime start, OffsetDateTime end) {
        if (!start.toInstant().isAfter(clock.now()) || !policy.inWindow(clinic,doctor,start,end)) return;
        boolean exists = Boolean.TRUE.equals(repo.jdbc().queryForObject("""
            SELECT EXISTS(SELECT 1 FROM appointment_slot WHERE doctor_id=? AND
              ((status<>'RETIRED' AND start_at<? AND end_at>?) OR (clinic_id=? AND start_at=? AND end_at=?)))
            """, Boolean.class, doctor, end, start, clinic, start, end));
        if (!exists) slots.create(manager, clinic, new SlotCreate(doctor.toString(), start, end), UUID.randomUUID());
    }

    void bindWebAccount(UUID user, String username, String password) {
        if (!Boolean.TRUE.equals(repo.jdbc().queryForObject(
                "SELECT EXISTS(SELECT 1 FROM web_credential WHERE user_id=?)", Boolean.class, user))) {
            accounts.bind(username, user, password);
        }
    }
}
