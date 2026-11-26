package cn.edu.dental.clinical;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;
public final class ClinicalModels {
 private ClinicalModels(){}
 public record TreatmentCreate(
  @JsonProperty(required=true) @NotNull String serviceId,
  @JsonProperty(required=true) @NotNull @Size(max=64) List<@NotBlank @Size(max=16) String> toothPositions,
  @JsonProperty(required=true) @NotNull @Min(1) @Max(10000) Integer quantity,
  @JsonProperty(required=true) @NotNull OffsetDateTime performedAt,
  @JsonProperty(required=true) @NotBlank @Size(max=2000) String resultNote,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="DRAFT|CONFIRMED") String status){}
 public record TreatmentRevise(
  @JsonProperty(required=true) @NotNull String serviceId,
  @JsonProperty(required=true) @NotNull @Size(max=64) List<@NotBlank @Size(max=16) String> toothPositions,
  @JsonProperty(required=true) @NotNull @Min(1) @Max(10000) Integer quantity,
  @JsonProperty(required=true) @NotNull OffsetDateTime performedAt,
  @JsonProperty(required=true) @NotBlank @Size(max=2000) String resultNote,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="DRAFT|CONFIRMED|VOIDED") String status,
  @JsonProperty(required=true) @NotBlank @Size(max=500) String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion,
  @Valid EncounterResult encounterResult,
  @Min(1) Long expectedEncounterVersion){}
 public record EncounterResult(@JsonProperty(required=true) @NotNull @Pattern(regexp="TREATMENT|CONSULTATION_ONLY|NO_TREATMENT") String resultType,@JsonProperty(required=true) @NotBlank @Size(max=4000) String clinicalSummary){}
 public record CompleteEncounter(@JsonProperty(required=true) @NotNull @Valid EncounterResult result,@JsonProperty(required=true) @NotNull OffsetDateTime completedAt,@JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record ReviseEncounter(@JsonProperty(required=true) @NotNull @Valid EncounterResult result,@JsonProperty(required=true) @NotBlank @Size(max=500) String reason,@JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record TreatmentRevision(UUID id,UUID treatmentId,int revisionNo,UUID serviceId,String serviceNameSnapshot,boolean toothRequiredSnapshot,List<String> toothPositions,int quantity,OffsetDateTime performedAt,UUID performerId,String resultNote,String status,String reason,UUID supersedesId,OffsetDateTime createdAt,UUID createdBy){}
 public record Treatment(UUID id,UUID encounterId,long version,TreatmentRevision currentRevision){}
 public record EncounterRevision(UUID id,int revisionNo,EncounterResult result,String reason,OffsetDateTime createdAt,UUID createdBy,UUID supersedesId){}
 public record Encounter(UUID id,UUID appointmentId,UUID clinicId,UUID patientId,UUID doctorId,String status,OffsetDateTime startedAt,OffsetDateTime completedAt,EncounterRevision result,List<Treatment> treatments,long version){}
 public record BillableTreatment(UUID treatmentId,UUID treatmentRevisionId,String serviceName,int quantity,String referencePrice,OffsetDateTime performedAt){}
}
