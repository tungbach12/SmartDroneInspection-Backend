package com.smartdroneinspection.inspections;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.inspections.repository.InspectionRepository;
import com.smartdroneinspection.users.domain.User;
import com.smartdroneinspection.users.domain.enums.UserRole;
import com.smartdroneinspection.users.domain.enums.UserStatus;
import com.smartdroneinspection.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PlatformMediaSettingsControllerIntegrationTest {

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired ObjectMapper objectMapper;
  @Autowired InspectionRepository inspections;
  @Autowired UserRepository users;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired EntityManager entityManager;

  private InspectionTestFixture.Data fixture;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        webAppContextSetup(webApplicationContext)
            .apply(
                org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                    .springSecurity())
            .build();
    fixture = new InspectionTestFixture(users, inspections, jdbcTemplate).create();
    entityManager.flush();
    entityManager.clear();
  }

  @Test
  void adminCanConfigureMediaCompressionAndUploadedEvidenceHonorsNewLimit() throws Exception {
    User admin =
        new User(
            "media-admin-" + UUID.randomUUID() + "@test.local",
            "Media Admin",
            null,
            UserStatus.ACTIVE);
    admin.addRole(UserRole.ADMIN);
    UUID adminId = users.saveAndFlush(admin).getId();

    mockMvc
        .perform(get("/api/v1/platform/media-settings").with(principal(adminId, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.imageMaxLongEdge").value(1920))
        .andExpect(jsonPath("$.data.videoMaxWidth").value(1920))
        .andExpect(jsonPath("$.data.videoMaxHeight").value(1080));

    // Non-admin cannot read or update admin endpoint, but can read client-policy.
    mockMvc
        .perform(
            get("/api/v1/platform/media-settings")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get("/api/v1/platform/media-settings/client-policy")
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.imageMaxLongEdge").value(1920));

    Map<String, Object> updatePayload =
        Map.ofEntries(
            Map.entry("imageCompressionEnabled", true),
            Map.entry("imageMaxLongEdge", 1280),
            Map.entry("imageJpegQuality", 80),
            Map.entry("imageReencodeThresholdKb", 400),
            Map.entry("thumbnailLongEdge", 360),
            Map.entry("thumbnailJpegQuality", 75),
            Map.entry("pdfImageMaxLongEdge", 900),
            Map.entry("pdfImageJpegQuality", 75),
            Map.entry("videoCompressionEnabled", true),
            Map.entry("videoMaxWidth", 1280),
            Map.entry("videoMaxHeight", 720),
            Map.entry("videoCrf", 26),
            Map.entry("videoPreset", "fast"),
            Map.entry("videoAudioBitrateKbps", 96));

    mockMvc
        .perform(
            put("/api/v1/platform/media-settings")
                .with(principal(adminId, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(updatePayload)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.imageMaxLongEdge").value(1280))
        .andExpect(jsonPath("$.data.videoMaxWidth").value(1280))
        .andExpect(jsonPath("$.data.videoMaxHeight").value(720))
        .andExpect(jsonPath("$.data.videoCrf").value(26));

    Map<String, Object> invalidThumbnailPayload =
        Map.ofEntries(
            Map.entry("imageCompressionEnabled", true),
            Map.entry("imageMaxLongEdge", 720),
            Map.entry("imageJpegQuality", 80),
            Map.entry("imageReencodeThresholdKb", 400),
            Map.entry("thumbnailLongEdge", 900),
            Map.entry("thumbnailJpegQuality", 75),
            Map.entry("pdfImageMaxLongEdge", 900),
            Map.entry("pdfImageJpegQuality", 75),
            Map.entry("videoCompressionEnabled", true),
            Map.entry("videoMaxWidth", 1280),
            Map.entry("videoMaxHeight", 720),
            Map.entry("videoCrf", 26),
            Map.entry("videoPreset", "fast"),
            Map.entry("videoAudioBitrateKbps", 96));

    mockMvc
        .perform(
            put("/api/v1/platform/media-settings")
                .with(principal(adminId, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(invalidThumbnailPayload)))
        .andExpect(status().isBadRequest());

    // Uploading a 2400x1200 photo should now resize to 1280x640 per Admin setting.
    BufferedImage large = new BufferedImage(2400, 1200, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = large.createGraphics();
    try {
      g.setColor(new Color(15, 118, 110));
      g.fillRect(0, 0, 2400, 1200);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(large, "jpeg", out);

    mockMvc
        .perform(
            multipart("/api/v1/inspections/{id}/evidence", fixture.inspectionId())
                .file(new MockMultipartFile("file", "facade.jpg", "image/jpeg", out.toByteArray()))
                .with(principal(fixture.inspectorId(), "INSPECTOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.mediaWidth").value(1280))
        .andExpect(jsonPath("$.data.mediaHeight").value(640));
  }

  private static RequestPostProcessor principal(UUID userId, String role) {
    return jwt()
        .jwt(builder -> builder.subject(userId.toString()).claim("roles", List.of(role)))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }
}
