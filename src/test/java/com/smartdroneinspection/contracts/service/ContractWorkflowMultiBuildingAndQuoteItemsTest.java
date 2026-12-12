package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.Drone;
import com.smartdroneinspection.assets.domain.enums.AssetStatus;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.contracts.api.dto.request.AcceptServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.request.AssignOccurrenceRequest;
import com.smartdroneinspection.contracts.api.dto.request.CreateServiceRequest;
import com.smartdroneinspection.contracts.api.dto.request.IssueServiceQuoteRequest;
import com.smartdroneinspection.contracts.api.dto.response.ServiceRequestResponse;
import com.smartdroneinspection.contracts.domain.InspectionFinanceSettings;
import com.smartdroneinspection.contracts.domain.ServiceRequest;
import com.smartdroneinspection.contracts.domain.ServiceRequest.RequestType;
import com.smartdroneinspection.contracts.domain.ServiceRequestAsset;
import com.smartdroneinspection.contracts.domain.ServiceRequestOccurrence;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuote;
import com.smartdroneinspection.contracts.domain.ServiceRequestQuoteItem;
import com.smartdroneinspection.contracts.gateway.SepayGateway;
import com.smartdroneinspection.contracts.gateway.VnPayGateway;
import com.smartdroneinspection.contracts.repository.ServiceRequestAssetRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestMessageRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestOccurrenceRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteItemRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestQuoteRepository;
import com.smartdroneinspection.contracts.repository.ServiceRequestRepository;
import com.smartdroneinspection.inspections.spi.InspectionReportAccess;
import com.smartdroneinspection.inspections.spi.Mf2InspectionAssignment;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.test.util.ReflectionTestUtils;

class ContractWorkflowMultiBuildingAndQuoteItemsTest {

  private ServiceRequestRepository requests;
  private ServiceRequestAssetRepository requestAssets;
  private ServiceRequestMessageRepository messages;
  private ServiceRequestQuoteRepository quotes;
  private ServiceRequestQuoteItemRepository quoteItems;
  private ServiceRequestOccurrenceRepository occurrences;
  private AssetRepository assets;
  private UserAccess users;
  private PartnerRegistryService partners;
  private Mf2InspectionAssignment assignment;
  private InspectionFinanceSettingsService financeSettingsService;
  private ContractWorkflowService service;

  private final UUID customerId = UUID.randomUUID();
  private final UUID managerId = UUID.randomUUID();
  private final UUID inspectorId = UUID.randomUUID();
  private final UUID droneId = UUID.randomUUID();
  private final UUID b1Id = UUID.randomUUID();
  private final UUID b2Id = UUID.randomUUID();
  private final UUID b3Id = UUID.randomUUID();

  private ServiceRequest storedRequest;
  private final List<ServiceRequestAsset> storedLinks = new ArrayList<>();
  private ServiceRequestQuote storedQuote;
  private final List<ServiceRequestQuoteItem> storedQuoteItems = new ArrayList<>();
  private final List<ServiceRequestOccurrence> storedOccurrences = new ArrayList<>();

