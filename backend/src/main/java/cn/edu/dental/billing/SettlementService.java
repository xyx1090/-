package cn.edu.dental.billing;
import cn.edu.dental.audit.AuditService;
import cn.edu.dental.shared.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.billing.BillingModels.*;
@Service
public class SettlementService {
 private final BillingRepository repo;private final BusinessClock clock;private final AuditService audit;
 public SettlementService(BillingRepository repo,BusinessClock clock,AuditService audit){this.repo=repo;this.clock=clock;this.audit=audit;}
 public void receivable(BillingRepository.Header h){if(!h.status().equals("CONFIRMED") || h.total().signum()==0)throw new ApiException(409,"BILLING_CONFLICT","仅非零有效账单可以登记收款");if(h.needsReview())throw new ApiException(409,"REVIEW_REQUIRED","治疗或结果已更正，请主管先复核账单");}
 UUID insertReceipt(UUID actor,BillingRepository.Header h,UUID id,String amount,String method,String note,OffsetDateTime time,UUID group){
  receivable(h);BigDecimal value=Money.positive(amount);if(value.compareTo(h.total())!=0)throw ApiException.invalid("首版须登记与账单应收一致的全额收款");
  if(method==null || note==null || !Set.of("CASH","BANK_TRANSFER","OTHER_OFFLINE").contains(method) || (method.equals("OTHER_OFFLINE") && note.isBlank()))throw ApiException.invalid("请填写有效的线下收款方式及说明");
  if(repo.jdbc().queryForObject("SELECT count(*) FROM receipt WHERE invoice_id=? AND valid",Integer.class,h.id())>0)throw new ApiException(409,"BILLING_CONFLICT","账单已有有效收款，请勿重复登记");
  repo.jdbc().update("INSERT INTO receipt(id,invoice_id,clinic_id,amount,method,method_note,occurred_at,actor_id,correction_group_id) VALUES (?,?,?,?,?,?,?,?,?)",id,h.id(),h.clinicId(),value,method,note,clock.actual(time),actor,group);return id;
 }
 UUID insertRefund(UUID actor,BillingRepository.Header h,UUID id,UUID receipt,String amount,String reason,OffsetDateTime time,UUID group){
  var paid=repo.financial("RECEIPT",receipt);if(!paid.get("invoiceId").equals(h.id()) || !Boolean.TRUE.equals(paid.get("valid")))throw new ApiException(409,"BILLING_CONFLICT","退费须对应本账单的有效收款");
  BigDecimal value=Money.positive(amount);var at=clock.actual(time);if(at.isBefore((OffsetDateTime)paid.get("occurredAt")))throw ApiException.invalid("退费发生时间不得早于对应收款");
  var refunded=repo.jdbc().queryForObject("SELECT coalesce(sum(amount),0) FROM refund WHERE receipt_id=? AND valid",BigDecimal.class,receipt);
  if(refunded.add(value).compareTo(new BigDecimal((String)paid.get("amount")))>0)throw new ApiException(409,"REFUND_EXCEEDS_RECEIPT","累计有效退费不能超过对应收款");
  repo.jdbc().update("INSERT INTO refund(id,receipt_id,invoice_id,clinic_id,amount,reason,occurred_at,actor_id,correction_group_id) VALUES (?,?,?,?,?,?,?,?,?)",id,receipt,h.id(),h.clinicId(),value,ApiValidation.text(reason,1,500),at,actor,group);return id;
 }
 public UUID receive(UUID actor,UUID invoice,ReceiptRequest body,UUID request){var h=repo.lock(actor,invoice);ApiValidation.version(body.expectedInvoiceVersion(),h.version());UUID id=insertReceipt(actor,h,UUID.randomUUID(),body.amount(),body.method(),body.methodNote(),body.occurredAt(),null);repo.touch(invoice);audit.success(actor,"RECEIPT_RECORDED","receipt",id,h.clinicId(),request,List.of("amount","method","occurredAt"));return id;}
 public UUID refund(UUID actor,UUID invoice,RefundRequest body,UUID request){var h=repo.lock(actor,invoice);ApiValidation.version(body.expectedInvoiceVersion(),h.version());UUID id=insertRefund(actor,h,UUID.randomUUID(),ApiValidation.uuid(body.receiptId()),body.amount(),body.reason(),body.occurredAt(),null);repo.touch(invoice);audit.success(actor,"REFUND_RECORDED","refund",id,h.clinicId(),request,List.of("amount","occurredAt"));return id;}
}
