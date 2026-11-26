package cn.edu.dental.clinical;
import cn.edu.dental.appointment.ActionModels.TransitionRequest;
import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.identity.*;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.util.function.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static cn.edu.dental.clinical.ClinicalModels.*;
@RestController
@RequestMapping("/api/v1")
public class ClinicalController {
 private final ClinicalRepository repo;private final EncounterService encounters;private final TreatmentRevisionService treatments;private final IdempotencyExecutor operations;private final AccessScope access;private final ErrorResponses errors;private final ClinicalPlanService plans;
 public ClinicalController(ClinicalRepository repo,EncounterService encounters,TreatmentRevisionService treatments,IdempotencyExecutor operations,AccessScope access,ErrorResponses errors,ClinicalPlanService plans){this.repo=repo;this.encounters=encounters;this.treatments=treatments;this.operations=operations;this.access=access;this.errors=errors;this.plans=plans;}
 private UUID actor(HttpServletRequest req){return IdentityController.actor(req).userId();}
 private <T> ResponseEntity<T> write(HttpServletRequest req,String key,String scope,Object body,String type,int status,Supplier<UUID> action,Function<UUID,T> read){var result=operations.execute(actor(req),scope,ApiValidation.uuid(key),body,()->new IdempotencyExecutor.Result(status,List.of(new AccessScope.ResourceRef(type,action.get()))));var ref=result.resources().getFirst();access.require(actor(req),scope,ref);return ResponseEntity.status(result.status()).body(read.apply(ref.id()));}
 @PostMapping("/appointments/{id}/encounter") ResponseEntity<Encounter> start(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody TransitionRequest body){UUID target=ApiValidation.uuid(id);return write(req,key,"encounter:start:"+target,body,"encounter",201,()->encounters.start(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @GetMapping("/encounters") Page<Encounter> list(HttpServletRequest req,@RequestParam String scope,@RequestParam(required=false)String clinicId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.list(actor(req),scope,clinicId==null?null:ApiValidation.uuid(clinicId),page,size);}
 @GetMapping("/encounters/{id}") Encounter get(HttpServletRequest req,@PathVariable String id){return repo.get(actor(req),ApiValidation.uuid(id));}
 @GetMapping("/treatment-plans") Page<ClinicalPlanService.PlanRow> listPlans(HttpServletRequest req,@RequestParam String scope,
   @RequestParam(required=false) String clinicId,@RequestParam(defaultValue="") String patientName,
   @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
  return plans.list(actor(req),scope,clinicId==null?null:ApiValidation.uuid(clinicId),patientName,page,size);
 }
 @GetMapping("/encounters/{id}/plan") ClinicalPlanService.Editor plan(HttpServletRequest req,@PathVariable String id){return plans.editor(actor(req),ApiValidation.uuid(id));}
 @GetMapping("/encounters/{id}/plan/published") ClinicalPlanService.Published publishedPlan(HttpServletRequest req,@PathVariable String id){return plans.published(actor(req),ApiValidation.uuid(id));}
 @PutMapping("/encounters/{id}/plan") ResponseEntity<ClinicalPlanService.Editor> savePlan(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ClinicalPlanService.Save body){
  UUID target=ApiValidation.uuid(id);return write(req,key,"encounter:plan:"+target,body,"encounter",200,()->plans.save(actor(req),target,body,errors.requestId(req)),i->plans.editor(actor(req),i));
 }
 @PostMapping("/encounters/{id}/treatments") ResponseEntity<Treatment> createTreatment(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody TreatmentCreate body){UUID target=ApiValidation.uuid(id);return write(req,key,"treatment:create:"+target,body,"treatment",201,()->treatments.create(actor(req),target,body,errors.requestId(req)),i->repo.treatment(actor(req),i));}
 @PostMapping("/treatments/{id}/revisions") ResponseEntity<Treatment> reviseTreatment(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody TreatmentRevise body){UUID target=ApiValidation.uuid(id);return write(req,key,"treatment:revise:"+target,body,"treatment",201,()->treatments.revise(actor(req),target,body,errors.requestId(req)),i->repo.treatment(actor(req),i));}
 @GetMapping("/treatments/{id}/revisions") Page<TreatmentRevision> treatmentHistory(HttpServletRequest req,@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.treatmentHistory(actor(req),ApiValidation.uuid(id),page,size);}
 @PostMapping("/encounters/{id}/complete") ResponseEntity<Encounter> complete(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody CompleteEncounter body){UUID target=ApiValidation.uuid(id);return write(req,key,"encounter:complete:"+target,body,"encounter",200,()->encounters.complete(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @PostMapping("/encounters/{id}/revisions") ResponseEntity<Encounter> reviseResult(HttpServletRequest req,@PathVariable String id,@RequestHeader("Idempotency-Key")String key,@Valid @RequestBody ReviseEncounter body){UUID target=ApiValidation.uuid(id);return write(req,key,"encounter:revise:"+target,body,"encounter",201,()->encounters.revise(actor(req),target,body,errors.requestId(req)),i->repo.get(actor(req),i));}
 @GetMapping("/encounters/{id}/revisions") Page<EncounterRevision> resultHistory(HttpServletRequest req,@PathVariable String id,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.resultHistory(actor(req),ApiValidation.uuid(id),page,size);}
 @GetMapping("/encounters/{id}/billable-treatments") Page<BillableTreatment> billable(HttpServletRequest req,@PathVariable String id,@RequestParam(required=false)String invoiceId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return repo.billable(actor(req),ApiValidation.uuid(id),invoiceId==null?null:ApiValidation.uuid(invoiceId),page,size);}
}

