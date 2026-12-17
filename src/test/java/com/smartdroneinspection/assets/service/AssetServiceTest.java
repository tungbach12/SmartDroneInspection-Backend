package com.smartdroneinspection.assets.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.api.dto.request.CreateAssetRequest;
import com.smartdroneinspection.assets.api.dto.request.UpdateAssetRequest;
import com.smartdroneinspection.assets.api.dto.response.AirspaceEvaluationResponse;
import com.smartdroneinspection.assets.api.dto.response.AirspaceZoneResponse;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetCategory;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.shared.api.AssetInspectionUsagePort;
import com.smartdroneinspection.shared.api.GeoPoint;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

class AssetServiceTest {

  private AssetRepository assets;
  private AssetCategoryRepository categories;
  private UserAccess userAccess;
  private AirspaceAdvisoryService airspaceAdvisory;
  private AssetInspectionUsagePort assetInspectionUsage;
  private AssetService service;

  private final UUID actorId = UUID.randomUUID();
  private final UUID assetId = UUID.randomUUID();
  private final UUID categoryId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    assets = mock(AssetRepository.class);
    categories = mock(AssetCategoryRepository.class);
    userAccess = mock(UserAccess.class);
    airspaceAdvisory = mock(AirspaceAdvisoryService.class);
    assetInspectionUsage = mock(AssetInspectionUsagePort.class);
    service =
        new AssetService(
            assets, categories, null, userAccess, airspaceAdvisory, assetInspectionUsage);

