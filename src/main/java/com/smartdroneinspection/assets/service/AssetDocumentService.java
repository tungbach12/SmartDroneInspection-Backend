package com.smartdroneinspection.assets.service;

import com.smartdroneinspection.assets.api.dto.response.AssetDocumentResponse;
import com.smartdroneinspection.assets.config.AssetProperties;
import com.smartdroneinspection.assets.domain.Asset;
import com.smartdroneinspection.assets.domain.AssetDocument;
import com.smartdroneinspection.assets.domain.enums.AssetStatus;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort;
import com.smartdroneinspection.shared.api.MediaCompressionPolicyPort.MediaCompressionPolicy;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.shared.storage.EvidenceObjectStore;
import com.smartdroneinspection.shared.storage.ImageCompressionSupport;
import com.smartdroneinspection.users.UserAccess;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AssetDocumentService {

  private static final Set<String> ALLOWED_TYPES =
      Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");
  private static final long DEFAULT_MAX_SIZE_BYTES = 10L * 1024 * 1024;

  private final AssetRepository assets;
  private final Optional<EvidenceObjectStore> objectStore;
  private final UserAccess userAccess;
  private final AssetProperties properties;
  private final Optional<MediaCompressionPolicyPort> mediaPolicyPort;

  public AssetDocumentService(
      AssetRepository assets,
      Optional<EvidenceObjectStore> objectStore,
      UserAccess userAccess,
      AssetProperties properties) {
    this(assets, objectStore, userAccess, properties, Optional.empty());
  }

  @Autowired
  public AssetDocumentService(
      AssetRepository assets,
      Optional<EvidenceObjectStore> objectStore,
      UserAccess userAccess,
      AssetProperties properties,
      Optional<MediaCompressionPolicyPort> mediaPolicyPort) {
    this.assets = assets;
    this.objectStore = objectStore;
    this.userAccess = userAccess;
    this.properties = properties;
    this.mediaPolicyPort = mediaPolicyPort != null ? mediaPolicyPort : Optional.empty();
  }

  /**
   * Rejects an upload above the caller's configured cap, so the limit is policy rather than a fixed
   * literal.
   */
  private static long requireWithinSizeLimit(long sizeBytes, long maxSizeBytes) {
    if (sizeBytes > maxSizeBytes) {
      throw new BusinessException(
          HttpStatus.PAYLOAD_TOO_LARGE,
          "PAYLOAD_TOO_LARGE",
          "Maximum document size is " + (maxSizeBytes / (1024 * 1024)) + " MB");
    }
    return sizeBytes;
  }

  /** The configured upload cap, falling back to the service default when unset. */
  private long maxSizeBytes() {
    var configured = properties.getDocumentMaxFileSize();
    return configured == null ? DEFAULT_MAX_SIZE_BYTES : configured.toBytes();
  }

  @Transactional
  public AssetDocumentResponse upload(
      UUID actorId,
      UUID assetId,
      MultipartFile file,
      String documentType,
      LocalDate documentDate,
      boolean primaryImage) {
    Asset asset = requireOwnedAssetForWrite(actorId, assetId);
    if (asset.getStatus() != AssetStatus.ACTIVE) {
      throw new BusinessException(
          HttpStatus.CONFLICT, "INVALID_STATE", "Documents can only be added to active assets");
    }
    String contentType = file.getContentType() == null ? "" : file.getContentType();
    if (primaryImage && !contentType.startsWith("image/")) {
      throw new BusinessException(
          HttpStatus.UNSUPPORTED_MEDIA_TYPE,
          "UNSUPPORTED_MEDIA_TYPE",
          "Asset photo must be an image");
    }
    if (!ALLOWED_TYPES.contains(contentType)) {
      throw new BusinessException(
          HttpStatus.UNSUPPORTED_MEDIA_TYPE,
          "UNSUPPORTED_MEDIA_TYPE",
          "Allowed types: png, jpeg, webp, pdf");
    }
    byte[] content;
    try {
      content = file.getBytes();
    } catch (IOException ex) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Unreadable file");
    }
    requireWithinSizeLimit(content.length, maxSizeBytes());

    byte[] storedBytes = content;
    String storedContentType = contentType;
    String storedFileName = sanitizeFileName(file.getOriginalFilename());
    if (contentType.startsWith("image/")) {
      MediaCompressionPolicy mediaPolicy =
          mediaPolicyPort
              .map(MediaCompressionPolicyPort::getMediaCompressionPolicy)
              .orElseGet(MediaCompressionPolicy::defaults);
      ImageCompressionSupport.OptimizedImage optimized;
      try {
        optimized = ImageCompressionSupport.optimizeImage(content, contentType, mediaPolicy);
      } catch (IOException ex) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "VALIDATION_FAILED",
            "The uploaded file is not a readable " + contentType + " image");
      }
      if (optimized == null || optimized.bytes() == null || optimized.bytes().length == 0) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "VALIDATION_FAILED",
            "The uploaded file is not a readable " + contentType + " image");
      }
      storedBytes = optimized.bytes();
      storedContentType = optimized.contentType();
      storedFileName =
          sanitizeFileName(
              ImageCompressionSupport.normalizeFileNameExtension(
                  storedFileName, storedContentType));
    }

    String objectKey = "assets/" + assetId + "/documents/" + UUID.randomUUID();
    EvidenceObjectStore store = requireObjectStore();
    try {
      store.put(
          objectKey, storedContentType, storedBytes.length, new ByteArrayInputStream(storedBytes));
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is unavailable");
    }

    AssetDocument document =
        asset.addDocument(
            actorId,
            primaryImage ? "ASSET_PHOTO" : documentType,
            storedFileName,
            storedContentType,
            storedBytes.length,
            sha256(storedBytes),
            objectKey,
            documentDate);
    assets.saveAndFlush(asset);
    return toResponse(document);
  }

  @Transactional(readOnly = true)
  public List<AssetDocumentResponse> list(UUID actorId, UUID assetId) {
    Asset asset = requireOwnedAsset(actorId, assetId);
    return asset.getDocuments().stream().map(this::toResponse).toList();
  }

  @Transactional(readOnly = true)
  public DocumentContent open(UUID actorId, UUID assetId, UUID documentId) {
    Asset asset = requireOwnedAsset(actorId, assetId);
    AssetDocument document =
        asset.getDocuments().stream()
            .filter(d -> d.getId().equals(documentId))
            .findFirst()
            .orElseThrow(
                () ->
                    new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Document not found"));
    try {
      return new DocumentContent(
          document.getContentType(),
          document.getFileName(),
          requireObjectStore().open(document.getObjectKey()));
    } catch (IOException ex) {
      throw new BusinessException(
          HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is unavailable");
    }
  }

  private EvidenceObjectStore requireObjectStore() {
    return objectStore.orElseThrow(
        () ->
            new BusinessException(
                HttpStatus.BAD_GATEWAY, "STORAGE_UNAVAILABLE", "Object storage is not configured"));
  }

  private Asset requireOwnedAsset(UUID actorId, UUID assetId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (actor.hasRole("ADMIN") || actor.hasRole("MANAGER")) {
      return assets
          .findDetailedById(assetId)
          .orElseThrow(
              () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset not found"));
    }
    if (actor.ownerCustomerId() == null) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "No customer ownership scope");
    }
    return assets
        .findDetailedByIdAndOwnerCustomerId(assetId, actor.ownerCustomerId())
        .orElseThrow(
            () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset not found"));
  }

  /**
   * Document upload is a customer-owned write. Platform staff keep read-only oversight through
   * {@link #list} and {@link #open}; they cannot add or replace a customer's evidence.
   */
  private Asset requireOwnedAssetForWrite(UUID actorId, UUID assetId) {
    UserAccess.ActiveUser actor = requireActive(actorId);
    if (!actor.hasRole("CUSTOMER") || actor.ownerCustomerId() == null) {
      throw new BusinessException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the owning customer can add asset documents");
    }
    return assets
        .findDetailedByIdAndOwnerCustomerId(assetId, actor.ownerCustomerId())
        .orElseThrow(
            () -> new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Asset not found"));
  }

  private UserAccess.ActiveUser requireActive(UUID actorId) {
    return userAccess
        .findActiveUser(actorId)
        .orElseThrow(
            () -> new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "User is not active"));
  }

  private static String sanitizeFileName(String name) {
    if (name == null || name.isBlank()) {
      return "document";
    }
    String cleaned = name.replaceAll("[\\\\/\\r\\n]", "_");
    return cleaned.length() > 500 ? cleaned.substring(0, 500) : cleaned;
  }

  private static String sha256(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private AssetDocumentResponse toResponse(AssetDocument document) {
    return new AssetDocumentResponse(
        document.getId(),
        document.getDocumentType(),
        document.getFileName(),
        document.getContentType(),
        document.getSizeBytes(),
        document.getChecksumSha256(),
        document.getDocumentDate(),
        document.getCreatedAt());
  }

  public record DocumentContent(String contentType, String fileName, InputStream stream) {}
}
