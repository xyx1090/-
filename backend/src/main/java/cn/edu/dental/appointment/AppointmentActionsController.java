package cn.edu.dental.appointment;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.clinic.CatalogModels.ChairAvailability;
import cn.edu.dental.identity.*;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.util.function.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.appointment.ActionModels.*;
import static cn.edu.dental.appointment.BookingModels.*;
@RestController
@RequestMapping("/api/v1")
public class AppointmentActionsController {
 private final AppointmentTransitionService flow;private final RescheduleService reschedule;private final AttendanceService attendance;private final ContactService contacts;private final AppointmentRepository repo;private final IdempotencyExecutor operations;private final AccessScope access;private final ErrorResponses errors;
 public AppointmentActionsController(AppointmentTransitionService flow,RescheduleService reschedule,AttendanceService attendance,ContactService contacts,AppointmentRepository repo,IdempotencyExecutor operations,AccessScope access,ErrorResponses errors){this.flow=flow;this.reschedule=reschedule;this.attendance=attendance;this.contacts=contacts;this.repo=repo;this.operations=operations;this.access=access;this.errors=errors;}
 private UUID actor(HttpServletRequest req){return IdentityController.actor(req).userId();}
 private <T> ResponseEntity<T> write(HttpServletRequest req,String key,String scope,Object body,String type,int status,Supplier<UUID> action,Function<UUID,T> read){
  UUID actor=actor(req);var result=operations.execute(actor,scope,ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(status,List.of(new AccessScope.ResourceRef(type,action.get()))));
  var ref=result.resources().getFirst();access.require(actor,scope,ref);return ResponseEntity.status(result.status()).body(read.apply(ref.id()));
 }
 @PostMapping("/appointments/{id}/cancel") ResponseEntity<Appointment> cancel(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CancellationRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:cancel:"+body.type()+":"+target,body,"appointment",200,()->flow.cancel(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/appointments/{id}/confirm") ResponseEntity<Appointment> confirm(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ConfirmationRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:confirm:"+body.source()+":"+target,body,"appointment",200,()->flow.confirm(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/appointments/{id}/reschedule") ResponseEntity<RescheduleResult> reschedule(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody RescheduleRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:reschedule:"+target,body,"appointment",200,()->reschedule.move(actor(req),target,body,errors.requestId(req)),i->reschedule.result(actor(req),i));}
 @GetMapping("/appointments/{id}/check-in") List<ChairAvailability> checkInChairs(HttpServletRequest req,@PathVariable String id){
  return attendance.checkInChairs(actor(req),ApiValidation.uuid(id));
 }
 @PostMapping("/appointments/{id}/check-in") ResponseEntity<Appointment> checkIn(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CheckInRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:check-in:"+target,body,"appointment",200,()->attendance.checkIn(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/appointments/{id}/no-show") ResponseEntity<Appointment> noShow(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody NoShowRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:no-show:"+target,body,"appointment",200,()->attendance.noShow(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/appointments/{id}/corrections") ResponseEntity<Appointment> correction(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody AppointmentCorrection body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:correction:"+target,body,"appointment",200,()->attendance.correct(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @GetMapping("/contact-queue") Page<ContactQueueItem> queue(HttpServletRequest req,@RequestParam String clinicId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return contacts.queue(actor(req),ApiValidation.uuid(clinicId),page,size);}
 @GetMapping("/appointments/{id}/contacts") Page<Contact> contacts(HttpServletRequest req,@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return contacts.list(actor(req),ApiValidation.uuid(id),page,size);}
 @PostMapping("/appointments/{id}/contacts") ResponseEntity<Contact> contact(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ContactRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"appointment:contact:"+target,body,"contact",201,()->contacts.add(actor(req),target,body,errors.requestId(req)),i->contacts.get(actor(req),i));}
}
