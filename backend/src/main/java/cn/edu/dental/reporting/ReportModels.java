package cn.edu.dental.reporting;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class ReportModels {
 private ReportModels(){}
 public record ExportRequest(@JsonProperty(required=true) @NotNull @Size(min=1) List<@NotNull String> clinicIds,@JsonProperty(required=true) @NotNull @Min(2000) @Max(2100) Integer year,@JsonProperty(required=true) @NotNull @Min(1) @Max(4) Integer quarter){}
 public record Scope(List<UUID> clinicIds,int year,int quarter){public Scope{clinicIds=List.copyOf(clinicIds);}}
 public record Period(OffsetDateTime start,OffsetDateTime end){}
 public static Map<String,Object> object(Object... fields){var result=new LinkedHashMap<String,Object>();for(int i=0;i<fields.length;i+=2)result.put((String)fields[i],fields[i+1]);return result;}
}
