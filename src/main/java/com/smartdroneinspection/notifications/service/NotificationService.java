package com.smartdroneinspection.notifications.service;

import com.smartdroneinspection.notifications.api.dto.response.NotificationMarkAllReadResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationPageResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationResponse;
import com.smartdroneinspection.notifications.api.dto.response.NotificationUnreadCountResponse;
import com.smartdroneinspection.notifications.domain.Notification;
import com.smartdroneinspection.notifications.repository.NotificationRepository;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import com.smartdroneinspection.users.UserAccess.ActiveUser;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

  private static final int MAX_PAGE_SIZE = 100;
  private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"));
  private static final List<String> MESSAGE_TOKENS = List.of("CHAT", "MESSAGE");
  private static final List<String> WARNING_TOKENS =
      List.of(
          "DECLINE",
          "ABORT",
          "OVERDUE",
          "HUNG",
          "REJECT",
          "RETURN",
          "EXPIRE",
          "TIMEOUT",
          "REVOKED",
          "CANCEL",
          "FAILED",
          "SECURITY",
          "CLARIFICATION",
          "WITHDRAWN");
  private static final List<String> PAYMENT_TOKENS =
      List.of(
          "PAY", "DEPOSIT", "REMITTANCE", "INVOICE", "SETTLEMENT", "QUOTE", "REFUND", "RECEIVABLE");
  private static final List<String> MISSION_TOKENS =
      List.of(
          "INSPECTION", "FIELD_SESSION", "REPORT", "ASSIGN", "VIDEO", "CONTRACT", "FLIGHT_PERMIT");

  private final NotificationRepository notificationRepository;
  private final UserAccess userAccess;

  public NotificationService(NotificationRepository notificationRepository, UserAccess userAccess) {
    this.notificationRepository = notificationRepository;
    this.userAccess = userAccess;
  }

  @Transactional(readOnly = true)
  public NotificationPageResponse list(UUID userId, int page, int pageSize, boolean unreadOnly) {
    return list(userId, page, pageSize, unreadOnly, null);
  }

  @Transactional(readOnly = true)
  public NotificationPageResponse list(
      UUID userId, int page, int pageSize, boolean unreadOnly, String categoryFilter) {
    ActiveUser actor = requireActiveUser(userId);
    CategoryFilter category = CategoryFilter.parse(categoryFilter);
    int safePage = Math.max(1, page);
    int safePageSize = clampPageSize(pageSize);

    PageRequest pageRequest = PageRequest.of(safePage - 1, safePageSize);
    Page<Notification> pagedResult;

    if (category == CategoryFilter.ALL) {
      if (unreadOnly) {
        pagedResult =
            notificationRepository.findByRecipientUserIdAndReadAtIsNullOrderByCreatedAtDesc(
                actor.id(), pageRequest);
      } else {
        pagedResult =
            notificationRepository.findByRecipientUserIdOrderByCreatedAtDesc(
                actor.id(), pageRequest);
      }
    } else {
      PageRequest sortedPageRequest = PageRequest.of(safePage - 1, safePageSize, NEWEST_FIRST);
      pagedResult =
          notificationRepository.findAll(
              buildSpecification(actor.id(), unreadOnly, category), sortedPageRequest);
    }

    List<NotificationResponse> items =
        pagedResult.getContent().stream().map(NotificationResponse::from).toList();

    return new NotificationPageResponse(
        items, safePage, safePageSize, pagedResult.getTotalElements(), pagedResult.getTotalPages());
  }

  @Transactional(readOnly = true)
  public NotificationUnreadCountResponse unreadCount(UUID userId) {
    ActiveUser actor = requireActiveUser(userId);
    long count = notificationRepository.countByRecipientUserIdAndReadAtIsNull(actor.id());
    return new NotificationUnreadCountResponse(count);
  }

  @Transactional
  public NotificationResponse markRead(UUID userId, UUID notificationId) {
    ActiveUser actor = requireActiveUser(userId);
    Notification notification =
        notificationRepository
            .findByIdAndRecipientUserId(notificationId, actor.id())
            .orElseThrow(
                () ->
                    new BusinessException(
                        HttpStatus.NOT_FOUND,
                        "NOTIFICATION_NOT_FOUND",
                        "Notification not found or access denied"));

    notification.markRead();
    Notification saved = notificationRepository.save(notification);
    return NotificationResponse.from(saved);
  }

  @Transactional
  public NotificationMarkAllReadResponse markAllRead(UUID userId) {
    ActiveUser actor = requireActiveUser(userId);
    int updatedCount =
        notificationRepository.markAllReadByRecipientUserId(actor.id(), Instant.now());
    return new NotificationMarkAllReadResponse(updatedCount);
  }

  private static Specification<Notification> buildSpecification(
      UUID userId, boolean unreadOnly, CategoryFilter category) {
    return (root, query, builder) -> {
      var predicates = new java.util.ArrayList<Predicate>();
      predicates.add(builder.equal(root.get("recipientUserId"), userId));
      if (unreadOnly) {
        predicates.add(builder.isNull(root.get("readAt")));
      }
      Expression<String> upperType = builder.upper(root.get("eventType"));
      Predicate isMessage = matchesAnyToken(builder, upperType, MESSAGE_TOKENS);
      Predicate isWarning =
          builder.and(builder.not(isMessage), matchesAnyToken(builder, upperType, WARNING_TOKENS));
      Predicate isPayment =
          builder.and(
              builder.not(isMessage),
              builder.not(isWarning),
              matchesAnyToken(builder, upperType, PAYMENT_TOKENS));
      Predicate isMission =
          builder.and(
              builder.not(isMessage),
              builder.not(isWarning),
              builder.not(isPayment),
              matchesAnyToken(builder, upperType, MISSION_TOKENS));
      switch (category) {
        case ALL -> {}
        case MESSAGE -> predicates.add(isMessage);
        case WARNING -> predicates.add(isWarning);
        case PAYMENT -> predicates.add(isPayment);
        case MISSION -> predicates.add(isMission);
        case SYSTEM ->
            predicates.add(
                builder.and(
                    builder.not(isMessage),
                    builder.not(isWarning),
                    builder.not(isPayment),
                    builder.not(isMission)));
      }
      return builder.and(predicates.toArray(Predicate[]::new));
    };
  }

  private static Predicate matchesAnyToken(
      CriteriaBuilder builder, Expression<String> upperType, List<String> tokens) {
    return builder.or(
        tokens.stream()
            .map(token -> builder.like(upperType, "%" + token + "%"))
            .toArray(Predicate[]::new));
  }

  private enum CategoryFilter {
    ALL,
    MESSAGE,
    WARNING,
    PAYMENT,
    MISSION,
    SYSTEM;

    static CategoryFilter parse(String raw) {
      if (raw == null || raw.isBlank()) {
        return ALL;
      }
      try {
        return CategoryFilter.valueOf(raw.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException ex) {
        throw new BusinessException(
            HttpStatus.BAD_REQUEST,
            "INVALID_NOTIFICATION_CATEGORY",
            "Unsupported notification category: " + raw);
      }
    }
  }

  private ActiveUser requireActiveUser(UUID userId) {
    return userAccess
        .findActiveUser(userId)
        .orElseThrow(
            () ->
                new BusinessException(
                    HttpStatus.FORBIDDEN, "USER_INACTIVE", "Active user account required"));
  }

  private static int clampPageSize(int pageSize) {
    if (pageSize < 1) {
      return 20;
    }
    return Math.min(pageSize, MAX_PAGE_SIZE);
  }
}