  @BeforeEach
  void setUp() {
    requests = mock(ServiceRequestRepository.class);
    requestAssets = mock(ServiceRequestAssetRepository.class);
    messages = mock(ServiceRequestMessageRepository.class);
    quotes = mock(ServiceRequestQuoteRepository.class);
    quoteItems = mock(ServiceRequestQuoteItemRepository.class);
    occurrences = mock(ServiceRequestOccurrenceRepository.class);
    assets = mock(AssetRepository.class);
    users = mock(UserAccess.class);
    partners = mock(PartnerRegistryService.class);
    assignment = mock(Mf2InspectionAssignment.class);
    financeSettingsService = mock(InspectionFinanceSettingsService.class);

    service =
        new ContractWorkflowService(
            requests,
            messages,
            quotes,
            occurrences,
            assets,
            users,
            new Mf2ActorPolicy(),
            partners,
            assignment,
            Optional.of(mock(EvidenceObjectStore.class)),
            financeSettingsService,
            Optional.of(mock(InspectionReportAccess.class)),
            mock(SepayGateway.class),
            mock(VnPayGateway.class),
            null,
            mock(ApplicationEventPublisher.class));
    service.setRequestAssets(Optional.of(requestAssets));
    service.setQuoteItems(Optional.of(quoteItems));

    InspectionFinanceSettings settings = mock(InspectionFinanceSettings.class);
    when(settings.isFullyConfigured()).thenReturn(true);
    when(settings.getCommissionRate()).thenReturn(new BigDecimal("15.00"));
    when(financeSettingsService.getCurrentDepositRate()).thenReturn(new BigDecimal("30.00"));
    when(financeSettingsService.findCurrentSettings()).thenReturn(Optional.of(settings));

    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "CUSTOMER", "Company Customer")));
    when(users.findActiveUser(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), null, "Manager")));
    when(users.findUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId, Set.of(Roles.CUSTOMER), "Company Customer", "cust@test.com")));
    when(users.findUser(managerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    managerId, Set.of(Roles.MANAGER), "Manager", "mgr@test.com")));
    when(users.findUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId, Set.of(Roles.INSPECTOR), "Inspector", "insp@test.com")));
    when(users.findActiveUser(inspectorId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    inspectorId,
                    Set.of(Roles.INSPECTOR),
                    "Inspector",
                    "insp@test.com",
                    "LIC-1",
                    "CLASS_A",
                    Instant.parse("2030-01-01T00:00:00Z"),
                    "lic.pdf",
                    null)));

    Asset b1 = mockAsset(b1Id, "Block A", "BLD-A", "Campus North");
    Asset b2 = mockAsset(b2Id, "Block B", "BLD-B", "Campus South");
    Asset b3 = mockAsset(b3Id, "Block C", "BLD-C", "Campus East");
    List<Asset> allBuildings = List.of(b1, b2, b3);
    when(assets.findAllById(any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Iterable<UUID> ids = inv.getArgument(0);
              List<Asset> found = new ArrayList<>();
              for (UUID id : ids) {
                allBuildings.stream()
                    .filter(a -> a.getId().equals(id))
                    .findFirst()
                    .ifPresent(found::add);
              }
              return found;
            });

    when(requests.saveAndFlush(any(ServiceRequest.class)))
        .thenAnswer(
            inv -> {
              ServiceRequest req = inv.getArgument(0);
              if (req.getId() == null) {
                ReflectionTestUtils.setField(req, "id", UUID.randomUUID());
              }
              storedRequest = req;
              return req;
            });
    when(requests.findById(any()))
        .thenAnswer(
            inv ->
                storedRequest != null && inv.getArgument(0).equals(storedRequest.getId())
                    ? Optional.of(storedRequest)
                    : Optional.empty());
    when(requests.findWithLockById(any()))
        .thenAnswer(
            inv ->
                storedRequest != null && inv.getArgument(0).equals(storedRequest.getId())
                    ? Optional.of(storedRequest)
                    : Optional.empty());
    when(requests.findWithLockByIdAndOwnerCustomerId(any(), any()))
        .thenAnswer(
            inv ->
                storedRequest != null
                        && inv.getArgument(0).equals(storedRequest.getId())
                        && inv.getArgument(1).equals(storedRequest.getOwnerCustomerId())
                    ? Optional.of(storedRequest)
                    : Optional.empty());

    when(requestAssets.saveAll(any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              List<ServiceRequestAsset> items = inv.getArgument(0);
              storedLinks.clear();
              storedLinks.addAll(items);
              return items;
            });
    when(requestAssets.findByRequestIdOrderBySortOrderAsc(any()))
        .thenAnswer(
            inv ->
                storedLinks.stream()
                    .filter(link -> link.getRequestId().equals(inv.getArgument(0)))
                    .sorted(Comparator.comparingInt(ServiceRequestAsset::getSortOrder))
                    .toList());
    when(requestAssets.findByRequestIdInOrderBySortOrderAsc(any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              List<UUID> reqIds = inv.getArgument(0);
              return storedLinks.stream()
                  .filter(link -> reqIds.contains(link.getRequestId()))
                  .sorted(Comparator.comparingInt(ServiceRequestAsset::getSortOrder))
                  .toList();
            });
    when(requests.findManagerQueue(managerId))
        .thenAnswer(inv -> storedRequest != null ? List.of(storedRequest) : List.of());

    when(quotes.saveAndFlush(any(ServiceRequestQuote.class)))
        .thenAnswer(
            inv -> {
              ServiceRequestQuote q = inv.getArgument(0);
              if (q.getId() == null) {
                ReflectionTestUtils.setField(q, "id", UUID.randomUUID());
              }
              storedQuote = q;
              return q;
            });
    when(quotes.findByRequestId(any())).thenAnswer(inv -> Optional.ofNullable(storedQuote));
    when(quotes.findWithLockByRequestId(any())).thenAnswer(inv -> Optional.ofNullable(storedQuote));

    when(quoteItems.saveAll(any()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              List<ServiceRequestQuoteItem> rows = inv.getArgument(0);
              storedQuoteItems.addAll(rows);
              return rows;
            });
    when(quoteItems.findByQuoteIdOrderBySortOrderAsc(any()))
        .thenAnswer(
            inv ->
                storedQuoteItems.stream()
                    .filter(item -> item.getQuoteId().equals(inv.getArgument(0)))
                    .sorted(Comparator.comparingInt(ServiceRequestQuoteItem::getSortOrder))
                    .toList());

    when(occurrences.save(any(ServiceRequestOccurrence.class)))
        .thenAnswer(
            inv -> {
              ServiceRequestOccurrence occ = inv.getArgument(0);
              if (occ.getId() == null) {
                ReflectionTestUtils.setField(occ, "id", UUID.randomUUID());
              }
              storedOccurrences.add(occ);
              return occ;
            });
    when(occurrences.findByRequestIdOrderByOccurrenceIndexAsc(any()))
        .thenAnswer(
            inv ->
                storedOccurrences.stream()
                    .sorted(Comparator.comparingInt(ServiceRequestOccurrence::getOccurrenceIndex))
                    .toList());
    when(occurrences.findWithLockById(any()))
        .thenAnswer(
            inv ->
                storedOccurrences.stream()
                    .filter(occ -> occ.getId().equals(inv.getArgument(0)))
                    .findFirst());
  }

  private Asset mockAsset(UUID id, String name, String code, String loc) {
    Asset asset = mock(Asset.class);
    when(asset.getId()).thenReturn(id);
    when(asset.getName()).thenReturn(name);
    when(asset.getCode()).thenReturn(code);
    when(asset.getLocationText()).thenReturn(loc);
    when(asset.getStatus()).thenReturn(AssetStatus.ACTIVE);
    when(assets.findByIdAndOwnerCustomerId(id, customerId)).thenReturn(Optional.of(asset));
    when(assets.findById(id)).thenReturn(Optional.of(asset));
    return asset;
  }

  @Test
  void multiBuildingRequestWithItemizedQuoteMaterializesAndDispatchesOneInspectionPerBuilding() {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25);
    LocalDate requestedUntil = requestedFrom.plusDays(3);

    CreateServiceRequest createDto =
        new CreateServiceRequest(
            b1Id,
            "Campus multi-building roof & facade audit",
            requestedFrom,
            requestedUntil,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id, b3Id));

    ServiceRequestResponse created = service.create(customerId, createDto);
    assertThat(created.assetIds()).containsExactly(b1Id, b2Id, b3Id);
    assertThat(created.requestAssets()).hasSize(3);
    assertThat(storedLinks).hasSize(3);

    // Manager claims and saves an itemized quote (1.2M + 2x0.8M = 2.8M VND per occurrence).
    ReflectionTestUtils.setField(storedRequest, "assignedManagerId", managerId);
    List<ServiceRequestResponse> managerList = service.list(managerId);
    assertThat(managerList).hasSize(1);
    assertThat(managerList.get(0).assetIds()).containsExactly(b1Id, b2Id, b3Id);
    assertThat(managerList.get(0).requestAssets())
        .extracting(ServiceRequestResponse.ServiceRequestAssetSummary::assetName)
        .containsExactly("Block A", "Block B", "Block C");

    ServiceRequestResponse managerDetail = service.get(managerId, created.id());
    assertThat(managerDetail.assetIds()).containsExactly(b1Id, b2Id, b3Id);
    assertThat(managerDetail.requestAssets()).hasSize(3);
    Instant firstStart =
        requestedFrom.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    Instant firstEnd =
        requestedFrom.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

    IssueServiceQuoteRequest quoteInput =
        new IssueServiceQuoteRequest(
            "3 buildings itemized scope",
            firstStart,
            firstEnd,
            null,
            null,
            List.of(),
            null,
            List.of(
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    "Roof surface scan", new BigDecimal("1200000"), 1),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    "Facade thermal sweep", new BigDecimal("800000"), 2)));

    ServiceRequestResponse quoted = service.saveQuote(managerId, created.id(), quoteInput);
    assertThat(quoted.currentQuote().pricePerOccurrenceVnd()).isEqualByComparingTo("2800000.00");
    assertThat(quoted.currentQuote().lineItems()).hasSize(2);
    assertThat(quoted.inspectionItems())
        .containsExactly("Roof surface scan", "Facade thermal sweep");

    // Customer accepts quote -> materializes 3 occurrences (one per building) -> total 8.4M, 30%
    // deposit 2.52M.
    ServiceRequestResponse accepted =
        service.acceptQuote(
            customerId,
            created.id(),
            new AcceptServiceQuoteRequest(quoted.currentQuote().rowVersion()));
    assertThat(accepted.occurrences()).hasSize(3);
    assertThat(accepted.occurrences())
        .extracting(occ -> occ.assetId())
        .containsExactly(b1Id, b2Id, b3Id);
    assertThat(accepted.occurrences())
        .extracting(occ -> occ.assetName())
        .containsExactly("Block A", "Block B", "Block C");
    assertThat(accepted.depositAmount()).isEqualByComparingTo("2520000.00");

    // Simulate signed contract & deposit paid so occurrences can be dispatched independently per
    // building.
    storedRequest.recordSignedContract("contracts/signed.pdf");
    storedRequest.confirmOnlineDeposit("SEPAY-DEP-1", new BigDecimal("2520000.00"), "SEPAY");
    for (ServiceRequestOccurrence occ : storedOccurrences) {
      occ.confirmDeposit("SEPAY-DEP-1", "SEPAY", Instant.now());
    }
    Drone lockedDrone = mock(Drone.class);
    when(lockedDrone.getId()).thenReturn(droneId);
    when(lockedDrone.getInspectorOwnerId()).thenReturn(inspectorId);
    when(lockedDrone.getSerialNumber()).thenReturn("DRONE-1");
    when(lockedDrone.getModel()).thenReturn("Mavic 3T");
    when(lockedDrone.isEligibleForAssignment()).thenReturn(true);
    when(lockedDrone.isEligibleForAssignment(any())).thenReturn(true);
    when(lockedDrone.getRegistrationExpiresAt()).thenReturn(Instant.parse("2030-01-01T00:00:00Z"));
    when(lockedDrone.getRegistrationNumber()).thenReturn("REG-1");
    when(lockedDrone.getRegistrationFileKey()).thenReturn("reg.pdf");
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
            eq(false),
            eq(false)))
        .thenReturn(
            new PartnerCandidateEvaluation.Result(
                inspectorId,
                droneId,
                "Inspector",
                null,
                "DRONE-1",
                "Mavic 3T",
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
    when(assignment.assign(
            eq(customerId),
            any(UUID.class),
            eq(inspectorId),
            eq(droneId),
            any(Instant.class),
            any(Instant.class),
            eq(managerId),
            isNull(),
            any()))
        .thenAnswer(inv -> UUID.randomUUID());

    for (ServiceRequestOccurrence occ : storedOccurrences) {
      service.assignOccurrence(
          managerId,
          created.id(),
          occ.getId(),
          new AssignOccurrenceRequest(
              occ.getPlannedStartAt(), occ.getPlannedEndAt(), inspectorId, droneId));
    }

    verify(assignment)
        .assign(
            eq(customerId),
            eq(b1Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            any());
    verify(assignment)
        .assign(
            eq(customerId),
            eq(b2Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            any());
    verify(assignment)
        .assign(
            eq(customerId),
            eq(b3Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            any());
  }

  @Test
  void financeHistorySupportsCustomerInspectorManagerAndAdminReadOnlyWithFilters() {
    UUID adminId = UUID.randomUUID();
    when(users.findActiveUser(adminId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(adminId, Set.of(Roles.ADMIN), null, "Admin")));

    LocalDate reqDate = LocalDate.now().plusDays(25);
    ServiceRequest req =
        new ServiceRequest(
            customerId,
            b1Id,
            customerId,
            "Campus audit",
            reqDate,
            reqDate,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null);
    ReflectionTestUtils.setField(req, "id", UUID.randomUUID());
    ServiceRequestQuote quote =
        new ServiceRequestQuote(
            req.getId(),
            "Scope",
            Instant.now().plusSeconds(86400L * 25),
            Instant.now().plusSeconds(86400L * 25 + 3600),
            new BigDecimal("2000000"),
            managerId);
    ReflectionTestUtils.setField(quote, "id", UUID.randomUUID());
    req.markQuoted();
    req.acceptQuote(quote, customerId);
    req.recordSignedContract("contracts/signed.pdf");
    req.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("2000000.00"));
    req.confirmOnlineDeposit("SEPAY-DEP-9", new BigDecimal("600000.00"), "SEPAY");
    storedRequest = req;
    storedQuote = quote;

    ServiceRequestOccurrence occDue =
        new ServiceRequestOccurrence(
            req.getId(), 1, quote.getFirstOccurrenceStartAt(), quote.getFirstOccurrenceEndAt());
    ReflectionTestUtils.setField(occDue, "id", UUID.randomUUID());
    occDue.setAssetId(b2Id);
    occDue.snapshotFinance(new BigDecimal("2000000.00"), new BigDecimal("15.00"));
    occDue.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    occDue.acceptReport(UUID.randomUUID(), customerId);

    ServiceRequestOccurrence occPaid =
        new ServiceRequestOccurrence(
            req.getId(), 2, quote.getFirstOccurrenceStartAt(), quote.getFirstOccurrenceEndAt());
    ReflectionTestUtils.setField(occPaid, "id", UUID.randomUUID());
    occPaid.setAssetId(b1Id);
    occPaid.snapshotFinance(new BigDecimal("2000000.00"), new BigDecimal("15.00"));
    occPaid.assign(inspectorId, droneId, UUID.randomUUID(), managerId);
    occPaid.acceptReport(UUID.randomUUID(), customerId);
    occPaid.confirmOnlinePayment("SEPAY-PAY-1", new BigDecimal("2000000.00"), "SEPAY");

    when(occurrences.findPendingOrDueByCustomer(customerId)).thenReturn(List.of(occDue));
    when(occurrences.pagePaidByCustomer(eq(customerId), any()))
        .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(occPaid)));
    when(occurrences.findAllPaidForManager()).thenReturn(List.of(occPaid));
    when(occurrences.pagePaidForManager(any()))
        .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(occPaid)));
    when(requests.findByOwnerCustomerIdAndDepositStatusOrderByDepositConfirmedAtDesc(
            customerId, ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(req));
    when(requests.findByDepositStatusOrderByDepositConfirmedAtDesc(
            ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(req));
    when(occurrences.pagePaidByInspector(eq(inspectorId), any()))
        .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(occPaid)));

    var custPage =
        service.customerFinanceHistory(customerId, 0, 10, "ALL", "ALL", null, "Block", null, null);
    assertThat(custPage.pendingItems()).hasSize(1);
    assertThat(custPage.content()).hasSize(1);
    assertThat(custPage.content().getFirst().assetName()).isEqualTo("Block A");

    var inspPage =
        service.inspectorFinanceHistory(
            inspectorId, 0, 10, "ALL", "PAYOUT", "ALL", null, null, null);
    assertThat(inspPage.content()).hasSize(1);

    var adminSettlements =
        service.managerFinanceHistory(
            adminId, 0, 10, "REVENUE", "ALL", "SETTLEMENT", "SEPAY", "Block", null, null);
    assertThat(adminSettlements.content()).hasSize(1);
    assertThat(adminSettlements.contractDeposits()).isEmpty();

    var adminAll =
        service.managerFinanceHistory(
            adminId, 0, 10, "REVENUE", "ALL", "ALL", "SEPAY", "Block", null, null);
    assertThat(adminAll.contractDeposits()).hasSize(1);
  }

  @Test
  void blankDescriptionMultiBuildingRequestUsesNeutralBuildingCountTitle() {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25);
    CreateServiceRequest blankDesc =
        new CreateServiceRequest(
            b1Id,
            "   ",
            requestedFrom,
            requestedFrom.plusDays(2),
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id, b3Id));

    ServiceRequestResponse created = service.create(customerId, blankDesc);
    assertThat(created.description()).isEqualTo("3 buildings · Inspection");
  }

  @Test
  void perAssetMultiBuildingQuoteAllocatesSharedFeesAndMaterializesDistinctOccurrenceTotals() {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25);
    LocalDate requestedUntil = requestedFrom.plusDays(3);

    CreateServiceRequest createDto =
        new CreateServiceRequest(
            b1Id,
            "Campus three-building custom scope",
            requestedFrom,
            requestedUntil,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id, b3Id));

    ServiceRequestResponse created = service.create(customerId, createDto);
    ReflectionTestUtils.setField(storedRequest, "assignedManagerId", managerId);
    Instant firstStart =
        requestedFrom.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    Instant firstEnd =
        requestedFrom.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

    IssueServiceQuoteRequest quoteInput =
        new IssueServiceQuoteRequest(
            "3 buildings distinct sizing",
            firstStart,
            firstEnd,
            null,
            null,
            List.of(),
            null,
            List.of(
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b1Id, "Curtain wall scan", "m²", new BigDecimal("10000"), 1200),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b2Id, "Roof sheet scan", "m²", new BigDecimal("8750"), 400),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b3Id, "Cooling tower audit", "cụm", new BigDecimal("2500000"), 1),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    null, "Shared mobilization", "gói", new BigDecimal("500000"), 1)));

    ServiceRequestResponse quoted = service.saveQuote(managerId, created.id(), quoteInput);
    assertThat(quoted.currentQuote().perAssetPricing()).isTrue();
    assertThat(quoted.currentQuote().cycleTotalVnd()).isEqualByComparingTo("18500000.00");
    assertThat(quoted.currentQuote().assetBreakdowns()).hasSize(3);
    assertThat(quoted.currentQuote().assetBreakdowns())
        .extracting(
            b -> b.assetId(),
            b -> b.itemsSubtotalVnd(),
            b -> b.sharedAllocatedVnd(),
            b -> b.totalVnd())
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                b1Id,
                new BigDecimal("12000000.00"),
                new BigDecimal("333333.00"),
                new BigDecimal("12333333.00")),
            org.assertj.core.groups.Tuple.tuple(
                b2Id,
                new BigDecimal("3500000.00"),
                new BigDecimal("97222.00"),
                new BigDecimal("3597222.00")),
            org.assertj.core.groups.Tuple.tuple(
                b3Id,
                new BigDecimal("2500000.00"),
                new BigDecimal("69445.00"),
                new BigDecimal("2569445.00")));
    assertThat(quoted.currentQuote().lineItems().getFirst().unitLabel()).isEqualTo("m²");

    ServiceRequestResponse accepted =
        service.acceptQuote(
            customerId,
            created.id(),
            new AcceptServiceQuoteRequest(quoted.currentQuote().rowVersion()));
    assertThat(accepted.occurrences()).hasSize(3);
    assertThat(accepted.occurrences())
        .extracting(occ -> occ.assetId(), occ -> occ.totalPrice())
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(b1Id, new BigDecimal("12333333.00")),
            org.assertj.core.groups.Tuple.tuple(b2Id, new BigDecimal("3597222.00")),
            org.assertj.core.groups.Tuple.tuple(b3Id, new BigDecimal("2569445.00")));
    // 30% of 18,500,000 = 5,550,000
    assertThat(accepted.depositAmount()).isEqualByComparingTo("5550000.00");
  }

  @Test
  void perAssetQuoteRejectsUnrelatedAssetOrMissingBuildingCoverage() {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25);
    CreateServiceRequest createDto =
        new CreateServiceRequest(
            b1Id,
            "Two-building validation",
            requestedFrom,
            requestedFrom.plusDays(2),
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id));
    ServiceRequestResponse created = service.create(customerId, createDto);
    ReflectionTestUtils.setField(storedRequest, "assignedManagerId", managerId);
    Instant firstStart =
        requestedFrom.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    Instant firstEnd =
        requestedFrom.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

    IssueServiceQuoteRequest foreignAssetQuote =
        new IssueServiceQuoteRequest(
            "Invalid asset",
            firstStart,
            firstEnd,
            null,
            null,
            List.of(),
            null,
            List.of(
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b3Id, "Foreign roof", "m²", new BigDecimal("1000000"), 1)));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> service.saveQuote(managerId, created.id(), foreignAssetQuote))
        .isInstanceOf(com.smartdroneinspection.shared.exception.BusinessException.class)
        .hasMessageContaining("does not belong");

    IssueServiceQuoteRequest missingSecondBuildingQuote =
        new IssueServiceQuoteRequest(
            "Missing building 2",
            firstStart,
            firstEnd,
            null,
            null,
            List.of(),
            null,
            List.of(
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b1Id, "Block A roof", "m²", new BigDecimal("2000000"), 1)));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> service.saveQuote(managerId, created.id(), missingSecondBuildingQuote))
        .isInstanceOf(com.smartdroneinspection.shared.exception.BusinessException.class)
        .hasMessageContaining("positive quoted amount");
  }

  @Test
  void perAssetMultiBuildingIsolatesInspectionItemsAndExcludesSharedFeesFromDispatch() {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(30);
    LocalDate requestedUntil = requestedFrom.plusDays(4);

    CreateServiceRequest createDto =
        new CreateServiceRequest(
            b1Id,
            "Campus isolated inspection items",
            requestedFrom,
            requestedUntil,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id, b3Id));

    ServiceRequestResponse created = service.create(customerId, createDto);
    storedRequest.setInspectionItems(List.of("General structural baseline"));
    ReflectionTestUtils.setField(storedRequest, "assignedManagerId", managerId);
    Instant firstStart =
        requestedFrom.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    Instant firstEnd =
        requestedFrom.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

    IssueServiceQuoteRequest quoteInput =
        new IssueServiceQuoteRequest(
            "3 buildings isolated checkpoints",
            firstStart,
            firstEnd,
            null,
            null,
            List.of(),
            null,
            List.of(
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b1Id, "Curtain wall scan", "m²", new BigDecimal("10000"), 1200, 4, 1),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b2Id, "Roof sheet scan", "100m²", new BigDecimal("500000"), 4),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    b3Id, "Cooling tower audit", "H", new BigDecimal("100000"), 20),
                new IssueServiceQuoteRequest.QuoteLineItemInput(
                    null, "Shared mobilization", "gói", new BigDecimal("500000"), 1)));

    // Shared fee (assetId == null) is excluded from resolvedInspectionItems().
    assertThat(quoteInput.resolvedInspectionItems())
        .containsExactly("Curtain wall scan", "Roof sheet scan", "Cooling tower audit");

    ServiceRequestResponse quoted = service.saveQuote(managerId, created.id(), quoteInput);
    assertThat(quoted.currentQuote().lineItems().getFirst().minPhotos()).isEqualTo(4);
    assertThat(quoted.currentQuote().lineItems().getFirst().minVideos()).isEqualTo(1);
    // Multi-building per-asset quote preserves the customer's original request checklist instead
    // of merging cross-building checkpoints & shared fees into request.inspectionItems.
    assertThat(quoted.inspectionItems()).containsExactly("General structural baseline");

    ServiceRequestResponse accepted =
        service.acceptQuote(
            customerId,
            created.id(),
            new AcceptServiceQuoteRequest(quoted.currentQuote().rowVersion()));
    storedRequest.recordSignedContract("contracts/signed.pdf");
    storedRequest.confirmOnlineDeposit("SEPAY-DEP-ISO", accepted.depositAmount(), "SEPAY");
    for (ServiceRequestOccurrence occ : storedOccurrences) {
      occ.confirmDeposit("SEPAY-DEP-ISO", "SEPAY", Instant.now());
    }

    Drone lockedDrone = mock(Drone.class);
    when(lockedDrone.getId()).thenReturn(droneId);
    when(lockedDrone.getInspectorOwnerId()).thenReturn(inspectorId);
    when(lockedDrone.getSerialNumber()).thenReturn("DRONE-ISO");
    when(lockedDrone.getModel()).thenReturn("Mavic 3T");
    when(lockedDrone.isEligibleForAssignment()).thenReturn(true);
    when(lockedDrone.isEligibleForAssignment(any())).thenReturn(true);
    when(lockedDrone.getRegistrationExpiresAt()).thenReturn(Instant.parse("2030-01-01T00:00:00Z"));
    when(lockedDrone.getRegistrationNumber()).thenReturn("REG-ISO");
    when(lockedDrone.getRegistrationFileKey()).thenReturn("reg.pdf");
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
            eq(false),
            eq(false)))
        .thenReturn(
            new PartnerCandidateEvaluation.Result(
                inspectorId,
                droneId,
                "Inspector",
                null,
                "DRONE-ISO",
                "Mavic 3T",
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
    when(assignment.assign(
            eq(customerId),
            any(UUID.class),
            eq(inspectorId),
            eq(droneId),
            any(Instant.class),
            any(Instant.class),
            eq(managerId),
            isNull(),
            any()))
        .thenAnswer(inv -> UUID.randomUUID());

    when(assignment.assign(
            eq(customerId),
            eq(b1Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            any(),
            any()))
        .thenReturn(UUID.randomUUID());

    for (ServiceRequestOccurrence occ : storedOccurrences) {
      service.assignOccurrence(
          managerId,
          created.id(),
          occ.getId(),
          new AssignOccurrenceRequest(
              occ.getPlannedStartAt(), occ.getPlannedEndAt(), inspectorId, droneId));
    }

    verify(assignment)
        .assign(
            eq(customerId),
            eq(b1Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            eq(List.of("Curtain wall scan")),
            eq(
                List.of(
                    new com.smartdroneinspection.inspections.spi.InspectionItemRequirement(
                        "Curtain wall scan", 4, 1))));
    verify(assignment)
        .assign(
            eq(customerId),
            eq(b2Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            eq(List.of("Roof sheet scan")));
    verify(assignment)
        .assign(
            eq(customerId),
            eq(b3Id),
            eq(inspectorId),
            eq(droneId),
            any(),
            any(),
            eq(managerId),
            isNull(),
            eq(List.of("Cooling tower audit")));
  }

  @Test
  void openDepositReceiptAndFinanceHistoryIncludeAllBuildingsAndOneTimeScope() throws Exception {
    LocalDate requestedFrom = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(25);
    LocalDate requestedUntil = requestedFrom.plusDays(3);

    CreateServiceRequest createDto =
        new CreateServiceRequest(
            b1Id,
            "3 buildings · Inspection",
            requestedFrom,
            requestedUntil,
            "Asia/Ho_Chi_Minh",
            LocalTime.of(8, 0),
            LocalTime.of(17, 0),
            RequestType.ONE_TIME,
            null,
            null,
            null,
            null,
            null,
            List.of(b1Id, b2Id, b3Id));

    ServiceRequestResponse created = service.create(customerId, createDto);
    ReflectionTestUtils.setField(storedRequest, "assignedManagerId", managerId);

    Instant firstStart =
        requestedFrom.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    Instant firstEnd =
        requestedFrom.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();

    ServiceRequestResponse quoted =
        service.saveQuote(
            managerId,
            created.id(),
            new IssueServiceQuoteRequest(
                "3 buildings · Inspection",
                firstStart,
                firstEnd,
                null,
                null,
                List.of(),
                null,
                List.of(
                    new IssueServiceQuoteRequest.QuoteLineItemInput(
                        b1Id, "Scan A", "cụm", new BigDecimal("1000000"), 1),
                    new IssueServiceQuoteRequest.QuoteLineItemInput(
                        b2Id, "Scan B", "cụm", new BigDecimal("2000000"), 1),
                    new IssueServiceQuoteRequest.QuoteLineItemInput(
                        b3Id, "Scan C", "cụm", new BigDecimal("3000000"), 1))));

    when(users.findActiveUser(customerId))
        .thenReturn(
            Optional.of(
                new UserAccess.ActiveUser(
                    customerId,
                    Set.of(Roles.CUSTOMER),
                    "Công ty TNHH Hạ Tầng Demo",
                    "cust@test.com")));

    service.acceptQuote(
        customerId,
        created.id(),
        new AcceptServiceQuoteRequest(quoted.currentQuote().rowVersion()));
    storedRequest.recordSignedContract("contracts/requests/" + created.id() + "/signed.pdf");
    storedRequest.initializeDepositTerms(new BigDecimal("30.00"), new BigDecimal("6000000"));
    storedRequest.assignDepositSepayOrder(1659140205L);
    storedRequest.confirmOnlineDeposit(
        "SEPAY-MOCK-1659140205", new BigDecimal("1800000.00"), "SEPAY");

    when(requests.findByIdAndOwnerCustomerId(created.id(), customerId))
        .thenReturn(Optional.of(storedRequest));

    var receipt = service.openDepositReceipt(customerId, created.id());
    byte[] pdfBytes = receipt.stream().readAllBytes();
    try (PDDocument pdf = PDDocument.load(pdfBytes)) {
      String text = new PDFTextStripper().getText(pdf);
      assertThat(text)
          .contains(
              "Assets (3)",
              "Block A (BLD-A)",
              "Block B (BLD-B)",
              "Block C (BLD-C)",
              "Công ty TNHH Hạ Tầng Demo",
              "One-time (3 flights across 3 assets)")
          .doesNotContain("Recurring", "H# T#ng");
    }

    when(occurrences.pagePaidByCustomer(eq(customerId), any())).thenReturn(Page.empty());
    when(occurrences.findPendingOrDueByCustomer(customerId)).thenReturn(List.of());
    when(requests.findByOwnerCustomerIdAndDepositStatusOrderByDepositConfirmedAtDesc(
            customerId, ServiceRequest.DepositStatus.PAID))
        .thenReturn(List.of(storedRequest));

    var history = service.customerFinanceHistory(customerId, 0, 20);
    assertThat(history.contractDeposits()).hasSize(1);
    assertThat(history.contractDeposits().getFirst().assetName())
        .isEqualTo("Block A, Block B, Block C");
  }
}
