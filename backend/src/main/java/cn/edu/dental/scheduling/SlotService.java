package cn.edu.dental.scheduling;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static cn.edu.dental.clinic.CatalogModels.*;
import static cn.edu.dental.scheduling.BookingPolicy.*;

@Service
public class SlotService {
    private final ClinicRepository repo;private final RoleGrantService roles;private final AuditService audit;private final BusinessClock clock;
    private final SlotOccupancyPort occupancy;
    private final BookingPolicy booking;
    public SlotService(ClinicRepository repo,RoleGrantService roles,AuditService audit,BusinessClock clock,BookingPolicy booking,List<SlotOccupancyPort> providers) {
        this.repo=repo;this.roles=roles;this.audit=audit;this.clock=clock;
        this.booking=booking;
        if(providers.size()>1)throw new IllegalStateException("预约占用实现必须唯一");
        this.occupancy=providers.isEmpty()?new SlotOccupancyPort(){public boolean hasHistory(UUID id){return false;}public boolean occupied(UUID id){return false;}public String occupiedSql(String alias){return "false";}}:providers.getFirst();
    }
    private String available() {
        return "s.status='OPEN' AND s.start_at>clock_timestamp() AND c.enabled AND d.enabled AND u.enabled AND "+WINDOW
            +" AND EXISTS (SELECT 1 FROM service_item v WHERE v.clinic_id=s.clinic_id AND v.enabled AND "+SERVICE_FITS+")"
            +" AND EXISTS (SELECT 1 FROM role_grant g WHERE g.user_id=d.user_id AND g.clinic_id=s.clinic_id AND g.role='DOCTOR' AND g.revoked_at IS NULL) AND NOT ("+occupancy.occupiedSql("s")+")";
    }
    private String select() {
        return "SELECT s.*,("+available()+") AS available, chair.code AS chair_code"
            +" FROM appointment_slot s JOIN clinic c ON c.id=s.clinic_id JOIN doctor d ON d.id=s.doctor_id"
            +" JOIN app_user u ON u.id=d.user_id LEFT JOIN dental_chair chair ON chair.id=s.chair_id";
    }
    private static final RowMapper<Slot> SLOT=(r,n)->new Slot(ClinicRepository.id(r,"id"),ClinicRepository.id(r,"clinic_id"),ClinicRepository.id(r,"doctor_id"),r.getObject("start_at",OffsetDateTime.class),r.getObject("end_at",OffsetDateTime.class),r.getString("status"),r.getBoolean("available"),r.getLong("version"),
        r.getString("schedule_kind"),r.getString("schedule_title"),ClinicRepository.id(r,"chair_id"),r.getString("chair_code"));
    public Slot get(UUID id,boolean lock) { return ClinicRepository.one(repo.jdbc().query(select()+" WHERE s.id=?"+(lock?" FOR UPDATE OF s":""),SLOT,id)); }
    public UUID authorizedClinic(UUID actor,UUID id) {
        var clinics=repo.jdbc().queryForList("SELECT s.clinic_id FROM appointment_slot s JOIN role_grant g ON g.clinic_id=s.clinic_id WHERE s.id=? AND g.user_id=? AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL",UUID.class,id,actor);
        if(clinics.isEmpty()) { roles.manager(actor,new UUID(0,0));throw ApiException.missing(); }
        roles.manager(actor,clinics.getFirst());return clinics.getFirst();
    }
    private void interval(OffsetDateTime start,OffsetDateTime end,boolean future) {
        if(start==null || end==null || !end.isAfter(start) || start.getYear()<1 || end.getYear()>9999)throw ApiException.invalid("号源时间区间不正确");
        if(future && !start.toInstant().isAfter(clock.now()))throw ApiException.invalid("号源开始时间必须在未来");
    }
    public Slot create(UUID actor,UUID clinic,SlotCreate value,UUID request) {
        roles.manager(actor,clinic);if(!repo.clinic(clinic,true).enabled())throw new ApiException(409,"INVALID_TRANSITION","门店已停用");
        UUID doctor=ApiValidation.uuid(value.doctorId());roles.doctorAssignment(doctor,clinic);interval(value.startAt(),value.endAt(),true);
        booking.requireWindow(clinic,doctor,value.startAt(),value.endAt());
        UUID id=UUID.randomUUID();
        repo.jdbc().update("INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by) VALUES (?,?,?,?,?,'OPEN',?)",id,clinic,doctor,value.startAt(),value.endAt(),actor);
        audit.success(actor,"SLOT_CREATED","slot",id,clinic,request,List.of("startAt","endAt"));return get(id,false);
    }
    public Slot update(UUID actor,UUID id,SlotUpdate value,UUID request) {
        UUID clinic=authorizedClinic(actor,id);Slot old=get(id,true);repo.clinic(clinic,true);ApiValidation.version(value.expectedVersion(),old.version());
        if (old.scheduleKind()!=null) throw ApiException.conflict("请在排班日历中修改或释放内部排班。");
        boolean changed=!old.startAt().toInstant().equals(value.startAt().toInstant()) || !old.endAt().toInstant().equals(value.endAt().toInstant());
        if(changed && occupancy.hasHistory(id))throw new ApiException(409,"INVALID_TRANSITION","号源已有预约历史，请通过改约调整安排");
        if("RETIRED".equals(value.status()) && occupancy.occupied(id))throw new ApiException(409,"SLOT_UNAVAILABLE","号源仍有有效预约，不能退役");
        interval(value.startAt(),value.endAt(),changed || value.status().equals("OPEN"));
        if(changed || value.status().equals("OPEN")) {
            roles.doctorAssignment(old.doctorId(),clinic);
            booking.requireWindow(clinic,old.doctorId(),value.startAt(),value.endAt());
        }
        repo.jdbc().update("UPDATE appointment_slot SET start_at=?,end_at=?,status=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",value.startAt(),value.endAt(),value.status(),id);
        audit.success(actor,"SLOT_UPDATED","slot",id,clinic,request,List.of("startAt","endAt","status"));return get(id,false);
    }
    private void authorizeSchedule(UUID actor, Slot slot) {
        if (roles.has(actor,"CLINIC_MANAGER",slot.clinicId())) {
            roles.manager(actor,slot.clinicId());
        } else if (!roles.assignedDoctor(actor,slot.doctorId(),slot.clinicId())) {
            throw ApiException.missing();
        }
    }