    when(userAccess.findActiveUser(actorId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(actorId, Set.of(Roles.CUSTOMER), "Customer")));
  }

  @Test
  void updateSingleCoordinateStillValidatesNoFlyZoneAndPreservesCoordinatesInLocationJson() {
    Asset asset =
        new Asset(
            actorId,
            categoryId,
            "BR-01",
            "Bridge",
            "Main",
            "District 1",
            BigDecimal.valueOf(10.5500),
            BigDecimal.valueOf(106.6519),
            null,
            actorId);
    ReflectionTestUtils.setField(asset, "id", assetId);
    when(assets.findByIdAndOwnerCustomerId(assetId, actorId)).thenReturn(Optional.of(asset));
    when(assets.saveAndFlush(any(Asset.class))).thenAnswer(inv -> inv.getArgument(0));

    // Updating only latitude into a No-Fly Zone while keeping existing longitude is blocked
    BigDecimal noFlyLat = BigDecimal.valueOf(10.8188);
    when(airspaceAdvisory.evaluate(noFlyLat, BigDecimal.valueOf(106.6519)))
        .thenReturn(
            new AirspaceEvaluationResponse(
                noFlyLat,
                BigDecimal.valueOf(106.6519),
                "NO_FLY_ZONE",
                "NO_FLY",
                "Blocked",
                null,
                List.of(
                    new AirspaceZoneResponse(
                        "TSN",
                        "Tan Son Nhat",
                        "HCMC",
                        "NO_FLY_ZONE",
                        noFlyLat,
                        BigDecimal.valueOf(106.6519),
                        5000,
                        0,
                        "BQP",
                        "QĐ 18/2020",
                        "Blocked",
                        0L)),
                List.of()));

    UpdateAssetRequest moveIntoNoFly =
        new UpdateAssetRequest(null, null, null, noFlyLat, null, null);

    assertThatThrownBy(() -> service.update(actorId, assetId, moveIntoNoFly))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("NO_FLY_ZONE_RESTRICTION"));

    // Updating only locationText keeps existing latitude & longitude in location JSON
    when(airspaceAdvisory.evaluate(BigDecimal.valueOf(10.5500), BigDecimal.valueOf(106.6519)))
        .thenReturn(
            new AirspaceEvaluationResponse(
                BigDecimal.valueOf(10.5500),
                BigDecimal.valueOf(106.6519),
                "CLEAR_ZONE",
                "CLEAR",
                "Clear",
                null,
                List.of(),
                List.of()));
    UpdateAssetRequest updateLabelOnly =
        new UpdateAssetRequest(null, null, "Updated District", null, null, null);
    var updated = service.update(actorId, assetId, updateLabelOnly);
    assertThat(updated.locationText()).isEqualTo("Updated District");
    assertThat(updated.latitude()).isEqualByComparingTo("10.55");
    assertThat(updated.longitude()).isEqualByComparingTo("106.6519");
  }

  @Test
  void adminCannotEditInspectionCheckpoints() {
    when(userAccess.findActiveUser(actorId))
        .thenReturn(Optional.of(new UserAccess.ActiveUser(actorId, Set.of(Roles.ADMIN), "Admin")));

    assertThatThrownBy(() -> service.updateInspectionItems(actorId, assetId, List.of("Deck")))
        .isInstanceOf(BusinessException.class)
        .satisfies(ex -> assertThat(((BusinessException) ex).code()).isEqualTo("FORBIDDEN"));
  }

  @Test
  void exposesCheckpointLockOnAssetDetail() {
    Asset asset = ownedAsset();
    when(assets.findByIdAndOwnerCustomerId(assetId, actorId)).thenReturn(Optional.of(asset));
    when(assetInspectionUsage.hasInspection(assetId)).thenReturn(true);

    var response = service.get(actorId, assetId);

    assertThat(response.checkpointsLocked()).isTrue();
  }

  @Test
  void resolvesCheckpointLockForTheWholeAssetPageWithOneLookup() {
    Asset asset = ownedAsset();
    when(assets.findByOwnerCustomerId(eq(actorId), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(asset), PageRequest.of(0, 10), 1));
    when(assetInspectionUsage.inspectedAssetIds(any())).thenReturn(Set.of(assetId));

    var response = service.list(actorId, 1, 10, null);

    assertThat(response.items())
        .singleElement()
        .satisfies(item -> assertThat(item.checkpointsLocked()).isTrue());
    verify(assetInspectionUsage).inspectedAssetIds(any());
  }

  @Test
  void locksInspectionCheckpointsOnceAnInspectionExists() {
    Asset asset =
        new Asset(
            actorId,
            categoryId,
            "BR-02",
            "Bridge",
            "Main",
            "District 1",
            BigDecimal.valueOf(10.5500),
            BigDecimal.valueOf(106.6519),
            null,
            actorId);
    ReflectionTestUtils.setField(asset, "id", assetId);
    when(assets.findByIdAndOwnerCustomerId(assetId, actorId)).thenReturn(Optional.of(asset));
    when(assetInspectionUsage.hasInspection(assetId)).thenReturn(true);

    assertThatThrownBy(
            () -> service.updateInspectionItems(actorId, assetId, List.of("New checkpoint")))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex ->
                assertThat(((BusinessException) ex).code()).isEqualTo("INSPECTION_HISTORY_EXISTS"));
  }

  @Test
  void listsAssetsFilteredByStatusAndSearchForCustomerAndManagerWithSummaryCounts() {
    Asset active = ownedAsset();
    active.setInspectionItems(List.of("Roof"));
    when(assets.findByOwnerCustomerIdAndStatus(
            eq(actorId),
            eq(com.smartdroneinspection.assets.domain.enums.AssetStatus.ACTIVE),
            any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(active), PageRequest.of(0, 8), 1));
    when(assets.countByOwnerCustomerId(actorId)).thenReturn(3L);
    when(assets.countByOwnerCustomerIdAndStatus(
            actorId, com.smartdroneinspection.assets.domain.enums.AssetStatus.ACTIVE))
        .thenReturn(2L);
    when(assets.countByOwnerCustomerIdWithCheckpoints(actorId)).thenReturn(1L);

    var customerPage =
        service.list(
            actorId, 1, 8, null, com.smartdroneinspection.assets.domain.enums.AssetStatus.ACTIVE);
    assertThat(customerPage.totalCount()).isEqualTo(1L);
    assertThat(customerPage.allCount()).isEqualTo(3L);
    assertThat(customerPage.activeCount()).isEqualTo(2L);
    assertThat(customerPage.checkpointsConfiguredCount()).isEqualTo(1L);

    UUID managerId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), "Mgr")));
    when(assets.searchAllByStatus(
            eq(com.smartdroneinspection.assets.domain.enums.AssetStatus.RETIRED),
            eq("BR-03"),
            any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(active), PageRequest.of(0, 8), 1));
    when(assets.count()).thenReturn(5L);
    when(assets.countByStatus(com.smartdroneinspection.assets.domain.enums.AssetStatus.ACTIVE))
        .thenReturn(4L);
    when(assets.countAllWithCheckpoints()).thenReturn(2L);

    var managerPage =
        service.list(
            managerId,
            1,
            8,
            " BR-03 ",
            com.smartdroneinspection.assets.domain.enums.AssetStatus.RETIRED);
    assertThat(managerPage.totalCount()).isEqualTo(1L);
    assertThat(managerPage.allCount()).isEqualTo(5L);
    assertThat(managerPage.activeCount()).isEqualTo(4L);
    assertThat(managerPage.checkpointsConfiguredCount()).isEqualTo(2L);
  }

  @Test
  void createAssetWithBoundaryPolygonDerivesCentroidAndAreaAndBlocksNoFlyOverlap() {
    List<GeoPoint> clearPoly =
        List.of(
            new GeoPoint(10.5500, 106.8500),
            new GeoPoint(10.5510, 106.8500),
            new GeoPoint(10.5510, 106.8510),
            new GeoPoint(10.5500, 106.8510));
    AssetCategory cat = new AssetCategory("CAT-1", "Building", "Building structures", true);
    ReflectionTestUtils.setField(cat, "id", categoryId);
    when(categories.findById(categoryId)).thenReturn(Optional.of(cat));
    when(assets.existsByOwnerCustomerIdAndCode(actorId, "POLY-01")).thenReturn(false);
    when(assets.saveAndFlush(any(Asset.class)))
        .thenAnswer(
            inv -> {
              Asset a = inv.getArgument(0);
              ReflectionTestUtils.setField(a, "id", assetId);
              return a;
            });
    when(airspaceAdvisory.evaluatePolygon(any(), any(), eq(clearPoly)))
        .thenReturn(
            new AirspaceEvaluationResponse(
                BigDecimal.valueOf(10.5505),
                BigDecimal.valueOf(106.8505),
                "CLEAR_ZONE",
                "AIRSPACE_CLEAR",
                "Clear",
                null,
                List.of(),
                List.of()));

    CreateAssetRequest createReq =
        new CreateAssetRequest(
            "POLY-01",
            "Campus Block",
            null,
            categoryId,
            "HCMC",
            null,
            null,
            null,
            List.of("Roof"),
            null,
            null,
            clearPoly);
    var created = service.create(actorId, createReq);
    assertThat(created.boundaryPolygon()).hasSize(4);
    assertThat(created.latitude()).isNotNull();
    assertThat(created.footprintAreaSquareMeters().doubleValue()).isGreaterThan(10_000.0);

    List<GeoPoint> noFlyPoly =
        List.of(
            new GeoPoint(10.8180, 106.6510),
            new GeoPoint(10.8190, 106.6510),
            new GeoPoint(10.8190, 106.6520));
    when(airspaceAdvisory.evaluatePolygon(any(), any(), eq(noFlyPoly)))
        .thenReturn(
            new AirspaceEvaluationResponse(
                BigDecimal.valueOf(10.8185),
                BigDecimal.valueOf(106.6515),
                "NO_FLY_ZONE",
                "MSG28",
                "Blocked",
                null,
                List.of(),
                List.of()));
    CreateAssetRequest blockedReq =
        new CreateAssetRequest(
            "POLY-02",
            "Restricted Block",
            null,
            categoryId,
            "HCMC",
            null,
            null,
            null,
            List.of(),
            null,
            null,
            noFlyPoly);
    assertThatThrownBy(() -> service.create(actorId, blockedReq))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("NO_FLY_ZONE_RESTRICTION"));

    CreateAssetRequest outsidePinReq =
        new CreateAssetRequest(
            "POLY-OUT",
            "Disjoint Pin Block",
            null,
            categoryId,
            "HCMC",
            BigDecimal.valueOf(10.5600),
            BigDecimal.valueOf(106.8600),
            null,
            List.of(),
            null,
            null,
            clearPoly);
    assertThatThrownBy(() -> service.create(actorId, outsidePinReq))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("VALIDATION_FAILED"));
  }

  @Test
  void updateAssetRejectsCoordinatesOutsideBoundaryPolygon() {
    List<GeoPoint> existingPoly =
        List.of(
            new GeoPoint(10.5500, 106.8500),
            new GeoPoint(10.5510, 106.8500),
            new GeoPoint(10.5510, 106.8510),
            new GeoPoint(10.5500, 106.8510));
    Asset asset = ownedAsset();
    asset.setBoundaryPolygon(existingPoly);
    when(assets.findByIdAndOwnerCustomerId(assetId, actorId)).thenReturn(Optional.of(asset));

    UpdateAssetRequest movePinOutside =
        new UpdateAssetRequest(
            null, null, null, BigDecimal.valueOf(10.5600), BigDecimal.valueOf(106.8600), null);
    assertThatThrownBy(() -> service.update(actorId, assetId, movePinOutside))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> assertThat(((BusinessException) ex).code()).isEqualTo("VALIDATION_FAILED"));
  }

  private Asset ownedAsset() {
    Asset asset =
        new Asset(
            actorId,
            categoryId,
            "BR-03",
            "Bridge",
            "Main",
            "District 1",
            BigDecimal.valueOf(10.5500),
            BigDecimal.valueOf(106.6519),
            null,
            actorId);
    ReflectionTestUtils.setField(asset, "id", assetId);
    return asset;
  }
}
