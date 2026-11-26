package cn.edu.dental.clinic;

import cn.edu.dental.identity.*;
import cn.edu.dental.scheduling.SlotService;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class CatalogResourcePolicy implements AccessScope.ResourcePolicy {
    private final RoleGrantService roles;private final CatalogService catalog;private final SlotService slots;
    public CatalogResourcePolicy(RoleGrantService roles,CatalogService catalog,SlotService slots){this.roles=roles;this.catalog=catalog;this.slots=slots;}
    @Override public boolean supports(String type){return Set.of("clinic","doctor","grant","service","slot").contains(type);}
    @Override public void require(UUID actor,String operationScope,AccessScope.ResourceRef ref) {
        switch(ref.type()) {
            case "clinic" -> {
                if (operationScope.startsWith("clinic:booking-hours:")) roles.manager(actor,ref.id());
                else roles.admin(actor);
            }
            case "doctor","grant" -> roles.admin(actor);
            case "service" -> roles.manager(actor,catalog.serviceClinic(actor,ref.id()));
            case "slot" -> {
                if (operationScope.startsWith("slot:schedule:")) slots.authorizedScheduleSlot(actor,ref.id());
                else slots.authorizedClinic(actor,ref.id());
            }
            default -> throw new IllegalArgumentException("unsupported resource");
        }
    }
}
