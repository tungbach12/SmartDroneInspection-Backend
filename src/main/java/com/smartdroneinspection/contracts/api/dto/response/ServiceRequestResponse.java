package com.smartdroneinspection.contracts.api.dto.response;

import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.DepositRemittanceStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequest.DepositStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequest.ServiceRequestStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ServiceRequestResponse(
    UUID id,
    UUID ownerCustomerId,
    String ownerCustomerName,
    String ownerCustomerAvatarUrl,
    UUID assetId,
    String assetName,
    String assetCode,
    String assetLocationText,
    String description,
    LocalDate requestedFrom,
    LocalDate requestedUntil,
    String timezone,
    LocalTime windowStart,
    LocalTime windowEnd,
    RequestType requestType,
    String recurrenceUnit,
    Integer recurrenceInterval,
    Integer occurrenceCount,
    LocalDate recurrenceEndDate,
    ServiceRequestStatus status,
    UUID acceptedQuoteId,
    Instant acceptedAt,
    UUID acceptedByUserId,
    Map<String, Object> acceptedTermsSnapshot,
    String contractFileName,
    String contractContentType,
    Long contractSizeBytes,
    Instant contractUploadedAt,
    BigDecimal depositRate,
    DepositStatus depositStatus,
    BigDecimal depositAmount,
    String depositMethod,
    Long depositOrderCode,
    String depositReference,
    String depositNote,
    String depositReceiptFileName,
    Instant depositConfirmedAt,
    DepositRemittanceStatus depositRemittanceStatus,
    String depositRemittanceReference,
    String depositRemittanceNote,
    String depositRemittanceFileName,
    Instant depositRemittanceSubmittedAt,
    Instant depositRemittanceReviewedAt,
    String depositRemittanceRejectionReason,
    Instant createdAt,
    ServiceRequestQuoteResponse currentQuote,
    UUID assignedManagerId,
    Instant managerAssignedAt,
    UUID managerAssignedByUserId,
    ServiceManagerContactResponse serviceManager,
    List<ServiceRequestOccurrenceResponse> occurrences,
    List<ServiceRequestMessageResponse> messages,
    UUID sourceInspectionId,
    List<String> inspectionItems,
    boolean canClaim) {

  public static ServiceRequestResponse forAssignmentRegistry(ServiceRequest request) {
    return new ServiceRequestResponse(
        request.getId(),
        null,
        null,
        null,
        request.getAssetId(),
        null,
        null,
        null,
        request.getDescription(),
        request.getRequestedFrom(),
        request.getRequestedUntil(),
        request.getTimezone(),
        request.getWindowStart(),
        request.getWindowEnd(),
        request.getRequestType(),
        request.getRecurrenceUnit(),
        request.getRecurrenceInterval(),
        request.getOccurrenceCount(),
        request.getRecurrenceEndDate(),
        request.getStatus(),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        request.getDepositRate(),
        request.getDepositStatus(),
        request.getDepositAmount(),
        request.getDepositMethod(),
        request.getDepositOrderCode(),
        request.getDepositReference(),
        request.getDepositNote(),
        resolveDepositReceiptFileName(request),
        request.getDepositConfirmedAt(),
        request.getDepositRemittanceStatus(),
        request.getDepositRemittanceReference(),
        request.getDepositRemittanceNote(),
        request.getDepositRemittanceFileName(),
        request.getDepositRemittanceSubmittedAt(),
        request.getDepositRemittanceReviewedAt(),
        request.getDepositRemittanceRejectionReason(),
        request.getCreatedAt(),
        null,
        request.getAssignedManagerId(),
        request.getManagerAssignedAt(),
        request.getManagerAssignedByUserId(),
        null,
        List.of(),
        List.of(),
        request.getSourceInspectionId(),
        List.of(),
        false);
  }

  /** Returns a Customer-safe view with internal finance fields masked on all occurrences. */
  public ServiceRequestResponse forCustomer() {
    List<ServiceRequestOccurrenceResponse> maskedOccurrences =
        occurrences == null
            ? List.of()
            : occurrences.stream().map(ServiceRequestOccurrenceResponse::forCustomer).toList();
    return new ServiceRequestResponse(
        id,
        ownerCustomerId,
        ownerCustomerName,
        ownerCustomerAvatarUrl,
        assetId,
        assetName,
        assetCode,
        assetLocationText,
        description,
        requestedFrom,
        requestedUntil,
        timezone,
        windowStart,
        windowEnd,
        requestType,
        recurrenceUnit,
        recurrenceInterval,
        occurrenceCount,
        recurrenceEndDate,
        status,
        acceptedQuoteId,
        acceptedAt,
        acceptedByUserId,
        acceptedTermsSnapshot,
        contractFileName,
        contractContentType,
        contractSizeBytes,
        contractUploadedAt,
        createdAt,
        currentQuote,
        assignedManagerId,
        managerAssignedAt,
        managerAssignedByUserId,
        serviceManager,
        maskedOccurrences,
        messages,
        sourceInspectionId,
        inspectionItems,
        canClaim);
  }

  public static ServiceRequestResponse from(
      ServiceRequest request,
      String ownerCustomerName,
      ServiceRequestQuoteResponse currentQuote,
      ServiceManagerContactResponse serviceManager,
      List<ServiceRequestOccurrenceResponse> occurrences,
      List<ServiceRequestMessageResponse> messages,
      boolean canClaim) {
    return from(
        request,
        ownerCustomerName,
        null,
        null,
        null,
        null,
        currentQuote,
        serviceManager,
        occurrences,
        messages,
        canClaim);
  }

  public static ServiceRequestResponse from(
      ServiceRequest request,
      String ownerCustomerName,
      String ownerCustomerAvatarUrl,
      String assetName,
      String assetCode,
      String assetLocationText,
      ServiceRequestQuoteResponse currentQuote,
      ServiceManagerContactResponse serviceManager,
      List<ServiceRequestOccurrenceResponse> occurrences,
      List<ServiceRequestMessageResponse> messages,
      boolean canClaim) {
    return new ServiceRequestResponse(
        request.getId(),
        request.getOwnerCustomerId(),
        ownerCustomerName,
        ownerCustomerAvatarUrl,
        request.getAssetId(),
        assetName,
        assetCode,
        assetLocationText,
        request.getDescription(),
        request.getRequestedFrom(),
        request.getRequestedUntil(),
        request.getTimezone(),
        request.getWindowStart(),
        request.getWindowEnd(),
        request.getRequestType(),
        request.getRecurrenceUnit(),
        request.getRecurrenceInterval(),
        request.getOccurrenceCount(),
        request.getRecurrenceEndDate(),
        request.getStatus(),
        request.getAcceptedQuoteId(),
        request.getAcceptedAt(),
        request.getAcceptedByUserId(),
        request.getAcceptedTermsSnapshot(),
        request.getContractFileName(),
        request.getContractContentType(),
        request.getContractSizeBytes(),
        request.getContractUploadedAt(),
        request.getDepositRate(),
        request.getDepositStatus(),
        request.getDepositAmount(),
        request.getDepositMethod(),
        request.getDepositOrderCode(),
        request.getDepositReference(),
        request.getDepositNote(),
        resolveDepositReceiptFileName(request),
        request.getDepositConfirmedAt(),
        request.getDepositRemittanceStatus(),
        request.getDepositRemittanceReference(),
        request.getDepositRemittanceNote(),
        request.getDepositRemittanceFileName(),
        request.getDepositRemittanceSubmittedAt(),
        request.getDepositRemittanceReviewedAt(),
        request.getDepositRemittanceRejectionReason(),
        request.getCreatedAt(),
        currentQuote,
        request.getAssignedManagerId(),
        request.getManagerAssignedAt(),
        request.getManagerAssignedByUserId(),
        serviceManager,
        List.copyOf(occurrences),
        List.copyOf(messages),
        request.getSourceInspectionId(),
        List.copyOf(request.getInspectionItems()),
        canClaim);
  }

  private static String resolveDepositReceiptFileName(ServiceRequest request) {
    if (request == null || !request.isDepositPaid()) {
      return request != null ? request.getDepositReceiptFileName() : null;
    }
    String stored = request.getDepositReceiptFileName();
    if (stored != null && !stored.isBlank()) {
      return stored;
    }
    String prefix =
        request.getId() != null ? request.getId().toString().substring(0, 8) : "deposit";
    return "contract-deposit-receipt-" + prefix + ".pdf";
  }
}
