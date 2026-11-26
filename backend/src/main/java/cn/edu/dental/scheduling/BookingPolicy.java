package cn.edu.dental.scheduling;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ApiValidation;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import static cn.edu.dental.clinic.CatalogModels.*;

@org.springframework.stereotype.Service
public class BookingPolicy {
    static final String START_LOCAL = "(s.start_at AT TIME ZONE 'Asia/Shanghai')";
    static final String END_LOCAL = "(s.end_at AT TIME ZONE 'Asia/Shanghai')";
    static final String WINDOW = """
        (%s::date=%s::date AND %s::time>=c.booking_open AND %s::time<=c.booking_close
            AND NOT EXISTS (SELECT 1 FROM booking_closure x WHERE x.clinic_id=c.id AND x.day=%s::date
                AND (x.doctor_id IS NULL OR x.doctor_id=s.doctor_id)))
        """.formatted(START_LOCAL,END_LOCAL,START_LOCAL,END_LOCAL,START_LOCAL);

    private final ClinicRepository repo;
    private final RoleGrantService roles;
    private final AuditService audit;

    public BookingPolicy(ClinicRepository repo,RoleGrantService roles,AuditService audit) {
        this.repo=repo;
        this.roles=roles;
        this.audit=audit;
    }

    public static String doctorFits(String doctor) {
        return "(NOT v.restrict_doctors OR EXISTS (SELECT 1 FROM service_doctor x WHERE x.service_id=v.id AND x.doctor_id="+doctor+"))";
    }

    static final String SERVICE_FITS = doctorFits("s.doctor_id")+" AND s.end_at-s.start_at>=v.duration_minutes*interval '1 minute'";

    public boolean inWindow(UUID clinic,UUID doctor,OffsetDateTime start,OffsetDateTime end) {
        return Boolean.TRUE.equals(repo.jdbc().queryForObject("""
            SELECT EXISTS (SELECT 1 FROM clinic c
            CROSS JOIN (VALUES (?::timestamptz,?::timestamptz,?::uuid)) s(start_at,end_at,doctor_id)
            WHERE c.id=? AND c.enabled AND
            """+WINDOW+")",Boolean.class,start,end,doctor,clinic));
    }

    public void requireWindow(UUID clinic,UUID doctor,OffsetDateTime start,OffsetDateTime end) {
        if (!inWindow(clinic,doctor,start,end)) throw ApiException.invalid("时段须在门店已配置的营业时间内，且当天没有停诊。");
    }

    public void requireFit(Slot slot,Service service) {
        if (Duration.between(slot.startAt(),slot.endAt()).toMinutes()<service.durationMinutes()
            || !Boolean.TRUE.equals(repo.jdbc().queryForObject("SELECT EXISTS(SELECT 1 FROM service_item v WHERE v.id=? AND "+doctorFits("?::uuid")+")",
                Boolean.class,service.id(),slot.doctorId()))) {
            throw new ApiException(409,"SLOT_UNAVAILABLE","该医生或时段不符合项目预约要求，请重新选择。");
        }
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ServiceRule serviceRule(UUID actor,UUID id) {
        Service service=repo.service(id,false);
        roles.manager(actor,service.clinicId());
        boolean restricted=Boolean.TRUE.equals(repo.jdbc().queryForObject("SELECT restrict_doctors FROM service_item WHERE id=?",Boolean.class,id));
        var doctors=repo.jdbc().queryForList("SELECT doctor_id FROM service_doctor WHERE service_id=? ORDER BY doctor_id",UUID.class,id);
        return new ServiceRule(service,!restricted,doctors);
    }

    public Service changeRule(UUID actor,UUID id,ServiceRuleWrite body,UUID request) {
        Service service=repo.service(id,false);
        roles.manager(actor,service.clinicId());
        List<UUID> doctors=body.allDoctors()?List.of():body.doctorIds().stream().map(ApiValidation::uuid).distinct().toList();
        if (!body.allDoctors() && doctors.isEmpty()) throw ApiException.invalid("请指定至少一位可接诊医生。");
        for (UUID doctor : doctors) roles.doctorAssignment(doctor,service.clinicId());
        ApiValidation.version(body.expectedVersion(),repo.service(id,true).version());
        repo.jdbc().update("""
            UPDATE service_item SET duration_minutes=?,restrict_doctors=?,booking_rule_configured=true,
                version=version+1,updated_at=clock_timestamp() WHERE id=?
            """,body.durationMinutes(),!body.allDoctors(),id);
        repo.jdbc().update("DELETE FROM service_doctor WHERE service_id=?",id);
        for (UUID doctor : doctors) {
            repo.jdbc().update("INSERT INTO service_doctor(service_id,clinic_id,doctor_id) VALUES (?,?,?)",id,service.clinicId(),doctor);
        }
        audit.success(actor,"SERVICE_BOOKING_RULE_UPDATED","service",id,service.clinicId(),request,List.of("durationMinutes","doctorIds"));
        return repo.service(id,false);
    }

    public Clinic changeHours(UUID actor,UUID clinic,BookingHoursWrite body,UUID request) {
        roles.manager(actor,clinic);
        ApiValidation.version(body.expectedVersion(),repo.clinic(clinic,true).version());
        if (!body.opensAt().isBefore(body.closesAt()) || body.opensAt().getSecond()!=0 || body.closesAt().getSecond()!=0
            || body.opensAt().getNano()!=0 || body.closesAt().getNano()!=0) throw ApiException.invalid("请填写当天精确到分钟的营业起止时间。");
        var format=DateTimeFormatter.ofPattern("HH:mm");
        repo.jdbc().update("UPDATE clinic SET business_hours_text=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",
            body.opensAt().format(format)+"—"+body.closesAt().format(format),clinic);
        audit.success(actor,"CLINIC_BOOKING_HOURS_UPDATED","clinic",clinic,clinic,request,List.of("businessHoursText"));
        return repo.clinic(clinic,false);
    }
}
