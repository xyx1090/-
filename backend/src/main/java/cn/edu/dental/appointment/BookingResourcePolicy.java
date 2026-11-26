package cn.edu.dental.appointment;
import cn.edu.dental.identity.AccessScope;
import cn.edu.dental.scheduling.SlotService;
import cn.edu.dental.shared.ApiException;
import java.util.UUID;
import org.springframework.stereotype.Component;
@Component
public class BookingResourcePolicy implements AccessScope.ResourcePolicy {
 private final PatientService patients;private final AppointmentRepository repo;private final AppointmentTransitionService flow;private final ContactService contacts;
 private final RescheduleService reschedule;
 private final SlotService slots;
 public BookingResourcePolicy(PatientService patients,AppointmentRepository repo,AppointmentTransitionService flow,ContactService contacts,RescheduleService reschedule,SlotService slots){this.patients=patients;this.repo=repo;this.flow=flow;this.contacts=contacts;this.reschedule=reschedule;this.slots=slots;}
 public boolean supports(String type){return type.equals("patient") || type.equals("appointment") || type.equals("contact");}
 public void require(UUID actor,String scope,AccessScope.ResourceRef resource){
  if(resource.type().equals("patient")){if(!resource.id().equals(patients.patientId(actor)))throw ApiException.missing();}
  else if(resource.type().equals("contact")){contacts.get(actor,resource.id());}
  else {
   var appointment=repo.get(actor,resource.id());
   if(scope.equals("appointment:create") || scope.startsWith("appointment:confirm:PATIENT_SELF:")){if(!flow.own(actor,appointment))throw ApiException.missing();}
   else if(scope.equals("appointment:surgery")){slots.authorizedScheduleSlot(actor,appointment.slotId());}
   else if(scope.startsWith("appointment:cancel:PATIENT:")){flow.ownerOrManager(actor,appointment);}
   else if(scope.startsWith("appointment:reschedule:")){reschedule.authorize(actor,appointment);}
   else if(scope.startsWith("appointment:")){flow.manager(actor,appointment);}
   else throw ApiException.missing();
  }
 }
}
