package cn.edu.dental.identity;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.clinic.*;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static cn.edu.dental.clinic.CatalogModels.*;

@Service
public class RoleGrantService {
    private final ClinicRepository repo;
    private final AuditService audit;
    public RoleGrantService(ClinicRepository repo,AuditService audit){this.repo=repo;this.audit=audit;}
    public boolean has(UUID actor,String role,UUID clinic) {
        return !repo.jdbc().queryForList("SELECT id FROM role_grant WHERE user_id=? AND role=? AND clinic_id IS NOT DISTINCT FROM ? AND revoked_at IS NULL",UUID.class,actor,role,clinic).isEmpty();
    }
    private boolean writeTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive() && !TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }
    private boolean lockedRole(UUID actor,String role,UUID clinic) {
        String lock=writeTransaction()?" FOR SHARE":"";
        return !repo.jdbc().queryForList("SELECT id FROM role_grant WHERE user_id=? AND role=? AND clinic_id IS NOT DISTINCT FROM ? AND revoked_at IS NULL"+lock,UUID.class,actor,role,clinic).isEmpty();
    }
    public void admin(UUID actor) { if(actor==null)throw ApiException.unauthorized();if(!lockedRole(actor,"CHAIN_ADMIN",null))throw ApiException.forbidden(); }
    public void manager(UUID actor,UUID clinic) {
        if(actor==null)throw ApiException.unauthorized();
        if(lockedRole(actor,"CLINIC_MANAGER",clinic))return;
        if(repo.jdbc().queryForObject("SELECT count(*) FROM role_grant WHERE user_id=? AND role='CLINIC_MANAGER' AND revoked_at IS NULL",Integer.class,actor)==0)throw ApiException.forbidden();
        throw ApiException.missing();
    }
    public void doctorAssignment(UUID doctor,UUID clinic) {
        var user=repo.jdbc().queryForList("SELECT d.user_id FROM doctor d JOIN app_user u ON u.id=d.user_id WHERE d.id=? AND d.enabled AND u.enabled FOR SHARE OF d,u",UUID.class,doctor);
        if(user.isEmpty() || !lockedRole(user.getFirst(),"DOCTOR",clinic))throw ApiException.invalid("医生没有该门店的有效任职");
    }
    public boolean assignedDoctor(UUID actor,UUID doctor,UUID clinic) {
        if (actor==null || doctor==null) return false;
        String lock=writeTransaction()?" FOR SHARE OF d,u":"";
        return !repo.jdbc().queryForList("""
            SELECT d.id FROM doctor d JOIN app_user u ON u.id=d.user_id
            WHERE d.id=? AND d.user_id=? AND d.enabled AND u.enabled
            """+lock,UUID.class,doctor,actor).isEmpty() && lockedRole(actor,"DOCTOR",clinic);
    }
    public void mutationLock() { repo.jdbc().query("SELECT pg_advisory_xact_lock(hashtextextended('dental:role-mutation',0))",rs -> {}); }
    public AccessScope.Grant create(UUID actor,GrantCreate input,UUID request) {
        mutationLock();admin(actor);
        UUID user=ApiValidation.uuid(input.userId()),clinic=input.clinicId()==null?null:ApiValidation.uuid(input.clinicId());
        if("CHAIN_ADMIN".equals(input.role())!=(clinic==null))throw ApiException.invalid("角色与门店范围不匹配");
        if(repo.jdbc().queryForObject("SELECT count(*) FROM app_user WHERE id=? AND enabled",Integer.class,user)==0)throw ApiException.missing();
        if(clinic!=null)repo.clinic(clinic,false);
        UUID id=UUID.randomUUID();
        repo.jdbc().update("INSERT INTO role_grant(id,user_id,role,clinic_id,granted_by) VALUES (?,?,?,?,?)",id,user,input.role(),clinic,actor);
        audit.success(actor,"ROLE_GRANTED","grant",id,clinic,request,List.of("role","clinicId"));return repo.grant(id,false);
    }
    public AccessScope.Grant revoke(UUID actor,UUID id,Reason input,UUID request) {
        mutationLock();admin(actor);var grant=repo.grant(id,true);
        if(grant.revokedAt()!=null)throw new ApiException(409,"INVALID_TRANSITION","该授权已撤销");
        if(grant.role().equals("CHAIN_ADMIN") && repo.jdbc().queryForObject("SELECT count(*) FROM role_grant g JOIN app_user u ON u.id=g.user_id WHERE g.role='CHAIN_ADMIN' AND g.revoked_at IS NULL AND u.enabled",Integer.class)<=1)throw new ApiException(409,"INVALID_TRANSITION","不能撤销最后一位有效连锁管理员");
        repo.jdbc().update("UPDATE role_grant SET revoked_by=?,revoked_at=clock_timestamp(),revoke_reason=? WHERE id=?",actor,input.reason(),id);
        audit.success(actor,"ROLE_REVOKED","grant",id,grant.clinicId(),request,List.of("revokedAt"));return repo.grant(id,false);
    }
    public Page<AccessScope.Grant> list(UUID actor,UUID user,UUID clinic,int page,int size) {
        admin(actor);ClinicRepository.page(page,size);
        String where=" WHERE (?::uuid IS NULL OR user_id=?) AND (?::uuid IS NULL OR clinic_id=?)";
        return new Page<>(repo.jdbc().query("SELECT * FROM role_grant"+where+" ORDER BY granted_at,id LIMIT ? OFFSET ?",ClinicRepository.GRANT,user,user,clinic,clinic,size,(long)page*size),page,size,repo.jdbc().queryForObject("SELECT count(*) FROM role_grant"+where,Long.class,user,user,clinic,clinic));
    }
}
