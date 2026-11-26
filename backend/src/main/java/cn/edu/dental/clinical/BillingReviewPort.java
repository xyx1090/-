package cn.edu.dental.clinical;
import java.util.UUID;
/** Invoked after encounter and treatment locks, inside the clinical transaction. */
public interface BillingReviewPort {
 void treatmentChanged(UUID actor,UUID encounter,UUID treatment,String reason,UUID request);
 void resultChanged(UUID actor,UUID encounter,String reason,UUID request);
 String unclaimedSql(String treatmentAlias);
 default String billableSql(String treatmentAlias,UUID replacingInvoice){return unclaimedSql(treatmentAlias);}
}
