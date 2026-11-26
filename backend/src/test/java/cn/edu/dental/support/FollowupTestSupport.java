package cn.edu.dental.support;
import cn.edu.dental.shared.BusinessClock;
import java.time.*;
import java.util.*;
import tools.jackson.databind.JsonNode;
public abstract class FollowupTestSupport extends BookingTestSupport {
 protected String bookForContactQueue() throws Exception {
  success("/clinics/{clinicId}/booking-hours","PUT","/clinics/"+clinicA+"/booking-hours",
    Map.of("opensAt","00:00","closesAt","23:59","expectedVersion",1),managerToken,200);
  var time=ZonedDateTime.now(BusinessClock.ZONE).plusHours(1).withMinute(0).withSecond(0).withNano(0).toOffsetDateTime();
  String upcoming=success("/clinics/{clinicId}/slots","POST","/clinics/"+clinicA+"/slots",
    slot(time.toString(),time.plusMinutes(30).toString()),managerToken,201).get("id").asText();
  return success("/appointments","POST","/appointments",booking(upcoming,serviceA),patientToken,201).get("id").asText();
 }
 protected String now(){return OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1).toString();}
 protected String key(){return UUID.randomUUID().toString();}
 protected JsonNode action(String id,String action,Object body,String token,int expected)throws Exception {return success("/appointments/{appointmentId}/"+action,"POST","/appointments/"+id+"/"+action,body,token,expected);}
 protected Map<String,Object> cancel(String type,long version){return Map.of("type",type,"reasonCode",type.equals("CLINIC")?"CLINIC_UNAVAILABLE":"SCHEDULE_CONFLICT","reason","虚构取消原因","occurredAt",now(),"expectedVersion",version);}
 protected Map<String,Object> confirm(String source,long version){return Map.of("source",source,"occurredAt",now(),"expectedVersion",version);}
 protected Map<String,Object> contact(String outcome,long version)throws Exception {var sample=json.readTree(getClass().getResourceAsStream("/fixtures/us3.json"));return Map.of("channel",sample.get("channel").asText(),"outcome",outcome,"note",sample.get("note").asText(),"occurredAt",now(),"expectedVersion",version);}
 protected Map<String,Object> reschedule(String target,String service,long version){return Map.of("targetSlotId",target,"targetServiceId",service,"reason","虚构改约原因","expectedVersion",version);}
 protected String pastAppointment(){
  UUID slot=UUID.randomUUID(),appointment=UUID.randomUUID();var db=runtimeDatabase();
  db.update("INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by) VALUES (?,?,?,clock_timestamp()-interval '3 hours',clock_timestamp()-interval '2 hours','OPEN',?)",slot,UUID.fromString(clinicA),UUID.fromString(doctor),managerA);
  db.update("INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,reference_price_snapshot,start_at,end_at,status,created_at) SELECT ?,s.id,s.clinic_id,s.doctor_id,?,v.id,v.name,v.reference_price,s.start_at,s.end_at,'BOOKED',clock_timestamp()-interval '4 hours' FROM appointment_slot s JOIN service_item v ON v.id=? WHERE s.id=?",appointment,UUID.fromString(patientId),UUID.fromString(serviceA),slot);
  db.update("INSERT INTO appointment_event(id,appointment_id,event_type,to_status,occurred_at,actor_id) VALUES (?,?,'CREATED','BOOKED',clock_timestamp()-interval '4 hours',?)",UUID.randomUUID(),appointment,patientUser);
  return appointment.toString();
 }
}
