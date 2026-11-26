package cn.edu.dental.audit;
import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
@Service
public class AuditQueryService {
 private final JdbcTemplate db;private final RoleGrantService roles;private final AuditService audit;private final ObjectMapper json;
 public AuditQueryService(JdbcTemplate db,RoleGrantService roles,AuditService audit,ObjectMapper json){this.db=db;this.roles=roles;this.audit=audit;this.json=json;}
 @Transactional(isolation=Isolation.REPEATABLE_READ)
 public CatalogModels.Page<Map<String,Object>> list(UUID actor,UUID clinic,UUID entity,int page,int size,UUID request){
  ClinicRepository.page(page,size);boolean admin=roles.has(actor,"CHAIN_ADMIN",null);
  if(admin){roles.admin(actor);if(clinic!=null&&db.queryForObject("SELECT count(*) FROM clinic WHERE id=?",Integer.class,clinic)==0)throw ApiException.missing();}
  else if(clinic!=null)roles.manager(actor,clinic);
  else if(db.queryForObject("SELECT count(*) FROM role_grant WHERE user_id=? AND role='CLINIC_MANAGER' AND revoked_at IS NULL",Integer.class,actor)==0)throw ApiException.forbidden();
  String where=" WHERE (? OR EXISTS(SELECT 1 FROM role_grant g WHERE g.user_id=? AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL AND g.clinic_id=a.clinic_id)) AND (?::uuid IS NULL OR a.clinic_id=?) AND (?::uuid IS NULL OR a.entity_id=?)";
  Object[] args={admin,actor,clinic,clinic,entity,entity};
  long total=db.queryForObject("SELECT count(*) FROM audit_event a"+where,Long.class,args);
  var queryArgs=new ArrayList<Object>(Arrays.asList(args));queryArgs.add(size);queryArgs.add((long)page*size);
  var rows=db.query("SELECT a.* FROM audit_event a"+where+" ORDER BY a.occurred_at DESC,a.id DESC LIMIT ? OFFSET ?",this::row,queryArgs.toArray());
  audit.success(actor,"AUDIT_QUERIED","audit",entity,clinic,request,List.of("clinicId","entityId"));
  return new CatalogModels.Page<>(rows,page,size,total);
 }
 private Map<String,Object> row(ResultSet rs,int n)throws SQLException{
  var row=new LinkedHashMap<String,Object>();row.put("id",rs.getObject("id",UUID.class));row.put("actorId",rs.getObject("actor_id",UUID.class));row.put("action",rs.getString("action"));row.put("entityType",rs.getString("entity_type"));row.put("entityId",rs.getObject("entity_id",UUID.class));row.put("clinicId",rs.getObject("clinic_id",UUID.class));row.put("occurredAt",rs.getObject("occurred_at",OffsetDateTime.class));row.put("requestId",rs.getString("request_id"));
  row.put("outcome",rs.getString("outcome").equals("FAILURE")?"FAILED":rs.getString("outcome"));row.put("reasonCode",rs.getString("reason_code"));
  var names=new ArrayList<String>();for(var field:json.readTree(rs.getString("change_summary")).path("changedFields"))if(field.isString()&&field.asText().matches("[A-Za-z][A-Za-z0-9_]{0,99}"))names.add(field.asText());
  String summary=String.join(", ",names);row.put("changeSummary",summary.substring(0,Math.min(1000,summary.length())));return row;
 }
}
