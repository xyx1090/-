package cn.edu.dental.shared;

import cn.edu.dental.identity.*;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.*;

@Service
public class IdempotencyExecutor {
    public record Result(int status, List<AccessScope.ResourceRef> resources) {
        public Result { resources = List.copyOf(resources); if(status<200 || status>299) throw new IllegalArgumentException("success required"); }
    }
    public record Lookup(String state, UUID operationKey, String scope, List<AccessScope.ResourceRef> resources) {}
    private record Stored(String hash, Result result) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final AccessScope access;
    public IdempotencyExecutor(JdbcTemplate jdbc, PlatformTransactionManager manager, ObjectMapper json, AccessScope access) {
        this.jdbc=jdbc; this.json=json; this.access=access; this.tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setTimeout(15);
    }
    public Result execute(UUID actor, String scope, UUID key, Object request, Supplier<Result> action) {
        ApiValidation.text(scope,1,300);
        String hash = SessionService.hash(canonical(json.valueToTree(request)));
        for (int attempt=0;attempt<3;attempt++) {
            try {
                return tx.execute(status -> {
                    jdbc.execute("SET LOCAL lock_timeout='2s'");
                    jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))", rs -> { }, actor+":"+scope+":"+key);
                    Stored prior = find(actor,scope,key);
                    if (prior!=null) {
                        if (!prior.hash().equals(hash)) throw new ApiException(409,"IDEMPOTENCY_CONFLICT","操作编号已用于不同内容");
                        authorize(actor,scope,prior.result());
                        return prior.result();
                    }
                    Result result = action.get();
                    // The action performs its full write authorization. Its returned refs are checked on replay.
                    jdbc.update("INSERT INTO idempotent_operation(id,actor_id,operation_scope,key,request_hash,http_status,result_resource_ids,result_summary) VALUES (?,?,?,?,?,?,?::jsonb,'{}'::jsonb)", UUID.randomUUID(),actor,scope,key,hash,result.status(),json.writeValueAsString(result.resources()));
                    return result;
                });
            } catch (RuntimeException error) {
                String state = sqlState(error);
                if ("40P01".equals(state) && attempt<2) continue;
                if ("55P03".equals(state)) throw new ApiException(409,"OPERATION_IN_PROGRESS","原操作仍在处理中，请稍后使用原操作编号查询");
                throw error;
            }
        }
        throw new IllegalStateException("unreachable");
    }
    public Lookup lookup(UUID actor, String scope, UUID key) {
        ApiValidation.text(scope,1,300);
        Stored stored = find(actor,scope,key);
        if (stored==null) return new Lookup("UNKNOWN",key,scope,List.of());
        authorize(actor,scope,stored.result());
        return new Lookup("COMMITTED",key,scope,stored.result().resources());
    }
    private void authorize(UUID actor, String scope, Result result) { result.resources().forEach(ref -> access.require(actor,scope,ref)); }
    private Stored find(UUID actor,String scope,UUID key) {
        var found = jdbc.query("SELECT request_hash,http_status,result_resource_ids FROM idempotent_operation WHERE actor_id=? AND operation_scope=? AND key=?", (rs,n) -> {
            var refs = new ArrayList<AccessScope.ResourceRef>();
            for (JsonNode ref:json.readTree(rs.getString(3))) refs.add(new AccessScope.ResourceRef(ref.get("type").asText(),UUID.fromString(ref.get("id").asText())));
            return new Stored(rs.getString(1),new Result(rs.getInt(2),refs));
        },actor,scope,key);
        return found.isEmpty()?null:found.getFirst();
    }
    private String canonical(JsonNode node) {
        if (node.isObject()) {
            var sorted = new TreeMap<String,JsonNode>();
            node.properties().forEach(entry -> sorted.put(entry.getKey(),entry.getValue()));
            return "{"+String.join(",",sorted.entrySet().stream().map(e -> json.writeValueAsString(e.getKey())+":"+canonical(e.getValue())).toList())+"}";
        }
        if (node.isArray()) { var values=new ArrayList<String>(); node.forEach(v -> values.add(canonical(v))); return "["+String.join(",",values)+"]"; }
        return node.toString();
    }
    private static String sqlState(Throwable e) {
        while(e!=null) { if(e instanceof SQLException sql) return sql.getSQLState(); e=e.getCause(); }
        return null;
    }
}
