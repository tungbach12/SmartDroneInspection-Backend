package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.enums.AssetStatus;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.contracts.api.dto.request.AcceptServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.AssignOccurrenceRequest;
import com.smartdroneinspection.contracts.api.dto.request.CompleteOccurrenceRefundRequest;
import com.smartdroneinspection.contracts.api.dto.request.ConfirmOccurrencePaymentRequest;
import com.smartdroneinspection.contracts.api.dto.request.CreateServiceRequest;
import com.smartdroneinspection.contracts.api.dto.request.IssueServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.RecordOccurrencePayoutRequest;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestResponse;
import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import com.smartdroneinspection.contracts.domain.ServiceRefund;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequest.ServiceRequestStatus;
import com.smartdroneinspection.contracts.domain.ServiceRequestMessage;
import com.smartdroneinspection.contracts.domain.ServiceRequestMessageAttachment;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.events.PaymentSettledEvent;
import com.smartdroneinspection.contracts.events.ServiceRequestCreatedEvent;
import com.smartdroneinspection.contracts.gateway.SepayGateway;
import com.smartdroneinspection.contracts.gateway.VnPayGateway;
import com.smartdroneinspection.contracts.repository.ServiceRequestMessageAttachmentRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestMessageRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.inspections.spi.InspectionReportAccess;
import com.smartdroneinspection.inspections.spi.Mf2InspectionAssignment;
import com.smartdroneinspection.shared.DemoClock;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

class ContractWorkflowServiceTest {

  private ServiceRequestRepository requests;
  private ServiceRequestMessageRepository messages;
  private ServiceRequestMessageAttachmentRepository messageAttachments;
  private ServiceRequestQuoteRepository quotes;
  private ServiceRequestOccurrenceRepository occurrences;
  private AssetRepository assets;
  private UserAccess users;
  private Mf2ActorPolicy actorPolicy;
  private PartnerRegistryService partners;
  private Mf2InspectionAssignment assignment;
  private EvidenceObjectStore objectStore;
  private InspectionFinanceSettingsService financeSettingsService;
  private InspectionReportAccess reportAccess;
  private SepayGateway sepayGateway;
  private VnPayGateway vnPayGateway;
  private ApplicationEventPublisher events;
  private ContractWorkflowService service;

  private final UUID customerId = UUID.randomUUID();
  private final UUID managerId = UUID.randomUUID();
  private final UUID orgId = customerId;
  private final UUID assetId = UUID.randomUUID();
  private final UUID inspectorId = UUID.randomUUID();
  private final UUID droneId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    requests = mock(ServiceRequestRepository.class);
    messages = mock(ServiceRequestMessageRepository.class);
    messageAttachments = mock(ServiceRequestMessageAttachmentRepository.class);
    quotes = mock(ServiceRequestQuoteRepository.class);
    occurrences = mock(ServiceRequestOccurrenceRepository.class);
    assets = mock(AssetRepository.class);
    users = mock(UserAccess.class);
    actorPolicy = new Mf2ActorPolicy();
    partners = mock(PartnerRegistryService.class);
    assignment = mock(Mf2InspectionAssignment.class);
    objectStore = mock(EvidenceObjectStore.class);
    financeSettingsService = mock(InspectionFinanceSettingsService.class);
    reportAccess = mock(InspectionReportAccess.class);
    sepayGateway = mock(SepayGateway.class);
    vnPayGateway = mock(VnPayGateway.class);
    events = mock(ApplicationEventPublisher.class);

