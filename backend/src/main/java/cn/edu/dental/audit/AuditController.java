package cn.edu.dental.audit;
import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/audit-events")
public class AuditController {
 private final AuditQueryService queries;private final ErrorResponses errors;
 public AuditController(AuditQueryService queries,ErrorResponses errors){this.queries=queries;this.errors=errors;}
 @GetMapping Object list(HttpServletRequest req,@RequestParam(required=false)String clinicId,@RequestParam(required=false)String entityId,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return queries.list(IdentityController.actor(req).userId(),clinicId==null?null:ApiValidation.uuid(clinicId),entityId==null?null:ApiValidation.uuid(entityId),page,size,errors.requestId(req));}
}
