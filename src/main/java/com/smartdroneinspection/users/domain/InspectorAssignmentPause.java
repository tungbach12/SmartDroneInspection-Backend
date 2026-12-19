package com.smartdroneinspection.users.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "inspector_assignment_pauses")
public class InspectorAssignmentPause {
  @Id
  @Column(name = "inspector_id")
  private UUID inspectorId;

  protected InspectorAssignmentPause() {}

  public InspectorAssignmentPause(UUID inspectorId) {
    this.inspectorId = inspectorId;
  }
}
