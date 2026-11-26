package cn.edu.dental.clinical;
import cn.edu.dental.identity.AccessScope;
import java.util.UUID;
import org.springframework.stereotype.Component;
@Component
public class ClinicalResourcePolicy implements AccessScope.ResourcePolicy {
 private final ClinicalRepository repo;
 public ClinicalResourcePolicy(ClinicalRepository repo){this.repo=repo;}
 public boolean supports(String type){return type.equals("encounter") || type.equals("treatment");}
 public void require(UUID actor,String scope,AccessScope.ResourceRef ref){var e=ref.type().equals("treatment")?repo.get(actor,repo.treatment(actor,ref.id()).encounterId()):repo.get(actor,ref.id());repo.doctor(actor,e);}
}
