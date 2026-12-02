package com.smartdroneinspection.inspections.service;

import com.smartdroneinspection.shared.api.InspectionRealtimeAccessPort;
import com.smartdroneinspection.shared.auth.Roles;
import com.smartdroneinspection.shared.exception.BusinessException;
import com.smartdroneinspection.users.UserAccess;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enforces existing inspection scope rules for WebSocket real-time topic subscriptions. */
@Service
public class InspectionRealtimeAccessAdapter implements InspectionRealtimeAccessPort {

  private final EvidenceService evidenceService;
  private final UserAccess userAccess;

  public InspectionRealtimeAccessAdapter(EvidenceService evidenceService, UserAccess userAccess) {
    this.evidenceService = evidenceService;
    this.userAccess = userAccess;
  }

  @Override
  @Transactional(readOnly = true)
  public boolean canSubscribeInspection(UUID actorId, UUID inspectionId) {
    if (actorId == null || inspectionId == null) {
      return false;
    }
    try {
      evidenceService.requireInspectionInScope(actorId, inspectionId);
      return true;
    } catch (BusinessException ex) {
      return false;
    }
  }

  @Override
  @Transactional(readOnly = true)
  public boolean canSubscribeManagerFeed(UUID actorId) {
    if (actorId == null) {
      return false;
    }
    return userAccess
        .findActiveUser(actorId)
        .map(actor -> actor.hasRole(Roles.MANAGER) || actor.hasRole(Roles.ADMIN))
        .orElse(false);
  }
}
