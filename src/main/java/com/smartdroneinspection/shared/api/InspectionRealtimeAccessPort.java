package com.smartdroneinspection.shared.api;

import java.util.UUID;

/**
 * Shared boundary checking whether an authenticated actor may subscribe to real-time updates for a
 * specific inspection or the platform-wide manager feed.
 */
public interface InspectionRealtimeAccessPort {

  boolean canSubscribeInspection(UUID actorId, UUID inspectionId);

  boolean canSubscribeManagerFeed(UUID actorId);
}
