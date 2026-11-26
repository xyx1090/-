package cn.edu.dental.clinic;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.*;

public final class CatalogModels {
    private CatalogModels() {}
    public record ClinicCreate(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=100) String name,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=300) String address,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=30) String contactPhone,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=300) String businessHoursText,
        @JsonProperty(required=true) @NotNull Boolean enabled) {
        public ClinicCreate { if(name!=null) name=name.strip(); if(address!=null) address=address.strip(); if(contactPhone!=null) contactPhone=contactPhone.strip(); if(businessHoursText!=null) businessHoursText=businessHoursText.strip(); }
    }
    public record ClinicUpdate(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=100) String name,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=300) String address,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=30) String contactPhone,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=300) String businessHoursText,
        @JsonProperty(required=true) @NotNull Boolean enabled,
        @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion) {
        public ClinicUpdate { if(name!=null) name=name.strip(); if(address!=null) address=address.strip(); if(contactPhone!=null) contactPhone=contactPhone.strip(); if(businessHoursText!=null) businessHoursText=businessHoursText.strip(); }
    }
    public record DoctorCreate(
        @JsonProperty(required=true) @NotNull @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String userId,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=50) @Pattern(regexp=".*\\S.*") String displayName,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=80) String title,
        @JsonProperty(required=true) @NotNull Boolean enabled) {
        public DoctorCreate { if(displayName!=null) displayName=displayName.strip(); if(title!=null) title=title.strip(); }
    }
    public record DoctorUpdate(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=50) @Pattern(regexp=".*\\S.*") String displayName,
        @JsonProperty(required=true) @NotNull @Size(min=1,max=80) String title,
        @JsonProperty(required=true) @NotNull Boolean enabled,
        @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion) {
        public DoctorUpdate { if(displayName!=null) displayName=displayName.strip(); if(title!=null) title=title.strip(); }
    }
    public record ServiceCreate(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=100) String name,
        @JsonProperty(required=true) @NotNull @Size(min=0,max=1000) String description,
        @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String referencePrice,
        @JsonProperty(required=true) @NotNull Boolean toothRequired,
        @JsonProperty(required=true) @NotNull Boolean enabled) {
        public ServiceCreate { if(name!=null) name=name.strip(); if(description!=null) description=description.strip(); }
    }
    public record ServiceUpdate(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=100) String name,
        @JsonProperty(required=true) @NotNull @Size(min=0,max=1000) String description,
        @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String referencePrice,
        @JsonProperty(required=true) @NotNull Boolean toothRequired,
        @JsonProperty(required=true) @NotNull Boolean enabled,
        @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion) {
        public ServiceUpdate { if(name!=null) name=name.strip(); if(description!=null) description=description.strip(); }
    }
    public record SlotCreate(
        @JsonProperty(required=true) @NotNull @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String doctorId,
        @JsonProperty(required=true) @NotNull OffsetDateTime startAt,
        @JsonProperty(required=true) @NotNull OffsetDateTime endAt) {
    }
    public record SlotUpdate(
        @JsonProperty(required=true) @NotNull OffsetDateTime startAt,
        @JsonProperty(required=true) @NotNull OffsetDateTime endAt,
        @JsonProperty(required=true) @NotNull @Pattern(regexp="(OPEN|CLOSED|RETIRED)") String status,
        @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion) {
    }
    public record SlotScheduleWrite(
        @NotNull @Pattern(regexp="SURGERY|OTHER|OPEN") String kind,
        @Size(max=100) String title,
        String chairId,
        @NotNull @Min(1) Long expectedVersion) {}
    public record BookingHoursWrite(@NotNull LocalTime opensAt,@NotNull LocalTime closesAt,
                                    @NotNull @Min(1) Long expectedVersion) {}
    public record ServiceRuleWrite(@NotNull @Min(5) @Max(240) Integer durationMinutes,
                                   @NotNull Boolean allDoctors,@NotNull @Size(max=200) List<@NotBlank String> doctorIds,
                                   @NotNull @Min(1) Long expectedVersion) {}
    public record ServiceRule(Service service,boolean allDoctors,List<UUID> doctorIds) {}
    public record BookingClosure(LocalDate day,UUID doctorId) {}
    public record WeekCopy(@NotNull LocalDate targetWeek,String doctorId) {}
    public record CopyResult(int added,int skipped) {}
    public record GrantCreate(
        @JsonProperty(required=true) @NotNull @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String userId,
        @JsonProperty(required=true) @NotNull @Pattern(regexp="(CHAIN_ADMIN|CLINIC_MANAGER|DOCTOR)") String role,
        @JsonProperty(required=true) @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String clinicId) {
    }
    public record Reason(
        @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason) {
        public Reason { if(reason!=null) reason=reason.strip(); }
    }
    public record Clinic(UUID id,String name,String address,String contactPhone,String businessHoursText,boolean enabled,long version,
                         @JsonInclude(JsonInclude.Include.NON_NULL) LocalTime bookingOpen,
                         @JsonInclude(JsonInclude.Include.NON_NULL) LocalTime bookingClose) {}
    public record Doctor(UUID id,UUID userId,String displayName,String title,boolean enabled,long version) {}
    public record PublicDoctor(UUID id,String displayName,String title) {}
    public record Service(UUID id,UUID clinicId,String name,String description,String referencePrice,boolean toothRequired,boolean enabled,long version,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Boolean staffOnly,int durationMinutes) {}
    public record Slot(UUID id,UUID clinicId,UUID doctorId,OffsetDateTime startAt,OffsetDateTime endAt,String status,boolean available,long version,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String scheduleKind,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String scheduleTitle,
                       @JsonInclude(JsonInclude.Include.NON_NULL) UUID chairId,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String chairCode) {}
    public record ChairAvailability(UUID id, String code, boolean available) {}
    public record ScheduleSlot(Slot slot, List<ChairAvailability> chairs) {}
    public record Page<T>(List<T> items,int page,int size,long total) {}
}
