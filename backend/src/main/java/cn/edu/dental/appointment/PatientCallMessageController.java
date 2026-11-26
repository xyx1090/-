package cn.edu.dental.appointment;

import cn.edu.dental.identity.IdentityController;
import cn.edu.dental.shared.ApiValidation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/patient")
public class PatientCallMessageController {
    private final PatientCallMessages messages;
    private final PatientMessages inbox;

    PatientCallMessageController(PatientCallMessages messages, PatientMessages inbox) {
        this.messages = messages;
        this.inbox = inbox;
    }

    @GetMapping("/call-messages")
    PatientCallMessages.Inbox list(HttpServletRequest req, @RequestParam(defaultValue="0") int page,
                                   @RequestParam(defaultValue="20") int size) {
        return messages.list(IdentityController.actor(req).userId(),page,size);
    }

    @PutMapping("/call-messages/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(HttpServletRequest req, @PathVariable String id) {
        messages.markRead(IdentityController.actor(req).userId(),ApiValidation.uuid(id));
    }

    @GetMapping("/messages")
    PatientMessages.Inbox inbox(HttpServletRequest req, @RequestParam(defaultValue="0") int page,
                                 @RequestParam(defaultValue="20") int size) {
        return inbox.list(IdentityController.actor(req).userId(),page,size);
    }

    @PutMapping("/messages/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markMessageRead(HttpServletRequest req, @PathVariable String id) {
        inbox.markRead(IdentityController.actor(req).userId(),ApiValidation.uuid(id));
    }
}
