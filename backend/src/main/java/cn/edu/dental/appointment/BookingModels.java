package cn.edu.dental.appointment;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.UUID;

public final class BookingModels {
 private BookingModels(){}
 public record PatientWrite(
  @JsonProperty(required=true) @NotNull @Size(min=1,max=50) @NotBlank String name,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="^1[0-9]{10}$") String mobile,
  @JsonProperty(required=true) @NotNull @Size(max=500) String selfNote,
  @JsonProperty(required=true) @NotNull @Min(0) Long expectedVersion) {
  public PatientWrite {if(name!=null)name=name.strip();}
 }
 public record AppointmentCreate(
  @JsonProperty(required=true) @NotNull String slotId,
  @JsonProperty(required=true) @NotNull String serviceId){}
 public record SurgeryCreate(
  @NotBlank String slotId,@NotBlank String serviceId,@NotBlank String patientId,
  @NotBlank @Pattern(regexp="1[0-9]{10}") String patientMobile,
  @NotBlank String chairId,@NotNull @Min(1) Long expectedSlotVersion){}
 public record SurgeryPatientSearch(@NotBlank @Pattern(regexp="1[0-9]{10}") String mobile){}
 public record SurgeryPatient(UUID id,String name){}
 public record Patient(UUID id,UUID userId,String name,String mobile,String selfNote,long version){}
 public record PatientSummary(UUID patientId,String name,String mobile,String selfNote){}
 public record RescheduleLink(UUID appointmentId,UUID clinicId,String clinicName,OffsetDateTime startAt,OffsetDateTime endAt){}
 public record Appointment(UUID id,UUID clinicId,UUID doctorId,String clinicName,String doctorName,UUID patientId,UUID slotId,UUID serviceId,String serviceNameSnapshot,String referencePriceSnapshot,
  OffsetDateTime startAt,OffsetDateTime endAt,String status,String confirmationStatus,OffsetDateTime confirmedAt,String confirmationSource,
  RescheduleLink rescheduledFrom,RescheduleLink rescheduledTo,long version,UUID encounterId,String appointmentKind,
  @JsonInclude(JsonInclude.Include.NON_NULL) UUID chairId,@JsonInclude(JsonInclude.Include.NON_NULL) String chairCode){
  public boolean surgery(){return "SURGERY".equals(appointmentKind);}
 }
 public record Event(UUID id,UUID appointmentId,String type,String fromStatus,String toStatus,OffsetDateTime occurredAt,OffsetDateTime recordedAt,
  UUID actorId,String reasonCode,String reason,UUID correctsEventId,boolean valid){}
}