    public Slot authorizedScheduleSlot(UUID actor, UUID id) {
        Slot slot = get(id,false);
        authorizeSchedule(actor,slot);
        return slot;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ScheduleSlot schedule(UUID actor, UUID id) {
        Slot slot = authorizedScheduleSlot(actor,id);
        return new ScheduleSlot(slot,availableChairs(slot));
    }

    public List<ChairAvailability> availableChairs(Slot slot) {
        return repo.jdbc().query("""
            SELECT c.id,c.code,NOT EXISTS(
                SELECT 1 FROM appointment_slot s WHERE s.chair_id=c.id AND s.id<>?
                AND tstzrange(s.start_at,s.end_at,'[)') && tstzrange(?::timestamptz,?::timestamptz,'[)')
            ) AS available
            FROM dental_chair c WHERE c.clinic_id=? AND c.enabled ORDER BY c.code
            """,(r,n) -> new ChairAvailability(ClinicRepository.id(r,"id"),r.getString("code"),r.getBoolean("available")),
            slot.id(),slot.startAt(),slot.endAt(),slot.clinicId());
    }

    public UUID requireChair(Slot slot, UUID chair) {
        if (repo.jdbc().queryForList("""
            SELECT id FROM dental_chair WHERE id=? AND clinic_id=? AND enabled FOR SHARE
            """,UUID.class,chair,slot.clinicId()).isEmpty()) throw ApiException.invalid("请选择本门店可用的牙椅。");
        return chair;
    }

    public Slot writeSchedule(UUID actor, UUID id, SlotScheduleWrite body, UUID request) {
        Slot slot = get(id,true);
        authorizeSchedule(actor,slot);
        ApiValidation.version(body.expectedVersion(),slot.version());
        interval(slot.startAt(),slot.endAt(),true);
        if (occupancy.occupied(id)) throw ApiException.conflict("该时段已有患者预约，请先通过预约详情改约。");

        boolean release = "OPEN".equals(body.kind());
        if (release && slot.scheduleKind()==null) throw ApiException.conflict("该时段没有可释放的内部排班。");
        if (!release && slot.scheduleKind()==null && !slot.available()) throw ApiException.conflict("该时段已不可预约，请刷新排班。");
        String title = release ? null : ApiValidation.text(body.title(),1,100);
        UUID chair = release || body.chairId()==null ? null : ApiValidation.uuid(body.chairId());
        if ("SURGERY".equals(body.kind())) throw ApiException.invalid("请关联患者并创建手术预约。");
        if (chair!=null) requireChair(slot,chair);
        repo.jdbc().update("""
            UPDATE appointment_slot SET status=?,schedule_kind=?,schedule_title=?,chair_id=?,
                version=version+1,updated_at=clock_timestamp() WHERE id=?
            """,release?"OPEN":"CLOSED",release?null:body.kind(),title,chair,id);
        audit.success(actor,release?"SLOT_SCHEDULE_RELEASED":"SLOT_SCHEDULE_SAVED","slot",id,slot.clinicId(),request,
            List.of("status","scheduleKind","scheduleTitle","chairId"));
        return get(id,false);
    }

    public Page<Slot> list(UUID actor,UUID clinic,OffsetDateTime from,OffsetDateTime to,UUID doctor,UUID service,boolean includeClosed,boolean includeScheduleBlocks,int page,int size) {
        ClinicRepository.page(page,size);interval(from,to,false);
        if (includeClosed) roles.manager(actor,clinic);
        else if (includeScheduleBlocks) {
            if (!roles.has(actor,"CLINIC_MANAGER",clinic) && !roles.assignedDoctor(actor,doctor,clinic)) throw ApiException.forbidden();
        } else if (!repo.clinic(clinic,false).enabled()) throw ApiException.missing();
        String offered="EXISTS (SELECT 1 FROM service_item v WHERE v.clinic_id=s.clinic_id AND v.enabled"
            +(includeClosed || includeScheduleBlocks?"":" AND NOT v.staff_only")
            +" AND ";
        String visibility = includeClosed
            ? " AND (?::uuid IS NULL OR "+offered+"v.id=? AND "+SERVICE_FITS+"))"
            : " AND (("+available()+" AND "+offered+"(?::uuid IS NULL OR v.id=?) AND "+SERVICE_FITS+"))"
                +(includeScheduleBlocks && service==null?" OR s.schedule_kind IS NOT NULL":"")+")";
        String startBound = includeScheduleBlocks ? "s.end_at>?" : "s.start_at>=?";
        String where=" WHERE s.clinic_id=? AND "+startBound+" AND s.start_at<? AND (?::uuid IS NULL OR s.doctor_id=?)"+visibility;
        List<Slot> items=repo.jdbc().query(select()+where+" ORDER BY s.start_at,s.id LIMIT ? OFFSET ?",SLOT,clinic,from,to,doctor,doctor,service,service,size,(long)page*size);
        long total=repo.jdbc().queryForObject("SELECT count(*) FROM ("+select()+where+") q",Long.class,clinic,from,to,doctor,doctor,service,service);
        return new Page<>(items,page,size,total);
    }

    @Transactional
    public CopyResult copyWeek(UUID actor,UUID clinic,LocalDate target,UUID doctor,UUID request) {
        roles.manager(actor,clinic);
        if (!repo.clinic(clinic,true).enabled()) throw ApiException.conflict("门店已停用。");
        if (doctor!=null) roles.doctorAssignment(doctor,clinic);
        var monday=target.with(DayOfWeek.MONDAY).atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
        var result=repo.jdbc().queryForObject("""
            WITH template AS (
                SELECT s.doctor_id,s.start_at+interval '168 hours' AS start_at,s.end_at+interval '168 hours' AS end_at
                FROM appointment_slot s WHERE s.clinic_id=? AND s.start_at>=? AND s.start_at<?
                    AND s.status='OPEN' AND (?::uuid IS NULL OR s.doctor_id=?)
            ), copied AS (
                INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by)
                SELECT gen_random_uuid(),c.id,s.doctor_id,s.start_at,s.end_at,'OPEN',?
                FROM template s JOIN doctor d ON d.id=s.doctor_id JOIN app_user u ON u.id=d.user_id CROSS JOIN clinic c
                WHERE c.id=? AND d.enabled AND u.enabled AND s.start_at>clock_timestamp()
                    AND EXISTS (SELECT 1 FROM role_grant g WHERE g.clinic_id=c.id AND g.user_id=d.user_id
                        AND g.role='DOCTOR' AND g.revoked_at IS NULL)
                    AND NOT EXISTS (SELECT 1 FROM appointment_slot prior WHERE prior.doctor_id=s.doctor_id
                        AND prior.status<>'RETIRED' AND prior.start_at<s.end_at AND prior.end_at>s.start_at)
                    AND
            """+WINDOW+"""
                ORDER BY s.doctor_id,s.start_at
                ON CONFLICT DO NOTHING RETURNING id
            )
            SELECT (SELECT count(*) FROM copied), (SELECT count(*) FROM template)-(SELECT count(*) FROM copied)
            """,(r,n)->new CopyResult(r.getInt(1),r.getInt(2)),clinic,monday.minusDays(7),monday,doctor,doctor,actor,clinic);
        if (result.added()>0) audit.success(actor,"SLOT_WEEK_COPIED","clinic",clinic,clinic,request,List.of("startAt","endAt","doctorId"));
        return result;
    }

    public List<BookingClosure> closures(UUID actor,UUID clinic,LocalDate from,LocalDate to) {
        roles.manager(actor,clinic);
        return repo.jdbc().query("SELECT day,doctor_id FROM booking_closure WHERE clinic_id=? AND day BETWEEN ? AND ? ORDER BY day,doctor_id",
            (r,n)->new BookingClosure(r.getObject(1,LocalDate.class),ClinicRepository.id(r,"doctor_id")),clinic,from,to);
    }

    @Transactional
    public void changeClosure(UUID actor,UUID clinic,LocalDate day,UUID doctor,boolean close,UUID request) {
        roles.manager(actor,clinic);
        repo.clinic(clinic,true);
        if (day.isBefore(clock.now().atZone(BusinessClock.ZONE).toLocalDate())) throw ApiException.invalid("只能调整今天及以后的停诊安排。");
        if (close && doctor!=null) roles.doctorAssignment(doctor,clinic);
        int affected;
        if (close) {
            var start=day.atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();
            var reserved=repo.jdbc().queryForObject("""
                SELECT count(*) FROM appointment WHERE clinic_id=? AND (?::uuid IS NULL OR doctor_id=?)
                    AND start_at<? AND end_at>? AND (status IN ('CHECKED_IN','IN_TREATMENT') OR (status='BOOKED' AND end_at>clock_timestamp()))
                """,Long.class,clinic,doctor,doctor,start.plusDays(1),start);
            if (reserved>0) throw ApiException.conflict("该日仍有 "+reserved+" 条有效预约，请先处理这些预约再停诊。");
            affected=repo.jdbc().update("INSERT INTO booking_closure(clinic_id,day,doctor_id) VALUES (?,?,?) ON CONFLICT DO NOTHING",clinic,day,doctor);
        } else {
            affected=repo.jdbc().update("DELETE FROM booking_closure WHERE clinic_id=? AND day=? AND doctor_id IS NOT DISTINCT FROM ?::uuid",clinic,day,doctor);
        }
        if (affected>0) audit.success(actor,close?"BOOKING_DAY_CLOSED":"BOOKING_DAY_REOPENED","clinic",clinic,clinic,request,List.of("day","doctorId"));
    }
}
