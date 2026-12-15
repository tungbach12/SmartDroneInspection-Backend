package com.smartdroneinspection.infrastructure.ai;

import com.smartdroneinspection.infrastructure.ai.OpenAiCompatibleInferenceClient.ChatCompletionResponse;
import com.smartdroneinspection.shared.api.FlightPermitVisionPort;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Extracts flight-permit metadata from permit documents using an OpenAI-compatible vision chat
 * model.
 */
public class CompatibleVisionFlightPermitExtractor implements FlightPermitVisionPort {

  private static final String CHAT_COMPLETIONS_PATH = "/v1/chat/completions";
  private static final String EXTRACTION_INSTRUCTIONS =
      """
      You extract structured fields from Vietnamese or English UAV/drone flight permits
      (e.g. Cục Tác chiến - Bộ Tổng Tham mưu, CAAV, Mẫu 11 Nghị định 288/2025/NĐ-CP).
      Reply with ONE valid JSON object and nothing else:
      {
        "permitNumber": string or null,
        "issuingAuthority": string or null,
        "validFrom": "YYYY-MM-DDTHH:mm" or null,
        "validTo": "YYYY-MM-DDTHH:mm" or null
      }
      Strict rules:
      1. NEVER guess or invent any value not visible in the document; return null instead.
      2. permitNumber is the permit number (e.g. "184/TC-QC" or "245/GP-TC-2026"), NOT legal decree numbers like "288/2025/NĐ-CP".
      3. issuingAuthority is the issuing body (e.g. "Cục Tác chiến - Bộ Tổng Tham mưu").
      4. Convert Vietnamese DD/MM/YYYY dates cleanly to "YYYY-MM-DDTHH:mm" (24-hour local time; default start to 00:00 and end to 23:59 when times are omitted).
      5. For Validity Window, extract the overall permitted flight window ("từ ... đến ..."), NOT nested daily time slots.""";

  private final RestClient client;
  private final String apiKey;
  private final String model;
  private final ObjectMapper objectMapper;

  CompatibleVisionFlightPermitExtractor(
      RestClient client, String apiKey, String model, ObjectMapper objectMapper) {
    this.client = client;
    this.apiKey = apiKey;
    this.model = model;
    this.objectMapper = objectMapper;
  }

  @Override
  public ExtractedPermit extract(byte[] imageBytes, String contentType, String pdfTextHint)
      throws IOException {
    String content;
    try {
      ChatCompletionResponse response =
          client
              .post()
              .uri(CHAT_COMPLETIONS_PATH)
              .contentType(MediaType.APPLICATION_JSON)
              .headers(
                  headers -> {
                    if (apiKey != null && !apiKey.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.trim());
                    }
                  })
              .body(requestBody(imageBytes, contentType, pdfTextHint))
              .retrieve()
              .body(ChatCompletionResponse.class);
      if (response == null
          || response.choices() == null
          || response.choices().isEmpty()
          || response.choices().getFirst() == null
          || response.choices().getFirst().message() == null
          || response.choices().getFirst().message().content() == null) {
        throw new IOException("Vision flight permit endpoint returned an empty response");
      }
      content = response.choices().getFirst().message().content();
    } catch (RestClientException | IllegalArgumentException ex) {
      throw new IOException("Vision flight permit extraction request failed", ex);
    }

    return parseResponse(content);
  }

  private Map<String, Object> requestBody(
      byte[] imageBytes, String contentType, String pdfTextHint) {
    String dataUri =
        "data:%s;base64,%s".formatted(contentType, Base64.getEncoder().encodeToString(imageBytes));
    String promptText =
        pdfTextHint != null && !pdfTextHint.isBlank()
            ? "Extract the flight permit number, issuing authority, and validity window. Extracted document text hint:\n"
                + pdfTextHint
            : "Extract the flight permit number, issuing authority, and validity window from this permit image.";
    return Map.of(
        "model",
        model,
        "stream",
        false,
        "messages",
        List.of(
            Map.of("role", "system", "content", EXTRACTION_INSTRUCTIONS),
            Map.of(
                "role",
                "user",
                "content",
                List.of(
                    Map.of("type", "text", "text", promptText),
                    Map.of("type", "image_url", "image_url", Map.of("url", dataUri))))));
  }

  private ExtractedPermit parseResponse(String content) throws IOException {
    String cleaned = OpenAiCompatibleInferenceClient.stripCodeFence(content);
    JsonNode root;
    try {
      root = objectMapper.readTree(cleaned);
    } catch (RuntimeException ex) {
      throw new IOException("Vision flight permit extraction did not return valid JSON", ex);
    }
    return new ExtractedPermit(
        cleanText(root.get("permitNumber")),
        cleanText(root.get("issuingAuthority")),
        cleanText(root.get("validFrom")),
        cleanText(root.get("validTo")));
  }

  private static String cleanText(JsonNode node) {
    if (node == null || node.isNull()) return null;
    String value = node.asString();
    if (value == null || value.isBlank() || "null".equalsIgnoreCase(value.trim())) return null;
    return value.trim();
  }
}
