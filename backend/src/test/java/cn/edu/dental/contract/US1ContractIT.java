package cn.edu.dental.contract;

import cn.edu.dental.support.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class US1ContractIT extends CatalogTestSupport {
    @Test void allCatalogOperationsFollowTheirResponseContracts() throws Exception {
        success("/clinics","GET","/clinics",null,null,200);
        success("/clinics/{clinicId}","PUT","/clinics/"+clinicA,Map.of("name","更新的甲店","address","虚拟地址","contactPhone","010-00000001","businessHoursText","09:00—18:00","enabled",true,"expectedVersion",1),adminToken,200);
        success("/role-grants","GET","/role-grants",null,adminToken,200);
        success("/doctors","GET","/doctors",null,adminToken,200);
        success("/doctors/{doctorId}","PUT","/doctors/"+doctor,Map.of("displayName","更新医生","title","主治医师","enabled",true,"expectedVersion",1),adminToken,200);
        var publicDoctors=success("/clinics/{clinicId}/doctors","GET","/clinics/"+clinicA+"/doctors",null,null,200);
        assertFalse(publicDoctors.toString().contains("userId"));
        success("/clinics/{clinicId}/services","GET","/clinics/"+clinicA+"/services",null,null,200);
        success("/services/{serviceId}","PUT","/services/"+serviceA,Map.of("name","更新服务","description","测试说明","referencePrice","125.50","toothRequired",true,"enabled",true,"expectedVersion",1),managerToken,200);
        var created=success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",slot(tomorrow(9),tomorrow(10)),managerToken,201);
        success("/clinics/{clinicId}/slots","GET","/clinics/"+clinicA+"/slots?from="+queryTime(tomorrow(8))+"&to="+queryTime(tomorrow(18)),null,null,200);
        success("/slots/{slotId}","PUT","/slots/"+created.get("id").asText(),Map.of("startAt",tomorrow(9),"endAt",tomorrow(10),"status","CLOSED","expectedVersion",1),managerToken,200);
        success("/role-grants/{grantId}/revoke","POST","/role-grants/"+managerGrant+"/revoke",Map.of("reason","测试撤权"),adminToken,200);
    }
    @Test void malformedAndUnauthorizedInputsAreRejected() throws Exception {
        assertEquals(403,call("GET","/role-grants",null,managerToken,null).status());
        assertEquals(401,call("GET","/clinics?includeDisabled=true",null,null,null).status());
        assertEquals(422,call("GET","/clinics?page=-1",null,null,null).status());
        assertEquals(422,call("POST","/clinics",Map.of("name"," "),adminToken,UUID.randomUUID().toString()).status());
        var body=new LinkedHashMap<String,Object>();body.put("name","测试");body.put("description","");body.put("referencePrice","1.001");body.put("enabled",true);body.put("toothRequired",false);
        assertEquals(422,call("POST","/clinics/"+clinicA+"/services",body,managerToken,UUID.randomUUID().toString()).status());
        body.put("referencePrice","1.00");body.put("forgedRole","CHAIN_ADMIN");
        assertEquals(422,call("POST","/clinics/"+clinicA+"/services",body,managerToken,UUID.randomUUID().toString()).status());
        assertEquals(422,call("POST","/clinics/"+clinicA+"/slots",slot(tomorrow(10),tomorrow(9)),managerToken,UUID.randomUUID().toString()).status());
    }
}
