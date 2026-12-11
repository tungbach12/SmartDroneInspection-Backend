package com.smartdroneinspection.assets;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.smartdroneinspection.TestcontainersConfiguration;
import com.smartdroneinspection.assets.repository.AssetCategoryRepository;
import com.smartdroneinspection.assets.repository.AssetRepository;
import com.smartdroneinspection.users.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class AssetCatalogApiIntegrationTest {

  @Autowired WebApplicationContext webApplicationContext;
  @Autowired AssetCategoryRepository categories;
  @Autowired AssetRepository assets;
  @Autowired UserRepository users;
  @Autowired JdbcTemplate jdbcTemplate;

  private AssetTestFixture.Data fixture;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    fixture = new AssetTestFixture(categories, assets, users).create();
  }

  @Test
  void adminCreatesCategoryAndClientIsDenied() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/asset-categories")
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"tower\",\"name\":\"Tower\",\"nameVi\":\"Thap vien thong\",\"description\":\"Comms tower\",\"descriptionVi\":\"Thap phat song\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.code").value("TOWER"))
        .andExpect(jsonPath("$.data.name").value("Tower"))
        .andExpect(jsonPath("$.data.nameVi").value("Thap vien thong"))
        .andExpect(jsonPath("$.data.description").value("Comms tower"))
        .andExpect(jsonPath("$.data.descriptionVi").value("Thap phat song"));

    mockMvc
        .perform(
            put("/api/v1/asset-categories/{categoryId}", fixture.categoryId())
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"BRIDGE\",\"name\":\"Bridge Steel\",\"nameVi\":\"Cau thep\",\"description\":\"Main span\",\"descriptionVi\":\"Nhip chinh\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("Bridge Steel"))
        .andExpect(jsonPath("$.data.nameVi").value("Cau thep"))
        .andExpect(jsonPath("$.data.descriptionVi").value("Nhip chinh"));

    mockMvc
        .perform(get("/api/v1/asset-categories").with(admin(fixture.adminId())))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data[?(@.code=='HIGH_RISE_OFFICE')].name")
                .value("High-Rise Office & Curtain Wall"))
        .andExpect(
            jsonPath("$.data[?(@.code=='HIGH_RISE_OFFICE')].nameVi")
                .value("Tòa tháp Văn phòng & Kính mặt dựng"));

    mockMvc
        .perform(
            post("/api/v1/asset-categories")
                .with(client(fixture.clientId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"denied\",\"name\":\"Denied\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void duplicateCategoryCodeConflicts() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/asset-categories")
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\""
                        + categories.findById(fixture.categoryId()).orElseThrow().getCode()
                        + "\",\"name\":\"Bridge 2\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE_CODE"));
  }

  @Test
  void categoryNameBeyondDatabaseLimitIsRejectedAsValidationFailure() throws Exception {
    String tooLongName = "a".repeat(161);

    mockMvc
        .perform(
            post("/api/v1/asset-categories")
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"long-name\",\"name\":\""
                        + tooLongName
                        + "\",\"description\":\"Overlong\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

    mockMvc
        .perform(
            put("/api/v1/asset-categories/{categoryId}", fixture.categoryId())
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"ignored\",\"name\":\""
                        + tooLongName
                        + "\",\"description\":\"Overlong\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void adminManagesPreFlightPostFlightAndCategoryChecklistTemplates() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/asset-categories/checklist-templates")
                .param("type", "PRE_FLIGHT")
                .with(client(fixture.clientId())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data[0].templateType").value("PRE_FLIGHT"))
        .andExpect(jsonPath("$.data[0].required").value(true))
        .andExpect(jsonPath("$.data[6].required").value(false));

    mockMvc
        .perform(
            get("/api/v1/asset-categories/checklist-templates")
                .param("type", "POST_FLIGHT")
                .with(client(fixture.clientId())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].templateType").value("POST_FLIGHT"))
        .andExpect(jsonPath("$.data[0].required").value(true))
        .andExpect(jsonPath("$.data[3].required").value(false));

    String preFlightOptionalBody =
        mockMvc
            .perform(
                post("/api/v1/asset-categories/checklist-templates")
                    .with(admin(fixture.adminId()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"templateType\":\"PRE_FLIGHT\",\"label\":\"Emergency spot check\",\"sortOrder\":8,\"required\":false}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.required").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString();

    String preFlightOptionalId =
        com.jayway.jsonpath.JsonPath.read(preFlightOptionalBody, "$.data.id");

    mockMvc
        .perform(
            put("/api/v1/asset-categories/checklist-templates/{templateId}", preFlightOptionalId)
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"label\":\"Emergency spot check\",\"sortOrder\":8,\"active\":true,\"required\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.required").value(true));

    mockMvc
        .perform(
            delete("/api/v1/asset-categories/checklist-templates/{templateId}", preFlightOptionalId)
                .with(admin(fixture.adminId())))
        .andExpect(status().isNoContent());

    String createdBody =
        mockMvc
            .perform(
                post("/api/v1/asset-categories/checklist-templates")
                    .with(admin(fixture.adminId()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"templateType\":\"CATEGORY_INSPECTION_ITEM\",\"categoryId\":\""
                            + fixture.categoryId()
                            + "\",\"label\":\"Curtain wall silicone sealant\",\"labelVi\":\"Duong keo silicone mat dung\",\"sortOrder\":1,\"defaultUnitPriceVnd\":250000,\"defaultUnitBasis\":\"AREA_BLOCK_100\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.label").value("Curtain wall silicone sealant"))
            .andExpect(jsonPath("$.data.labelVi").value("Duong keo silicone mat dung"))
            .andExpect(jsonPath("$.data.defaultUnitPriceVnd").value(250000))
            .andExpect(jsonPath("$.data.defaultUnitBasis").value("AREA_BLOCK_100"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    String templateId = com.jayway.jsonpath.JsonPath.read(createdBody, "$.data.id");

    mockMvc
        .perform(
            put("/api/v1/asset-categories/checklist-templates/{templateId}", templateId)
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"label\":\"Curtain wall & structural glazing\",\"labelVi\":\"Mat dung kinh & keo ket cau\",\"sortOrder\":2,\"active\":true,\"defaultUnitPriceVnd\":30000,\"defaultUnitBasis\":\"AREA_M2\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.label").value("Curtain wall & structural glazing"))
        .andExpect(jsonPath("$.data.labelVi").value("Mat dung kinh & keo ket cau"))
        .andExpect(jsonPath("$.data.defaultUnitPriceVnd").value(30000))
        .andExpect(jsonPath("$.data.defaultUnitBasis").value("AREA_M2"));

    mockMvc
        .perform(
            put("/api/v1/asset-categories/checklist-templates/{templateId}", templateId)
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"label\":\"Curtain wall & structural glazing\",\"sortOrder\":2,\"active\":true,\"defaultUnitBasis\":\"INVALID_UNIT\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

    mockMvc
        .perform(
            put("/api/v1/asset-categories/checklist-templates/{templateId}", templateId)
                .with(admin(fixture.adminId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"label\":\"Curtain wall & structural glazing\",\"sortOrder\":2,\"active\":true,\"clearDefaultUnitPrice\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.defaultUnitPriceVnd").isEmpty());

    mockMvc
        .perform(
            delete("/api/v1/asset-categories/checklist-templates/{templateId}", templateId)
                .with(admin(fixture.adminId())))
        .andExpect(status().isNoContent());
  }

  @Test
  void managerCannotWriteChecklistTemplates() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/asset-categories/checklist-templates")
                .with(manager(fixture.managerId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"templateType\":\"PRE_FLIGHT\",\"label\":\"Manager attempt\"}"))
        .andExpect(status().isForbidden());
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor admin(UUID id) {
    return jwt()
        .jwt(t -> t.subject(id.toString()))
        .authorities(
            new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"));
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor manager(UUID id) {
    return jwt()
        .jwt(t -> t.subject(id.toString()))
        .authorities(
            new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_MANAGER"));
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor client(UUID id) {
    return jwt()
        .jwt(t -> t.subject(id.toString()))
        .authorities(
            new org.springframework.security.core.authority.SimpleGrantedAuthority(
                "ROLE_CUSTOMER"));
  }
}
