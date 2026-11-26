package cn.edu.dental.billing;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;
public final class BillingModels {
 private BillingModels(){}
 public record InvoiceItemInput(
  @JsonProperty(required=true) @NotNull String treatmentRevisionId,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String unitPrice,
  @JsonProperty(required=true) @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String priceReason){}
 public record InvoiceCreate(
  @JsonProperty(required=true) @NotNull String encounterId,
  @JsonProperty(required=true) @NotNull @Size(min=1) List<@NotNull @Valid InvoiceItemInput> items){}
 public record InvoiceReplace(
  @JsonProperty(required=true) @NotNull @Size(min=1) List<@NotNull @Valid InvoiceItemInput> items,
  @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record ReceiptRequest(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String amount,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="CASH|BANK_TRANSFER|OTHER_OFFLINE") String method,
  @JsonProperty(required=true) @NotNull @Size(max=200) String methodNote,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedInvoiceVersion){}
 public record RefundRequest(
  @JsonProperty(required=true) @NotNull String receiptId,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String amount,
  @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedInvoiceVersion){}
 public record InvoiceReview(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="KEEP_EXISTING") String decision,
  @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 public record InvoiceVoid(
  @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
 @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
 public record FinancialReplacement(
  @JsonProperty(required=true) @NotNull @Size(min=1,max=40) String localId,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="RECEIPT|REFUND") String type,
  @JsonProperty(required=true) @NotNull String invoiceId,
  @JsonProperty(required=true) @NotNull @Pattern(regexp="^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$") String amount,
  @JsonProperty(required=true) @NotNull OffsetDateTime occurredAt,
  @Pattern(regexp="CASH|BANK_TRANSFER|OTHER_OFFLINE") String method,
  @Size(max=200) String methodNote,
  @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String refundReason,
   String receiptId,
  @Size(min=1,max=40) String receiptReplacementLocalId){}
 public record FinancialChange(
  @JsonProperty(required=true) @NotNull @Pattern(regexp="RECEIPT|REFUND") String type,
  @JsonProperty(required=true) @NotNull String originalId,
  @JsonProperty(required=true) @Valid FinancialReplacement replacement){}
 public record FinancialCorrectionRequest(
  @JsonProperty(required=true) @NotNull @Size(min=1,max=500) @Pattern(regexp=".*\\S.*") String reason,
  @JsonProperty(required=true) @NotNull @Size(min=1) List<@NotNull @Valid InvoiceVersion> invoiceVersions,
  @JsonProperty(required=true) @NotNull @Size(min=1) List<@NotNull @Valid FinancialChange> changes){}
 public record InvoiceVersion(
  @JsonProperty(required=true) @NotNull String invoiceId,
  @JsonProperty(required=true) @NotNull @Min(1) Long expectedVersion){}
}
