package cn.edu.dental.clinical;
import cn.edu.dental.appointment.AppointmentRepository;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
@Component
public class ClinicalIdentityLookup implements AppointmentRepository.EncounterLink {
 private final JdbcTemplate jdbc;
 public ClinicalIdentityLookup(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public UUID encounterId(UUID appointment){var ids=jdbc.queryForList("SELECT id FROM encounter WHERE appointment_id=?",UUID.class,appointment);return ids.isEmpty()?null:ids.getFirst();}
}
