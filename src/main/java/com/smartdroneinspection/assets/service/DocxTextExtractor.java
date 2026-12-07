package com.smartdroneinspection.assets.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Pure-JDK OOXML `.docx` text extractor reading `word/document.xml` (and headers/footers) without
 * Apache POI bloat and with zip-bomb and XXE defenses.
 */
public final class DocxTextExtractor {

  private static final int MAX_XML_BYTES = 10 * 1024 * 1024;
  private static final String DOCX_MIME =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  private DocxTextExtractor() {}

  public static String docxMimeType() {
    return DOCX_MIME;
  }

  public static boolean isDocxZip(byte[] content) {
    if (content == null
        || content.length < 4
        || content[0] != 0x50
        || content[1] != 0x4B
        || content[2] != 0x03
        || content[3] != 0x04) {
      return false;
    }
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(content))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        if ("word/document.xml".equals(entry.getName())) {
          return true;
        }
      }
      return false;
    } catch (IOException ex) {
      return false;
    }
  }

  public static String extractText(byte[] content) {
    if (content == null || content.length == 0) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    long totalRead = 0L;
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(content))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        String name = entry.getName().toLowerCase(Locale.ROOT);
        if (!entry.isDirectory() && isReadableWordXml(name)) {
          byte[] xmlBytes =
              readCapped(zis, MAX_XML_BYTES - (int) Math.min(totalRead, MAX_XML_BYTES));
          totalRead += xmlBytes.length;
          if (xmlBytes.length > 0) {
            appendXmlText(xmlBytes, out);
          }
          if (totalRead >= MAX_XML_BYTES) {
            break;
          }
        }
        zis.closeEntry();
      }
    } catch (IOException ex) {
      return out.toString().trim();
    }
    return out.toString().trim();
  }

  private static boolean isReadableWordXml(String lowerName) {
    return "word/document.xml".equals(lowerName)
        || (lowerName.startsWith("word/header") && lowerName.endsWith(".xml"))
        || (lowerName.startsWith("word/footer") && lowerName.endsWith(".xml"));
  }

  private static byte[] readCapped(ZipInputStream zis, int remainingBudget) throws IOException {
    if (remainingBudget <= 0) {
      return new byte[0];
    }
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    byte[] chunk = new byte[4096];
    int total = 0;
    int read;
    while ((read = zis.read(chunk)) != -1) {
      int allowed = Math.min(read, remainingBudget - total);
      if (allowed > 0) {
        buffer.write(chunk, 0, allowed);
        total += allowed;
      }
      if (total >= remainingBudget) {
        break;
      }
    }
    return buffer.toByteArray();
  }

  private static void appendXmlText(byte[] xmlBytes, StringBuilder out) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      factory.setNamespaceAware(true);

      DocumentBuilder builder = factory.newDocumentBuilder();
      Document document = builder.parse(new ByteArrayInputStream(xmlBytes));
      collectNodeText(document.getDocumentElement(), out);
    } catch (ParserConfigurationException | SAXException | IOException ex) {
      // Ignore malformed part and keep remaining parts
    }
  }

  private static void collectNodeText(Node node, StringBuilder out) {
    if (node == null) return;
    String local = node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
    if ("p".equals(local)) {
      int before = out.length();
      visitChildren(node, out);
      if (out.length() > before && out.charAt(out.length() - 1) != '\n') {
        out.append('\n');
      }
      return;
    }
    if ("tc".equals(local)) {
      int before = out.length();
      visitChildren(node, out);
      if (out.length() > before
          && out.charAt(out.length() - 1) != '\n'
          && out.charAt(out.length() - 1) != ' ') {
        out.append("  ");
      }
      return;
    }
    if ("br".equals(local) || "cr".equals(local)) {
      out.append('\n');
      return;
    }
    if ("tab".equals(local)) {
      out.append(": ");
      return;
    }
    if ("t".equals(local)) {
      String text = node.getTextContent();
      if (text != null) {
        out.append(text);
      }
      return;
    }
    visitChildren(node, out);
  }

  private static void visitChildren(Node parent, StringBuilder out) {
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      collectNodeText(children.item(i), out);
    }
  }
}
