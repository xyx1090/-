package cn.edu.dental.material;

import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.identity.AccessScope.ResourceRef;
import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.ErrorResponses;
import cn.edu.dental.shared.IdempotencyExecutor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class MaterialRequestController {
    private final MaterialRequestService materials;
    private final IdempotencyExecutor operations;
    private final ErrorResponses errors;

    MaterialRequestController(MaterialRequestService materials, IdempotencyExecutor operations, ErrorResponses errors) {
        this.materials = materials;
        this.operations = operations;
        this.errors = errors;
    }

    private UUID actor(HttpServletRequest request) { return IdentityController.actor(request).userId(); }

    @GetMapping("/material-items")
    List<MaterialRequestService.Item> catalog(HttpServletRequest request) {
        return materials.items(actor(request));
    }

    @GetMapping("/material-requests")
    Page<MaterialRequestService.RequestRow> list(HttpServletRequest request, @RequestParam String scope,
                                                 @RequestParam(required=false) String clinicId,
                                                 @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        return materials.list(actor(request),scope,clinicId == null ? null : ApiValidation.uuid(clinicId),page,size);
    }

    @GetMapping("/material-requests/{id}")
    MaterialRequestService.Detail detail(HttpServletRequest request, @PathVariable String id) {
        return materials.detail(actor(request),ApiValidation.uuid(id));
    }

    @PostMapping("/material-requests")
    ResponseEntity<MaterialRequestService.Detail> create(HttpServletRequest request, @RequestHeader("Idempotency-Key") String key,
                                                          @Valid @RequestBody MaterialRequestService.Save input) {
        return write(actor(request),key,"material:create",input,201,
            () -> materials.save(actor(request),null,input,errors.requestId(request)));
    }

    @PutMapping("/material-requests/{id}")
    ResponseEntity<MaterialRequestService.Detail> edit(HttpServletRequest request, @RequestHeader("Idempotency-Key") String key,
                                                        @PathVariable String id, @Valid @RequestBody MaterialRequestService.Save input) {
        UUID target = ApiValidation.uuid(id);
        return write(actor(request),key,"material:edit:" + target,input,200,
            () -> materials.save(actor(request),target,input,errors.requestId(request)));
    }

    @PostMapping("/material-requests/{id}/review")
    ResponseEntity<MaterialRequestService.Detail> review(HttpServletRequest request, @RequestHeader("Idempotency-Key") String key,
                                                          @PathVariable String id, @Valid @RequestBody MaterialRequestService.Review input) {
        UUID target = ApiValidation.uuid(id);
        return write(actor(request),key,"material:review:" + target,input,200,
            () -> materials.review(actor(request),target,input,errors.requestId(request)));
    }

    private ResponseEntity<MaterialRequestService.Detail> write(UUID actor, String key, String scope, Object body,
                                                                 int code, Supplier<UUID> mutation) {
        var result = operations.execute(actor,scope,ApiValidation.uuid(key),body,
            () -> new IdempotencyExecutor.Result(code,List.of(new ResourceRef("material-request",mutation.get()))));
        return ResponseEntity.status(result.status()).body(materials.detail(actor,result.resources().getFirst().id()));
    }
}
