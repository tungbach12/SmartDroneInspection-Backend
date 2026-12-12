package com.smartdroneinspection.inspections.api.dto.response;

public record ItemEvidenceProgress(
    String itemLabel,
    int minPhotos,
    int minVideos,
    long uploadedPhotos,
    long uploadedVideos,
    boolean met) {}
