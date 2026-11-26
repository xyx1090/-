package cn.edu.dental.audit;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate independent;
    public AuditService(JdbcTemplate jdbc,ObjectMapper json,PlatformTransactionManager manager) {
        this.jdbc=jdbc;this.json=json;independent=new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setTimeout(3);
    }
    public void success(UUID actor,String action,String entityType,UUID entity,UUID clinic,UUID requestId,List<String> changedFields) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("成功审计必须与业务同事务");
        insert(actor,action,entityType,entity,clinic,requestId,"SUCCESS",null,changedFields);
    }
    public void denied(UUID actor,UUID requestId,String reason) {
        independent.executeWithoutResult(status -> insert(actor,"ACCESS_DENIED","request",null,null,requestId,"DENIED",reason,List.of()));
    }
    private void insert(UUID actor,String action,String type,UUID entity,UUID clinic,UUID request,String outcome,String reason,List<String> fields) {
        for(String field:fields) if(!field.matches("[A-Za-z][A-Za-z0-9_]{0,99}")) throw new IllegalArgumentException("审计仅接受字段名");
        jdbc.update("INSERT INTO audit_event(id,actor_id,action,entity_type,entity_id,clinic_id,request_id,outcome,reason_code,change_summary) VALUES (?,?,?,?,?,?,?,?,?,?::jsonb)",UUID.randomUUID(),actor,action,type,entity,clinic,request,outcome,reason,json.writeValueAsString(Map.of("changedFields",fields)));
    }
}
