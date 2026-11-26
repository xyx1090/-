package cn.edu.dental.reporting;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
import static cn.edu.dental.reporting.ReportModels.*;
@Service
public class QuarterReportService {
 private final QuarterReportRepository repo;private final RoleGrantService roles;private final BusinessClock clock;private final AuditService audit;private final ObjectMapper json;
 public QuarterReportService(QuarterReportRepository repo,RoleGrantService roles,BusinessClock clock,AuditService audit,ObjectMapper json){this.repo=repo;this.roles=roles;this.clock=clock;this.audit=audit;this.json=json;}
 private Scope scope(UUID actor,List<String> values,int year,int quarter){
  if(values==null || values.isEmpty() || year<2000 || year>2100 || quarter<1 || quarter>4)throw ApiException.invalid("请选择门店及有效的年份、季度");
  var ids=new TreeSet<UUID>(Comparator.comparing(UUID::toString));for(String value:values)if(!ids.add(ApiValidation.uuid(value)))throw ApiException.invalid("门店不能重复");
  boolean admin=roles.has(actor,"CHAIN_ADMIN",null);
  for(UUID id:ids){if(!admin && !roles.has(actor,"CLINIC_MANAGER",id))throw ApiException.forbidden();if(repo.jdbc().queryForObject("SELECT count(*) FROM clinic WHERE id=?",Integer.class,id)!=1)throw ApiException.missing();}
  return new Scope(new ArrayList<>(ids),year,quarter);
 }
 private Period period(Scope scope){var start=LocalDate.of(scope.year(),(scope.quarter()-1)*3+1,1).atStartOfDay(BusinessClock.ZONE).toOffsetDateTime();return new Period(start,start.plusMonths(3));}
 private Map<String,Object> report(Scope scope,Period period,OffsetDateTime at){
  String state=at.isBefore(period.start())?"FUTURE":at.isBefore(period.end())?"IN_PROGRESS":"ENDED";
  var clinics=scope.clinicIds().stream().map(id->object("clinicId",id,"summary",repo.summary(List.of(id),period))).toList();
  return object("scope",scope,"periodStart",period.start(),"periodEndExclusive",period.end(),"periodStatus",state,"generatedAt",at,"metricVersion","v1","metricNote","北京时间左闭右开季度。预约按计划开始时间，成功创建的全部预约含改约原记录；患者取消率=患者取消数/预约总数，零分母不计算。到诊按期间预约的有效签到；治疗按当前确认版本的执行时间；收退费按有效流水实际发生时间，净额可负。","summary",repo.summary(scope.clinicIds(),period),"clinics",clinics);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Map<String,Object> report(UUID actor,List<String> clinics,int year,int quarter){var scope=scope(actor,clinics,year,quarter);return report(scope,period(scope),clock.timestamp());}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Map<String,Object> details(UUID actor,List<String> clinics,int year,int quarter,String kind,int page,int size){ClinicRepository.page(page,size);var scope=scope(actor,clinics,year,quarter);var period=period(scope);return object("items",repo.details(scope.clinicIds(),period,kind,page,size),"page",page,"size",size,"total",repo.count(scope.clinicIds(),period,kind),"scope",scope,"periodStart",period.start(),"periodEndExclusive",period.end(),"generatedAt",clock.timestamp(),"metricVersion","v1");}
 @Transactional(isolation=Isolation.REPEATABLE_READ)
 public Map<String,Object> export(UUID actor,ExportRequest body,UUID request){
  var scope=scope(actor,body.clinicIds(),body.year(),body.quarter());var period=period(scope);var at=clock.timestamp();var report=report(scope,period,at);var rows=new ArrayList<Map<String,Object>>();for(String kind:List.of("APPOINTMENT","TREATMENT","RECEIPT","REFUND"))rows.addAll(repo.details(scope.clinicIds(),period,kind,null,null));
  String digest;try{digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(object("report",report,"details",rows)).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
  UUID id=UUID.randomUUID();repo.jdbc().update("INSERT INTO export_record(id,actor_id,clinic_ids,period_start,period_end,metric_version,generated_at,row_count,content_hash,status) VALUES (?,?,ARRAY(SELECT jsonb_array_elements_text(?::jsonb))::uuid[],?,?,'v1',?,?,?,'COMPLETED')",id,actor,json.writeValueAsString(scope.clinicIds()),period.start(),period.end(),at,rows.size(),digest);
  audit.success(actor,"QUARTER_EXPORTED","export",id,null,request,List.of("clinicIds","periodStart","periodEnd","contentHash"));return object("exportId",id,"report",report,"rowCount",rows.size(),"details",rows,"contentHash",digest);
 }
}
