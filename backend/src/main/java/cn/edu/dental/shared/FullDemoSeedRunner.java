package cn.edu.dental.shared;

import cn.edu.dental.audit.AuditService;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Fixed historical teaching fixtures. Invoked only inside DemoSeedRunner's guarded transaction. */
@Component
public class FullDemoSeedRunner {
    private final JdbcTemplate db;
    private final AuditService audit;
    public FullDemoSeedRunner(JdbcTemplate db, AuditService audit) { this.db=db; this.audit=audit; }
    public static UUID id(String name) { return UUID.nameUUIDFromBytes(("dental-full-demo-v1:"+name).getBytes(StandardCharsets.UTF_8)); }
    private static UUID catalogId(String name) { return UUID.nameUUIDFromBytes(("dental-demo-v1:"+name).getBytes(StandardCharsets.UTF_8)); }
    public void seed(Map<String,UUID> users) {
        if(!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("演示数据必须整体提交");
        // Advisory role lock held by caller also serializes repeated seed commands.
        if(db.queryForObject("SELECT count(*) FROM appointment WHERE id=?",Integer.class,id("appointment-0"))>0) return;
        UUID[] patients=new UUID[50];
        for(int i=1;i<=50;i++) {
            UUID user=users.get("patient-"+i);
            var found=db.queryForList("SELECT id FROM patient WHERE user_id=?",UUID.class,user);
            patients[i-1]=found.isEmpty()?id("patient-"+i):found.getFirst();
            if(found.isEmpty()) db.update("INSERT INTO patient(id,user_id,name,mobile,self_note) VALUES (?,?,?,?,?)",patients[i-1],user,"虚构患者"+i,"1990000"+String.format("%04d",i),"课程样例，无真实患者资料");
        }
        for(int i=0;i<200;i++) {
            int bucket=i%10, doctorNo=i%4+1, clinicNo=(doctorNo-1)/2+1, quarter=i/100;
            UUID clinic=catalogId("clinic-"+clinicNo),manager=users.get("manager-"+clinicNo),doctorUser=users.get("doctor-"+doctorNo);
            UUID doctor=db.queryForObject("SELECT id FROM doctor WHERE user_id=?",UUID.class,doctorUser);
            var service=db.queryForMap("SELECT id,name,tooth_required,reference_price FROM service_item WHERE clinic_id=? ORDER BY created_at,id LIMIT 1",clinic);
            var start=OffsetDateTime.parse(quarter==0?"2026-01-01T10:00:00+08:00":"2026-04-01T10:00:00+08:00").plusDays((i%100)/4);
            // One reschedule crosses both clinic and quarter; old and new remain separate bookings.
            if(i==99) start=OffsetDateTime.parse("2026-04-28T10:00:00+08:00");
            int patientIndex=((bucket==9?i-7:i)*7)%50;
            UUID patient=patients[patientIndex],patientUser=users.get("patient-"+(patientIndex+1));
            UUID appointment=id("appointment-"+i),slot=id("slot-"+i);
            String state=switch(bucket){case 0->"PATIENT_CANCELLED";case 1->"CLINIC_CANCELLED";case 2->"RESCHEDULED";case 3->"NO_SHOW";case 4,5->"COMPLETED";case 6->"CHECKED_IN";case 7->"IN_TREATMENT";default->"BOOKED";};
            db.update("INSERT INTO appointment_slot(id,clinic_id,doctor_id,start_at,end_at,status,created_by) VALUES (?,?,?,?,?,'OPEN',?)",slot,clinic,doctor,start,start.plusHours(1),manager);
            db.update("INSERT INTO appointment(id,slot_id,clinic_id,doctor_id,patient_id,service_id,service_name_snapshot,reference_price_snapshot,start_at,end_at,status,rescheduled_from_id,created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",appointment,slot,clinic,doctor,patient,service.get("id"),service.get("name"),service.get("reference_price"),start,start.plusHours(1),state,bucket==9?id("appointment-"+(i-7)):null,start.minusDays(2));
            event(i,"CREATED",null,"BOOKED",start.minusDays(2),patientUser,null);
            if(bucket<=3) event(i,state,"BOOKED",state,bucket==3?start.plusHours(1):start.minusDays(1),bucket==0||bucket==2?patientUser:manager,bucket==0?"SCHEDULE_CONFLICT":bucket==1?"CLINIC_UNAVAILABLE":null);
            if(bucket>=4&&bucket<=7) event(i,"CHECKED_IN","BOOKED","CHECKED_IN",start.minusMinutes(5),manager,null);
            if(bucket==4||bucket==5||bucket==7) {
                UUID encounter=id("encounter-"+i);
                db.update("INSERT INTO encounter(id,appointment_id,clinic_id,patient_id,doctor_id,status,started_at) VALUES (?,?,?,?,?,'IN_PROGRESS',?)",encounter,appointment,clinic,patient,doctor,start);
                event(i,"ENCOUNTER_STARTED","CHECKED_IN","IN_TREATMENT",start,doctorUser,null);
                UUID treatment=id("treatment-"+i),revision=id("treatment-revision-"+i);
                if(bucket!=5) {
                    db.update("INSERT INTO treatment(id,encounter_id,current_revision_id,created_at) VALUES (?,?,?,?)",treatment,encounter,revision,start.plusMinutes(10));
                    db.update("INSERT INTO treatment_revision(id,treatment_id,revision_no,service_id,service_name_snapshot,tooth_required_snapshot,tooth_positions,quantity,performed_at,performer_id,result_note,status,created_by,created_at) VALUES (?,?,1,?,?,?,ARRAY['11'],1,?,?,?,?,?,?)",revision,treatment,service.get("id"),service.get("name"),service.get("tooth_required"),start.plusMinutes(10),doctor,"仅用于演示的实际治疗记录",bucket==7?"DRAFT":"CONFIRMED",doctorUser,start.plusMinutes(11));
                }
                if(bucket!=7) {
                    UUID result=id("encounter-revision-"+i);
                    db.update("INSERT INTO encounter_revision(id,encounter_id,revision_no,result_type,clinical_summary,created_by,created_at) VALUES (?,?,1,?,?,?,?)",result,encounter,bucket==5?"CONSULTATION_ONLY":"TREATMENT","课程虚构就诊，无真实诊断",doctorUser,start.plusMinutes(30));
                    db.update("UPDATE encounter SET status='COMPLETED',completed_at=?,current_revision_id=?,version=2 WHERE id=?",start.plusMinutes(30),result,encounter);
                    event(i,"ENCOUNTER_COMPLETED","IN_TREATMENT","COMPLETED",start.plusMinutes(30),doctorUser,null);
                }
                if(bucket==4) money(i,encounter,clinic,patient,manager,treatment,revision,service.get("name"),start.plusMinutes(40));
            }
            audit.success(users.get("chain-admin"),"DEMO_APPOINTMENT_CREATED","appointment",appointment,clinic,UUID.randomUUID(),List.of("status","startAt"));
        }
    }
    private void event(int i,String type,String from,String to,OffsetDateTime at,UUID actor,String reason) {
        db.update("INSERT INTO appointment_event(id,appointment_id,event_type,from_status,to_status,occurred_at,actor_id,reason_code) VALUES (?,?,?,?,?,?,?,?)",id("event-"+i+"-"+type),id("appointment-"+i),type,from,to,at,actor,reason);
    }
    private void money(int i,UUID encounter,UUID clinic,UUID patient,UUID actor,UUID treatment,UUID revision,Object name,OffsetDateTime at) {
        UUID invoice=id("invoice-"+i),item=id("invoice-item-"+i),receipt=id("receipt-"+i);
        int amount=i%40==4?0:100;
        db.update("INSERT INTO invoice(id,encounter_id,clinic_id,patient_id,document_status,total_amount,confirmed_by,confirmed_at) VALUES (?,?,?,?,'CONFIRMED',?,?,?)",invoice,encounter,clinic,patient,amount,actor,at);
        db.update("INSERT INTO invoice_item(id,invoice_id,treatment_id,treatment_revision_id,service_name_snapshot,unit_price,quantity,amount,price_reason) VALUES (?,?,?,?,?,?,1,?,'固定课程价格样例')",item,invoice,treatment,revision,name,amount,amount);
        db.update("INSERT INTO treatment_charge_claim(treatment_id,invoice_item_id,invoice_id) VALUES (?,?,?)",treatment,item,invoice);
        if(amount==0)return;
        db.update("INSERT INTO receipt(id,invoice_id,clinic_id,amount,method,method_note,occurred_at,actor_id) VALUES (?,?,?,100,'CASH','虚构线下记录',?,?)",receipt,invoice,clinic,at.plusMinutes(1),actor);
        if(i%40==14||i%40==24) db.update("INSERT INTO refund(id,receipt_id,invoice_id,clinic_id,amount,reason,occurred_at,actor_id) VALUES (?,?,?,?,?,'虚构真实退费样例',?,?)",id("refund-"+i),receipt,invoice,clinic,i%40==14?25:100,i<100?OffsetDateTime.parse("2026-04-02T12:00:00+08:00"):at.plusDays(1),actor);
    }
}
