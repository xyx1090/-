package cn.edu.dental.billing;

import cn.edu.dental.clinic.CatalogModels.Page;
import cn.edu.dental.identity.AccessScope;
import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.ErrorResponses;
import cn.edu.dental.shared.IdempotencyExecutor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/patient/bills")
public class PatientBillingController {
    public record Pay(@NotNull @Min(1) Long expectedVersion) {}
    private final PatientBilling bills;
    private final IdempotencyExecutor operations;
    private final ErrorResponses errors;

    PatientBillingController(PatientBilling bills, IdempotencyExecutor operations, ErrorResponses errors) {
        this.bills = bills;
        this.operations = operations;
        this.errors = errors;
    }

    @GetMapping
    Page<PatientBilling.Bill> list(HttpServletRequest request, @RequestParam(required=false) String appointmentId,
        @RequestParam(required=false) String kind, @RequestParam(required=false) String status,
        @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        return bills.list(actor(request),appointmentId==null?null:ApiValidation.uuid(appointmentId),kind,status,page,size);
    }

    @PostMapping("/{id}/pay")
    PatientBilling.Bill pay(HttpServletRequest request, @PathVariable String id,
                           @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Pay body) {
        UUID actor = actor(request);
        UUID bill = ApiValidation.uuid(id);
        operations.execute(actor,"patient-bill:pay:"+bill,ApiValidation.uuid(key),body,() -> {
            bills.pay(actor,bill,body.expectedVersion(),errors.requestId(request));
            return new IdempotencyExecutor.Result(200,List.of(new AccessScope.ResourceRef(PatientBilling.RESOURCE,bill)));
        });
        return bills.charge(actor,bill);
    }

    @PutMapping("/{id}/reimbursement")
    PatientBilling.Reimbursement issue(HttpServletRequest request, @PathVariable String id, @RequestParam String kind) {
        return bills.issue(actor(request),ApiValidation.uuid(id),kind);
    }

    private UUID actor(HttpServletRequest request) { return IdentityController.actor(request).userId(); }
}
