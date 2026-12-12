package com.smartdroneinspection.contracts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class DocxTemplateProcessorTest {
  private final DocxTemplateProcessor processor = new DocxTemplateProcessor();

  @Test
  void createsValidBlankDocxAndEscapesTitle() throws Exception {
    byte[] blank = processor.createBlankDocx("Cầu A & B <2027>");
    processor.validateDocx(blank);
    assertThat(unzip(blank).get("word/document.xml")).contains("Cầu A &amp; B &lt;2027&gt;");
    assertThat(unzip(blank)).containsKey("word/_rels/document.xml.rels");
  }

  @Test
  void replacesSplitRunsInBodyHeaderAndFooterWithoutChangingUnknownFields() throws Exception {
    Map<String, String> parts = unzip(processor.createBlankDocx("Original"));
    String runs =
        "<w:p><w:r><w:t>Khách {{cus</w:t></w:r>"
            + "<w:r><w:t>tomerName}} · {{unknown}}</w:t></w:r></w:p>";
    parts.put("word/document.xml", word("document", "<w:body>" + runs + "</w:body>"));
    parts.put("word/header1.xml", word("hdr", runs));
    parts.put("word/footer1.xml", word("ftr", runs));
    var filled =
        unzip(
            processor.fillPlaceholders(zip(parts), Map.of("customerName", "Công ty & A\nCơ sở 2")));
    for (String part : new String[] {"word/document.xml", "word/header1.xml", "word/footer1.xml"}) {
      assertThat(filled.get(part))
          .contains("Khách Công ty &amp; A", "<w:br/>", "Cơ sở 2", "{{unknown}}")
          .doesNotContain("{{cus", "tomerName}}");
    }
  }

  @Test
  void preparesValidMinimalDocxWithoutAnOptionalRelationshipPartForEditing() throws Exception {
    var parts = unzip(processor.createBlankDocx("Bridge"));
    parts.remove("word/_rels/document.xml.rels");
    assertThat(unzip(processor.prepareForEditing(zip(parts))))
        .containsKey("word/_rels/document.xml.rels");
  }

  @Test
  void rejectsNonDocxAndOversizedFilesAndDtd() throws Exception {
    assertThatIllegalArgumentException().isThrownBy(() -> processor.validateDocx(new byte[10]));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> processor.validateDocx(new byte[DocxTemplateProcessor.MAX_SIZE + 1]));
    var invalid = unzip(processor.createBlankDocx("Test"));
    invalid.put(
        "word/document.xml", "<!DOCTYPE x [<!ENTITY ext SYSTEM 'file:///etc/passwd'>]><x/>");
    byte[] bytes = zip(invalid);
    assertThatIllegalArgumentException().isThrownBy(() -> processor.validateDocx(bytes));
  }

  private static String word(String root, String contents) {
    return "<w:"
        + root
        + " xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
        + contents
        + "</w:"
        + root
        + ">";
  }

  private static Map<String, String> unzip(byte[] bytes) throws Exception {
    Map<String, String> files = new LinkedHashMap<>();
    try (var input = new ZipInputStream(new ByteArrayInputStream(bytes))) {
      ZipEntry entry;
      while ((entry = input.getNextEntry()) != null) {
        files.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    return files;
  }

  private static byte[] zip(Map<String, String> parts) throws Exception {
    var bytes = new ByteArrayOutputStream();
    try (var output = new ZipOutputStream(bytes)) {
      for (var part : parts.entrySet()) {
        output.putNextEntry(new ZipEntry(part.getKey()));
        output.write(part.getValue().getBytes(StandardCharsets.UTF_8));
        output.closeEntry();
      }
    }
    return bytes.toByteArray();
  }
}
