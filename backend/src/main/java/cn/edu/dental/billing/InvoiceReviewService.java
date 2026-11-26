package cn.edu.dental.billing;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinical.BillingReviewPort;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.stereotype.Service;
@Service
public class InvoiceReviewService implements BillingReviewPort {
 private final BillingRepository repo;private final AuditService audit;
 public InvoiceReviewService(BillingRepository repo,AuditService audit){this.repo=repo;this.audit=audit;}
 private void flag(UUID actor,UUID encounter,UUID treatment,String reason,UUID request){
  String where=" WHERE i.encounter_id=? AND i.document_status='CONFIRMED'"+(treatment==null?"":" AND EXISTS(SELECT 1 FROM invoice_item item WHERE item.invoice_id=i.id AND item.treatment_id=?)");
  Object[] args=treatment==null?new Object[]{encounter}:new Object[]{encounter,treatment};
  for(UUID id:repo.jdbc().queryForList("SELECT i.id FROM invoice i"+where+" ORDER BY i.id FOR UPDATE",UUID.class,args)){
   repo.jdbc().update("UPDATE invoice SET needs_review=true,review_reason=?,reviewed_by=NULL,reviewed_at=NULL,version=version+1 WHERE id=?",treatment==null?"就诊结果已更正，请核对收费依据":"实际治疗已更正，请核对收费依据",id);
   audit.success(actor,"INVOICE_REVIEW_REQUIRED","invoice",id,repo.header(id).clinicId(),request,List.of("needsReview","version"));
  }
 }
 public void treatmentChanged(UUID actor,UUID encounter,UUID treatment,String reason,UUID request){flag(actor,encounter,treatment,reason,request);}
 public void resultChanged(UUID actor,UUID encounter,String reason,UUID request){flag(actor,encounter,null,reason,request);}
 public String unclaimedSql(String alias){if(!alias.matches("[a-z]+"))throw new IllegalArgumentException();return "NOT EXISTS(SELECT 1 FROM treatment_charge_claim claim WHERE claim.treatment_id="+alias+".id)";}
 public String billableSql(String alias,UUID invoice){return invoice==null?unclaimedSql(alias):"("+unclaimedSql(alias)+" OR EXISTS(SELECT 1 FROM treatment_charge_claim claim WHERE claim.treatment_id="+alias+".id AND claim.invoice_id='"+invoice+"'::uuid))";}
 public UUID review(UUID actor,UUID id,BillingModels.InvoiceReview body,UUID request){var h=repo.lock(actor,id);ApiValidation.version(body.expectedVersion(),h.version());if(!h.status().equals("CONFIRMED"))throw new ApiException(409,"INVALID_TRANSITION","作废账单不能复核");repo.jdbc().update("UPDATE invoice SET needs_review=false,review_reason=?,reviewed_by=?,reviewed_at=clock_timestamp(),version=version+1 WHERE id=?",body.reason().strip(),actor,id);audit.success(actor,"INVOICE_REVIEWED","invoice",id,h.clinicId(),request,List.of("needsReview","reviewReason"));return id;}
}
