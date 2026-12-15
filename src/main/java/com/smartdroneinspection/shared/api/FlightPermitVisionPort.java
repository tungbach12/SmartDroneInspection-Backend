package com.smartdroneinspection.shared.api;

import java.io.IOException;

/**
 * Advisory port for extracting regulatory flight-permit metadata from an uploaded permit scan or
 * rendered PDF page. Extracted fields pre-fill the Step 1 permit form for Inspector verification.
 */
public interface FlightPermitVisionPort {

  ExtractedPermit extract(byte[] imageBytes, String contentType, String pdfTextHint)
      throws IOException;

  record ExtractedPermit(
      String permitNumber, String issuingAuthority, String validFrom, String validTo) {}
}
