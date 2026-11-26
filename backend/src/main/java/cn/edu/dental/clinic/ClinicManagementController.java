package cn.edu.dental.clinic;

import cn.edu.dental.identity.*;
import cn.edu.dental.scheduling.BookingPolicy;
import cn.edu.dental.scheduling.SlotService;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.clinic.CatalogModels.*;

@RestController
@RequestMapping("/api/v1")
public class ClinicManagementController {
    private final ClinicRepository repo;private final CatalogService catalog;private final RoleGrantService roles;private final SlotService slots;
    private final BookingPolicy booking;
    private final IdempotencyExecutor operations;private final AccessScope access;private final ErrorResponses errors;
    public ClinicManagementController(ClinicRepository repo,CatalogService catalog,RoleGrantService roles,SlotService slots,BookingPolicy booking,IdempotencyExecutor operations,AccessScope access,ErrorResponses errors) {
        this.repo=repo;this.catalog=catalog;this.roles=roles;this.slots=slots;this.booking=booking;this.operations=operations;this.access=access;this.errors=errors;
    }
    private UUID actor(HttpServletRequest request) { var value=(SessionService.Actor)request.getAttribute(ErrorResponses.ACTOR);return value==null?null:value.userId(); }
    private UUID id(String value) { return ApiValidation.uuid(value); }
    private UUID optionalId(String value) { return value==null?null:id(value); }
    private <T> ResponseEntity<T> write(HttpServletRequest req,String key,String scope,Object body,String type,int status,Supplier<UUID> action,Function<UUID,T> read) {
        UUID actor=IdentityController.actor(req).userId();
        var result=operations.execute(actor,scope,id(key),body,() -> new IdempotencyExecutor.Result(status,List.of(new AccessScope.ResourceRef(type,action.get()))));
        var ref=result.resources().getFirst();access.require(actor,scope,ref);
        return ResponseEntity.status(result.status()).body(read.apply(ref.id()));
    }
    @GetMapping("/clinics") Page<Clinic> clinics(HttpServletRequest req,@RequestParam(defaultValue="false")boolean includeDisabled,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size) { return catalog.clinics(actor(req),includeDisabled,page,size); }
    @PostMapping("/clinics") ResponseEntity<Clinic> createClinic(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ClinicCreate body) {
        return write(req,key,"clinic:create",body,"clinic",201,()->catalog.createClinic(actor(req),body,errors.requestId(req)).id(),i->repo.clinic(i,false));
    }
    @PutMapping("/clinics/{clinicId}") ResponseEntity<Clinic> updateClinic(HttpServletRequest req,@PathVariable String clinicId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ClinicUpdate body) {
        UUID target=id(clinicId);return write(req,key,"clinic:update:"+target,body,"clinic",200,()->catalog.updateClinic(actor(req),target,body,errors.requestId(req)).id(),i->repo.clinic(i,false));
    }
    @GetMapping("/role-grants") Page<AccessScope.Grant> grants(HttpServletRequest req,@RequestParam(required=false)String userId,@RequestParam(required=false)String clinicId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size) { return roles.list(actor(req),optionalId(userId),optionalId(clinicId),page,size); }
    @PostMapping("/role-grants") ResponseEntity<AccessScope.Grant> grant(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody GrantCreate body) {
        return write(req,key,"grant:create",body,"grant",201,()->roles.create(actor(req),body,errors.requestId(req)).id(),i->repo.grant(i,false));
    }
    @PostMapping("/role-grants/{grantId}/revoke") ResponseEntity<AccessScope.Grant> revoke(HttpServletRequest req,@PathVariable String grantId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody Reason body) {
        UUID target=id(grantId);return write(req,key,"grant:revoke:"+target,body,"grant",200,()->roles.revoke(actor(req),target,body,errors.requestId(req)).id(),i->repo.grant(i,false));
    }
    @GetMapping("/doctors") Page<Doctor> doctors(HttpServletRequest req,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size) { return catalog.doctors(actor(req),page,size); }
    @PostMapping("/doctors") ResponseEntity<Doctor> createDoctor(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody DoctorCreate body) {
        return write(req,key,"doctor:create",body,"doctor",201,()->catalog.createDoctor(actor(req),body,errors.requestId(req)).id(),i->repo.doctor(i,false));
    }
    @PutMapping("/doctors/{doctorId}") ResponseEntity<Doctor> updateDoctor(HttpServletRequest req,@PathVariable String doctorId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody DoctorUpdate body) {
        UUID target=id(doctorId);return write(req,key,"doctor:update:"+target,body,"doctor",200,()->catalog.updateDoctor(actor(req),target,body,errors.requestId(req)).id(),i->repo.doctor(i,false));
    }
    @GetMapping("/clinics/{clinicId}/doctors") List<PublicDoctor> publicDoctors(HttpServletRequest req,@PathVariable String clinicId,
            @RequestParam(required=false) String serviceId,@RequestParam(defaultValue="false") boolean includeStaffOnly) {
        return catalog.publicDoctors(actor(req),id(clinicId),optionalId(serviceId),includeStaffOnly);
    }
    @GetMapping("/clinics/{clinicId}/services") Page<CatalogModels.Service> services(HttpServletRequest req,@PathVariable String clinicId,
            @RequestParam(required=false) String doctorId,@RequestParam(defaultValue="false") boolean includeDisabled,
            @RequestParam(defaultValue="false") boolean includeStaffOnly,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return catalog.services(actor(req),id(clinicId),optionalId(doctorId),includeDisabled,includeStaffOnly,page,size);
    }
    @PostMapping("/clinics/{clinicId}/services") ResponseEntity<CatalogModels.Service> createService(HttpServletRequest req,@PathVariable String clinicId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ServiceCreate body) {
        UUID clinic=id(clinicId);return write(req,key,"service:create:"+clinic,body,"service",201,()->catalog.createService(actor(req),clinic,body,errors.requestId(req)).id(),i->repo.service(i,false));
    }
    @PutMapping("/services/{serviceId}") ResponseEntity<CatalogModels.Service> updateService(HttpServletRequest req,@PathVariable String serviceId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ServiceUpdate body) {
        UUID target=id(serviceId);return write(req,key,"service:update:"+target,body,"service",200,()->catalog.updateService(actor(req),target,body,errors.requestId(req)).id(),i->repo.service(i,false));
    }
    @GetMapping("/clinics/{clinicId}/slots") Page<Slot> slots(HttpServletRequest req,@PathVariable String clinicId,@RequestParam OffsetDateTime from,@RequestParam OffsetDateTime to,
            @RequestParam(required=false)String doctorId,@RequestParam(required=false)String serviceId,@RequestParam(defaultValue="false")boolean includeClosed,
            @RequestParam(defaultValue="false")boolean includeScheduleBlocks,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size) {
        return slots.list(actor(req),id(clinicId),from,to,optionalId(doctorId),optionalId(serviceId),includeClosed,includeScheduleBlocks,page,size);
    }
    @PostMapping("/clinics/{clinicId}/slots") ResponseEntity<Slot> createSlot(HttpServletRequest req,@PathVariable String clinicId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody SlotCreate body) {
        UUID clinic=id(clinicId);return write(req,key,"slot:create:"+clinic,body,"slot",201,()->slots.create(actor(req),clinic,body,errors.requestId(req)).id(),i->slots.get(i,false));
    }
    @PutMapping("/slots/{slotId}") ResponseEntity<Slot> updateSlot(HttpServletRequest req,@PathVariable String slotId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody SlotUpdate body) {
        UUID target=id(slotId);return write(req,key,"slot:update:"+target,body,"slot",200,()->slots.update(actor(req),target,body,errors.requestId(req)).id(),i->slots.get(i,false));
    }
    @GetMapping("/slots/{slotId}/schedule") ScheduleSlot schedule(HttpServletRequest req,@PathVariable String slotId) {
        return slots.schedule(IdentityController.actor(req).userId(),id(slotId));
    }
    @PutMapping("/slots/{slotId}/schedule") ResponseEntity<Slot> writeSchedule(HttpServletRequest req,@PathVariable String slotId,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody SlotScheduleWrite body) {
        UUID target=id(slotId);
        return write(req,key,"slot:schedule:"+target,body,"slot",200,()->slots.writeSchedule(actor(req),target,body,errors.requestId(req)).id(),i->slots.get(i,false));
    }
    @PutMapping("/clinics/{clinicId}/booking-hours") ResponseEntity<Clinic> changeBookingHours(HttpServletRequest req,@PathVariable String clinicId,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody BookingHoursWrite body) {
        UUID clinic=id(clinicId);
        return write(req,key,"clinic:booking-hours:"+clinic,body,"clinic",200,()->booking.changeHours(actor(req),clinic,body,errors.requestId(req)).id(),i->repo.clinic(i,false));
    }
    @GetMapping("/services/{serviceId}/booking-rule") ServiceRule serviceRule(HttpServletRequest req,@PathVariable String serviceId) {
        return booking.serviceRule(actor(req),id(serviceId));
    }
    @PutMapping("/services/{serviceId}/booking-rule") ResponseEntity<Service> changeServiceRule(HttpServletRequest req,@PathVariable String serviceId,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ServiceRuleWrite body) {
        UUID service=id(serviceId);
        return write(req,key,"service:booking-rule:"+service,body,"service",200,()->booking.changeRule(actor(req),service,body,errors.requestId(req)).id(),i->repo.service(i,false));
    }
    @GetMapping("/clinics/{clinicId}/booking-closures") List<BookingClosure> closures(HttpServletRequest req,@PathVariable String clinicId,
            @RequestParam LocalDate from,@RequestParam LocalDate to) {
        return slots.closures(actor(req),id(clinicId),from,to);
    }
    @PutMapping("/clinics/{clinicId}/booking-closures/{day}") ResponseEntity<Void> changeClosure(HttpServletRequest req,@PathVariable String clinicId,
            @PathVariable LocalDate day,@RequestParam(required=false) String doctorId,@RequestParam boolean closed) {
        slots.changeClosure(actor(req),id(clinicId),day,optionalId(doctorId),closed,errors.requestId(req));
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/clinics/{clinicId}/slots/copy-week") CopyResult copyWeek(HttpServletRequest req,@PathVariable String clinicId,@Valid @RequestBody WeekCopy body) {
        return slots.copyWeek(actor(req),id(clinicId),body.targetWeek(),optionalId(body.doctorId()),errors.requestId(req));
    }
}
