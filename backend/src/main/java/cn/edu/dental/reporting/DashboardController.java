package cn.edu.dental.reporting;

import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.ApiException;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.BusinessClock;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.reporting.ReportModels.object;

@RestController
@RequestMapping("/api/v1/reports/dashboard")
public class DashboardController {
    private final JdbcTemplate jdbc;
    private final RoleGrantService roles;

    public DashboardController(JdbcTemplate jdbc, RoleGrantService roles) {
        this.jdbc = jdbc;
        this.roles = roles;
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> dashboard(HttpServletRequest request, @RequestParam List<String> clinicIds,
                                         @RequestParam LocalDate date, @RequestParam(defaultValue = "7") int days) {
        if (!Set.of(7, 14, 30).contains(days) || date.getYear() < 2000 || date.getYear() > 2100
                || clinicIds.isEmpty() || clinicIds.size() > 100) throw ApiException.invalid("请选择有效的门店和日期范围");
        UUID actor = IdentityController.actor(request).userId();
        var ids = new LinkedHashSet<UUID>();
        boolean admin = roles.has(actor, "CHAIN_ADMIN", null);
        for (String value : clinicIds) {
            UUID id = ApiValidation.uuid(value);
            if (!ids.add(id)) throw ApiException.invalid("门店不能重复");
            if (!admin && !roles.has(actor, "CLINIC_MANAGER", id)) throw ApiException.forbidden();
        }
        String clinics = "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
        var stores = jdbc.queryForList("SELECT id,name FROM clinic WHERE id=ANY(?::uuid[]) ORDER BY name", clinics);
        if (stores.size() != ids.size()) throw ApiException.missing();
        var from = date.minusDays(2L * days - 1).atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var until = date.plusDays(1).atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var schedule = jdbc.queryForList("""
            SELECT clinic_id AS "clinicId", to_char(start_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD') AS day,
                   count(*) AS appointments,
                   count(*) FILTER (WHERE status='BOOKED' AND confirmation_status='UNCONFIRMED') AS pending
            FROM appointment WHERE clinic_id=ANY(?::uuid[]) AND start_at>=? AND start_at<? GROUP BY clinic_id,day
            """, clinics, from, until);
        var arrivals = jdbc.queryForList("""
            WITH visits AS (
                SELECT appointment.clinic_id, appointment.patient_id, event.occurred_at
                FROM appointment_event event JOIN appointment ON appointment.id=event.appointment_id
                WHERE appointment.clinic_id=ANY(?::uuid[]) AND event.valid AND event.event_type='CHECKED_IN'
            ), first_visit AS (
                SELECT DISTINCT ON (patient_id) patient_id, clinic_id, occurred_at
                FROM visits ORDER BY patient_id, occurred_at, clinic_id
            )
            SELECT visits.clinic_id AS "clinicId", to_char(visits.occurred_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD') AS day,
                   count(DISTINCT visits.patient_id) AS visits, count(DISTINCT first_visit.patient_id) AS new
            FROM visits LEFT JOIN first_visit ON first_visit.patient_id=visits.patient_id
                AND first_visit.occurred_at=visits.occurred_at AND first_visit.clinic_id=visits.clinic_id
            WHERE visits.occurred_at>=? AND visits.occurred_at<? GROUP BY visits.clinic_id,day
            """, clinics, from, until);
        var revenue = jdbc.queryForList("""
            WITH money AS (
                SELECT clinic_id,invoice_id,occurred_at,amount FROM receipt
                  WHERE valid AND clinic_id=ANY(?::uuid[]) AND occurred_at>=? AND occurred_at<?
                UNION ALL
                SELECT clinic_id,invoice_id,occurred_at,-amount FROM refund
                  WHERE valid AND clinic_id=ANY(?::uuid[]) AND occurred_at>=? AND occurred_at<?
            )
            SELECT money.clinic_id AS "clinicId", to_char(money.occurred_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD') AS day,
                   doctor.id AS "doctorId", doctor.display_name AS "doctorName", sum(money.amount) AS revenue
            FROM money JOIN invoice ON invoice.id=money.invoice_id JOIN encounter ON encounter.id=invoice.encounter_id
            JOIN doctor ON doctor.id=encounter.doctor_id GROUP BY money.clinic_id,day,doctor.id
            """, clinics, from, until, clinics, from, until);
        var demoPayments = jdbc.queryForList("""
            SELECT paid_clinic_id AS "clinicId", to_char(paid_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD') AS day,
                   count(*) AS count, sum(total) AS amount
            FROM patient_charge
            WHERE paid_clinic_id=ANY(?::uuid[]) AND paid_at>=? AND paid_at<?
            GROUP BY paid_clinic_id,day ORDER BY day,paid_clinic_id
            """, clinics, from, until);
        var reviews = jdbc.queryForList("""
            SELECT clinic_id AS "clinicId", count(*) AS count FROM invoice
            WHERE clinic_id=ANY(?::uuid[]) AND document_status='CONFIRMED' AND needs_review GROUP BY clinic_id
            """, clinics);
        return object("date", date, "days", days, "stores", stores, "schedule", schedule,
                      "arrivals", arrivals, "revenue", revenue, "demoPayments", demoPayments, "reviews", reviews);
    }
}
