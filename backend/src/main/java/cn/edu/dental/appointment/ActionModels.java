package cn.edu.dental.appointment;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.UUID;
public final class ActionModels {
 private ActionModels(){}
 public record CancellationRequest(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="PATIENT|CLINIC") String type,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="SCHEDULE_CONFLICT|ILLNESS|TRANSPORT|COST|CLINIC_UNAVAILABLE|OTHER") String reasonCode,
  @JsonProperty(required=true) @NotBlank @Size(max=500) String reason,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record ConfirmationRequest(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="PATIENT_SELF|STAFF_EXPLICIT_RESPONSE") String source,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record TransitionRequest(@JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,@JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record CheckInRequest(@JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion,String chairId){}
 public record NoShowRequest(@JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,@JsonProperty(required=true) @NotBlank @Size(max=500) String reason,@JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record AppointmentCorrection(
  @JsonProperty(required=true) @NotNull String originalEventId,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="BOOKED|CHECKED_IN") String targetStatus,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotBlank @Size(max=500) String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record RescheduleRequest(
  @JsonProperty(required=true) @NotNull String targetSlotId,
  @JsonProperty(required=true) @NotNull String targetServiceId,
  @JsonProperty(required=true) @NotBlank @Size(max=500) String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record ContactRequest(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="PHONE|IN_PERSON|OTHER") String channel,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="UNREACHABLE|CONTACTED|CONFIRMED|RESCHEDULE_INTENT|DECLINED") String outcome,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Size(max=500) String note,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record Contact(UUID id,UUID appointmentId,UUID actorId,String channel,String outcome,OffsetDateTime occurredAt,OffsetDateTime recordedAt,String note){}
 public record ContactQueueItem(BookingModels.Appointment appointment,BookingModels.PatientSummary patient,Contact lastContact){}
 public record RescheduleResult(BookingModels.Appointment original,BookingModels.Appointment replacement){}
}
