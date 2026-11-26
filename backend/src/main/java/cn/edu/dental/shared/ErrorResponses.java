package cn.edu.dental.shared;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.identity.SessionService;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ErrorResponses {
    public static final String REQUEST_ID="dental.requestId";
    public static final String ACTOR="dental.actor";
    private final ObjectMapper json;
    private final AuditService audit;
    public ErrorResponses(ObjectMapper json,AuditService audit) { this.json=json;this.audit=audit; }
    public UUID requestId(HttpServletRequest request) {
        Object id=request.getAttribute(REQUEST_ID);
        if(id instanceof UUID uuid) return uuid;
        UUID uuid=UUID.randomUUID();request.setAttribute(REQUEST_ID,uuid);return uuid;
    }
    public void write(HttpServletRequest request,HttpServletResponse response,ApiException error) throws IOException {
        UUID id=requestId(request);
        if(Set.of(401,403,404).contains(error.status())) {
            try {
                var actor=(SessionService.Actor)request.getAttribute(ACTOR);
                audit.denied(actor==null?null:actor.userId(),id,error.code());
            } catch(RuntimeException ignored) {
                error=new ApiException(503,"TEMPORARILY_UNAVAILABLE","服务暂时不可用，请稍后重试");
            }
        }
        response.setStatus(error.status());
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control","no-store");
        response.setHeader("X-Request-Id",id.toString());
        json.writeValue(response.getOutputStream(),Map.of("code",error.code(),"message",error.getMessage(),"requestId",id.toString(),"fieldErrors",List.of()));
    }
}
