package com.smartdroneinspection.assets.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class DocxTextExtractorTest {

  @Test
  void extractsParagraphsAndTablesFromDocxArchive() throws Exception {
    byte[] docx =
        buildDocx(
            """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Drone Model: DJI Matrice 350 RTK</w:t></w:r></w:p>
                <w:p><w:r><w:t>Serial Number: 1581F555DOCX01</w:t></w:r></w:p>
                <w:tbl><w:tr>
                  <w:tc><w:p><w:r><w:t>MTOW: 9.2 kg</w:t></w:r></w:p></w:tc>
                  <w:tc><w:p><w:r><w:t>Valid until: 31/12/2020</w:t></w:r></w:p></w:tc>
                </w:tr></w:tbl>
              </w:body>
            </w:document>
            """);

    assertThat(DocxTextExtractor.isDocxZip(docx)).isTrue();
    String text = DocxTextExtractor.extractText(docx);
    assertThat(text)
        .contains("Drone Model: DJI Matrice 350 RTK")
        .contains("Serial Number: 1581F555DOCX01")
        .contains("MTOW: 9.2 kg")
        .contains("Valid until: 31/12/2020");
  }

  @Test
  void rejectsNonDocxPayloadGracefully() {
    assertThat(DocxTextExtractor.isDocxZip("plain text".getBytes(StandardCharsets.UTF_8)))
        .isFalse();
    assertThat(DocxTextExtractor.extractText(new byte[0])).isEmpty();
  }

  static byte[] buildDocx(String documentXml) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(out)) {
      zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
      zos.write("<Types/>".getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();

      zos.putNextEntry(new ZipEntry("word/document.xml"));
      zos.write(documentXml.getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();
    }
    return out.toByteArray();
  }
}
