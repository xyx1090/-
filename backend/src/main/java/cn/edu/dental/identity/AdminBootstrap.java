package cn.edu.dental.identity;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.ClinicRepository;
import cn.edu.dental.shared.ApiException;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class AdminBootstrap {
    private final ClinicRepository repo;private final RoleGrantService roles;private final AuditService audit;private final TransactionTemplate tx;
    public AdminBootstrap(ClinicRepository repo,RoleGrantService roles,AuditService audit,PlatformTransactionManager manager) { this.repo=repo;this.roles=roles;this.audit=audit;this.tx=new TransactionTemplate(manager); }
    public UUID initialize(UUID user,UUID confirmedUser) {
        if(!user.equals(confirmedUser))throw ApiException.invalid("核对的用户编号不一致");
        return tx.execute(status -> {
            roles.mutationLock();
            if(repo.jdbc().queryForObject("SELECT count(*) FROM app_user WHERE id=? AND enabled",Integer.class,user)!=1)throw ApiException.missing();
            if(repo.jdbc().queryForObject("SELECT count(*) FROM role_grant g JOIN app_user u ON u.id=g.user_id WHERE g.role='CHAIN_ADMIN' AND g.revoked_at IS NULL AND u.enabled",Integer.class)!=0)throw new ApiException(409,"INVALID_TRANSITION","已存在有效连锁管理员，拒绝重复引导");
            UUID grant=UUID.randomUUID();
            repo.jdbc().update("INSERT INTO role_grant(id,user_id,role,clinic_id,granted_by) VALUES (?,?,'CHAIN_ADMIN',NULL,?)",grant,user,user);
            audit.success(user,"ADMIN_BOOTSTRAPPED","grant",grant,null,UUID.randomUUID(),List.of("role"));
            return grant;
        });
    }
}
