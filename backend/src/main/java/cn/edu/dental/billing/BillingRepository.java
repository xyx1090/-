package cn.edu.dental.billing;
import cn.edu.dental.clinic.*;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.shared.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
@Repository
public class BillingRepository {
 public record Header(UUID id,UUID encounterId,UUID clinicId,UUID patientId,String status,BigDecimal total,boolean needsReview,long version){}
 private final JdbcTemplate jdbc;private final RoleGrantService roles;
 public BillingRepository(JdbcTemplate jdbc,RoleGrantService roles){this.jdbc=jdbc;this.roles=roles;}
 public JdbcTemplate jdbc(){return jdbc;}
 public static Map<String,Object> object(Object... pairs){var map=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)map.put((String)pairs[i],pairs[i+1]);return map;}
 public static UUID id(ResultSet r,String field)throws SQLException{return r.getObject(field,UUID.class);}
 public static OffsetDateTime time(ResultSet r,String field)throws SQLException{return r.getObject(field,OffsetDateTime.class);}
 public static String money(ResultSet r,String field)throws SQLException{return r.getBigDecimal(field).toPlainString();}
 public static final RowMapper<Header> HEADER=(r,n)->new Header(id(r,"id"),id(r,"encounter_id"),id(r,"clinic_id"),id(r,"patient_id"),r.getString("document_status"),r.getBigDecimal("total_amount"),r.getBoolean("needs_review"),r.getLong("version"));
 public Header header(UUID id){return ClinicRepository.one(jdbc.query("SELECT * FROM invoice WHERE id=?",HEADER,id));}
 public void manager(UUID actor,Header h){roles.manager(actor,h.clinicId());}
 public Header lock(UUID actor,UUID id){var h=header(id);manager(actor,h);jdbc.queryForList("SELECT id FROM invoice WHERE id=? FOR UPDATE",UUID.class,id);return header(id);}
 public void chargeLock(UUID actor,UUID encounter){
  var clinic=jdbc.queryForList("SELECT e.clinic_id FROM encounter e JOIN role_grant g ON g.clinic_id=e.clinic_id WHERE e.id=? AND g.user_id=? AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL",UUID.class,encounter,actor);
  if(clinic.isEmpty())throw ApiException.missing();roles.manager(actor,clinic.getFirst());
  jdbc.queryForList("SELECT id FROM encounter WHERE id=? FOR UPDATE",UUID.class,encounter);jdbc.queryForList("SELECT id FROM treatment WHERE encounter_id=? ORDER BY id FOR UPDATE",UUID.class,encounter);
 }
 private static final String FROM=" FROM invoice i JOIN patient p ON p.id=i.patient_id JOIN encounter e ON e.id=i.encounter_id";
 private static final String STAFF="EXISTS(SELECT 1 FROM role_grant g WHERE g.user_id=? AND g.clinic_id=i.clinic_id AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL)";
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Map<String,Object> get(UUID actor,UUID id){
  if(jdbc.queryForList("SELECT i.id"+FROM+" WHERE i.id=? AND (p.user_id=? OR "+STAFF+")",UUID.class,id,actor,actor).isEmpty())throw ApiException.missing();return projection(id);
 }
 private Map<String,Object> projection(UUID invoice){
  var row=ClinicRepository.one(jdbc.query("SELECT * FROM invoice WHERE id=?",(r,n)->object("id",id(r,"id"),"encounterId",id(r,"encounter_id"),"clinicId",id(r,"clinic_id"),"patientId",id(r,"patient_id"),"documentStatus",r.getString("document_status"),"totalAmount",money(r,"total_amount"),"needsReview",r.getBoolean("needs_review"),"replacesInvoiceId",id(r,"replaces_invoice_id"),"version",r.getLong("version"),"confirmedAt",time(r,"confirmed_at"),"voidedAt",time(r,"voided_at"),"voidReason",r.getString("void_reason"),"reviewReason",r.getString("review_reason"),"reviewedAt",time(r,"reviewed_at")),invoice));
  var items=jdbc.query("SELECT * FROM invoice_item WHERE invoice_id=? ORDER BY id",(r,n)->object("id",id(r,"id"),"treatmentId",id(r,"treatment_id"),"treatmentRevisionId",id(r,"treatment_revision_id"),"serviceNameSnapshot",r.getString("service_name_snapshot"),"unitPrice",money(r,"unit_price"),"quantity",r.getInt("quantity"),"amount",money(r,"amount"),"priceReason",r.getString("price_reason")),invoice);
  var receipts=jdbc.query("SELECT * FROM receipt WHERE invoice_id=? ORDER BY recorded_at,id",eventMapper("RECEIPT"),invoice);
  var refunds=jdbc.query("SELECT * FROM refund WHERE invoice_id=? ORDER BY recorded_at,id",eventMapper("REFUND"),invoice);
  var paid=jdbc.queryForObject("SELECT coalesce(sum(amount),0) FROM receipt WHERE invoice_id=? AND valid",BigDecimal.class,invoice).setScale(2);
  var returned=jdbc.queryForObject("SELECT coalesce(sum(amount),0) FROM refund WHERE invoice_id=? AND valid",BigDecimal.class,invoice).setScale(2);
  String status=row.get("documentStatus").equals("VOIDED")?"VOIDED":new BigDecimal((String)row.get("totalAmount")).signum()==0?"NO_PAYMENT_DUE":paid.signum()==0?"PENDING":returned.signum()==0?"PAID":returned.compareTo(paid)==0?"REFUNDED":"PARTIALLY_REFUNDED";
  row.putAll(object("items",items,"receipts",receipts,"refunds",refunds,"receivedAmount",paid.toPlainString(),"refundedAmount",returned.toPlainString(),"settlementStatus",status));return row;
 }
 public static String table(String type){return switch(type){case "RECEIPT"->"receipt";case "REFUND"->"refund";default->throw ApiException.invalid("财务事件类型不正确");};}
 private RowMapper<Map<String,Object>> eventMapper(String type){return (r,n)->{
  var result=object("id",id(r,"id"),"invoiceId",id(r,"invoice_id"),"clinicId",id(r,"clinic_id"),"amount",money(r,"amount"),"occurredAt",time(r,"occurred_at"),"recordedAt",time(r,"recorded_at"),"actorId",id(r,"actor_id"),"valid",r.getBoolean("valid"),"correctionGroupId",id(r,"correction_group_id"));
  if(type.equals("RECEIPT"))result.putAll(object("method",r.getString("method"),"methodNote",r.getString("method_note")));else result.putAll(object("receiptId",id(r,"receipt_id"),"reason",r.getString("reason")));return result;
 };}
 public Map<String,Object> financial(String type,UUID id){return ClinicRepository.one(jdbc.query("SELECT * FROM "+table(type)+" WHERE id=?",eventMapper(type),id));}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public Map<String,Object> event(UUID actor,String type,UUID id){var result=financial(type,id);manager(actor,header((UUID)result.get("invoiceId")));return result;}
 @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
 public CatalogModels.Page<Map<String,Object>> list(UUID actor,String scope,UUID clinic,UUID appointment,int page,int size){
  ClinicRepository.page(page,size);if(!Set.of("SELF","STAFF").contains(scope))throw ApiException.invalid("账单范围不正确");
  if(scope.equals("STAFF") && jdbc.queryForObject("SELECT count(*) FROM role_grant WHERE user_id=? AND role='CLINIC_MANAGER' AND revoked_at IS NULL",Integer.class,actor)==0)throw ApiException.forbidden();
  String where=" WHERE "+(scope.equals("SELF")?"p.user_id=?":STAFF)+" AND (?::uuid IS NULL OR i.clinic_id=?) AND (?::uuid IS NULL OR e.appointment_id=?)";
  var ids=jdbc.queryForList("SELECT i.id"+FROM+where+" ORDER BY i.confirmed_at DESC,i.id LIMIT ? OFFSET ?",UUID.class,actor,clinic,clinic,appointment,appointment,size,(long)page*size);
  return new CatalogModels.Page<>(ids.stream().map(i->get(actor,i)).toList(),page,size,jdbc.queryForObject("SELECT count(*)"+FROM+where,Long.class,actor,clinic,clinic,appointment,appointment));
 }
 public void touch(UUID id){jdbc.update("UPDATE invoice SET version=version+1 WHERE id=?",id);}
}

