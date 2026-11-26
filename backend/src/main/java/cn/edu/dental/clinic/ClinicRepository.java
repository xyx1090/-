package cn.edu.dental.clinic;

import cn.edu.dental.identity.AccessScope;
import cn.edu.dental.shared.ApiException;
import java.sql.*;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Repository;
import static cn.edu.dental.clinic.CatalogModels.*;

@Repository
public class ClinicRepository implements AccessScope.Directory {
    public interface PatientIdentity { UUID patientId(UUID user); }
    private final JdbcTemplate jdbc;
    private final List<PatientIdentity> patientIdentities;
    public ClinicRepository(JdbcTemplate jdbc,List<PatientIdentity> patientIdentities) { this.jdbc=jdbc;this.patientIdentities=patientIdentities; }
    public JdbcTemplate jdbc() { return jdbc; }
    public static final RowMapper<Clinic> CLINIC=(r,n)->new Clinic(id(r,"id"),r.getString("name"),r.getString("address"),r.getString("contact_phone"),r.getString("business_hours_text"),r.getBoolean("enabled"),r.getLong("version"),
        r.getObject("booking_open",LocalTime.class),r.getObject("booking_close",LocalTime.class));
    public static final RowMapper<Doctor> DOCTOR=(r,n)->new Doctor(id(r,"id"),id(r,"user_id"),r.getString("display_name"),r.getString("title"),r.getBoolean("enabled"),r.getLong("version"));
    public static final RowMapper<Service> SERVICE=(r,n)->new Service(id(r,"id"),id(r,"clinic_id"),r.getString("name"),r.getString("description"),r.getBigDecimal("reference_price").toPlainString(),r.getBoolean("tooth_required"),r.getBoolean("enabled"),r.getLong("version"),r.getBoolean("staff_only")?Boolean.TRUE:null,r.getInt("duration_minutes"));
    public static final RowMapper<AccessScope.Grant> GRANT=(r,n)->new AccessScope.Grant(id(r,"id"),id(r,"user_id"),r.getString("role"),id(r,"clinic_id"),r.getObject("granted_at",OffsetDateTime.class),r.getObject("revoked_at",OffsetDateTime.class));
    public static UUID id(ResultSet result,String field)throws SQLException { return result.getObject(field,UUID.class); }
    public static <T> T one(List<T> results) { if(results.size()!=1)throw ApiException.missing();return results.getFirst(); }
    public Clinic clinic(UUID id,boolean lock) { return one(jdbc.query("SELECT * FROM clinic WHERE id=?"+(lock?" FOR UPDATE":""),CLINIC,id)); }
    public Doctor doctor(UUID id,boolean lock) { return one(jdbc.query("SELECT * FROM doctor WHERE id=?"+(lock?" FOR UPDATE":""),DOCTOR,id)); }
    public Service service(UUID id,boolean lock) { return one(jdbc.query("SELECT * FROM service_item WHERE id=?"+(lock?" FOR UPDATE":""),SERVICE,id)); }
    public AccessScope.Grant grant(UUID id,boolean lock) { return one(jdbc.query("SELECT * FROM role_grant WHERE id=?"+(lock?" FOR UPDATE":""),GRANT,id)); }
    @Override public AccessScope.Me current(UUID user) {
        var doctors=jdbc.queryForList("SELECT id FROM doctor WHERE user_id=?",UUID.class,user);
        UUID patient=patientIdentities.isEmpty()?null:patientIdentities.getFirst().patientId(user);
        return new AccessScope.Me(user,patient,doctors.isEmpty()?null:doctors.getFirst(),jdbc.query("SELECT * FROM role_grant WHERE user_id=? AND revoked_at IS NULL ORDER BY granted_at,id",GRANT,user));
    }
    public static void page(int page,int size) { if(page<0 || size<1 || size>100)throw ApiException.invalid("分页参数不正确"); }
}