    service =
        new ContractWorkflowService(
            requests,
            messages,
            quotes,
            occurrences,
            assets,
            users,
            actorPolicy,
            partners,
            assignment,
            Optional.of(objectStore),
            financeSettingsService,
            Optional.of(reportAccess),
            sepayGateway,
            vnPayGateway,
            null,
            events);
    ReflectionTestUtils.setField(service, "messageAttachments", Optional.of(messageAttachments));
    when(financeSettingsService.getCurrentDepositRate())
        .thenReturn(InspectionFinanceSettings.DEFAULT_DEPOSIT_RATE);

    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Customer")));
    when(users.findActiveUser(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), null, "Manager")));
    when(users.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId,
                    Set.of(Roles.INSPECTOR),
                    "Inspector",
                    "inspector@example.test",
                    "LIC-TEST-001",
                    "CLASS_A",
                    Instant.parse("2030-01-01T00:00:00Z"),
                    "licenses/test.pdf",
                    null)));
    when(users.findUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "Customer", "customer@example.test")));
    when(users.findUser(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    managerId, Set.of(Roles.MANAGER), "Manager", "manager@example.test")));
    when(users.findUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId, Set.of(Roles.INSPECTOR), "Inspector", "inspector@example.test")));
    when(users.findInspectorPayoutBankDetails(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.PayoutBankDetails(
                    "Vietcombank", "0123456789", "PHAM VAN BAY", "CN Sai Gon")));
    Asset quoteAsset = mock(Asset.class);
    when(quoteAsset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(quoteAsset.getId()).thenReturn(assetId);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(quoteAsset));
    Drone lockedDrone = mock(Drone.class);
    when(lockedDrone.getId()).thenReturn(droneId);
    when(lockedDrone.getInspectorOwnerId()).thenReturn(inspectorId);
    when(lockedDrone.getSerialNumber()).thenReturn("SDI-TEST-001");
    when(lockedDrone.getModel()).thenReturn("Test Drone");
    when(lockedDrone.isEligibleForAssignment()).thenReturn(true);
    when(lockedDrone.isEligibleForAssignment(any())).thenReturn(true);
    when(lockedDrone.getRegistrationExpiresAt()).thenReturn(Instant.parse("2030-01-01T00:00:00Z"));
    when(lockedDrone.getRegistrationNumber()).thenReturn("REG-TEST-001");
    when(lockedDrone.getRegistrationFileKey()).thenReturn("registrations/test.pdf");
    when(lockedDrone.getFeatures()).thenReturn(List.of());
    when(lockedDrone.resolveMtowKg()).thenReturn(1.0);
    when(lockedDrone.hasKnownMtow()).thenReturn(true);
    when(lockedDrone.requiresClassBLicense()).thenReturn(false);
    when(lockedDrone.requiresClassBForSafety()).thenReturn(false);
    when(partners.lockEligibleDrone(eq(droneId), eq(inspectorId), any(Instant.class)))
        .thenReturn(lockedDrone);
    when(partners.evaluateCandidate(
            eq(managerId),
            eq(inspectorId),
            eq(droneId),
            any(Instant.class),
            any(Instant.class),
            any(Asset.class),
            any(),
            any(boolean.class),
            any(boolean.class)))
        .thenReturn(
            new PartnerCandidateEvaluation.Result(
                inspectorId,
                droneId,
                "Inspector",
                null,
                "SDI-TEST-001",
                "Test Drone",
                false,
                List.of(),
                PartnerCandidateEvaluation.Status.PASS,
                PartnerCandidateEvaluation.Status.MATCH,
                null,
                null,
                null,
                List.of(),
                List.of(),
                "Advisory"));
    when(partners.isEligibleInspector(eq(inspectorId), any(Instant.class))).thenReturn(true);
    when(partners.isEligibleDrone(droneId, inspectorId)).thenReturn(true);
    when(partners.isEligibleInspectorForAllDates(eq(inspectorId), any())).thenReturn(true);
    when(partners.isEligibleDroneForAllDates(eq(droneId), eq(inspectorId), any())).thenReturn(true);
    when(quotes.findWithLockByRequestId(any())).thenReturn(Optional.empty());
  }

  @Test
  void rejectsMockPaymentsByDefaultWithoutAccessingPaymentState() {
    assertThatThrownBy(() -> service.mockConfirmDepositSepayPayment(customerId, UUID.randomUUID()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            failure -> assertThat(failure.status()).isEqualTo(HttpStatus.FORBIDDEN));
    assertThatThrownBy(() -> service.mockConfirmSepayPayment(customerId, UUID.randomUUID()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            failure -> assertThat(failure.status()).isEqualTo(HttpStatus.FORBIDDEN));
    verifyNoInteractions(requests, occurrences, events);
  }

  private ServiceRequestOccurrence overdueBalance(int days) {
    var debt = mock(ServiceRequestOccurrence.class);
    when(debt.isPaymentOverdue(any(Instant.class))).thenReturn(true);
    when(debt.getRemainingBalanceDue()).thenReturn(BigDecimal.TEN);
    var today = DemoClock.now().atZone(PaymentDueExpiryService.VN);
    when(debt.getPaymentDueAt()).thenReturn(today.minusDays(days).toInstant());
    return debt;
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(ints = {12, 30, 45})
  void restrictionAppliesEvenWhenAdminDeletesEveryReminder(int threshold) {
    var policies = mock(PaymentPolicyService.class);
    when(policies.current()).thenReturn(new PaymentPolicy(0, 10, threshold, List.of()));
    service.setPaymentPolicies(policies);
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20),
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);

    var recent = overdueBalance(threshold - 1);
    var older = overdueBalance(threshold);
    when(occurrences.findPendingOrDueByCustomer(orgId))
        .thenReturn(List.of(recent, older))
        .thenReturn(List.of(recent));
    assertThatThrownBy(() -> service.create(customerId, input))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("CUSTOMER_BALANCE_OVERDUE"));

    var response = service.create(customerId, input);

    ArgumentCaptor<ServiceRequest> captor = ArgumentCaptor.forClass(ServiceRequest.class);
    verify(requests).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getWindowStart()).isEqualTo(LocalTime.of(8, 0));
    assertThat(captor.getValue().getWindowEnd()).isEqualTo(LocalTime.of(17, 0));
    assertThat(response.description()).contains("Bridge 1", "Inspection");

    ArgumentCaptor<ServiceRequestCreatedEvent> eventCaptor =
        ArgumentCaptor.forClass(ServiceRequestCreatedEvent.class);
    verify(events).publishEvent(eventCaptor.capture());
    assertThat(eventCaptor.getValue().requestId()).isEqualTo(response.id());
    assertThat(eventCaptor.getValue().description()).isEqualTo(response.description());
    assertThat(eventCaptor.getValue().requestedFrom()).isEqualTo(response.requestedFrom());
  }

  @Test
  void rejectsOneTimeRequestLessThanTwentyDaysAhead() {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(19),
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.create(customerId, input))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("at least 20 days");
    verify(requests, never()).saveAndFlush(any(ServiceRequest.class));
  }

  @Test
  void honorsAdminConfiguredServiceRequestLeadDaysPolicy() {
    com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort policy =
        mock(com.smartdroneinspection.shared.api.PlatformOperationsPolicyPort.class);
    when(policy.getServiceRequestLeadDays()).thenReturn(7);
    service.setOperationsSettings(Optional.of(policy));

    assertThat(service.getSchedulingPolicy(customerId).minimumLeadDays()).isEqualTo(7);

    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    CreateServiceRequest tooSoon =
        new CreateServiceRequest(
            assetId,
            null,
            today.plusDays(6),
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> service.create(customerId, tooSoon))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("at least 7 days");

    CreateServiceRequest allowed =
        new CreateServiceRequest(
            assetId,
            null,
            today.plusDays(7),
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);
    var response = service.create(customerId, allowed);
    assertThat(response.requestedFrom()).isEqualTo(today.plusDays(7));
  }

  @Test
  void recurringCountRequestDerivesEndDateFromMonthInterval() {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            start,
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.RECURRING,
            "MONTH",
            6,
            4,
            null);

    var response = service.create(customerId, input);

    ArgumentCaptor<ServiceRequest> captor = ArgumentCaptor.forClass(ServiceRequest.class);
    verify(requests).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getRequestedUntil()).isEqualTo(start.plusMonths(18));
    assertThat(response.description()).isEqualTo("Bridge 1 · Every 6-month inspection");
  }

  @Test
  void rejectsEndDateRecurrenceThatContainsOnlyOneMonthlyOccurrence() {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            start,
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.RECURRING,
            "MONTH",
            6,
            null,
            start.plusMonths(5));

    assertThatThrownBy(() -> service.create(customerId, input))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("between 2 and 100");
    verify(requests, never()).saveAndFlush(any(ServiceRequest.class));
  }

  @Test
  void quotePreparationNoLongerRequiresAPartnerPair() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());
    when(quotes.saveAndFlush(any(ServiceRequestQuote.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.saveQuote(
        managerId,
        requestId,
        quote(Instant.parse("2027-02-01T09:00:00Z"), Instant.parse("2027-02-01T11:00:00Z")));

    ArgumentCaptor<ServiceRequestQuote> captor = ArgumentCaptor.forClass(ServiceRequestQuote.class);
    verify(quotes).saveAndFlush(captor.capture());
    ServiceRequestQuote saved = captor.getValue();
    assertThat(saved.getInspectorId()).isNull();
    assertThat(saved.getDroneId()).isNull();
    assertThat(request.getStatus()).isEqualTo(ServiceRequestStatus.QUOTED);
    assertThat(request.getAcceptedTermsSnapshot()).isNull();
    // Partner suitability is decided at dispatch, not while preparing commercial terms.
    verify(partners, never()).isEligibleInspectorForAllDates(any(), any());
    verify(partners, never()).isEligibleDroneForAllDates(any(), any(), any());
  }

  @Test
  void acceptedTermsSnapshotExcludesThePartnerPair() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote currentQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(currentQuote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(currentQuote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());

    service.acceptQuote(
        customerId, requestId, new AcceptServiceQuoteRequest(currentQuote.getRowVersion()));

    Map<String, Object> snapshot = request.getAcceptedTermsSnapshot();
    assertThat(snapshot).containsKeys("quoteId", "pricePerOccurrenceVnd", "acceptedByUserId");
    assertThat(snapshot).doesNotContainKeys("inspectorId", "droneId");
  }

  @Test
  void oneTimeQuoteMayMoveTheInspectionLaterAndMaterializesTheAcceptedDate() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote laterQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-10T09:00:00Z"),
            Instant.parse("2027-02-10T10:00:00Z"));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(laterQuote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(laterQuote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.acceptQuote(
        customerId, requestId, new AcceptServiceQuoteRequest(laterQuote.getRowVersion()));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences).save(captor.capture());
    assertThat(captor.getValue().getPlannedStartAt())
        .isEqualTo(Instant.parse("2027-02-10T09:00:00Z"));
    assertThat(captor.getValue().getPlannedEndAt())
        .isEqualTo(Instant.parse("2027-02-10T10:00:00Z"));
  }

  @Test
  void rejectsMovingTheFirstInspectionEarlierThanTheCustomerRequestedDate() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 10), LocalDate.of(2027, 2, 10));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.saveQuote(
                    managerId,
                    requestId,
                    quote(
                        Instant.parse("2027-02-09T09:00:00Z"),
                        Instant.parse("2027-02-09T10:00:00Z"))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot be earlier");
    verify(quotes, never()).saveAndFlush(any(ServiceRequestQuote.class));
  }

  @Test
  void rejectsCancellingAcceptedRequestBeforeContractIsSigned() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request = mock(ServiceRequest.class);
    when(request.getAssignedManagerId()).thenReturn(managerId);
    when(request.getStatus()).thenReturn(ServiceRequest.ServiceRequestStatus.ACCEPTED);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));

    assertThatThrownBy(() -> service.cancelRequest(managerId, requestId, "Permit unavailable"))
        .isInstanceOfSatisfying(
            BusinessException.class, error -> assertThat(error.code()).isEqualTo("INVALID_STATE"));
    assertThatThrownBy(
            () ->
                service.cancelOccurrence(managerId, requestId, occurrenceId, "Permit unavailable"))
        .isInstanceOfSatisfying(
            BusinessException.class, error -> assertThat(error.code()).isEqualTo("INVALID_STATE"));
    verify(occurrences, never()).saveAndFlush(any(ServiceRequestOccurrence.class));
    verify(messages, never()).saveAndFlush(any(ServiceRequestMessage.class));
  }

  @Test
  void rejectsEndDateRecurringQuoteThatLeavesFewerThanTwoOccurrences() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            LocalDate.of(2027, 2, 1),
            LocalDate.of(2027, 3, 1),
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            1,
            null,
            LocalDate.of(2027, 3, 1));
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.saveQuote(
                    managerId,
                    requestId,
                    quote(
                        Instant.parse("2027-03-01T09:00:00Z"),
                        Instant.parse("2027-03-01T10:00:00Z"))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("at least two");
    verify(quotes, never()).saveAndFlush(any(ServiceRequestQuote.class));
  }

  @Test
  void rejectsOccurrenceAssignmentIfPilotLicenseExpiresBeforeScheduledWindow() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    LocalDate requestedFrom = LocalDate.of(2026, 12, 4);
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            requestedFrom,
            LocalDate.of(2028, 6, 4),
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            6,
            4,
            null);
    request.markQuoted();
    request.claimByManager(managerId, Instant.now());
    setRequestId(request, requestId);
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2026-12-04T01:00:00Z"),
            Instant.parse("2026-12-04T03:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2026-12-04T01:00:00Z"),
            Instant.parse("2026-12-04T03:00:00Z"));
    occurrence.confirmDeposit("DEP-REC-1", "SEPAY", Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(partners.lockEligibleInspector(eq(inspectorId), any(Instant.class)))
        .thenThrow(
            new BusinessException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARTNER_INSPECTOR",
                "Partner inspector is not eligible or pilot license expires before the scheduled mission"));

    assertThatThrownBy(
            () ->
                service.assignOccurrence(
                    managerId,
                    requestId,
                    occurrenceId,
                    new AssignOccurrenceRequest(
                        Instant.parse("2026-12-04T01:00:00Z"),
                        Instant.parse("2026-12-04T03:00:00Z"),
                        inspectorId,
                        droneId)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("pilot license expires");
    verify(assignment, never()).assign(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void managerCreatesSingleQuoteForOpenRequest() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(any())).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(any())).thenReturn(List.of());

    IssueServiceQuoteRequest quoteInput =
        quote(Instant.parse("2027-02-01T09:00:00Z"), Instant.parse("2027-02-01T11:00:00Z"));

    service.saveQuote(managerId, requestId, quoteInput);

    ArgumentCaptor<ServiceRequestQuote> captor = ArgumentCaptor.forClass(ServiceRequestQuote.class);
    verify(quotes).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getRequestId()).isEqualTo(requestId);
    assertThat(captor.getValue().getPricePerOccurrenceVnd()).isEqualByComparingTo("150.00");
  }

  @Test
  void allowsRecurringQuoteToMoveTheFirstDateLaterThanTheCustomerRequestedDate() {
    UUID requestId = UUID.randomUUID();
    LocalDate requestedFrom = LocalDate.of(2027, 2, 1);
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            requestedFrom,
            requestedFrom.plusMonths(1),
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            1,
            2,
            null);
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());
    when(quotes.saveAndFlush(any(ServiceRequestQuote.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.saveQuote(
        managerId,
        requestId,
        quote(Instant.parse("2027-02-02T09:00:00Z"), Instant.parse("2027-02-02T10:00:00Z")));

    ArgumentCaptor<ServiceRequestQuote> captor = ArgumentCaptor.forClass(ServiceRequestQuote.class);
    verify(quotes).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getFirstOccurrenceStartAt())
        .isEqualTo(Instant.parse("2027-02-02T09:00:00Z"));
    assertThat(request.getStatus()).isEqualTo(ServiceRequestStatus.QUOTED);
  }

  @Test
  void customerCannotAcceptWhenQuoteChangedSinceItWasViewed() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = request(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    ServiceRequestQuote currentQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(currentQuote, "rowVersion", 3L);
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(currentQuote));
    when(partners.isEligibleInspectorForAllDates(eq(inspectorId), any())).thenReturn(true);
    when(partners.isEligibleDroneForAllDates(eq(droneId), eq(inspectorId), any())).thenReturn(true);

    assertThatThrownBy(
            () -> service.acceptQuote(customerId, requestId, new AcceptServiceQuoteRequest(2L)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("The quote changed");
  }

  @Test
  void customerFinanceHistoryUsesOnlyTheirPaidOccurrences() {
    var pageable = org.springframework.data.domain.PageRequest.of(0, 20);
    var page =
        new org.springframework.data.domain.PageImpl<ServiceRequestOccurrence>(
            List.of(), pageable, 0);
    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Customer")));
    when(occurrences.pagePaidByCustomer(customerId, pageable)).thenReturn(page);

    var result = service.customerFinanceHistory(customerId, 0, 20);

    assertThat(result.content()).isEmpty();
    verify(occurrences).pagePaidByCustomer(customerId, pageable);
    verify(occurrences, never()).pagePaidByInspector(any(), any());
  }

  @Test
  void outstandingInvoiceDateFilterUsesItsDeadlineInVietnam() {
    var pending =
        new ServiceRequestOccurrence(
            UUID.randomUUID(), 1, Instant.now(), Instant.now().plusSeconds(3600));
    pending.snapshotFinance(new BigDecimal("11000000"), null);
    pending.acceptReport();
    ReflectionTestUtils.setField(
        pending.getPayment(), "paymentDueAt", Instant.parse("2026-12-09T18:30:00Z"));
    when(occurrences.findPendingOrDueByCustomer(orgId)).thenReturn(List.of(pending));
    when(occurrences.pagePaidByCustomer(orgId, org.springframework.data.domain.Pageable.unpaged()))
        .thenReturn(org.springframework.data.domain.Page.empty());

    var localDueDate = LocalDate.of(2026, 12, 10);
    assertThat(
            service
                .customerFinanceHistory(
                    customerId, 0, 20, null, null, null, null, localDueDate, localDueDate)
                .pendingItems())
        .hasSize(1);
    assertThat(
            service
                .customerFinanceHistory(
                    customerId, 0, 20, null, null, null, null, null, localDueDate.minusDays(1))
                .pendingItems())
        .isEmpty();
  }

  @Test
  void inspectorFinanceHistoryUsesOnlyTheirRecordedPayouts() {
    var pageable = org.springframework.data.domain.PageRequest.of(0, 20);
    var page =
        new org.springframework.data.domain.PageImpl<ServiceRequestOccurrence>(
            List.of(), pageable, 0);
    when(users.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId, Set.of(Roles.INSPECTOR), "INSPECTOR", "Inspector")));
    when(occurrences.pagePaidByInspector(inspectorId, pageable)).thenReturn(page);

    var result = service.inspectorFinanceHistory(inspectorId, 0, 20);

    assertThat(result.content()).isEmpty();
    verify(occurrences).pagePaidByInspector(inspectorId, pageable);
    verify(occurrences, never()).pagePaidByCustomer(any(), any());
  }

  @Test
  void customerCannotLoadPaidHistoryOutsideTheirScope() {
    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Customer")));
    UUID occurrenceId = UUID.randomUUID();
    when(occurrences.findPaidByCustomer(customerId, occurrenceId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.customerFinanceHistoryDetail(customerId, occurrenceId))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void inspectorCannotLoadPayoutHistoryOutsideTheirScope() {
    when(users.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId, Set.of(Roles.INSPECTOR), "INSPECTOR", "Inspector")));
    UUID occurrenceId = UUID.randomUUID();
    when(occurrences.findPaidByInspector(inspectorId, occurrenceId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.inspectorFinanceHistoryDetail(inspectorId, occurrenceId))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void financeHistoryRejectsInvalidPageSize() {
    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Customer")));
    assertThatThrownBy(() -> service.customerFinanceHistory(customerId, 0, 101))
        .isInstanceOf(BusinessException.class);
    verifyNoInteractions(occurrences);
  }

  @Test
  void customerCannotCreateDuplicateActiveRequestForSameAsset() {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    when(requests.existsActiveRequestForAsset(orgId, assetId, true, null)).thenReturn(true);

    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25),
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);

    assertThatThrownBy(() -> service.create(customerId, input))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("already has an active service request");
    verify(requests, never()).saveAndFlush(any(ServiceRequest.class));
  }

  @Test
  void managerFinanceHistoryAggregatesInflowCommissionAndRejectsNonManager() {
    UUID requestId = UUID.randomUUID();
    ServiceRequestOccurrence paidOccurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    paidOccurrence.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    paidOccurrence.snapshotFinance(new BigDecimal("11000000.00"), new BigDecimal("15.00"));
    paidOccurrence.acceptReport(UUID.randomUUID(), customerId);
    paidOccurrence.confirmOnlinePayment("PAY-200", new BigDecimal("11000000.00"), "SEPAY");

    var pageable = org.springframework.data.domain.PageRequest.of(0, 20);
    var page =
        new org.springframework.data.domain.PageImpl<ServiceRequestOccurrence>(
            List.of(paidOccurrence), pageable, 1);
    when(occurrences.findAllCollectedOrDisbursedForManager()).thenReturn(List.of(paidOccurrence));
    when(requests.findById(requestId))
        .thenReturn(
            Optional.of(
                requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1))));
    when(users.findActiveUser(orgId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    orgId,
                    Set.of(Roles.CUSTOMER),
                    "Customer Demo",
                    "customer@example.test",
                    null,
                    null,
                    null,
                    null,
                    "https://cdn.test/customer.png")));

    var result = service.managerFinanceHistory(managerId, 0, 20);

    assertThat(result.summary().transactionCount()).isEqualTo(1);
    assertThat(result.summary().netPlatformInflow()).isEqualByComparingTo("11000000.00");
    assertThat(result.summary().totalCommissionEarned()).isEqualByComparingTo("1650000.00");
    assertThat(result.content()).hasSize(1);
    assertThat(result.content().getFirst().customerName()).isEqualTo("Customer Demo");
    assertThat(result.customerAvatarUrls())
        .containsExactlyEntriesOf(Map.of(orgId, "https://cdn.test/customer.png"));
    assertThat(result.content().getFirst().netCommissionAmount())
        .isEqualByComparingTo("1650000.00");

    assertThatThrownBy(() -> service.managerFinanceHistory(customerId, 0, 20))
        .isInstanceOf(BusinessException.class);

    ServiceRequestOccurrence unpaidEligibleOccurrence =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-02-02T09:00:00Z"),
            Instant.parse("2027-02-02T10:00:00Z"));
    unpaidEligibleOccurrence.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    unpaidEligibleOccurrence.snapshotFinance(
        new BigDecimal("11000000.00"), new BigDecimal("15.00"));
    unpaidEligibleOccurrence.markPayoutEligible();

    when(occurrences.findAllPayoutTrackableForManager())
        .thenReturn(List.of(paidOccurrence, unpaidEligibleOccurrence));

    var payoutScopeResult = service.managerFinanceHistory(managerId, 0, 20, "PAYOUTS");
    assertThat(payoutScopeResult.summary().transactionCount()).isEqualTo(1);
    assertThat(payoutScopeResult.summary().totalCustomerPaid()).isEqualByComparingTo("11000000.00");
    assertThat(payoutScopeResult.summary().pendingInspectorPayout())
        .isEqualByComparingTo("18700000.00");
    assertThat(payoutScopeResult.content()).hasSize(2);
    assertThat(payoutScopeResult.customerAvatarUrls()).isEmpty();
    assertThat(payoutScopeResult.content().get(1).paymentStatus()).isEqualTo("PENDING");
    assertThat(payoutScopeResult.content().get(1).payoutStatus()).isEqualTo("ELIGIBLE");
  }

  @Test
  void managerFinanceHistoryCombinesUpfrontDepositsAndRemainingSettlementsWithoutDoubleCounting() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest recurring =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 11, 1));
    ReflectionTestUtils.setField(recurring, "requestType", RequestType.RECURRING);
    ReflectionTestUtils.setField(recurring, "occurrenceCount", 10);
    recurring.markQuoted();
    ServiceRequestQuote quote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"),
            new BigDecimal("10000000"),
            managerId);
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());
    recurring.acceptQuote(quote, customerId);
    recurring.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    recurring.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("100000000"));
    recurring.confirmOnlineDeposit("SEPAY-DEP-30M", new BigDecimal("30000000.00"), "SEPAY");

    ServiceRequestOccurrence settledOcc1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"));
    settledOcc1.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    settledOcc1.snapshotFinance(new BigDecimal("10000000.00"), new BigDecimal("15.00"));
    settledOcc1.allocateDeposit(new BigDecimal("3000000.00"));
    settledOcc1.acceptReport(UUID.randomUUID(), customerId);
    settledOcc1.confirmOnlinePayment("VNP-BAL-7M", new BigDecimal("7000000.00"), "VNPAY");

    var pageable = org.springframework.data.domain.PageRequest.of(0, 20);
    when(occurrences.findAllCollectedOrDisbursedForManager()).thenReturn(List.of(settledOcc1));
    when(requests.findById(requestId)).thenReturn(Optional.of(recurring));
    when(requests.findByDepositStatusOrderByDepositConfirmedAtDesc(
            ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(recurring));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());

    var history = service.managerFinanceHistory(managerId, 0, 20);

    assertThat(history.summary().transactionCount()).isEqualTo(2);
    assertThat(history.summary().totalDepositCollected()).isEqualByComparingTo("30000000.00");
    assertThat(history.summary().totalSettlementCollected()).isEqualByComparingTo("7000000.00");
    assertThat(history.summary().totalCustomerPaid()).isEqualByComparingTo("37000000.00");
    assertThat(history.summary().netPlatformInflow()).isEqualByComparingTo("37000000.00");
    assertThat(history.summary().totalCommissionEarned()).isEqualByComparingTo("1500000.00");
    assertThat(history.summary().totalInspectorNetPayout()).isEqualByComparingTo("8500000.00");

    assertThat(history.contractDeposits()).hasSize(1);
    assertThat(history.contractDeposits().getFirst().amount()).isEqualByComparingTo("30000000.00");
    assertThat(history.contractDeposits().getFirst().contractTotalAmount())
        .isEqualByComparingTo("100000000");
    assertThat(history.contractDeposits().getFirst().occurrenceCount()).isEqualTo(10);

    assertThat(history.content()).hasSize(1);
    assertThat(history.content().getFirst().totalContractValue())
        .isEqualByComparingTo("10000000.00");
    assertThat(history.content().getFirst().depositAllocatedAmount())
        .isEqualByComparingTo("3000000.00");
    assertThat(history.content().getFirst().settlementPaidAmount())
        .isEqualByComparingTo("7000000.00");
    assertThat(history.content().getFirst().netPlatformInflow()).isEqualByComparingTo("7000000.00");
  }

  @Test
  void onlyAdminsCanReadThePlatformInvoiceList() {
    assertThatThrownBy(() -> service.adminInvoices(customerId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.adminInvoices(managerId))
        .isInstanceOf(BusinessException.class);
    verifyNoInteractions(occurrences);

    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Platform Admin")));
    assertThat(service.adminInvoices(adminId)).isEmpty();
    verify(occurrences).findAdminInvoices();
  }

  @Test
  void managerFinanceHistoryDetailReturnsManagerBreakdown() {
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequestOccurrence paidOccurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(),
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(paidOccurrence, "id", occurrenceId);
    paidOccurrence.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    paidOccurrence.snapshotFinance(new BigDecimal("11000000.00"), new BigDecimal("15.00"));
    paidOccurrence.acceptReport(UUID.randomUUID(), customerId);
    paidOccurrence.confirmOnlinePayment("PAY-201", new BigDecimal("11000000.00"), "VNPAY");
    ReflectionTestUtils.setField(
        service,
        "receivables",
        Optional.of(
            mock(
                com.smartdroneinspection.contracts.repository.InspectorReceivableRepository
                    .class)));
    when(occurrences.findFinanceHistoryByIdForManager(occurrenceId))
        .thenReturn(Optional.of(paidOccurrence));

    when(requests.findById(paidOccurrence.getRequestId()))
        .thenReturn(
            Optional.of(
                requestWithId(paidOccurrence.getRequestId(), LocalDate.now(), LocalDate.now())));
    var detail = service.managerFinanceHistoryDetail(managerId, occurrenceId);

    assertThat(detail.totalPrice()).isEqualByComparingTo("11000000.00");
    assertThat(detail.commissionAmount()).isEqualByComparingTo("1650000.00");
  }

  @Test
  void customerAndManagerCanViewOnlyTheirRequestScopes() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest customerRequest =
        assignedRequestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(customerRequest));
    when(requests.findById(requestId)).thenReturn(Optional.of(customerRequest));
    when(quotes.findByRequestId(any())).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(any())).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(any())).thenReturn(List.of());
    when(users.findActiveServiceManager(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ServiceManagerContact(
                    managerId,
                    "Service Manager",
                    "manager@example.test",
                    "+84 901 234 567",
                    "https://cdn.test/manager.png")));
    ServiceRequestQuote customerQuote =
        quoteEntity(requestId, Instant.now(), Instant.now().plusSeconds(3600));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(customerQuote));
    when(users.findActiveServiceManager(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ServiceManagerContact(
                    managerId,
                    "Service Manager",
                    "manager@example.test",
                    "+84 901 234 567",
                    "https://cdn.test/manager.png")));
    var customerResponse = service.get(customerId, requestId);
    assertThat(customerResponse.ownerCustomerId()).isEqualTo(orgId);
    assertThat(customerResponse.serviceManager()).isNotNull();
    assertThat(customerResponse.serviceManager().email()).isEqualTo("manager@example.test");
    assertThat(customerResponse.serviceManager().phoneNumber()).isEqualTo("+84 901 234 567");

    ServiceRequest unassignedRequest =
        unassignedRequestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findById(requestId)).thenReturn(Optional.of(unassignedRequest));
    var managerResponse = service.get(managerId, requestId);
    assertThat(managerResponse.id()).isEqualTo(unassignedRequest.getId());
    assertThat(managerResponse.serviceManager()).isNull();
    assertThat(managerResponse.canClaim()).isTrue();

    when(requests.findByOwnerCustomerIdOrderByCreatedAtDesc(orgId))
        .thenReturn(List.of(customerRequest));
    when(requests.findManagerQueue(managerId)).thenReturn(List.of(customerRequest));
    assertThat(service.list(customerId)).hasSize(1);
    assertThat(service.list(customerId).getFirst().serviceManager()).isNotNull();
    assertThat(service.list(managerId)).hasSize(1);
    assertThat(service.list(managerId).getFirst().serviceManager()).isNull();
    assertThat(service.list(managerId).getFirst().canClaim()).isFalse();
  }

  @Test
  void managerSeesTheOwnerCustomerAvatarOnlyForAssignedRequests() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        assignedRequestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    UUID unclaimedId = UUID.randomUUID();
    ServiceRequest unclaimed =
        unassignedRequestWithId(unclaimedId, LocalDate.of(2027, 2, 2), LocalDate.of(2027, 2, 2));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findById(unclaimedId)).thenReturn(Optional.of(unclaimed));
    when(requests.findManagerQueue(managerId)).thenReturn(List.of(request, unclaimed));
    when(quotes.findByRequestId(any())).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(any())).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(any())).thenReturn(List.of());
    when(users.findActiveUser(orgId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    orgId,
                    Set.of(Roles.CUSTOMER),
                    "Customer Representative",
                    "customer@example.test",
                    null,
                    null,
                    null,
                    null,
                    "https://cdn.test/customer.png",
                    "0901234567")));

    var response = service.get(managerId, requestId);

    assertThat(response.ownerCustomerName()).isEqualTo("Customer Representative");
    assertThat(response.ownerCustomerAvatarUrl()).isEqualTo("https://cdn.test/customer.png");
    assertThat(response.ownerCustomerEmail()).isEqualTo("customer@example.test");
    assertThat(response.ownerCustomerPhone()).isEqualTo("0901234567");
    var unclaimedResponse = service.get(managerId, unclaimedId);
    assertThat(unclaimedResponse.ownerCustomerAvatarUrl()).isNull();
    assertThat(unclaimedResponse.ownerCustomerEmail()).isNull();
    assertThat(unclaimedResponse.ownerCustomerPhone()).isNull();
    assertThat(service.list(managerId))
        .extracting(ServiceRequestResponse::ownerCustomerAvatarUrl)
        .containsExactly("https://cdn.test/customer.png", null);
  }

  @Test
  void managerCanClaimMultipleRequestsAndClaimIsConflictSafe() {
    UUID requestOneId = UUID.randomUUID();
    UUID requestTwoId = UUID.randomUUID();
    ServiceRequest requestOne =
        unassignedRequestWithId(requestOneId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    ServiceRequest requestTwo =
        unassignedRequestWithId(requestTwoId, LocalDate.of(2027, 2, 2), LocalDate.of(2027, 2, 2));
    when(requests.findWithLockById(requestOneId)).thenReturn(Optional.of(requestOne));
    when(requests.findWithLockById(requestTwoId)).thenReturn(Optional.of(requestTwo));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(quotes.findByRequestId(any())).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(any())).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(any())).thenReturn(List.of());

    var claimedOne = service.claimRequest(managerId, requestOneId);
    var claimedTwo = service.claimRequest(managerId, requestTwoId);

    assertThat(claimedOne.assignedManagerId()).isEqualTo(managerId);
    assertThat(claimedTwo.assignedManagerId()).isEqualTo(managerId);
    assertThat(requestOne.getAssignedManagerId()).isEqualTo(managerId);
    assertThat(requestTwo.getAssignedManagerId()).isEqualTo(managerId);
    assertThatThrownBy(() -> service.claimRequest(managerId, requestOneId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("already assigned");
  }

  @Test
  void adminCanAssignAnUnclaimedRequestAndIsRecordedAsAssignmentActor() {
    UUID adminId = UUID.randomUUID();
    UUID newManagerId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        unassignedRequestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Platform Admin")));
    when(users.findActiveServiceManager(newManagerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ServiceManagerContact(
                    newManagerId, "Manager Two", "manager2@example.test", null, null)));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    var response = service.reassignRequest(adminId, requestId, newManagerId);

    assertThat(response.assignedManagerId()).isEqualTo(newManagerId);
    assertThat(request.getManagerAssignedByUserId()).isEqualTo(adminId);
  }

  @Test
  void adminCanOpenTheAssignmentRegistryEntryButGetsNoManagerDetails() {
    UUID adminId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.reassignManager(managerId, adminId, Instant.now());
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Platform Admin")));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));

    var response = service.get(adminId, requestId);

    assertThat(response.id()).isEqualTo(requestId);
    assertThat(response.assignedManagerId()).isEqualTo(managerId);
    assertThat(response.serviceManager()).isNull();
    assertThat(response.messages()).isEmpty();
  }

  @Test
  void managerCannotQuoteOrReadMessagesForAnotherManagersRequest() {
    UUID otherManagerId = UUID.randomUUID();
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.reassignManager(otherManagerId, managerId, Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));

    assertThatThrownBy(
            () ->
                service.saveQuote(
                    managerId,
                    requestId,
                    quote(
                        Instant.parse("2027-02-01T09:00:00Z"),
                        Instant.parse("2027-02-01T10:00:00Z"))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot access");
    assertThatThrownBy(() -> service.get(managerId, requestId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("not found");
  }

  @Test
  void customerCanPostRequestMessage() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(messages.saveAndFlush(any(ServiceRequestMessage.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    var response = service.postMessage(customerId, requestId, "Please inspect the supports.");

    ArgumentCaptor<ServiceRequestMessage> captor =
        ArgumentCaptor.forClass(ServiceRequestMessage.class);
    verify(messages).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getBody()).isEqualTo("Please inspect the supports.");
    assertThat(response.messages()).isEmpty();
  }

  @Test
  void customerCanPostImageAttachmentAndReturnsPersistedAttachmentMetadata() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(messages.saveAndFlush(any(ServiceRequestMessage.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId))
        .thenAnswer(invocation -> List.of());
    MockMultipartFile image =
        new MockMultipartFile(
            "files",
            "bridge.png",
            "image/png",
            new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});

    service.postMessage(customerId, requestId, "See attached", List.of(image));

    ArgumentCaptor<ServiceRequestMessage> captor =
        ArgumentCaptor.forClass(ServiceRequestMessage.class);
    verify(messages).saveAndFlush(captor.capture());
    assertThat(captor.getValue().getBody()).isEqualTo("See attached");
    assertThat(captor.getValue().getAttachments()).hasSize(1);
    assertThat(captor.getValue().getAttachments().getFirst().getContentType())
        .isEqualTo("image/png");
    assertThat(captor.getValue().getAttachments().getFirst().getChecksumSha256()).hasSize(64);
    verify(objectStore)
        .put(
            org.mockito.ArgumentMatchers.startsWith(
                "contracts/requests/" + requestId + "/messages/"),
            eq("image/png"),
            eq(8L),
            any(java.io.InputStream.class));
  }

  @Test
  void rejectsEmptyMessageWithoutAttachmentsAndInvalidAttachmentSignature() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));

    assertThatThrownBy(() -> service.postMessage(customerId, requestId, "  "))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("text or an attachment");
    MockMultipartFile invalid =
        new MockMultipartFile("files", "image.png", "image/png", "not png".getBytes());
    assertThatThrownBy(() -> service.postMessage(customerId, requestId, "", List.of(invalid)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Allowed attachments");
    verify(messages, never()).saveAndFlush(any(ServiceRequestMessage.class));
    verify(objectStore, never()).put(any(), any(), org.mockito.ArgumentMatchers.anyLong(), any());
  }

  @Test
  void rejectsMessageAttachmentCountAboveFive() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    MockMultipartFile image =
        new MockMultipartFile(
            "files",
            "bridge.png",
            "image/png",
            new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});

    assertThatThrownBy(
            () ->
                service.postMessage(
                    customerId, requestId, "", List.of(image, image, image, image, image, image)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("at most 5");
    verify(messages, never()).saveAndFlush(any(ServiceRequestMessage.class));
  }

  @Test
  void managerCannotDownloadAttachmentFromAnotherManagersRequest() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    request.reassignManager(UUID.randomUUID(), managerId, Instant.now());
    when(requests.findById(requestId)).thenReturn(Optional.of(request));

    assertThatThrownBy(
            () ->
                service.openMessageAttachment(
                    managerId, requestId, UUID.randomUUID(), UUID.randomUUID()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("not found");
    verify(objectStore, never()).open(any(String.class));
  }

  @Test
  void inspectorsAreBlockedFromRequestDetailsOrderChatReadStateAndSignedContracts() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    request.reassignManager(managerId, UUID.randomUUID(), Instant.now());
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/requests/private-key/signed_contract.pdf",
        "signed_contract.pdf",
        "application/pdf",
        8,
        "a".repeat(64),
        managerId);
    ServiceRequestOccurrence assignedOccurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    assignedOccurrence.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    assignedOccurrence.snapshotFinance(new BigDecimal("10000000.00"), new BigDecimal("15.00"));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findById(occurrenceId)).thenReturn(Optional.of(assignedOccurrence));

    UUID otherInspectorId = UUID.randomUUID();
    when(users.findActiveUser(otherInspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    otherInspectorId, Set.of(Roles.INSPECTOR), null, "Other Inspector")));

    for (UUID actor : List.of(inspectorId, otherInspectorId)) {
      assertThatThrownBy(() -> service.get(actor, requestId))
          .isInstanceOf(BusinessException.class)
          .hasMessageContaining("cannot access");
      assertThatThrownBy(() -> service.markMessagesRead(actor, requestId))
          .isInstanceOf(BusinessException.class)
          .hasMessageContaining("cannot access");
      assertThatThrownBy(() -> service.openSignedContract(actor, requestId))
          .isInstanceOf(BusinessException.class)
          .hasMessageContaining("cannot access");
      assertThatThrownBy(() -> service.openOccurrenceSignedContract(actor, requestId, occurrenceId))
          .isInstanceOf(BusinessException.class)
          .hasMessageContaining("cannot access");
    }

    verify(messages, never())
        .findByRequestIdOrderByCreatedAtAscIdAsc(org.mockito.ArgumentMatchers.eq(requestId));

    var finance = service.getOccurrenceFinance(inspectorId, requestId, occurrenceId);
    assertThat(finance).isNotNull();
    assertThatThrownBy(
            () -> service.getOccurrenceFinance(otherInspectorId, requestId, occurrenceId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot access");
  }

  @Test
  void customerCanDownloadOwnImageAttachmentWithoutLockingQuery() throws IOException {
    UUID requestId = UUID.randomUUID();
    UUID messageId = UUID.randomUUID();
    UUID attachmentId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestMessage message =
        new ServiceRequestMessage(requestId, customerId, "See attached", true);
    ServiceRequestMessageAttachment attachment =
        message.addAttachment(
            "sample.png", "image/png", 8L, "a".repeat(64), "contracts/sample.png");
    ReflectionTestUtils.setField(attachment, "id", attachmentId);
    ReflectionTestUtils.setField(message, "id", messageId);

    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(messages.findById(messageId)).thenReturn(Optional.of(message));
    when(messageAttachments.findByIdAndMessage_IdAndMessage_RequestId(
            attachmentId, messageId, requestId))
        .thenReturn(Optional.of(attachment));
    when(objectStore.open("contracts/sample.png"))
        .thenReturn(new ByteArrayInputStream("image".getBytes()));

    ContractWorkflowService.MessageAttachmentFile file =
        service.openMessageAttachment(customerId, requestId, messageId, attachmentId);

    assertThat(file.fileName()).isEqualTo("sample.png");
    assertThat(file.contentType()).isEqualTo("image/png");
    assertThat(file.sizeBytes()).isEqualTo(8L);
    verify(objectStore).open("contracts/sample.png");
    verify(requests, never()).findWithLockByIdAndOwnerCustomerId(requestId, orgId);
  }

  @Test
  void recurringEndDateScheduleRejectsMoreThanOneHundredOccurrences() throws IOException {
    UUID requestId = UUID.randomUUID();
    LocalDate requestedFrom = LocalDate.of(2027, 1, 1);
    LocalDate recurrenceEnd = requestedFrom.plusMonths(100);
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            requestedFrom,
            recurrenceEnd,
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            1,
            null,
            recurrenceEnd);
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-01-01T09:00:00Z"),
            Instant.parse("2027-01-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot contain more than 100");
    verify(occurrences, never()).save(any(ServiceRequestOccurrence.class));
  }

  @Test
  void recurringScheduleEndDateMustIncludeAtLeastTwoOccurrences() throws IOException {
    UUID requestId = UUID.randomUUID();
    LocalDate requestedFrom = LocalDate.of(2027, 1, 1);
    LocalDate recurrenceEnd = LocalDate.of(2027, 6, 1);
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            requestedFrom,
            recurrenceEnd,
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            6,
            null,
            recurrenceEnd);
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-01-01T09:00:00Z"),
            Instant.parse("2027-01-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("at least two inspection occurrences");
    verify(occurrences, never()).save(any(ServiceRequestOccurrence.class));
  }

  @Test
  void rejectsEndDateRequestResolvingToMoreThanOneHundredOccurrences() {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Bridge 1");
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(assetId, orgId)).thenReturn(Optional.of(asset));
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(20);
    CreateServiceRequest input =
        new CreateServiceRequest(
            assetId,
            null,
            requestedFrom,
            null,
            "Asia/Ho_Chi_Minh",
            null,
            null,
            RequestType.RECURRING,
            "MONTH",
            1,
            null,
            requestedFrom.plusMonths(100));

    assertThatThrownBy(() -> service.create(customerId, input))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("between 2 and 100 occurrences");
    verify(requests, never()).saveAndFlush(any(ServiceRequest.class));
  }

  @Test
  void recurringRequestCreatesCountBoundOccurrencesAfterSigning() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 3, null);
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(3)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getOccurrenceIndex)
        .containsExactly(1, 2, 3);
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-15T09:00:00Z"));
    assertThat(request.getStatus()).isEqualTo(ServiceRequestStatus.CONTRACT_SIGNED);
  }

  @Test
  void recurringRequestEndDateCountsOnlyDatesAtOrAfterQuotedStart() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, null, LocalDate.of(2027, 2, 15));
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-02T09:00:00Z"),
            Instant.parse("2027-02-02T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(2)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getOccurrenceIndex)
        .containsExactly(1, 2);
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-02-02T09:00:00Z"), Instant.parse("2027-02-09T09:00:00Z"));
  }

  @Test
  void monthlyOccurrencesStayAnchoredToQuotedMonthEnd() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            LocalDate.of(2027, 1, 31),
            LocalDate.of(2027, 4, 30),
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "MONTH",
            1,
            4,
            null);
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-01-31T09:00:00Z"),
            Instant.parse("2027-01-31T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(4)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-01-31T09:00:00Z"),
            Instant.parse("2027-02-28T09:00:00Z"),
            Instant.parse("2027-03-31T09:00:00Z"),
            Instant.parse("2027-04-30T09:00:00Z"));
  }

  @Test
  void countBoundRecurringQuoteShiftsTheTermPastTheOriginalRequestedUntilDate() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 5, null);
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-08T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(5)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-15T09:00:00Z"),
            Instant.parse("2027-02-22T09:00:00Z"),
            Instant.parse("2027-03-01T09:00:00Z"),
            Instant.parse("2027-03-08T09:00:00Z"));
  }

  @Test
  void estimatesOccurrencesWhenRecurrenceEndDateIsEarlierThanRequestUntil() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            LocalDate.of(2027, 2, 1),
            LocalDate.of(2027, 3, 31),
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "WEEK",
            1,
            null,
            LocalDate.of(2027, 2, 15));
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(3)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-15T09:00:00Z"));
  }

  @Test
  void rejectsRecurringQuoteStartBeforeTheRequestedFromDate() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 2, null);
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-01-25T09:00:00Z"),
            Instant.parse("2027-01-25T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("first quoted occurrence cannot be earlier");
    verify(occurrences, never()).save(any(ServiceRequestOccurrence.class));
  }

  @Test
  void rejectsUnsupportedEmptyOversizedAndUnreadableContractFiles() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = requestWithId(requestId, LocalDate.now(), LocalDate.now());
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId, Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(90_000)),
        customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Signed contract file is required");
    assertThatThrownBy(
            () ->
                service.uploadSignedContract(
                    managerId,
                    requestId,
                    new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0])))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Signed contract file is required");
    assertThatThrownBy(
            () ->
                service.uploadSignedContract(
                    managerId,
                    requestId,
                    new MockMultipartFile("file", "contract.txt", "text/plain", "text".getBytes())))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Only PDF");
    assertThatThrownBy(
            () ->
                service.uploadSignedContract(
                    managerId,
                    requestId,
                    new MockMultipartFile(
                        "file", "large.pdf", "application/pdf", new byte[10 * 1024 * 1024 + 1])))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Maximum signed contract size");

    MockMultipartFile unreadable = mock(MockMultipartFile.class);
    when(unreadable.isEmpty()).thenReturn(false);
    when(unreadable.getContentType()).thenReturn("application/pdf");
    when(unreadable.getSize()).thenReturn(8L);
    doAnswer(
            invocation -> {
              throw new IOException("read failed");
            })
        .when(unreadable)
        .getBytes();
    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, unreadable))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("could not be read");
  }

  @Test
  void rejectsContractWhenStorageIsMissingOrWriteFails() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = requestWithId(requestId, LocalDate.now(), LocalDate.now());
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId,
            LocalDate.now().atTime(9, 0).toInstant(java.time.ZoneOffset.UTC),
            LocalDate.now().atTime(10, 0).toInstant(java.time.ZoneOffset.UTC)),
        customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    ContractWorkflowService noStorageService =
        new ContractWorkflowService(
            requests,
            messages,
            quotes,
            occurrences,
            assets,
            users,
            actorPolicy,
            partners,
            assignment,
            Optional.empty());
    assertThatThrownBy(
            () -> noStorageService.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Contract storage is not configured");

    doThrow(new IOException("write failed"))
        .when(objectStore)
        .put(any(String.class), eq("application/pdf"), eq(8L), any(InputStream.class));
    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Failed to store signed contract");
  }

  @Test
  void uploadRejectsUnacceptedRequestAndInvalidFileSignature() {
    UUID requestId = UUID.randomUUID();
    when(requests.findWithLockById(requestId))
        .thenReturn(Optional.of(request(LocalDate.now(), LocalDate.now().plusDays(1))));
    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Customer must accept a quote");

    ServiceRequest accepted = requestWithId(requestId, LocalDate.now(), LocalDate.now());
    accepted.markQuoted();
    accepted.acceptQuote(
        quoteEntity(
            requestId,
            LocalDate.now().atTime(9, 0).toInstant(java.time.ZoneOffset.UTC),
            LocalDate.now().atTime(10, 0).toInstant(java.time.ZoneOffset.UTC)),
        customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(accepted));
    assertThatThrownBy(
            () ->
                service.uploadSignedContract(
                    managerId,
                    requestId,
                    new MockMultipartFile(
                        "file", "bad.pdf", "application/pdf", "not a PDF".getBytes())))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("does not match its declared type");
  }

  @Test
  void uploadsSignedPdfAndMaterializesOneTimeOccurrence() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed/contract.pdf"));

    verify(objectStore).put(any(String.class), eq("application/pdf"), eq(8L), any());
    verify(occurrences).save(any(ServiceRequestOccurrence.class));
    assertThat(request.getContractFileName()).isEqualTo("signed_contract.pdf");
    assertThat(request.hasSignedContract()).isTrue();
  }

  @Test
  void deletesUploadedContractObjectWhenPersistenceFails() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z")),
        customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    doThrow(new IllegalStateException("persist failed")).when(requests).saveAndFlush(request);

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("signed.pdf")))
        .isInstanceOf(IllegalStateException.class);
    verify(objectStore).delete(any(String.class));
  }

  @Test
  void replacesSignedContractBeforeDispatchAndDeletesPreviousObject() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    String oldKey = "contracts/requests/" + requestId + "/old/initial.pdf";
    request.recordSignedContract(oldKey);
    ServiceRequestOccurrence pendingOcc =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(pendingOcc));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    var response = service.uploadSignedContract(managerId, requestId, pdf("revised-contract.pdf"));

    assertThat(response.contractFileName()).isEqualTo("revised-contract.pdf");
    assertThat(request.getContractFileName()).isEqualTo("revised-contract.pdf");
    verify(objectStore).put(any(String.class), eq("application/pdf"), eq(8L), any());
    verify(objectStore).delete(oldKey);
    verify(occurrences, never()).save(any(ServiceRequestOccurrence.class));
  }

  @Test
  void blocksReplacingSignedContractAfterDispatchStarted() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(quote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/old/initial.pdf");
    ServiceRequestOccurrence assignedOcc =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    assignedOcc.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(assignedOcc));

    assertThatThrownBy(() -> service.uploadSignedContract(managerId, requestId, pdf("late.pdf")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("after dispatch has started");
    verify(objectStore, never()).put(any(), any(), anyLong(), any());
  }

  @Test
  void assignsPendingOccurrenceAndUpdatesRequestWhenAllOccurrencesAssigned() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.confirmDeposit("DEP-1", "SEPAY", Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.hasScheduleConflict(any(), any(), any(), any())).thenReturn(false);
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(assignment.assign(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(UUID.randomUUID());

    Instant assignedStart = Instant.parse("2027-02-01T11:00:00Z");
    Instant assignedEnd = Instant.parse("2027-02-01T12:00:00Z");
    AssignOccurrenceRequest input =
        new AssignOccurrenceRequest(assignedStart, assignedEnd, inspectorId, droneId);
    var response = service.assignOccurrence(managerId, requestId, occurrenceId, input);

    assertThat(occurrence.getPlannedStartAt()).isEqualTo(input.plannedStartAt());
    assertThat(occurrence.getPlannedEndAt()).isEqualTo(input.plannedEndAt());
    assertThat(occurrence.getStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
    assertThat(request.getStatus()).isEqualTo(ServiceRequestStatus.ASSIGNED);
    assertThat(response.status()).isEqualTo(ServiceRequestStatus.ASSIGNED);
    assertThat(response.occurrences())
        .singleElement()
        .satisfies(
            value -> {
              assertThat(value.plannedStartAt()).isEqualTo(assignedStart);
              assertThat(value.plannedEndAt()).isEqualTo(assignedEnd);
            });
    verify(partners).lockEligibleDrone(droneId, inspectorId, assignedStart);
    verify(assignment)
        .assign(orgId, assetId, inspectorId, droneId, assignedStart, assignedEnd, managerId);
  }

  @Test
  void dispatchValidatesDroneEligibilityForTheAssignedOccurrence() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.confirmDeposit("DEP-2", "SEPAY", Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(partners.lockEligibleDrone(eq(droneId), eq(inspectorId), any(Instant.class)))
        .thenThrow(
            new BusinessException(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARTNER_DRONE",
                "Partner drone is not eligible or registration expires before the scheduled mission"));

    assertThatThrownBy(
            () ->
                service.assignOccurrence(
                    managerId,
                    requestId,
                    occurrenceId,
                    new AssignOccurrenceRequest(
                        Instant.parse("2027-02-01T09:00:00Z"),
                        Instant.parse("2027-02-01T10:00:00Z"),
                        inspectorId,
                        droneId)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Partner drone is not eligible");

    verify(assignment, never()).assign(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void rejectsAnOutOfDateAssignmentWithoutChangingOccurrence() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.confirmDeposit("DEP-3", "SEPAY", Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));

    assertThatThrownBy(
            () ->
                service.assignOccurrence(
                    managerId,
                    requestId,
                    occurrenceId,
                    new AssignOccurrenceRequest(
                        Instant.parse("2027-02-01T18:00:00Z"),
                        Instant.parse("2027-02-01T19:00:00Z"),
                        inspectorId,
                        droneId)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("requested daily time window");

    assertThat(occurrence.getPlannedStartAt()).isEqualTo(Instant.parse("2027-02-01T09:00:00Z"));
    assertThat(occurrence.getStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.PENDING_ASSIGNMENT);
    verify(assignment, never()).assign(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void rejectsConflictingFlexibleAssignmentWithoutChangingOccurrence() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.confirmDeposit("DEP-4", "SEPAY", Instant.now());
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(occurrences.hasScheduleConflict(any(), any(), any(), any())).thenReturn(true);

    assertThatThrownBy(
            () ->
                service.assignOccurrence(
                    managerId,
                    requestId,
                    occurrenceId,
                    new AssignOccurrenceRequest(
                        Instant.parse("2027-02-01T11:00:00Z"),
                        Instant.parse("2027-02-01T12:00:00Z"),
                        inspectorId,
                        droneId)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("another assigned contract occurrence");

    assertThat(occurrence.getPlannedStartAt()).isEqualTo(Instant.parse("2027-02-01T09:00:00Z"));
    assertThat(occurrence.getStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.PENDING_ASSIGNMENT);
    verify(assignment, never()).assign(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void rejectsPlatformAdminFromCommercialQuoteWorkflow() {
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Platform Admin")));

    assertThatThrownBy(
            () ->
                service.saveQuote(
                    adminId,
                    UUID.randomUUID(),
                    quote(
                        Instant.parse("2027-02-01T09:00:00Z"),
                        Instant.parse("2027-02-01T10:00:00Z"))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot access this MF2 action");
  }

  @Test
  void opensSignedContractOnlyForAuthorizedRequestActors() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z")),
        customerId);
    request.recordSignedContract(
        "contracts/requests/private-key",
        "signed_contract.pdf",
        "application/pdf",
        8,
        "a".repeat(64),
        managerId);
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(objectStore.open("contracts/requests/private-key/signed_contract.pdf"))
        .thenAnswer(invocation -> new java.io.ByteArrayInputStream("%PDF-e2e".getBytes()));

    var customerFile = service.openSignedContract(customerId, requestId);
    assertThat(customerFile.fileName()).isEqualTo("signed_contract.pdf");
    assertThat(customerFile.contentType()).isEqualTo("application/pdf");
    assertThat(customerFile.stream().readAllBytes()).isEqualTo("%PDF-e2e".getBytes());

    var managerFile = service.openSignedContract(managerId, requestId);
    assertThat(managerFile.stream().readAllBytes()).isEqualTo("%PDF-e2e".getBytes());

    UUID foreignCustomerId = UUID.randomUUID();
    UUID foreignOrganizationId = UUID.randomUUID();
    when(users.findActiveUser(foreignCustomerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    foreignCustomerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Customer")));
    when(requests.findByIdAndOwnerCustomerId(requestId, foreignOrganizationId))
        .thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.openSignedContract(foreignCustomerId, requestId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Service request not found");

    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Platform Admin")));
    assertThatThrownBy(() -> service.openSignedContract(adminId, requestId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("cannot access this MF2 action");
  }

  @Test
  void materializedRecurringOccurrencesPreserveTimeAndHaveDistinctDates() throws IOException {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 3, null);
    request.markQuoted();
    ServiceRequestQuote quote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-08T09:30:00Z"),
            Instant.parse("2027-02-08T10:30:00Z"));
    request.acceptQuote(quote, customerId);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));

    service.uploadSignedContract(managerId, requestId, pdf("signed.pdf"));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);
    verify(occurrences, org.mockito.Mockito.times(3)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ServiceRequestOccurrence::getPlannedStartAt)
        .containsExactly(
            Instant.parse("2027-02-08T09:30:00Z"),
            Instant.parse("2027-02-15T09:30:00Z"),
            Instant.parse("2027-02-22T09:30:00Z"));
  }

  @Test
  @DisplayName("Signed contract gate blocks assignment when request has no contract")
  void assignOccurrenceBlockedWhenOccurrenceHasNoSignedContract() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 2, null);
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z")),
        customerId);

    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-08T10:00:00Z"));

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));

    AssignOccurrenceRequest input =
        new AssignOccurrenceRequest(
            occurrence.getPlannedStartAt(), occurrence.getPlannedEndAt(), inspectorId, droneId);

    assertThatThrownBy(() -> service.assignOccurrence(managerId, requestId, occurrenceId, input))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining(
            "Service request must have a signed contract attached before assignment");
  }

  @Test
  @DisplayName("Recurring request parent signed contract covers all occurrences")
  void recurringRequestOccurrencesCoveredByParentSignedContract() {
    UUID requestId = UUID.randomUUID();
    UUID occ1Id = UUID.randomUUID();
    UUID occ2Id = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 2, null);
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed-master.pdf");
    markDepositPaid(request);

    ServiceRequestOccurrence occ1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));

    ServiceRequestOccurrence occ2 =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-08T10:00:00Z"));
    occ1.confirmDeposit("DEP-R1", "SEPAY", Instant.now());
    occ2.confirmDeposit("DEP-R2", "SEPAY", Instant.now());

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occ1Id)).thenReturn(Optional.of(occ1));
    when(occurrences.findWithLockById(occ2Id)).thenReturn(Optional.of(occ2));
    when(occurrences.hasScheduleConflict(any(), any(), any(), any())).thenReturn(false);
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occ1, occ2));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(assignment.assign(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(UUID.randomUUID());

    AssignOccurrenceRequest input1 =
        new AssignOccurrenceRequest(
            occ1.getPlannedStartAt(), occ1.getPlannedEndAt(), inspectorId, droneId);
    service.assignOccurrence(managerId, requestId, occ1Id, input1);
    assertThat(occ1.getStatus()).isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);

    AssignOccurrenceRequest input2 =
        new AssignOccurrenceRequest(
            occ2.getPlannedStartAt(), occ2.getPlannedEndAt(), inspectorId, droneId);
    service.assignOccurrence(managerId, requestId, occ2Id, input2);
    assertThat(occ2.getStatus()).isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
  }

  @Test
  @DisplayName("Manager can upload signed DOCX and PDF directly via occurrence endpoint")
  void managerCanUploadSignedDocxAndPdfForOccurrence() throws IOException {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    request.acceptQuote(
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z")),
        customerId);

    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    // DOCX with valid PK magic bytes: 0x50, 0x4B, 0x03, 0x04
    byte[] docxBytes = new byte[] {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00};
    MockMultipartFile docxFile =
        new MockMultipartFile(
            "file",
            "signed-contract.docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            docxBytes);

    service.uploadOccurrenceSignedContract(managerId, requestId, occurrenceId, docxFile);

    assertThat(request.hasSignedContract()).isTrue();
    assertThat(request.getContractFileName()).isEqualTo("signed-contract.docx");
    assertThat(request.getContractContentType())
        .isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    verify(objectStore)
        .put(
            any(String.class),
            eq("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            eq((long) docxBytes.length),
            any());
  }

  @Test
  @DisplayName("Payable VND quote issuance is blocked when Admin settlement rates are unset")
  void issueVndQuoteRequiresAdminFinanceSettingsConfigured() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());

    // Admin rates unset
    doThrow(
            new BusinessException(
                HttpStatus.CONFLICT,
                "FINANCE_SETTINGS_REQUIRED",
                "Admin must configure inspection commission rate before payable quotes can be issued"))
        .when(financeSettingsService)
        .requireConfiguredRates();

    IssueServiceQuoteRequest vndQuote =
        new IssueServiceQuoteRequest(
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"),
            new BigDecimal("11000000.00"),
            null);

    assertThatThrownBy(() -> service.saveQuote(managerId, requestId, vndQuote))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Admin must configure inspection commission rate");
  }

  @Test
  @DisplayName("Accepting VND quote snapshots commission and inspector payout amounts")
  void acceptVndQuoteSnapshotsFinanceAmountsPerOccurrence() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();

    ServiceRequestQuote quote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"),
            new BigDecimal("11000000.00"),
            managerId);
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());

    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(quote));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    InspectionFinanceSettings settings =
        new InspectionFinanceSettings(new BigDecimal("15.00"), managerId);
    when(financeSettingsService.findCurrentSettings()).thenReturn(Optional.of(settings));

    ArgumentCaptor<ServiceRequestOccurrence> captor =
        ArgumentCaptor.forClass(ServiceRequestOccurrence.class);

    service.acceptQuote(
        customerId, requestId, new AcceptServiceQuoteRequest(quote.getRowVersion()));

    verify(occurrences).save(captor.capture());
    ServiceRequestOccurrence materialized = captor.getValue();

    assertThat(materialized.getCurrency()).isEqualTo("VND");
    assertThat(materialized.getTotalPrice()).isEqualByComparingTo("11000000.00");
    assertThat(materialized.getCommissionRate()).isEqualByComparingTo("15.00");
    assertThat(materialized.getCommissionAmount()).isEqualByComparingTo("1650000.00");
    assertThat(materialized.getInspectorNetPayout()).isEqualByComparingTo("9350000.00");
  }

  @Test
  @DisplayName("Subsequent Admin settings updates do not mutate existing occurrence snapshots")
  void adminSettingsUpdateDoesNotMutateExistingOccurrenceSnapshots() {
    UUID requestId = UUID.randomUUID();
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));

    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("15.00"),
        new BigDecimal("1650000.00"),
        new BigDecimal("9350000.00"));

    // Attempting a second snapshot with new rates has no effect (immutable)
    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("25.00"),
        new BigDecimal("2750000.00"),
        new BigDecimal("8250000.00"));

    assertThat(occurrence.getCommissionRate()).isEqualByComparingTo("15.00");
    assertThat(occurrence.getCommissionAmount()).isEqualByComparingTo("1650000.00");
    assertThat(occurrence.getInspectorNetPayout()).isEqualByComparingTo("9350000.00");
  }

  @Test
  @DisplayName(
      "Customer accepting published report transitions payment status to PAYMENT_DUE not PAID")
  void customerAcceptPublishedReportTransitionsToPaymentDueNotPaid() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);

    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(reportAccess.isReportPublished(inspectionId, reportVersionId)).thenReturn(true);
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    service.customerAcceptReport(customerId, requestId, occurrenceId, reportVersionId);

    assertThat(occurrence.getReportAcceptedAt()).isNotNull();
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE);
  }

  @Test
  @DisplayName("Customer cannot accept an unpublished report")
  void customerCannotAcceptUnpublishedReport() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID reportVersionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);

    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(reportAccess.isReportPublished(inspectionId, reportVersionId)).thenReturn(false);

    assertThatThrownBy(
            () ->
                service.customerAcceptReport(customerId, requestId, occurrenceId, reportVersionId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Only a published report version can be accepted");
  }

  @Test
  void manualConfirmationRequiresClearingAnOpenOnlineOrder() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    var request = requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    var occurrence =
        new ServiceRequestOccurrence(requestId, 1, Instant.now(), Instant.now().plusSeconds(3600));
    occurrence.snapshotFinance(new BigDecimal("11000000"), new BigDecimal("15"));
    occurrence.acceptReport();
    occurrence.assignSepayOrder(12345L);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    var input = new ConfirmOccurrencePaymentRequest("WIRE-1", new BigDecimal("11000000"), null);

    assertThatThrownBy(
            () -> service.confirmOccurrencePayment(managerId, requestId, occurrenceId, input))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("PAYMENT_ORDER_ALREADY_OPEN"));
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE);
    assertThat(occurrence.getGatewayOrderCode()).isEqualTo(12345L);
  }

  @Test
  @DisplayName("Manager confirms exact matching payment amount; mismatched amount is rejected")
  void managerPaymentConfirmationRequiresMatchingAmount() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID versionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("15.00"),
        new BigDecimal("1650000.00"),
        new BigDecimal("9350000.00"));
    occurrence.acceptReport(versionId, customerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    // Mismatched amount rejected
    ConfirmOccurrencePaymentRequest wrongAmount =
        new ConfirmOccurrencePaymentRequest(
            "TXN-12345", new BigDecimal("10000000.00"), "Mismatched");
    assertThatThrownBy(
            () -> service.confirmOccurrencePayment(managerId, requestId, occurrenceId, wrongAmount))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Payment amount must exactly match remaining balance due");

    // Exact matching amount confirms payment
    ConfirmOccurrencePaymentRequest matching =
        new ConfirmOccurrencePaymentRequest(
            "TXN-12345", new BigDecimal("11000000.00"), "Verified receipt");
    service.confirmOccurrencePayment(managerId, requestId, occurrenceId, matching);

    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAID);
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE);
    assertThat(occurrence.getPaymentReference()).isEqualTo("TXN-12345");
    assertThat(occurrence.getPaymentConfirmedAt()).isNotNull();

    // Duplicate exact confirmation is idempotent
    service.confirmOccurrencePayment(managerId, requestId, occurrenceId, matching);
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAID);

    ArgumentCaptor<PaymentSettledEvent> eventCaptor =
        ArgumentCaptor.forClass(PaymentSettledEvent.class);
    verify(events).publishEvent(eventCaptor.capture());
    PaymentSettledEvent event = eventCaptor.getValue();
    assertThat(event.occurrenceId()).isEqualTo(occurrenceId);
    assertThat(event.requestId()).isEqualTo(requestId);
    assertThat(event.paymentReference()).isEqualTo("TXN-12345");
    assertThat(event.amount()).isEqualByComparingTo("11000000.00");
  }

  @Test
  @DisplayName("Inspector payout is gated on both report acceptance and confirmed payment")
  void managerPayoutRecordingGatedOnBothAcceptedReportAndConfirmedPayment() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("15.00"),
        new BigDecimal("1650000.00"),
        new BigDecimal("9350000.00"));

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    RecordOccurrencePayoutRequest payoutReq =
        new RecordOccurrencePayoutRequest("PAYOUT-REF-999", "Transfer completed");

    // Gate: Blocked before Customer completes payment (30% deposit + 70% balance)
    assertThatThrownBy(
            () -> service.recordOccurrencePayout(managerId, requestId, occurrenceId, payoutReq))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code()).isEqualTo("CUSTOMER_PAYMENT_REQUIRED"));

    // Publishing is NOT blocked by Inspector payout under the new post-payment payout flow
    when(occurrences.findByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    assertThat(service.requiresPayoutBeforePublish(inspectionId)).isFalse();
    assertThat(service.requiresPayoutBeforePublish(UUID.randomUUID())).isFalse();

    // Manager publishes report first; payout remains PENDING until Customer pays remaining 70%
    service.onReportApproved(inspectionId);
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING);
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PENDING);

    // Customer accepts and pays -> payout becomes ELIGIBLE
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmPayment("WIRE-FULL", new BigDecimal("11000000.00"), managerId);
    occurrence.markPayoutEligible();
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE);

    // Bank details missing -> blocked with INSPECTOR_PAYOUT_BANK_INFO_REQUIRED
    when(users.findInspectorPayoutBankDetails(inspectorId)).thenReturn(Optional.empty());
    assertThatThrownBy(
            () -> service.recordOccurrencePayout(managerId, requestId, occurrenceId, payoutReq))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code())
                    .isEqualTo("INSPECTOR_PAYOUT_BANK_INFO_REQUIRED"));

    // Restore bank details: Manager & Inspector see bank details in payment status; Customer never
    // does
    when(users.findInspectorPayoutBankDetails(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.PayoutBankDetails(
                    "Vietcombank", "0123456789", "PHAM VAN BAY", "CN Sai Gon")));
    var managerPaymentStatus = service.getPaymentStatus(managerId, inspectionId);
    assertThat(managerPaymentStatus.inspectorBankName()).isEqualTo("Vietcombank");
    assertThat(managerPaymentStatus.inspectorBankAccountNumber()).isEqualTo("0123456789");
    assertThat(managerPaymentStatus.inspectorBankAccountHolder()).isEqualTo("PHAM VAN BAY");
    var customerPaymentStatus = service.getPaymentStatus(customerId, inspectionId);
    assertThat(customerPaymentStatus.inspectorBankName()).isNull();
    assertThat(customerPaymentStatus.inspectorBankAccountNumber()).isNull();
    assertThat(customerPaymentStatus.inspectorBankAccountHolder()).isNull();

    // Gate satisfied: payout is now explicitly recorded by the Manager.
    service.recordOccurrencePayout(managerId, requestId, occurrenceId, payoutReq);

    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(service.requiresPayoutBeforePublish(inspectionId)).isFalse();
    assertThat(occurrence.getPayoutReference()).isEqualTo("PAYOUT-REF-999");
    assertThat(occurrence.getPayout().getPayoutRecordedByUserId()).isEqualTo(managerId);
    assertThat(occurrence.getPayoutRecordedAt()).isNotNull();

    // Duplicate payout recording is idempotent
    service.recordOccurrencePayout(managerId, requestId, occurrenceId, payoutReq);
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
  }

  @Test
  void sepayPayoutLinkAndOutgoingWebhookSettleRoundedNetPayoutWithoutManualUnc() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("12000003.00"), new BigDecimal("15.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmPayment("WIRE-PAID", occurrence.getTotalPrice(), managerId);
    occurrence.markPayoutEligible();

    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByPayoutOrderCode(any())).thenReturn(Optional.empty());
    when(occurrences.findByGatewayOrderCode(any())).thenReturn(Optional.empty());
    when(sepayGateway.createPayoutLink(
            any(long.class),
            eq(10200003L),
            eq("0123456789"),
            eq("Vietcombank"),
            eq("PHAM VAN BAY")))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new com.smartdroneinspection.contracts.gateway.SepayGateway.SepayPaymentLink(
                  code,
                  "https://vietqr.app/img?acc=0123456789&bank=VCB&amount=10200003&des=SDIPAY"
                      + code,
                  "SDIPAY" + code,
                  10200003L,
                  String.valueOf(code),
                  "PENDING");
            });

    var checkout = service.createSepayPayoutLink(managerId, inspectionId);
    assertThat(checkout.amount()).isEqualTo(10200003L);
    assertThat(checkout.qrCode()).isEqualTo("SDIPAY" + checkout.orderCode());
    assertThat(occurrence.getPayoutOrderCode()).isEqualTo(checkout.orderCode());

    when(occurrences.findWithLockByPayoutOrderCode(checkout.orderCode()))
        .thenReturn(Optional.of(occurrence));

    // Amount mismatch throws 400
    assertThatThrownBy(
            () -> service.applySepayWebhookPayout(checkout.orderCode(), 8000000L, "FT999"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("PAYOUT_AMOUNT_MISMATCH"));

    // Matching amount automatically settles payout & attributes assigned manager
    service.applySepayWebhookPayout(checkout.orderCode(), 10200003L, "FT261124-AUTO");
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(occurrence.getPayoutReference()).isEqualTo("FT261124-AUTO");
    assertThat(occurrence.getPayout().getPayoutRecordedByUserId()).isEqualTo(managerId);
    assertThat(service.requiresPayoutBeforePublish(inspectionId)).isFalse();

    assertThat(occurrence.getFinalPayoutAmount()).isEqualByComparingTo("10200003");
    service.applySepayWebhookPayout(checkout.orderCode(), 10200003L, "FT261124-AUTO");
    service.applySepayWebhookPayout(checkout.orderCode(), 8345455L, "FT261124-AUTO");
    service.applySepayWebhookPayout(checkout.orderCode(), 10200003L, "OTHER-TRANSFER");
    assertThat(occurrence.getPayoutReference()).isEqualTo("FT261124-AUTO");
    assertThat(occurrence.getFinalPayoutAmount()).isEqualByComparingTo("10200003");
  }

  @Test
  void sepayPayoutLinkAndWebhookSettleOverdueAdvancePayoutJustLikeNormalPayout() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ReflectionTestUtils.setField(request, "assignedManagerId", managerId);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, UUID.randomUUID(), inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("14500000.00"), new BigDecimal("15.00"));
    occurrence.acceptReport(inspectionId, customerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByPayoutOrderCode(anyLong())).thenReturn(Optional.empty());
    when(users.findInspectorPayoutBankDetails(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.PayoutBankDetails("MBBank", "042042004", "PHAM VAN BAY", "HCM")));

    // Before payment deadline: unpaid occurrence is rejected
    assertThatThrownBy(() -> service.createSepayPayoutLink(managerId, inspectionId))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code()).isEqualTo("CUSTOMER_PAYMENT_REQUIRED"));

    // Move deadline into the past -> overdue advance payout opens normal SePay VietQR checkout
    ReflectionTestUtils.setField(
        ReflectionTestUtils.getField(occurrence, "payment"),
        "paymentDueAt",
        Instant.now().minus(java.time.Duration.ofHours(2)));
    when(sepayGateway.createPayoutLink(
            anyLong(), eq(12325000L), eq("042042004"), eq("MBBank"), eq("PHAM VAN BAY")))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new com.smartdroneinspection.contracts.gateway.SepayGateway.SepayPaymentLink(
                  code,
                  "https://vietqr.app/img?acc=042042004&bank=MB&amount=12325000&des=SDIPAY" + code,
                  "SDIPAY" + code,
                  12325000L,
                  String.valueOf(code),
                  "PENDING");
            });

    var checkout = service.createSepayPayoutLink(managerId, inspectionId);
    assertThat(checkout.amount()).isEqualTo(12325000L);
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PENDING);

    when(occurrences.findWithLockByPayoutOrderCode(checkout.orderCode()))
        .thenReturn(Optional.of(occurrence));
    service.applySepayWebhookPayout(checkout.orderCode(), 12325000L, "FT261219-ADV");

    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE);
    assertThat(occurrence.getPayoutAdvanceAmount()).isEqualByComparingTo("12325000");
    assertThat(occurrence.getPayoutReference()).isEqualTo("FT261219-ADV");

    // Duplicate retry with same ref is idempotent; different ref is rejected with 409
    service.applySepayWebhookPayout(checkout.orderCode(), 12325000L, "FT261219-ADV");
    assertThatThrownBy(
            () -> service.applySepayWebhookPayout(checkout.orderCode(), 12325000L, "OTHER-ADV"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("PAYOUT_ALREADY_SETTLED"));
  }

  @Test
  void recordOccurrencePayoutSupportsMockPaySettlementForOverdueAdvancePayout() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ReflectionTestUtils.setField(request, "assignedManagerId", managerId);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, UUID.randomUUID(), inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("14500000.00"), new BigDecimal("15.00"));
    occurrence.acceptReport(inspectionId, customerId);
    ReflectionTestUtils.setField(
        ReflectionTestUtils.getField(occurrence, "payment"),
        "paymentDueAt",
        Instant.now().minus(java.time.Duration.ofHours(2)));
    occurrence.assignSepayPayoutOrder(2005556667L);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(users.findInspectorPayoutBankDetails(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.PayoutBankDetails("MBBank", "042042004", "PHAM VAN BAY", "HCM")));

    service.recordOccurrencePayout(
        managerId,
        requestId,
        occurrenceId,
        new com.smartdroneinspection.contracts.api.dto.request.RecordOccurrencePayoutRequest(
            "SEPAY-2005556667", null));

    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(occurrence.getPaymentStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePaymentStatus.PAYMENT_DUE);
    assertThat(occurrence.getPayoutAdvanceAmount()).isEqualByComparingTo("12325000");
    assertThat(occurrence.getPayoutReference()).isEqualTo("SEPAY-2005556667");
  }

  @Test
  void unpaidSepayPaymentOrderCanBeClearedWithoutGatewayConfirmation() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.snapshotFinance(new BigDecimal("100000.00"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.assignSepayOrder(123456L);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    service.cancelUnpaidPaymentOrder(managerId, requestId, occurrenceId);

    verifyNoInteractions(sepayGateway);
    assertThat(occurrence.getGatewayOrderCode()).isNull();
    assertThat(occurrence.getPaymentMethod()).isNull();
  }

  @Test
  void owningCustomerCanCancelUnpaidSepayOrderAndSwitchDirectlyFromSepayToVnPay() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("100000.00"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.assignSepayOrder(123456L);

    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    service.cancelUnpaidPaymentOrder(customerId, requestId, occurrenceId);
    assertThat(occurrence.getGatewayOrderCode()).isNull();
    assertThat(occurrence.getPaymentMethod()).isNull();

    // Re-open Sepay order, then switch directly to VNPay without hitting PAYMENT_ORDER_ALREADY_OPEN
    occurrence.assignSepayOrder(123457L);
    when(vnPayGateway.resolveReturnUrl(eq(inspectionId.toString()), anyLong(), eq(true)))
        .thenReturn("http://localhost:8080/api/v1/webhooks/vnpay/return/mobile");
    when(vnPayGateway.createPaymentUrl(anyLong(), eq(100000L), anyString(), eq("127.0.0.1"), any()))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new VnPayGateway.VnPayPaymentLink(
                  code, "https://sandbox.vnpayment.vn/pay?" + code, 100000L, String.valueOf(code));
            });

    var link =
        service.createVnPayPaymentLink(customerId, requestId, occurrenceId, "127.0.0.1", true);
    assertThat(link.orderCode()).isNotEqualTo(123457L);
    assertThat(occurrence.getPaymentMethod()).isEqualTo("VNPAY");
    assertThat(occurrence.getGatewayOrderCode()).isEqualTo(link.orderCode());
  }

  @Test
  void onlineGatewaysSwitchAndRetrySmoothlyInBothDirectionsWithoutManualReset() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("100000.00"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.assignVnPayOrder(555001L);

    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(vnPayGateway.resolveReturnUrl(eq(inspectionId.toString()), anyLong(), eq(false)))
        .thenReturn("http://localhost:8080/api/v1/webhooks/vnpay/return");
    when(vnPayGateway.createPaymentUrl(anyLong(), eq(100000L), anyString(), eq("127.0.0.1"), any()))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new VnPayGateway.VnPayPaymentLink(
                  code, "https://sandbox.vnpayment.vn/pay?" + code, 100000L, String.valueOf(code));
            });
    when(sepayGateway.createPaymentLink(anyLong(), eq(100000L), anyString(), any(), any(), any()))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new com.smartdroneinspection.contracts.gateway.SepayGateway.SepayPaymentLink(
                  code,
                  "https://qr.sepay.vn/img?des=SDI" + code,
                  "https://qr.sepay.vn/img?des=SDI" + code,
                  100000L,
                  "PENDING",
                  "sp-" + code);
            });

    // Retrying VNPay while an earlier VNPay order is open automatically releases the stale order.
    var retriedVnPay =
        service.createVnPayPaymentLink(customerId, requestId, occurrenceId, "127.0.0.1");
    assertThat(retriedVnPay.orderCode()).isNotEqualTo(555001L);
    assertThat(occurrence.getPaymentMethod()).isEqualTo("VNPAY");
    assertThat(occurrence.getGatewayOrderCode()).isEqualTo(retriedVnPay.orderCode());

    // Switching directly from VNPay -> Sepay automatically clears the open VNPay order.
    var switchedToSepay = service.createSepayPaymentLink(customerId, requestId, occurrenceId);
    assertThat(switchedToSepay.orderCode()).isNotEqualTo(retriedVnPay.orderCode());
    assertThat(occurrence.getPaymentMethod()).isEqualTo("SEPAY");
    assertThat(occurrence.getGatewayOrderCode()).isEqualTo(switchedToSepay.orderCode());

    // Switching back Sepay -> VNPay works seamlessly too.
    var switchedBackToVnPay =
        service.createVnPayPaymentLink(customerId, requestId, occurrenceId, "127.0.0.1");
    assertThat(switchedBackToVnPay.orderCode()).isNotEqualTo(switchedToSepay.orderCode());
    assertThat(occurrence.getPaymentMethod()).isEqualTo("VNPAY");

    // Explicit manager cancel clears active VNPay order without waiting for expiry.
    service.cancelUnpaidPaymentOrder(managerId, requestId, occurrenceId);
    assertThat(occurrence.getGatewayOrderCode()).isNull();
    assertThat(occurrence.getPaymentMethod()).isNull();
  }

  @Test
  void onlineCheckoutRejectsFractionalVndAmount() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.snapshotFinance(new BigDecimal("100000.50"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);

    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));

    assertThatThrownBy(() -> service.createSepayPaymentLink(customerId, requestId, occurrenceId))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PAYMENT_AMOUNT_INVALID");
    assertThatThrownBy(
            () -> service.createVnPayPaymentLink(customerId, requestId, occurrenceId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PAYMENT_AMOUNT_INVALID");
  }

  @Test
  void applySepayWebhookRejectsOccurrenceAssignedToDifferentGateway() {
    long orderCode = 888001L;
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(),
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.snapshotFinance(new BigDecimal("100000.00"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.assignVnPayOrder(orderCode);

    when(occurrences.findWithLockByGatewayOrderCode(orderCode)).thenReturn(Optional.of(occurrence));

    assertThatThrownBy(() -> service.applySepayWebhookPayment(orderCode, 100000L, "FT-001"))
        .isInstanceOf(BusinessException.class)
        .extracting("code")
        .isEqualTo("PAYMENT_NOT_PAYABLE");
  }

  @Test
  void customerRequestsFullRefundAndManagerMustApproveBeforeRecordingTransfer() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("15.00"),
        new BigDecimal("1650000.00"),
        new BigDecimal("9350000.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmOnlinePayment("SEPAY-REFUND-TEST", new BigDecimal("11000000.00"), "SEPAY");

    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
    ReflectionTestUtils.setField(service, "jdbcTemplate", jdbc);
    when(jdbc.queryForObject(any(String.class), eq(Integer.class))).thenReturn(7);
    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, customerId))
        .thenReturn(Optional.of(request));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    ReflectionTestUtils.setField(
        service,
        "receivables",
        Optional.of(
            mock(
                com.smartdroneinspection.contracts.repository.InspectorReceivableRepository
                    .class)));
    assertThat(
            occurrence.canRequestFullRefund(
                occurrence.getPaymentConfirmedAt().plusSeconds(604800), 7))
        .isFalse();
    assertThatThrownBy(
            () -> service.requestFullRefund(managerId, requestId, occurrenceId, "error", List.of()))
        .isInstanceOf(BusinessException.class);
    service.requestFullRefund(
        customerId, requestId, occurrenceId, "Accepted by mistake", List.of());
    var refund = occurrence.getRefunds().getFirst();
    UUID id = UUID.randomUUID();
    ReflectionTestUtils.setField(refund, "id", id);
    assertThat(refund.getAmount()).isEqualByComparingTo("11000000");
    assertThat(occurrence.isPayoutHeldForRefund()).isFalse();
    assertThatThrownBy(
            () ->
                service.requestFullRefund(
                    customerId, requestId, occurrenceId, "duplicate", List.of()))
        .isInstanceOf(BusinessException.class);
    var transfer =
        new CompleteOccurrenceRefundRequest(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "BANK-123");
    assertThatThrownBy(
            () ->
                service.completeOccurrenceRefund(managerId, requestId, occurrenceId, id, transfer))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Approve");
    service.approveRefund(managerId, requestId, occurrenceId, id);

    service.completeOccurrenceRefund(managerId, requestId, occurrenceId, id, transfer);
    assertThat(occurrence.getRefundStatus()).isEqualTo("FULL");
    assertThat(occurrence.getInspectorPayoutTransferDue()).isEqualByComparingTo("9350000");
    assertThat(refund.getInspectorPayoutReduction()).isZero();
    assertThat(refund.getPlatformCommissionAdjustment()).isEqualByComparingTo("1650000");
    assertThat(refund.getPlatformAbsorbedAmount()).isEqualByComparingTo("9350000");
    assertThat(occurrence.isPayoutHeldForRefund()).isFalse();
    occurrence.recordPayout("AFTER-REFUND", managerId);
    assertThat(occurrence.getFinalPayoutAmount()).isEqualByComparingTo("9350000");
    assertThatThrownBy(() -> occurrence.recordPayout("TWICE", managerId))
        .isInstanceOf(IllegalStateException.class);
    assertThat(occurrence.canRequestFullRefund(DemoClock.now(), 7)).isFalse();
  }

  @Test
  void refundInitiationDoesNotHoldPayoutAndRefundCompletesAfterPayout() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 10));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(
        "VND",
        new BigDecimal("11000000.00"),
        new BigDecimal("15.00"),
        new BigDecimal("1650000.00"),
        new BigDecimal("9350000.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmOnlinePayment("SEPAY-REFUND-TEST", new BigDecimal("11000000.00"), "SEPAY");

    ServiceRefund partial =
        occurrence.initiateRefund(
            new BigDecimal("2500000.00"),
            "REFUND-001",
            "Service partially cancelled before execution",
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            managerId);
    ReflectionTestUtils.setField(partial, "id", UUID.randomUUID());
    assertThat(partial.getInitiatedByUserId()).isEqualTo(managerId);
    assertThat(partial.getStatus()).isEqualTo(ServiceRefund.RefundStatus.INITIATED);
    assertThat(occurrence.getRefundedAmount()).isEqualByComparingTo("0.00");
    assertThat(occurrence.isPayoutHeldForRefund()).isFalse();
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE);

    assertThatThrownBy(
            () ->
                occurrence.initiateRefund(
                    new BigDecimal("9000000.00"),
                    "REFUND-002",
                    "Would exceed captured amount",
                    BigDecimal.ZERO,
                    new BigDecimal("9000000.00"),
                    managerId))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("An existing refund must be completed or cancelled first");

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    com.smartdroneinspection.contracts.repository.InspectorReceivableRepository receivablesRepo =
        mock(com.smartdroneinspection.contracts.repository.InspectorReceivableRepository.class);
    when(receivablesRepo.findByRefundId(partial.getId())).thenReturn(Optional.empty());
    ReflectionTestUtils.setField(service, "receivables", Optional.of(receivablesRepo));

    service.recordOccurrencePayout(
        managerId,
        requestId,
        occurrenceId,
        new RecordOccurrencePayoutRequest("PAYOUT-001", "Paid while refund is initiated"));
    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(occurrence.getPayout().getPayoutRecordedByUserId()).isEqualTo(managerId);

    service.completeOccurrenceRefund(
        managerId,
        requestId,
        occurrenceId,
        partial.getId(),
        new CompleteOccurrenceRefundRequest(
            new BigDecimal("1000000.00"),
            new BigDecimal("250000.00"),
            new BigDecimal("1250000.00"),
            "BANK-REFUND-001"));
    assertThat(partial.getStatus()).isEqualTo(ServiceRefund.RefundStatus.COMPLETED);
    assertThat(partial.getInspectorReceivableAmount()).isEqualByComparingTo("1000000.00");
    assertThat(partial.getPlatformAbsorbedPlanAmount()).isEqualByComparingTo("1250000.00");
    assertThat(occurrence.getRefundedAmount()).isEqualByComparingTo("2500000.00");
    assertThat(occurrence.getRefundStatus()).isEqualTo("PARTIAL");
    assertThat(occurrence.isPayoutHeldForRefund()).isFalse();
    verify(receivablesRepo)
        .save(any(com.smartdroneinspection.contracts.domain.InspectorReceivable.class));
  }

  @Test
  void payoutRequiresRecorderIdentityAndDoesNotAutoDisburseOnPayment() {
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(),
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    occurrence.snapshotFinance(new BigDecimal("100.00"), null);
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmOnlinePayment("PAY-100", new BigDecimal("100.00"), "SEPAY");

    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.ELIGIBLE);
    assertThat(occurrence.getPayoutReference()).isNull();
    assertThatThrownBy(() -> occurrence.recordPayout("PAYOUT-100", null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Payout recorder is required");
  }

  @Test
  void includesAssetAndPartnerOverviewSummariesAcrossManagerListAndCustomerDetail() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest unclaimed =
        unassignedRequestWithId(requestId, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 1));
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(assetId);
    when(asset.getName()).thenReturn("Can Tho Bridge");
    when(asset.getCode()).thenReturn("CTB-01");
    when(asset.getLocationText()).thenReturn("Can Tho");
    when(assets.findAllById(any())).thenReturn(List.of(asset));
    when(assets.findById(assetId)).thenReturn(Optional.of(asset));
    when(requests.findManagerQueue(managerId)).thenReturn(List.of(unclaimed));

    var managerList = service.list(managerId);
    assertThat(managerList).hasSize(1);
    assertThat(managerList.get(0).assetName()).isEqualTo("Can Tho Bridge");
    assertThat(managerList.get(0).assetCode()).isEqualTo("CTB-01");
    assertThat(managerList.get(0).assetLocationText()).isEqualTo("Can Tho");
    assertThat(managerList.get(0).ownerCustomerName()).isEqualTo("CUSTOMER");
    assertThat(managerList.get(0).canClaim()).isTrue();
    assertThat(managerList.get(0).occurrences()).isEmpty();

    ServiceRequestOccurrence assignedOcc =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-03-01T01:00:00Z"),
            Instant.parse("2027-03-01T03:00:00Z"));
    assignedOcc.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(unclaimed));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(assignedOcc));
    when(partners.findDroneLabels(any()))
        .thenReturn(java.util.Map.of(droneId, "Test Drone · SDI-TEST-001"));

    var customerDetail = service.get(customerId, requestId);
    assertThat(customerDetail.ownerCustomerName()).isNull();
    assertThat(customerDetail.assetName()).isEqualTo("Can Tho Bridge");
    assertThat(customerDetail.assetCode()).isEqualTo("CTB-01");
    assertThat(customerDetail.assetLocationText()).isEqualTo("Can Tho");
    assertThat(customerDetail.occurrences()).hasSize(1);
    assertThat(customerDetail.occurrences().get(0).inspectorName()).isEqualTo("Inspector");
    assertThat(customerDetail.occurrences().get(0).droneLabel())
        .isEqualTo("Test Drone · SDI-TEST-001");
  }

  @Test
  @DisplayName("Assigned manager configures trimmed deduplicated checkpoints before dispatch")
  void assignedManagerUpdatesInspectionItemsBeforeDispatch() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    var response =
        service.updateInspectionItems(
            managerId, requestId, List.of(" Roof membrane ", "Facade glazing", "Roof membrane"));

    assertThat(response.inspectionItems()).containsExactly("Roof membrane", "Facade glazing");
    assertThat(request.getInspectionItems()).containsExactly("Roof membrane", "Facade glazing");
  }

  @Test
  @DisplayName("Manager cannot update request checkpoints after an occurrence is dispatched")
  void managerCannotUpdateInspectionItemsAfterDispatch() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    ServiceRequestOccurrence dispatched =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    dispatched.assign(inspectorId, droneId, UUID.randomUUID(), managerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(dispatched));

    assertThatThrownBy(
            () -> service.updateInspectionItems(managerId, requestId, List.of("Roof membrane")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("after dispatch");
  }

  @Test
  @DisplayName("Dispatch forwards request-configured checkpoints to inspection assignment SPI")
  void dispatchForwardsRequestInspectionItems() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.setInspectionItems(List.of("Thermal sweep", "Anchor bolts"));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    markDepositPaid(request);

    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occurrence.confirmDeposit("DEP-ITEMS", "SEPAY", Instant.now());

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.hasScheduleConflict(any(), any(), any(), any())).thenReturn(false);
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    UUID expectedInspectionId = UUID.randomUUID();
    when(assignment.assign(
            org.mockito.ArgumentMatchers.eq(orgId),
            org.mockito.ArgumentMatchers.eq(assetId),
            org.mockito.ArgumentMatchers.eq(inspectorId),
            org.mockito.ArgumentMatchers.eq(droneId),
            any(),
            any(),
            org.mockito.ArgumentMatchers.eq(managerId),
            org.mockito.ArgumentMatchers.isNull(),
            org.mockito.ArgumentMatchers.eq(List.of("Thermal sweep", "Anchor bolts"))))
        .thenReturn(expectedInspectionId);

    service.assignOccurrence(
        managerId,
        requestId,
        occurrenceId,
        new AssignOccurrenceRequest(
            occurrence.getPlannedStartAt(), occurrence.getPlannedEndAt(), inspectorId, droneId));

    assertThat(occurrence.getInspectionId()).isEqualTo(expectedInspectionId);
  }

  private ServiceRequest request(LocalDate from, LocalDate until) {
    return assignedRequestWithId(UUID.randomUUID(), from, until);
  }

  private ServiceRequest requestWithId(UUID requestId, LocalDate from, LocalDate until) {
    ServiceRequest request = unassignedRequestWithId(requestId, from, until);
    request.claimByManager(managerId, Instant.now());
    return request;
  }

  private ServiceRequest unassignedRequestWithId(UUID requestId, LocalDate from, LocalDate until) {
    if (until.isAfter(from)) {
      until = from;
    }
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            from,
            until,
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null);
    setRequestId(request, requestId);
    return request;
  }

  private ServiceRequest assignedRequestWithId(UUID requestId, LocalDate from, LocalDate until) {
    return requestWithId(requestId, from, until);
  }

  private ServiceRequest recurringRequest(UUID requestId, Integer count, LocalDate endDate) {
    ServiceRequest request =
        new ServiceRequest(
            orgId,
            assetId,
            customerId,
            "Bridge inspection",
            LocalDate.of(2027, 2, 1),
            LocalDate.of(2027, 2, 28),
            "UTC",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.RECURRING,
            "WEEK",
            1,
            count,
            endDate);
    setRequestId(request, requestId);
    request.claimByManager(managerId, Instant.now());
    return request;
  }

  private static void setRequestId(ServiceRequest request, UUID requestId) {
    ReflectionTestUtils.setField(request, "id", requestId);
  }

  private IssueServiceQuoteRequest quote(Instant start, Instant end) {
    return new IssueServiceQuoteRequest(start, end, null, new BigDecimal("150.00"));
  }

  private ServiceRequestQuote quoteEntity(UUID requestId, Instant start, Instant end) {
    ServiceRequestQuote quote =
        new ServiceRequestQuote(requestId, start, end, new BigDecimal("150.00"), managerId);
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());
    return quote;
  }

  @Test
  @DisplayName("Deposit gate blocks occurrence assignment until deposit is settled")
  void assignOccurrenceBlockedWhenDepositPending() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        quoteEntity(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("10000000"));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));

    assertThatThrownBy(
            () ->
                service.assignOccurrence(
                    managerId,
                    requestId,
                    occurrenceId,
                    new AssignOccurrenceRequest(
                        occurrence.getPlannedStartAt(),
                        occurrence.getPlannedEndAt(),
                        inspectorId,
                        droneId)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("deposit");
  }

  @Test
  @DisplayName(
      "Sepay deposit checkout settles 30% recurring deposit and allocates across 3 flights")
  void sepayDepositCheckoutAndWebhookAllocatesAcrossThreeOccurrences() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 3, null);
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"),
            new BigDecimal("10000000"),
            managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");

    ServiceRequestOccurrence occ1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    occ1.snapshotFinance(new BigDecimal("10000000"), new BigDecimal("15.00"));
    ServiceRequestOccurrence occ2 =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-02-08T09:00:00Z"),
            Instant.parse("2027-02-08T10:00:00Z"));
    occ2.snapshotFinance(new BigDecimal("10000000"), new BigDecimal("15.00"));
    ServiceRequestOccurrence occ3 =
        new ServiceRequestOccurrence(
            requestId,
            3,
            Instant.parse("2027-02-15T09:00:00Z"),
            Instant.parse("2027-02-15T10:00:00Z"));
    occ3.snapshotFinance(new BigDecimal("10000000"), new BigDecimal("15.00"));

    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occ1, occ2, occ3));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(sepayGateway.createPaymentLink(
            anyLong(), eq(9_000_000L), anyString(), any(), any(), any()))
        .thenAnswer(
            inv -> {
              long code = inv.getArgument(0);
              return new SepayGateway.SepayPaymentLink(
                  code,
                  "https://qr.sepay.vn/img?acc=123",
                  "SDI" + code,
                  9_000_000L,
                  "link",
                  "PENDING");
            });

    var link = service.createDepositSepayLink(customerId, requestId);
    assertThat(link.amount()).isEqualTo(9_000_000L);
    assertThat(request.getDepositOrderCode()).isEqualTo(link.orderCode());
    assertThat(request.getDepositMethod()).isEqualTo("SEPAY");

    when(occurrences.findWithLockByGatewayOrderCode(link.orderCode())).thenReturn(Optional.empty());
    when(requests.findWithLockByDepositOrderCode(link.orderCode()))
        .thenReturn(Optional.of(request));

    service.applySepayWebhookPayment(link.orderCode(), 9_000_000L, "FT26112901");

    assertThat(request.isDepositPaid()).isTrue();
    assertThat(request.getDepositReference()).isEqualTo("FT26112901");
    assertThat(occ1.getDepositAllocatedAmount()).isEqualByComparingTo("3000000.00");
    assertThat(occ2.getDepositAllocatedAmount()).isEqualByComparingTo("3000000.00");
    assertThat(occ3.getDepositAllocatedAmount()).isEqualByComparingTo("3000000.00");
    verify(events)
        .publishEvent(
            any(com.smartdroneinspection.contracts.events.ContractDepositSettledEvent.class));
  }

  @Test
  @DisplayName(
      "Online deposit renders official PDF transaction receipt and surfaces in Customer & Manager payment history")
  void openDepositReceiptRendersOfficialPdfAndSurfacesInPaymentHistory() throws Exception {
    UUID requestId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Admin")));

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T17:00:00Z"),
            new BigDecimal("10000000"),
            managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("10000000"));
    request.assignDepositSepayOrder(2026112901L);
    request.confirmOnlineDeposit("FT-SEPAY-2026", new BigDecimal("3000000.00"), "SEPAY");

    when(requests.findById(requestId)).thenReturn(Optional.of(request));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());

    var customerReceipt = service.openDepositReceipt(customerId, requestId);
    byte[] customerPdf = customerReceipt.stream().readAllBytes();
    assertThat(customerReceipt.contentType()).isEqualTo("application/pdf");
    assertThat(customerReceipt.fileName()).startsWith("contract-deposit-receipt-");
    assertThat(new String(customerPdf, 0, 5)).isEqualTo("%PDF-");

    var managerReceipt = service.openDepositReceipt(managerId, requestId);
    assertThat(managerReceipt.contentType()).isEqualTo("application/pdf");
    assertThat(managerReceipt.stream().readAllBytes()).startsWith("%PDF-".getBytes());

    var adminReceipt = service.openDepositReceipt(adminId, requestId);
    assertThat(adminReceipt.contentType()).isEqualTo("application/pdf");

    var customerStatement = service.openContractStatement(customerId, requestId);
    assertThat(customerStatement.contentType()).isEqualTo("application/pdf");
    assertThat(customerStatement.fileName()).startsWith("contract-statement-");
    assertThat(customerStatement.stream().readAllBytes()).startsWith("%PDF-".getBytes());
    var managerStatement = service.openContractStatement(managerId, requestId);
    assertThat(managerStatement.contentType()).isEqualTo("application/pdf");
    var adminStatement = service.openContractStatement(adminId, requestId);
    assertThat(adminStatement.contentType()).isEqualTo("application/pdf");

    UUID otherCustomerId = UUID.randomUUID();
    UUID otherOrgId = UUID.randomUUID();
    when(users.findActiveUser(otherCustomerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    otherCustomerId, Set.of(Roles.CUSTOMER), otherOrgId.toString(), "Other")));
    when(requests.findByIdAndOwnerCustomerId(requestId, otherOrgId)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.openDepositReceipt(otherCustomerId, requestId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.openContractStatement(otherCustomerId, requestId))
        .isInstanceOf(BusinessException.class);

    // Settled SEPAY deposit appears in Customer & Manager finance history with downloadable receipt
    when(occurrences.pagePaidByCustomer(eq(orgId), any()))
        .thenReturn(org.springframework.data.domain.Page.empty());
    when(requests.findByOwnerCustomerIdAndDepositStatusOrderByDepositConfirmedAtDesc(
            orgId, ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(request));
    var customerHistory = service.customerFinanceHistory(customerId, 0, 20);
    assertThat(customerHistory.contractDeposits()).hasSize(1);
    assertThat(customerHistory.contractDeposits().getFirst().depositMethod()).isEqualTo("SEPAY");
    assertThat(customerHistory.contractDeposits().getFirst().reference())
        .isEqualTo("FT-SEPAY-2026");
    assertThat(customerHistory.contractDeposits().getFirst().receiptFileName())
        .startsWith("contract-deposit-receipt-");

    when(occurrences.findAllCollectedOrDisbursedForManager()).thenReturn(List.of());
    when(requests.findByDepositStatusOrderByDepositConfirmedAtDesc(
            ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(request));
    var managerHistory = service.managerFinanceHistory(managerId, 0, 20);
    assertThat(managerHistory.contractDeposits()).hasSize(1);
    assertThat(managerHistory.contractDeposits().getFirst().reference()).isEqualTo("FT-SEPAY-2026");
    assertThat(managerHistory.contractDeposits().getFirst().contractTotalAmount())
        .isEqualByComparingTo("10000000");
    assertThat(managerHistory.summary().transactionCount()).isEqualTo(1);
    assertThat(managerHistory.summary().totalDepositCollected()).isEqualByComparingTo("3000000.00");
    assertThat(managerHistory.summary().totalSettlementCollected()).isEqualByComparingTo("0.00");
    assertThat(managerHistory.summary().netPlatformInflow()).isEqualByComparingTo("3000000.00");

    // Admin list & get expose deposit settlement proof while masking commercial quote/contract
    when(requests.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(request));
    var adminList = service.list(adminId);
    assertThat(adminList).hasSize(1);
    assertThat(adminList.getFirst().depositStatus()).isEqualTo(ServiceRequest.DepositStatus.PAID);
    assertThat(adminList.getFirst().depositMethod()).isEqualTo("SEPAY");
    assertThat(adminList.getFirst().depositReceiptFileName())
        .startsWith("contract-deposit-receipt-");
    assertThat(adminList.getFirst().currentQuote()).isNull();
    assertThat(adminList.getFirst().contractFileName()).isNull();
  }

  @Test
  void cancelOccurrenceTransitionsRequestStatusFromAssignedToContractSignedOrCancelled() {
    UUID requestId = UUID.randomUUID();
    UUID occ1Id = UUID.randomUUID();
    UUID occ2Id = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 3, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"),
            new BigDecimal("10000000"),
            managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.markAssigned();

    ServiceRequestOccurrence occ1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T09:00:00Z"),
            Instant.parse("2027-02-01T11:00:00Z"));
    ReflectionTestUtils.setField(occ1, "id", occ1Id);
    ReflectionTestUtils.setField(
        occ1, "status", ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);

    ServiceRequestOccurrence occ2 =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-03-01T09:00:00Z"),
            Instant.parse("2027-03-01T11:00:00Z"));
    ReflectionTestUtils.setField(occ2, "id", occ2Id);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occ1Id)).thenReturn(Optional.of(occ1));
    when(occurrences.findWithLockById(occ2Id)).thenReturn(Optional.of(occ2));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occ1, occ2));

    var afterFirstCancel = service.cancelOccurrence(managerId, requestId, occ1Id, "No permit");
    assertThat(afterFirstCancel.status())
        .isEqualTo(ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED);

    var afterLastCancel = service.cancelOccurrence(managerId, requestId, occ2Id, "Scope ended");
    assertThat(afterLastCancel.status()).isEqualTo(ServiceRequest.ServiceRequestStatus.CANCELLED);
  }

  @Test
  void cancelRemainingPendingOccurrencesPromotesContractSignedToAssigned() {
    UUID requestId = UUID.randomUUID();
    UUID occ1Id = UUID.randomUUID();
    UUID occ2Id = UUID.randomUUID();
    UUID occ3Id = UUID.randomUUID();
    UUID occ4Id = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 1, 31), LocalDate.of(2027, 4, 30));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(
            requestId,
            Instant.parse("2027-01-31T08:00:00Z"),
            Instant.parse("2027-01-31T10:00:00Z"),
            new BigDecimal("10000000"),
            managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");

    ServiceRequestOccurrence occ1 =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-01-31T08:00:00Z"),
            Instant.parse("2027-01-31T10:00:00Z"));
    ReflectionTestUtils.setField(occ1, "id", occ1Id);
    ReflectionTestUtils.setField(
        occ1, "status", ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);

    ServiceRequestOccurrence occ2 =
        new ServiceRequestOccurrence(
            requestId,
            2,
            Instant.parse("2027-02-28T08:00:00Z"),
            Instant.parse("2027-02-28T10:00:00Z"));
    ReflectionTestUtils.setField(occ2, "id", occ2Id);
    ReflectionTestUtils.setField(
        occ2, "status", ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);

    ServiceRequestOccurrence occ3 =
        new ServiceRequestOccurrence(
            requestId,
            3,
            Instant.parse("2027-03-31T08:00:00Z"),
            Instant.parse("2027-03-31T10:00:00Z"));
    ReflectionTestUtils.setField(occ3, "id", occ3Id);

    ServiceRequestOccurrence occ4 =
        new ServiceRequestOccurrence(
            requestId,
            4,
            Instant.parse("2027-04-30T08:00:00Z"),
            Instant.parse("2027-04-30T10:00:00Z"));
    ReflectionTestUtils.setField(occ4, "id", occ4Id);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occ3Id)).thenReturn(Optional.of(occ3));
    when(occurrences.findWithLockById(occ4Id)).thenReturn(Optional.of(occ4));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occ1, occ2, occ3, occ4));

    var afterThirdCancel = service.cancelOccurrence(managerId, requestId, occ3Id, "Reduced scope");
    assertThat(afterThirdCancel.status())
        .isEqualTo(ServiceRequest.ServiceRequestStatus.CONTRACT_SIGNED);

    var afterFourthCancel = service.cancelOccurrence(managerId, requestId, occ4Id, "Reduced scope");
    assertThat(afterFourthCancel.status()).isEqualTo(ServiceRequest.ServiceRequestStatus.ASSIGNED);
  }

  private static void markDepositPaid(ServiceRequest request) {
    request.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("1000.00"));
    request.confirmOnlineDeposit("TEST-DEPOSIT-REF", new BigDecimal("300.00"), "SEPAY");
  }

  private MockMultipartFile pdf(String fileName) {
    return new MockMultipartFile("file", fileName, "application/pdf", "%PDF-e2e".getBytes());
  }

  @Test
  @DisplayName("MF4/DS-04b: duplicate customerAcceptReport while PAYMENT_DUE is rejected (409)")
  void customerAcceptReportRejectsDuplicateAcceptanceWhilePaymentDue() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    UUID versionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 2));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("1000000"), new BigDecimal("15.00"));
    occurrence.acceptReport(versionId, customerId);

    when(requests.findWithLockByIdAndOwnerCustomerId(requestId, orgId))
        .thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(reportAccess.isReportPublished(inspectionId, versionId)).thenReturn(true);

    assertThatThrownBy(
            () -> service.customerAcceptReport(customerId, requestId, occurrenceId, versionId))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(be.code()).isEqualTo("REPORT_ALREADY_ACCEPTED");
            });
  }

  @Test
  @DisplayName(
      "MF4/FE-22: recordOccurrencePayout blocks duplicate external payoutReference across occurrences")
  void recordOccurrencePayoutRejectsDuplicateExternalReferenceAcrossOccurrences() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 2));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("1000000"), new BigDecimal("15.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmPayment("WIRE-DUP-TEST", new BigDecimal("1000000"), managerId);
    occurrence.markPayoutEligible();

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(users.findInspectorPayoutBankDetails(inspectorId))
        .thenReturn(
            Optional.of(new UserAccess.PayoutBankDetails("VCB", "0123456789", "INSPECTOR", null)));
    when(occurrences.existsOtherByPayoutReferenceIgnoreCase(occurrenceId, "PAYOUT-DUP-01"))
        .thenReturn(true);

    assertThatThrownBy(
            () ->
                service.recordOccurrencePayout(
                    managerId,
                    requestId,
                    occurrenceId,
                    new RecordOccurrencePayoutRequest("PAYOUT-DUP-01", "Manual transfer")))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(be.code()).isEqualTo("PAYOUT_REFERENCE_DUPLICATE");
            });
  }

  @Test
  @DisplayName("MF4/FE-22: recordOccurrencePayout allows disbursement while a refund is initiated")
  void recordOccurrencePayoutAllowsDisbursementDuringInitiatedRefund() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 2));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("1000000"), new BigDecimal("15.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmPayment("WIRE-1", new BigDecimal("1000000"), managerId);
    occurrence.initiateRefund(
        new BigDecimal("100000"),
        "REF-REQ-HOLD",
        "Customer dispute",
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        managerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.empty());
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    service.recordOccurrencePayout(
        managerId,
        requestId,
        occurrenceId,
        new RecordOccurrencePayoutRequest("PAYOUT-HOLD-01", "Manual transfer"));

    assertThat(occurrence.getPayoutStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrencePayoutStatus.PAID);
    assertThat(occurrence.isPayoutHeldForRefund()).isFalse();
  }

  @Test
  @DisplayName(
      "MF4/FE-22 & FE-23: CUSTOMER, INSPECTOR, and ADMIN are rejected on payout & refund writes")
  void nonManagerRolesRejectedOnPayoutAndRefundWriteEndpoints() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), "Admin")));

    for (UUID actor : List.of(customerId, inspectorId, adminId)) {
      assertThatThrownBy(
              () ->
                  service.recordOccurrencePayout(
                      actor,
                      requestId,
                      occurrenceId,
                      new RecordOccurrencePayoutRequest("PAYOUT-1", "Manual transfer")))
          .isInstanceOf(BusinessException.class)
          .satisfies(
              ex -> assertThat(((BusinessException) ex).status()).isEqualTo(HttpStatus.FORBIDDEN));

      assertThatThrownBy(
              () ->
                  service.cancelOccurrenceRefund(
                      actor,
                      requestId,
                      occurrenceId,
                      UUID.randomUUID(),
                      new com.smartdroneinspection.contracts.api.dto.request
                          .CancelOccurrenceRefundRequest("Not transferred")))
          .isInstanceOf(BusinessException.class)
          .satisfies(
              ex -> assertThat(((BusinessException) ex).status()).isEqualTo(HttpStatus.FORBIDDEN));
    }
  }

  @Test
  @DisplayName(
      "MF4/DS-04b/MSG49: online checkout is blocked when an unresolved manual wire order is open")
  void createSepayPaymentLinkRejectsWhenManualWireOrderIsOpen() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 2));
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("1000000"), new BigDecimal("15.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.assignSepayOrder(999001L);
    ReflectionTestUtils.setField(occurrence.getPayment(), "paymentMethod", "MANUAL_WIRE");

    when(occurrences.findByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(requests.findByIdAndOwnerCustomerId(requestId, orgId)).thenReturn(Optional.of(request));

    assertThatThrownBy(() -> service.createSepayPaymentLink(customerId, requestId, occurrenceId))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(be.code()).isEqualTo("PAYMENT_ORDER_ALREADY_OPEN");
            });
  }

  @Test
  @DisplayName(
      "MF4/FE-05 & FE-22: getPaymentStatus masks internal finance for CUSTOMER and does not hold payout on refund")
  void getPaymentStatusMasksInternalFinanceForCustomerAndExposesRefundHoldForManager() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();

    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(
            requestId,
            1,
            Instant.parse("2027-02-01T08:00:00Z"),
            Instant.parse("2027-02-01T10:00:00Z"));
    ReflectionTestUtils.setField(occurrence, "id", occurrenceId);
    occurrence.assign(inspectorId, droneId, inspectionId, managerId);
    occurrence.snapshotFinance(new BigDecimal("1000000"), new BigDecimal("15.00"));
    occurrence.acceptReport(UUID.randomUUID(), customerId);
    occurrence.confirmPayment("WIRE-2", new BigDecimal("1000000"), managerId);
    occurrence.initiateRefund(
        new BigDecimal("100000"),
        "REF-REQ-MASK",
        "Partial refund",
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        managerId);

    when(occurrences.findByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    when(users.findUser(customerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(customerId, Set.of(Roles.CUSTOMER), "Customer")));
    when(users.findUser(managerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), "Manager")));

    var customerStatus = service.getPaymentStatus(customerId, inspectionId);
    assertThat(customerStatus.commissionAmount()).isNull();
    assertThat(customerStatus.inspectorNetPayout()).isNull();
    assertThat(customerStatus.payoutStatus()).isNull();
    assertThat(customerStatus.payoutHeldForRefund()).isFalse();

    var managerStatus = service.getPaymentStatus(managerId, inspectionId);
    assertThat(managerStatus.commissionAmount()).isNotNull();
    assertThat(managerStatus.inspectorNetPayout()).isNotNull();
    assertThat(managerStatus.payoutHeldForRefund()).isFalse();
  }

  @Test
  void unpaidSepayInvoiceIsReadableWhenCheckoutIsDisabled() {
    UUID inspectionId = UUID.randomUUID();
    var occurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(), 1, Instant.now(), Instant.now().plusSeconds(3600));
    occurrence.snapshotFinance(new BigDecimal("5000000"), BigDecimal.ZERO);
    occurrence.acceptReport();
    occurrence.assignSepayOrder(12345L);
    when(occurrences.findByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));
    when(sepayGateway.createPaymentLink(anyLong(), anyLong(), anyString(), any(), any(), any()))
        .thenThrow(
            new BusinessException(
                HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_GATEWAY_DISABLED", "Checkout disabled"));

    var details = service.getPaymentStatus(null, inspectionId);

    assertThat(details.paid()).isFalse();
    assertThat(details.paymentStatus()).isEqualTo("PAYMENT_DUE");
    assertThat(details.orderCode()).isEqualTo(12345L);
    assertThat(details.checkoutUrl()).isNull();
  }

  @Test
  void settledSepayPaymentStatusDoesNotRequireAWorkingCheckoutGateway() {
    UUID inspectionId = UUID.randomUUID();
    var occurrence =
        new ServiceRequestOccurrence(
            UUID.randomUUID(), 1, Instant.now(), Instant.now().plusSeconds(3600));
    var total = new BigDecimal("5000000");
    occurrence.snapshotFinance(total, BigDecimal.ZERO);
    occurrence.confirmDeposit("DEP-1", "SEPAY", Instant.now());
    occurrence.acceptReport();
    occurrence.assignSepayOrder(12345L);
    occurrence.confirmOnlinePayment("SEPAY-1", new BigDecimal("3500000"), "SEPAY");
    when(occurrences.findByInspectionId(inspectionId)).thenReturn(Optional.of(occurrence));

    var details = service.getPaymentStatus(null, inspectionId);

    assertThat(details.paid()).isTrue();
    assertThat(details.amount()).isEqualTo(5_000_000L);
    assertThat(details.checkoutUrl()).isNull();
    verifyNoInteractions(sepayGateway);
  }

  @Test
  @DisplayName(
      "MF4/FE-20: disabled Sepay and VNPay gateways fail closed with 503 PAYMENT_GATEWAY_DISABLED")
  void disabledPaymentGatewaysFailClosedWithServiceUnavailable() {
    var disabledSepay = new com.smartdroneinspection.infrastructure.payment.DisabledSepayGateway();
    var disabledVnPay = new com.smartdroneinspection.infrastructure.payment.DisabledVnPayGateway();

    assertThatThrownBy(() -> disabledSepay.createPaymentLink(1L, 100000L, "test", null, null, null))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(be.code()).isEqualTo("PAYMENT_GATEWAY_DISABLED");
            });
    assertThat(disabledSepay.verifyWebhookApiKey("any")).isFalse();

    assertThatThrownBy(
            () -> disabledVnPay.createPaymentUrl(1L, 100000L, "test", "127.0.0.1", "http://ret"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(be.code()).isEqualTo("PAYMENT_GATEWAY_DISABLED");
            });
    assertThat(disabledVnPay.verifySecureHash(Map.of("vnp_TxnRef", "1"), "fake")).isFalse();
  }

  @Test
  void unassignOccurrenceRevertsAssignedOccurrenceAndReopensRequest() {
    UUID requestId = UUID.randomUUID();
    UUID occ1Id = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    Instant start = Instant.parse("2027-02-01T09:00:00Z");
    Instant end = Instant.parse("2027-02-01T11:00:00Z");

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(requestId, start, end, new BigDecimal("5000000"), managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.markAssigned();

    ServiceRequestOccurrence occ1 = new ServiceRequestOccurrence(requestId, 1, start, end);
    ReflectionTestUtils.setField(occ1, "id", occ1Id);
    occ1.assign(UUID.randomUUID(), UUID.randomUUID(), inspectionId, start, end, managerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occ1Id)).thenReturn(Optional.of(occ1));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of(occ1));

    var response = service.unassignOccurrence(managerId, requestId, occ1Id);

    verify(assignment).revokeUnacceptedAssignment(managerId, inspectionId, null);
    verify(messages, never()).saveAndFlush(any(ServiceRequestMessage.class));
    assertThat(occ1.getStatus())
        .isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.PENDING_ASSIGNMENT);
    assertThat(occ1.getInspectorId()).isNull();
    assertThat(occ1.getDroneId()).isNull();
    assertThat(occ1.getInspectionId()).isNull();
    assertThat(occ1.getLastTimeoutCancelledAt()).isNull();
    assertThat(response.status()).isEqualTo(ServiceRequestStatus.CONTRACT_SIGNED);
  }

  @Test
  void unassignOccurrencePropagatesConflictWhenInspectorAlreadyAccepted() {
    UUID requestId = UUID.randomUUID();
    UUID occ1Id = UUID.randomUUID();
    UUID inspectionId = UUID.randomUUID();
    Instant start = Instant.parse("2027-02-01T09:00:00Z");
    Instant end = Instant.parse("2027-02-01T11:00:00Z");

    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 1));
    request.markQuoted();
    ServiceRequestQuote acceptedQuote =
        new ServiceRequestQuote(requestId, start, end, new BigDecimal("5000000"), managerId);
    ReflectionTestUtils.setField(acceptedQuote, "id", UUID.randomUUID());
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract("contracts/requests/" + requestId + "/signed.pdf");
    request.markAssigned();

    ServiceRequestOccurrence occ1 = new ServiceRequestOccurrence(requestId, 1, start, end);
    ReflectionTestUtils.setField(occ1, "id", occ1Id);
    occ1.assign(UUID.randomUUID(), UUID.randomUUID(), inspectionId, start, end, managerId);

    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(occurrences.findWithLockById(occ1Id)).thenReturn(Optional.of(occ1));
    doThrow(
            new BusinessException(
                HttpStatus.CONFLICT,
                "ASSIGNMENT_ALREADY_ACCEPTED",
                "Cannot cancel assignment after the Inspector has accepted it"))
        .when(assignment)
        .revokeUnacceptedAssignment(managerId, inspectionId, null);

    assertThatThrownBy(() -> service.unassignOccurrence(managerId, requestId, occ1Id))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("ASSIGNMENT_ALREADY_ACCEPTED"));
    assertThat(occ1.getStatus()).isEqualTo(ServiceRequestOccurrence.OccurrenceStatus.ASSIGNED);
    verify(occurrences, never()).saveAndFlush(any(ServiceRequestOccurrence.class));
    verify(requests, never()).saveAndFlush(any(ServiceRequest.class));
  }

  @Test
  void allowsMultiDayOneTimeQuoteAndMultiDayDispatchWithinAcceptedWindow() {
    UUID requestId = UUID.randomUUID();
    UUID occurrenceId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 10), LocalDate.of(2027, 2, 10));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());
    when(quotes.saveAndFlush(any(ServiceRequestQuote.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    Instant quoteStart = Instant.parse("2027-02-10T08:00:00Z");
    Instant quoteEnd = Instant.parse("2027-02-12T10:02:00Z");
    when(quotes.findByRequestId(requestId))
        .thenAnswer(invocation -> Optional.of(quoteEntity(requestId, quoteStart, quoteEnd)));
    var quoted = service.saveQuote(managerId, requestId, quote(quoteStart, quoteEnd));

    assertThat(quoted.currentQuote()).isNotNull();
    assertThat(quoted.currentQuote().firstOccurrenceStartAt()).isEqualTo(quoteStart);
    assertThat(quoted.currentQuote().firstOccurrenceEndAt()).isEqualTo(quoteEnd);

    ServiceRequestQuote acceptedQuote = quoteEntity(requestId, quoteStart, quoteEnd);
    request.acceptQuote(acceptedQuote, customerId);
    request.recordSignedContract(
        "contracts/key", "signed.pdf", "application/pdf", 8, "a".repeat(64), managerId);
    markDepositPaid(request);
    ServiceRequestOccurrence occurrence =
        new ServiceRequestOccurrence(requestId, 1, quoteStart, quoteEnd);
    occurrence.confirmDeposit("DEP-MULTI", "SEPAY", Instant.now());

    when(occurrences.findWithLockById(occurrenceId)).thenReturn(Optional.of(occurrence));
    when(occurrences.hasScheduleConflict(any(), any(), any(), any())).thenReturn(false);
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId))
        .thenReturn(List.of(occurrence));
    when(quotes.findByRequestId(requestId)).thenReturn(Optional.of(acceptedQuote));
    when(assignment.assign(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(UUID.randomUUID());

    Instant dispatchStart = Instant.parse("2027-02-10T09:00:00Z");
    Instant dispatchEnd = Instant.parse("2027-02-11T16:00:00Z");
    var assigned =
        service.assignOccurrence(
            managerId,
            requestId,
            occurrenceId,
            new AssignOccurrenceRequest(dispatchStart, dispatchEnd, inspectorId, droneId));

    assertThat(assigned.status()).isEqualTo(ServiceRequestStatus.ASSIGNED);
    assertThat(occurrence.getPlannedStartAt()).isEqualTo(dispatchStart);
    assertThat(occurrence.getPlannedEndAt()).isEqualTo(dispatchEnd);
  }

  @Test
  void rejectsMultiDayQuoteWhenEndTimeFallsBeforeCustomerDailyWindowStart() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request =
        requestWithId(requestId, LocalDate.of(2027, 2, 10), LocalDate.of(2027, 2, 10));
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.saveQuote(
                    managerId,
                    requestId,
                    quote(
                        Instant.parse("2027-02-10T08:00:00Z"),
                        Instant.parse("2027-02-11T06:00:00Z"))))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("OUTSIDE_REQUESTED_WINDOW"));
  }

  @Test
  void allowsMultiDayRecurringQuoteAndRejectsOverlapIntoNextOccurrence() {
    UUID requestId = UUID.randomUUID();
    ServiceRequest request = recurringRequest(requestId, 3, null);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(request));
    when(quotes.findWithLockByRequestId(requestId)).thenReturn(Optional.empty());
    when(quotes.saveAndFlush(any(ServiceRequestQuote.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(requestId)).thenReturn(List.of());
    when(messages.findByRequestIdOrderByCreatedAtAscIdAsc(requestId)).thenReturn(List.of());

    Instant validStart = Instant.parse("2027-02-01T08:00:00Z");
    Instant validEnd = Instant.parse("2027-02-02T16:00:00Z");
    when(quotes.findByRequestId(requestId))
        .thenReturn(Optional.of(quoteEntity(requestId, validStart, validEnd)));
    var valid = service.saveQuote(managerId, requestId, quote(validStart, validEnd));
    assertThat(valid.currentQuote().firstOccurrenceEndAt()).isEqualTo(validEnd);

    ServiceRequest overlappingRequest = recurringRequest(requestId, 3, null);
    when(requests.findWithLockById(requestId)).thenReturn(Optional.of(overlappingRequest));
    assertThatThrownBy(
            () ->
                service.saveQuote(
                    managerId,
                    requestId,
                    quote(
                        Instant.parse("2027-02-01T08:00:00Z"),
                        Instant.parse("2027-02-09T10:00:00Z"))))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.code()).isEqualTo("OUTSIDE_REQUESTED_WINDOW"));
  }
}
