package com.smartdroneinspection.inspections.api.dto.request;

import java.time.Instant;

public record ReassignCandidatesRequest(Instant plannedStartAt, Instant plannedEndAt) {}
