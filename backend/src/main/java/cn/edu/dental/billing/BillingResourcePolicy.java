package cn.edu.dental.billing;
import cn.edu.dental.identity.AccessScope;
import java.util.*;
import org.springframework.stereotype.Component;
@Component
public class BillingResourcePolicy implements AccessScope.ResourcePolicy {
 private final BillingRepository repo;private final FinancialCorrectionService corrections;
 public BillingResourcePolicy(BillingRepository repo,FinancialCorrectionService corrections){this.repo=repo;this.corrections=corrections;}
 public boolean supports(String type){return Set.of("invoice","receipt","refund","correction").contains(type);}
 public void require(UUID actor,String scope,AccessScope.ResourceRef ref){switch(ref.type()){case "invoice"->repo.manager(actor,repo.header(ref.id()));case "receipt"->repo.event(actor,"RECEIPT",ref.id());case "refund"->repo.event(actor,"REFUND",ref.id());case "correction"->corrections.get(actor,ref.id());default->throw new IllegalArgumentException();}}
}
