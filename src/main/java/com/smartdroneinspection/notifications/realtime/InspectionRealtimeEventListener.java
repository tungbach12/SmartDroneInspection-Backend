package com.smartdroneinspection.notifications.realtime;

import com.smartdroneinspection.contracts.events.CustomerReportAcceptedEvent;
import com.smartdroneinspection.contracts.events.InspectorPayoutSettledEvent;
import com.smartdroneinspection.contracts.events.PaymentSettledEvent;
import com.smartdroneinspection.inspections.events.ReportPublishedEvent;
import com.smartdroneinspection.inspections.events.ReportReturnedEvent;
import com.smartdroneinspection.inspections.events.ReportSubmittedEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Bridges committed domain transitions onto the real-time WebSocket hub so Customer and Manager
 * workspaces refresh immediately without polling wait or manual page reloads.
 */
@Component
public class InspectionRealtimeEventListener {

  private final InspectionRealtimeWebSocketHandler hub;

  public InspectionRealtimeEventListener(InspectionRealtimeWebSocketHandler hub) {
    this.hub = hub;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onCustomerReportAccepted(CustomerReportAcceptedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.paymentDueAt() != null) {
      details.put("paymentDueAt", event.paymentDueAt().toString());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_ACCEPTED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onPaymentSettled(PaymentSettledEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.paymentMethod() != null) {
      details.put("paymentMethod", event.paymentMethod());
    }
    if (event.paymentReference() != null) {
      details.put("paymentReference", event.paymentReference());
    }
    if (event.amount() != null) {
      details.put("amount", event.amount());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "PAYMENT_SETTLED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onInspectorPayoutSettled(InspectorPayoutSettledEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    Map<String, Object> details = new LinkedHashMap<>();
    if (event.payoutMethod() != null) {
      details.put("payoutMethod", event.payoutMethod());
    }
    if (event.payoutReference() != null) {
      details.put("payoutReference", event.payoutReference());
    }
    if (event.netPayoutAmount() != null) {
      details.put("netPayoutAmount", event.netPayoutAmount());
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "PAYOUT_SETTLED", details);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportPublished(ReportPublishedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_PUBLISHED", Map.of());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportSubmitted(ReportSubmittedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_SUBMITTED", Map.of());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onReportReturned(ReportReturnedEvent event) {
    if (event == null || event.inspectionId() == null) {
      return;
    }
    hub.broadcastInspectionUpdate(event.inspectionId(), "REPORT_RETURNED", Map.of());
  }
}
