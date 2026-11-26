package cn.edu.dental.identity;

import cn.edu.dental.shared.ApiException;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class AccessScope {
    public record ResourceRef(String type, UUID id) {}
    public record Grant(UUID id, UUID userId, String role, UUID clinicId, java.time.OffsetDateTime grantedAt, java.time.OffsetDateTime revokedAt) {}
    public record Me(UUID userId, UUID patientId, UUID doctorId, List<Grant> grants) {
        public boolean staff() {
            return grants.stream().anyMatch(grant -> grant.revokedAt() == null &&
                (Set.of("CHAIN_ADMIN", "CLINIC_MANAGER").contains(grant.role()) ||
                    doctorId != null && "DOCTOR".equals(grant.role())));
        }
    }
    public interface Directory {
        Me current(UUID userId);
    }
    public interface ResourcePolicy {
        boolean supports(String type);
        void require(UUID actor, String operationScope, ResourceRef resource);
    }
    private final List<Directory> directories;
    private final List<ResourcePolicy> policies;
    public AccessScope(List<Directory> directories, List<ResourcePolicy> policies) {
        this.directories = List.copyOf(directories); this.policies = List.copyOf(policies);
    }
    public Me current(UUID user) {
        // US1 supplies the directory implementation. Never infer staff roles from a client request.
        if (directories.isEmpty()) return new Me(user, null, null, List.of());
        if (directories.size() != 1) throw new IllegalStateException("身份目录实现必须唯一");
        return directories.getFirst().current(user);
    }
    public void require(UUID actor, String operationScope, ResourceRef ref) {
        if ("user".equals(ref.type()) && actor.equals(ref.id())) return;
        var matching = policies.stream().filter(p -> p.supports(ref.type())).toList();
        if (matching.size() != 1) throw ApiException.missing();
        matching.getFirst().require(actor, operationScope, ref);
    }
}
