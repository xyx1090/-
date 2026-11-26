package cn.edu.dental.appointment;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.identity.*;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.appointment.BookingModels.*;
@RestController
@RequestMapping("/api/v1")
public class BookingController {
 private final PatientService patients;private final AppointmentRepository repo;private final BookingService bookings;private final IdempotencyExecutor operations;private final AccessScope access;private final ErrorResponses errors;
 public BookingController(PatientService patients,AppointmentRepository repo,BookingService bookings,IdempotencyExecutor operations,AccessScope access,ErrorResponses errors){this.patients=patients;this.repo=repo;this.bookings=bookings;this.operations=operations;this.access=access;this.errors=errors;}
 private UUID actor(HttpServletRequest req){return IdentityController.actor(req).userId();}
 @GetMapping("/me/patient") Patient mine(HttpServletRequest req){return patients.mine(actor(req),false);}
 @PutMapping("/me/patient") Patient save(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody PatientWrite body){
  UUID actor=actor(req);var result=operations.execute(actor,"patient:save",ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(200,List.of(new AccessScope.ResourceRef("patient",patients.save(actor,body,errors.requestId(req)).id()))));
  access.require(actor,"patient:save",result.resources().getFirst());return patients.mine(actor,false);
 }
 @PostMapping("/appointments") ResponseEntity<Appointment> create(HttpServletRequest req,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody AppointmentCreate body){
  UUID actor=actor(req);var result=operations.execute(actor,"appointment:create",ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(201,List.of(new AccessScope.ResourceRef("appointment",bookings.create(actor,body,errors.requestId(req))))));
  access.require(actor,"appointment:create",result.resources().getFirst());return ResponseEntity.status(result.status()).body(repo.get(actor,result.resources().getFirst().id()));
 }
 @PostMapping("/slots/{id}/surgery-patients") List<SurgeryPatient> searchSurgeryPatients(HttpServletRequest req,@PathVariable String id,
     @Valid @RequestBody SurgeryPatientSearch body){
  return bookings.surgeryPatients(actor(req),ApiValidation.uuid(id),body.mobile());
 }
 @PostMapping("/appointments/surgery") ResponseEntity<Appointment> createSurgery(HttpServletRequest req,
     @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody SurgeryCreate body){
  UUID actor=actor(req);
  String scope="appointment:surgery";
  var result=operations.execute(actor,scope,ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(201,
      List.of(new AccessScope.ResourceRef("appointment",bookings.createSurgery(actor,body,errors.requestId(req))))));
  var ref=result.resources().getFirst();
  access.require(actor,scope,ref);
  return ResponseEntity.status(result.status()).body(repo.get(actor,ref.id()));
 }
 @GetMapping("/appointments") Page<Appointment> list(HttpServletRequest req,@RequestParam String scope,@RequestParam(required=false)String clinicId,@RequestParam(required=false)OffsetDateTime from,@RequestParam(required=false)OffsetDateTime to,@RequestParam(required=false)String status,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.list(actor(req),scope,clinicId==null?null:ApiValidation.uuid(clinicId),from,to,status,page,size);}
 @GetMapping("/appointments/{id}") Appointment get(HttpServletRequest req,@PathVariable String id){return repo.get(actor(req),ApiValidation.uuid(id));}
 @GetMapping("/appointments/{id}/patient-summary") PatientSummary summary(HttpServletRequest req,@PathVariable String id){return patients.summary(repo.get(actor(req),ApiValidation.uuid(id)).patientId());}
 @GetMapping("/appointments/{id}/events") Page<Event> events(HttpServletRequest req,@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.events(actor(req),ApiValidation.uuid(id),page,size);}
}
