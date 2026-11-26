package cn.edu.dental.clinic;

import cn.edu.dental.audit.AuditService;
import cn.edu.dental.identity.RoleGrantService;
import cn.edu.dental.scheduling.BookingPolicy;
import cn.edu.dental.shared.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.edu.dental.clinic.CatalogModels.*;

@Service
public class CatalogService {
    private final ClinicRepository repo;private final RoleGrantService roles;private final AuditService audit;
    public CatalogService(ClinicRepository repo,RoleGrantService roles,AuditService audit){this.repo=repo;this.roles=roles;this.audit=audit;}
    public Clinic createClinic(UUID actor,ClinicCreate value,UUID request) {
        roles.admin(actor);UUID id=UUID.randomUUID();
        repo.jdbc().update("INSERT INTO clinic(id,name,address,contact_phone,business_hours_text,enabled) VALUES (?,?,?,?,?,?)",id,value.name(),value.address(),value.contactPhone(),value.businessHoursText(),value.enabled());
        audit.success(actor,"CLINIC_CREATED","clinic",id,id,request,List.of("name","address","enabled"));return repo.clinic(id,false);
    }
    public Clinic updateClinic(UUID actor,UUID id,ClinicUpdate value,UUID request) {
        roles.admin(actor);var old=repo.clinic(id,true);ApiValidation.version(value.expectedVersion(),old.version());
        repo.jdbc().update("UPDATE clinic SET name=?,address=?,contact_phone=?,business_hours_text=?,enabled=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",value.name(),value.address(),value.contactPhone(),value.businessHoursText(),value.enabled(),id);
        audit.success(actor,"CLINIC_UPDATED","clinic",id,id,request,List.of("name","address","enabled"));return repo.clinic(id,false);
    }
    public Doctor createDoctor(UUID actor,DoctorCreate value,UUID request) {
        roles.admin(actor);UUID id=UUID.randomUUID(),user=ApiValidation.uuid(value.userId());
        if(repo.jdbc().queryForObject("SELECT count(*) FROM app_user WHERE id=? AND enabled",Integer.class,user)==0)throw ApiException.missing();
        repo.jdbc().update("INSERT INTO doctor(id,user_id,display_name,title,enabled) VALUES (?,?,?,?,?)",id,user,value.displayName(),value.title(),value.enabled());
        audit.success(actor,"DOCTOR_CREATED","doctor",id,null,request,List.of("displayName","title","enabled"));return repo.doctor(id,false);
    }
    public Doctor updateDoctor(UUID actor,UUID id,DoctorUpdate value,UUID request) {
        roles.admin(actor);var old=repo.doctor(id,true);ApiValidation.version(value.expectedVersion(),old.version());
        repo.jdbc().update("UPDATE doctor SET display_name=?,title=?,enabled=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",value.displayName(),value.title(),value.enabled(),id);
        audit.success(actor,"DOCTOR_UPDATED","doctor",id,null,request,List.of("displayName","title","enabled"));return repo.doctor(id,false);
    }
    public CatalogModels.Service createService(UUID actor,UUID clinic,ServiceCreate value,UUID request) {
        roles.manager(actor,clinic);repo.clinic(clinic,false);UUID id=UUID.randomUUID();
        repo.jdbc().update("INSERT INTO service_item(id,clinic_id,name,description,reference_price,tooth_required,enabled) VALUES (?,?,?,?,?,?,?)",id,clinic,value.name(),value.description(),Money.amount(value.referencePrice()),value.toothRequired(),value.enabled());
        audit.success(actor,"SERVICE_CREATED","service",id,clinic,request,List.of("name","referencePrice","enabled"));return repo.service(id,false);
    }
    public CatalogModels.Service updateService(UUID actor,UUID id,ServiceUpdate value,UUID request) {
        UUID clinic=serviceClinic(actor,id);roles.manager(actor,clinic);var old=repo.service(id,true);ApiValidation.version(value.expectedVersion(),old.version());
        repo.jdbc().update("UPDATE service_item SET name=?,description=?,reference_price=?,tooth_required=?,enabled=?,version=version+1,updated_at=clock_timestamp() WHERE id=?",value.name(),value.description(),Money.amount(value.referencePrice()),value.toothRequired(),value.enabled(),id);
        audit.success(actor,"SERVICE_UPDATED","service",id,clinic,request,List.of("name","referencePrice","enabled"));return repo.service(id,false);
    }
    public UUID serviceClinic(UUID actor,UUID service) {
        var clinics=repo.jdbc().queryForList("SELECT s.clinic_id FROM service_item s JOIN role_grant g ON g.clinic_id=s.clinic_id AND g.user_id=? AND g.role='CLINIC_MANAGER' AND g.revoked_at IS NULL WHERE s.id=?",UUID.class,actor,service);
        if(clinics.isEmpty()) { roles.manager(actor,new UUID(0,0));throw ApiException.missing(); }return clinics.getFirst();
    }
    public Page<Clinic> clinics(UUID actor,boolean includeDisabled,int page,int size) {
        ClinicRepository.page(page,size);if(includeDisabled)roles.admin(actor);String where=includeDisabled?"":" WHERE enabled";
        return new Page<>(repo.jdbc().query("SELECT * FROM clinic"+where+" ORDER BY name,id LIMIT ? OFFSET ?",ClinicRepository.CLINIC,size,(long)page*size),page,size,repo.jdbc().queryForObject("SELECT count(*) FROM clinic"+where,Long.class));
    }
    public Page<Doctor> doctors(UUID actor,int page,int size) {
        roles.admin(actor);ClinicRepository.page(page,size);
        return new Page<>(repo.jdbc().query("SELECT * FROM doctor ORDER BY display_name,id LIMIT ? OFFSET ?",ClinicRepository.DOCTOR,size,(long)page*size),page,size,repo.jdbc().queryForObject("SELECT count(*) FROM doctor",Long.class));
    }
    public List<PublicDoctor> publicDoctors(UUID clinic) {
        return publicDoctors(null,clinic,null,false);
    }
    public List<PublicDoctor> publicDoctors(UUID actor,UUID clinic,UUID service,boolean includeStaffOnly) {
        if(!repo.clinic(clinic,false).enabled())throw ApiException.missing();
        if (includeStaffOnly && !hasClinicAccess(actor,clinic)) throw ApiException.forbidden();
        return repo.jdbc().query("""
            SELECT d.id,d.display_name,d.title FROM doctor d JOIN app_user u ON u.id=d.user_id
            JOIN role_grant g ON g.user_id=d.user_id
            WHERE g.clinic_id=? AND g.role='DOCTOR' AND g.revoked_at IS NULL AND d.enabled AND u.enabled
              AND (?::uuid IS NULL OR EXISTS (SELECT 1 FROM service_item v WHERE v.id=? AND v.clinic_id=g.clinic_id
                  AND v.enabled AND (? OR NOT v.staff_only) AND
            """+BookingPolicy.doctorFits("d.id")+")) ORDER BY d.display_name,d.id",
            (r,n)->new PublicDoctor(ClinicRepository.id(r,"id"),r.getString("display_name"),r.getString("title")),
            clinic,service,service,includeStaffOnly);
    }
    private boolean hasClinicAccess(UUID actor,UUID clinic) {
        return actor!=null && (roles.has(actor,"CLINIC_MANAGER",clinic) || (roles.has(actor,"DOCTOR",clinic)
            && repo.jdbc().queryForObject("SELECT count(*) FROM doctor WHERE user_id=? AND enabled",Integer.class,actor)>0));
    }
    public Page<CatalogModels.Service> services(UUID actor,UUID clinic,UUID doctor,boolean includeDisabled,boolean includeStaffOnly,int page,int size) {
        ClinicRepository.page(page,size);
        boolean enabled=includeDisabled || repo.clinic(clinic,false).enabled();
        if (includeDisabled) roles.manager(actor,clinic);
        if (includeStaffOnly || !enabled) {
            if (!hasClinicAccess(actor,clinic)) throw enabled?ApiException.forbidden():ApiException.missing();
        }
        if (doctor!=null) roles.doctorAssignment(doctor,clinic);
        String where=" FROM service_item v WHERE v.clinic_id=?"+(includeDisabled?"":" AND v.enabled")
            +(includeDisabled || includeStaffOnly?"":" AND NOT v.staff_only")
            +" AND (?::uuid IS NULL OR "+BookingPolicy.doctorFits("?::uuid")+")";
        return new Page<>(repo.jdbc().query("SELECT v.*"+where+" ORDER BY v.name,v.id LIMIT ? OFFSET ?",ClinicRepository.SERVICE,clinic,doctor,doctor,size,(long)page*size),
            page,size,repo.jdbc().queryForObject("SELECT count(*)"+where,Long.class,clinic,doctor,doctor));
    }
}
