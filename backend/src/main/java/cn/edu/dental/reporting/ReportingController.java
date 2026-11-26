package cn.edu.dental.reporting;
import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.ErrorResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/reports/quarterly")
public class ReportingController {
 private final QuarterReportService reports;private final ErrorResponses errors;
 public ReportingController(QuarterReportService reports,ErrorResponses errors){this.reports=reports;this.errors=errors;}
 @GetMapping Map<String,Object> report(HttpServletRequest req,@RequestParam List<String> clinicIds,@RequestParam int year,@RequestParam int quarter){return reports.report(IdentityController.actor(req).userId(),clinicIds,year,quarter);}
 @GetMapping("/details") Map<String,Object> details(HttpServletRequest req,@RequestParam List<String> clinicIds,@RequestParam int year,@RequestParam int quarter,@RequestParam String kind,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size){return reports.details(IdentityController.actor(req).userId(),clinicIds,year,quarter,kind,page,size);}
 @PostMapping("/exports") ResponseEntity<Map<String,Object>> export(HttpServletRequest req,@Valid @RequestBody ReportModels.ExportRequest body){return ResponseEntity.status(201).body(reports.export(IdentityController.actor(req).userId(),body,errors.requestId(req)));}
}
