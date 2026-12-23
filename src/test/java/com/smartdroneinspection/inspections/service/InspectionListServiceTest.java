package com.smartdroneinspection.inspections.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetDocument;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.assets.repository.DroneRepository;
import com.smartdroneinspection.inspections.api.dto.response.InspectionPageResponse;
import com.smartdroneinspection.inspections.domain.Inspection;
import com.smartdroneinspection.inspections.repository.FieldSessionRepository;
import com.smartdroneinspection.inspections.repository.InspectionReportRepository;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

class InspectionListServiceTest {

  private static final String SHA_A = "a".repeat(64);
  private static final String SHA_B = "b".repeat(64);
  private static final String SHA_C = "c".repeat(64);

  @Test
  void listPopulatesPrimaryAssetPhotoDocumentIdPreferringAssetPhotoImages() {
    InspectionRepository inspections = mock(InspectionRepository.class);
    InspectionReportRepository reports = mock(InspectionReportRepository.class);
    UserAccess userAccess = mock(UserAccess.class);
    AssetRepository assets = mock(AssetRepository.class);
    DroneRepository drones = mock(DroneRepository.class);
    FieldSessionRepository sessions = mock(FieldSessionRepository.class);

    UUID managerId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    UUID inspectorId = UUID.randomUUID();

    when(userAccess.findActiveUser(managerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), "Manager")));
    when(userAccess.listActiveManagers()).thenReturn(List.of());
    when(userAccess.findUser(any())).thenReturn(Optional.empty());
    when(reports.findByInspectionIdInOrderByVersionNoDesc(any())).thenReturn(List.of());
    when(sessions.findByInspectionIdInOrderByCreatedAtAsc(any())).thenReturn(List.of());

    UUID assetWithPhotoId = UUID.randomUUID();
    Asset assetWithPhoto = buildAsset(assetWithPhotoId, customerId, "AST-1", "Tower A");
    AssetDocument pdfDoc =
        assetWithPhoto.addDocument(
            customerId,
            "BLUEPRINT",
            "plan.pdf",
            "application/pdf",
            1024,
            SHA_A,
            "assets/plan.pdf",
            LocalDate.now());
    ReflectionTestUtils.setField(pdfDoc, "id", UUID.randomUUID());
    AssetDocument genericImg =
        assetWithPhoto.addDocument(
            customerId,
            "OTHER",
            "sketch.png",
            "image/png",
            2048,
            SHA_B,
            "assets/sketch.png",
            LocalDate.now());
    ReflectionTestUtils.setField(genericImg, "id", UUID.randomUUID());
    AssetDocument primaryPhoto =
        assetWithPhoto.addDocument(
            customerId,
            "ASSET_PHOTO",
            "front.jpg",
            "image/jpeg",
            4096,
            SHA_C,
            "assets/front.jpg",
            LocalDate.now());
    UUID primaryPhotoId = UUID.randomUUID();
    ReflectionTestUtils.setField(primaryPhoto, "id", primaryPhotoId);

    UUID assetWithGenericImgId = UUID.randomUUID();
    Asset assetWithGenericImg = buildAsset(assetWithGenericImgId, customerId, "AST-2", "Tower B");
    AssetDocument fallbackImg =
        assetWithGenericImg.addDocument(
            customerId,
            "SITE_MAP",
            "map.png",
            "image/png",
            1500,
            SHA_A,
            "assets/map.png",
            LocalDate.now());
    UUID fallbackImgId = UUID.randomUUID();
    ReflectionTestUtils.setField(fallbackImg, "id", fallbackImgId);

    UUID assetWithoutImgId = UUID.randomUUID();
    Asset assetWithoutImg = buildAsset(assetWithoutImgId, customerId, "AST-3", "Tower C");
    AssetDocument onlyPdf =
        assetWithoutImg.addDocument(
            customerId,
            "BLUEPRINT",
            "spec.pdf",
            "application/pdf",
            1000,
            SHA_A,
            "assets/spec.pdf",
            LocalDate.now());
    ReflectionTestUtils.setField(onlyPdf, "id", UUID.randomUUID());

    Inspection insp1 = buildInspection(customerId, assetWithPhotoId, inspectorId);
    Inspection insp2 = buildInspection(customerId, assetWithGenericImgId, inspectorId);
    Inspection insp3 = buildInspection(customerId, assetWithoutImgId, inspectorId);

    when(inspections.findPageFiltered(
            isNull(),
            isNull(),
            eq(false),
            eq("ALL"),
            eq("CREATED_DESC"),
            eq("MANAGER"),
            any(Instant.class),
            any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(insp1, insp2, insp3)));
    when(assets.findDetailedByIdIn(anyCollection()))
        .thenReturn(List.of(assetWithPhoto, assetWithGenericImg, assetWithoutImg));

    InspectionListService service =
        new InspectionListService(
            inspections, reports, userAccess, assets, Optional.empty(), drones, sessions);

    InspectionPageResponse page = service.list(managerId, 1, 20);

    assertThat(page.items()).hasSize(3);
    assertThat(page.items().get(0).assetPhotoDocumentId()).isEqualTo(primaryPhotoId);
    assertThat(page.items().get(1).assetPhotoDocumentId()).isEqualTo(fallbackImgId);
    assertThat(page.items().get(2).assetPhotoDocumentId()).isNull();
  }

  @Test
  void listDefaultsToPriorityAndForwardsRequestedSortWithUnsortedPageable() {
    InspectionRepository inspections = mock(InspectionRepository.class);
    InspectionReportRepository reports = mock(InspectionReportRepository.class);
    UserAccess userAccess = mock(UserAccess.class);
    UUID managerId = UUID.randomUUID();
    when(userAccess.findActiveUser(managerId))
        .thenReturn(
            Optional.of(new UserAccess.ActiveUser(managerId, Set.of(Roles.MANAGER), "Manager")));
    when(inspections.findPageFiltered(
            any(),
            any(),
            anyBoolean(),
            any(),
            any(),
            any(),
            any(Instant.class),
            any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    InspectionListService service = new InspectionListService(inspections, reports, userAccess);

    service.list(managerId, 2, 10, "needs_action", "amount_desc");
    verify(inspections)
        .findPageFiltered(
            isNull(),
            isNull(),
            eq(false),
            eq("NEEDS_ACTION"),
            eq("AMOUNT_DESC"),
            eq("MANAGER"),
            any(Instant.class),
            eq(org.springframework.data.domain.PageRequest.of(1, 10, Sort.unsorted())));

    service.listWithReports(managerId, 1, 10, "schedule_asc");
    verify(inspections)
        .findPageFiltered(
            isNull(),
            isNull(),
            eq(true),
            eq("ALL"),
            eq("SCHEDULE_ASC"),
            eq("MANAGER"),
            any(Instant.class),
            eq(org.springframework.data.domain.PageRequest.of(0, 10, Sort.unsorted())));

    assertThatThrownBy(() -> service.list(managerId, 1, 10, null, "BOGUS"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(be.code()).isEqualTo("INVALID_SORT_ORDER");
            });
  }

  private static Asset buildAsset(UUID id, UUID ownerCustomerId, String code, String name) {
    Asset asset =
        new Asset(
            ownerCustomerId,
            UUID.randomUUID(),
            code,
            name,
            null,
            "HCMC",
            null,
            null,
            null,
            ownerCustomerId);
    ReflectionTestUtils.setField(asset, "id", id);
    return asset;
  }

  private static Inspection buildInspection(UUID customerId, UUID assetId, UUID inspectorId) {
    Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
    Inspection inspection =
        new Inspection(
            customerId, assetId, inspectorId, null, start, start.plus(2, ChronoUnit.HOURS));
    ReflectionTestUtils.setField(inspection, "id", UUID.randomUUID());
    return inspection;
  }
}
