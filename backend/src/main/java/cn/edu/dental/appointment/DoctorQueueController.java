package cn.edu.dental.appointment;

import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.ApiValidation;
import cn.edu.dental.shared.ErrorResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/doctor-queue")
public class DoctorQueueController {
    public record CallRequest(String appointmentId, String clinicId) {}
    private final DoctorQueueService queue;
    private final ErrorResponses errors;

    DoctorQueueController(DoctorQueueService queue, ErrorResponses errors) {
        this.queue = queue;
        this.errors = errors;
    }

    @GetMapping
    List<DoctorQueueService.Entry> today(HttpServletRequest request) {
        return queue.today(IdentityController.actor(request).userId());
    }

    @PostMapping("/call")
    DoctorQueueService.Entry call(HttpServletRequest request, @RequestBody CallRequest body) {
        UUID clinic = body.clinicId() == null ? null : ApiValidation.uuid(body.clinicId());
        return queue.call(IdentityController.actor(request).userId(), ApiValidation.uuid(body.appointmentId()),clinic,errors.requestId(request));
    }
}
