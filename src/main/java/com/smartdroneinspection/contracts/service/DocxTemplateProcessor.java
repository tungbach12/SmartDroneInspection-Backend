package com.smartdroneinspection.contracts.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

public final class DocxTemplateProcessor {
  public static final int MAX_SIZE = 15 * 1024 * 1024;
  public static final String CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
  private static final String TYPES =
      "http://schemas.openxmlformats.org/package/2006/content-types";
  private static final String DOCUMENT = "word/document.xml";
  private static final String DOCUMENT_RELATIONSHIPS = "word/_rels/document.xml.rels";
  private static final String PACKAGE_RELATIONSHIPS =
      "http://schemas.openxmlformats.org/package/2006/relationships";
  private static final String OFFICE_RELATIONSHIPS =
      "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
  private static final String STYLES = "word/styles.xml";
  private static final String CUSTOM_PROPERTIES = "docProps/custom.xml";
  private static final String EMPTY_RELATIONSHIPS =
      "<Relationships xmlns=\"" + PACKAGE_RELATIONSHIPS + "\"/>";
  private static final Pattern WORD_PART =
      Pattern.compile("word/(document|header[^/]*|footer[^/]*)\\.xml");
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z][A-Za-z0-9]*)}}");

  public void validateDocx(byte[] file) {
    parts(file);
  }

  byte[] prepareForEditing(byte[] file) {
    var parts = parts(file);
    return addEditorParts(parts) ? zipWithinLimit(parts) : file;
  }

  public byte[] createBlankDocx(String title) {
    byte[] blank =
        zip(
            Map.of(
                "[Content_Types].xml",
                bytes(
                    """
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
            </Types>
            """),
                "_rels/.rels",
                bytes(
                    """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
            """),
                DOCUMENT,
                bytes(
                    """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>{{title}}</w:t></w:r></w:p>
                <w:p/><w:sectPr><w:pgSz w:w="11906" w:h="16838"/>
                <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
              </w:body>
            </w:document>
            """)));
    return fillPlaceholders(blank, Map.of("title", title == null ? "" : title));
  }

  public byte[] fillPlaceholders(byte[] template, Map<String, String> values) {
    var parts = parts(template);
    parts.replaceAll(
        (name, content) -> WORD_PART.matcher(name).matches() ? fill(content, values) : content);
    addEditorParts(parts);
    return zipWithinLimit(parts);
  }

  /** Adds optional OOXML parts required by SuperDoc v1 when exporting a minimal package. */
  private boolean addEditorParts(Map<String, byte[]> parts) {
    boolean changed = false;
    if (!parts.containsKey(STYLES)) {
      parts.put(
          STYLES,
          bytes(
              """
          <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
            <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
          </w:styles>
          """));
      addOverride(
          parts,
          STYLES,
          "application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml");
      addRelationship(
          parts, DOCUMENT_RELATIONSHIPS, OFFICE_RELATIONSHIPS + "styles", "styles.xml", "Styles");
      changed = true;
    }
    if (!parts.containsKey(CUSTOM_PROPERTIES)) {
      parts.put(
          CUSTOM_PROPERTIES,
          bytes(
              """
          <Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/custom-properties"/>
          """));
      addOverride(
          parts,
          CUSTOM_PROPERTIES,
          "application/vnd.openxmlformats-officedocument.custom-properties+xml");
      if (!parts.containsKey("_rels/.rels")) {
        addRelationship(
            parts, "_rels/.rels", OFFICE_RELATIONSHIPS + "officeDocument", DOCUMENT, "Document");
      }
      addRelationship(
          parts,
          "_rels/.rels",
          OFFICE_RELATIONSHIPS + "custom-properties",
          CUSTOM_PROPERTIES,
          "Properties");
      changed = true;
    }
    if (!parts.containsKey(DOCUMENT_RELATIONSHIPS)) {
      addRelationship(
          parts, DOCUMENT_RELATIONSHIPS, OFFICE_RELATIONSHIPS + "styles", "styles.xml", "Styles");
      changed = true;
    }
    return changed;
  }

  private static void addOverride(Map<String, byte[]> parts, String part, String contentType) {
    String key = "[Content_Types].xml";
    Document document = parse(parts.get(key));
    Element root = document.getDocumentElement();
    var overrides = root.getElementsByTagNameNS(TYPES, "Override");
    for (int i = 0; i < overrides.getLength(); i++) {
      if (("/" + part).equals(((Element) overrides.item(i)).getAttribute("PartName"))) {
        return;
      }
    }
    Element element = document.createElementNS(TYPES, "Override");
    element.setAttribute("PartName", "/" + part);
    element.setAttribute("ContentType", contentType);
    root.appendChild(element);
    parts.put(key, serialize(document));
  }

  private static void addRelationship(
      Map<String, byte[]> parts, String key, String type, String target, String idHint) {
    Document document = parse(parts.getOrDefault(key, bytes(EMPTY_RELATIONSHIPS)));
    Element root = document.getDocumentElement();
    var relationships = root.getElementsByTagNameNS(PACKAGE_RELATIONSHIPS, "Relationship");
    var ids = new java.util.HashSet<String>();
    for (int i = 0; i < relationships.getLength(); i++) {
      Element relationship = (Element) relationships.item(i);
      if (type.equals(relationship.getAttribute("Type"))
          && target.equals(relationship.getAttribute("Target"))) {
        return;
      }
      ids.add(relationship.getAttribute("Id"));
    }
    String id = "rId" + idHint;
    while (ids.contains(id)) {
      id += "_";
    }
    Element element = document.createElementNS(PACKAGE_RELATIONSHIPS, "Relationship");
    element.setAttribute("Id", id);
    element.setAttribute("Type", type);
    element.setAttribute("Target", target);
    root.appendChild(element);
    parts.put(key, serialize(document));
  }

  private byte[] zipWithinLimit(Map<String, byte[]> parts) {
    byte[] result = zip(parts);
    validateDocx(result);
    return result;
  }

  private Map<String, byte[]> parts(byte[] file) {
    if (file == null || file.length == 0 || file.length > MAX_SIZE || !hasZipDirectory(file)) {
      throw invalid(null);
    }
    Map<String, byte[]> parts = new LinkedHashMap<>();
    int remaining = 4 * MAX_SIZE;
    try (var zip = new ZipInputStream(new ByteArrayInputStream(file))) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (parts.size() >= 4096 || parts.containsKey(entry.getName())) {
          throw invalid(null);
        }
        byte[] data = zip.readNBytes(remaining + 1);
        remaining -= data.length;
        if (remaining < 0) {
          throw invalid(null);
        }
        parts.put(entry.getName(), data);
      }
      Element types = parse(parts.get("[Content_Types].xml")).getDocumentElement();
      Element doc = parse(parts.get(DOCUMENT)).getDocumentElement();
      if (!"Types".equals(types.getLocalName())
          || !TYPES.equals(types.getNamespaceURI())
          || !"document".equals(doc.getLocalName())
          || !WORD.equals(doc.getNamespaceURI())
          || doc.getElementsByTagNameNS(WORD, "body").getLength() != 1) {
        throw invalid(null);
      }
      parts.forEach(
          (name, data) -> {
            if (WORD_PART.matcher(name).matches() && !DOCUMENT.equals(name)) {
              parse(data);
            }
          });
      return parts;
    } catch (IOException ex) {
      throw invalid(ex);
    }
  }

  private static boolean hasZipDirectory(byte[] file) {
    for (int offset = file.length - 22; offset >= Math.max(0, file.length - 65557); offset--) {
      if (file[offset] == 0x50
          && file[offset + 1] == 0x4b
          && file[offset + 2] == 5
          && file[offset + 3] == 6
          && offset + 22 + (file[offset + 20] & 255) + ((file[offset + 21] & 255) << 8)
              == file.length) {
        return true;
      }
    }
    return false;
  }

  private byte[] fill(byte[] content, Map<String, String> values) {
    Document document = parse(content);
    var paragraphs = document.getElementsByTagNameNS(WORD, "p");
    for (int i = 0; i < paragraphs.getLength(); i++) {
      replaceInParagraph((Element) paragraphs.item(i), values);
    }
    return serialize(document);
  }

  private static byte[] serialize(Document document) {
    try {
      var factory = TransformerFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
      var output = new ByteArrayOutputStream();
      factory.newTransformer().transform(new DOMSource(document), new StreamResult(output));
      return output.toByteArray();
    } catch (Exception ex) {
      throw invalid(ex);
    }
  }

  private void replaceInParagraph(Element paragraph, Map<String, String> values) {
    var candidates = paragraph.getElementsByTagNameNS(WORD, "t");
    List<TextRun> runs = new ArrayList<>();
    var text = new StringBuilder();
    for (int i = 0; i < candidates.getLength(); i++) {
      Element node = (Element) candidates.item(i);
      Node owner = node.getParentNode();
      while (owner instanceof Element element
          && !(WORD.equals(element.getNamespaceURI()) && "p".equals(element.getLocalName()))) {
        owner = owner.getParentNode();
      }
      if (owner != paragraph) {
        continue;
      }
      int start = text.length();
      text.append(node.getTextContent());
      if (text.length() > start) {
        runs.add(new TextRun(node, start, text.length()));
      }
    }
    var matcher = PLACEHOLDER.matcher(text);
    List<Replacement> matches = new ArrayList<>();
    while (matcher.find()) {
      String value = values.get(matcher.group(1));
      if (value != null) {
        matches.add(new Replacement(matcher.start(), matcher.end(), value));
      }
    }
    for (Replacement replacement : matches.reversed()) {
      var affected =
          runs.stream()
              .filter(run -> run.end() > replacement.start() && run.start() < replacement.end())
              .toList();
      TextRun first = affected.getFirst();
      TextRun last = affected.getLast();
      String prefix =
          first.node().getTextContent().substring(0, replacement.start() - first.start());
      String suffix = last.node().getTextContent().substring(replacement.end() - last.start());
      if (first != last) {
        for (int i = 1; i < affected.size() - 1; i++) {
          setText(affected.get(i).node(), "");
        }
        setText(last.node(), suffix);
      }
      String[] lines =
          (prefix + replacement.value() + (first == last ? suffix : "")).split("\\R", -1);
      setText(first.node(), lines[0]);
      Node parent = first.node().getParentNode();
      Node next = first.node().getNextSibling();
      Document doc = paragraph.getOwnerDocument();
      for (int i = 1; i < lines.length; i++) {
        parent.insertBefore(doc.createElementNS(WORD, "w:br"), next);
        Element continuation = doc.createElementNS(WORD, "w:t");
        setText(continuation, lines[i]);
        parent.insertBefore(continuation, next);
      }
    }
  }

  private static void setText(Element node, String value) {
    node.setAttributeNS(XMLConstants.XML_NS_URI, "xml:space", "preserve");
    node.setTextContent(value);
  }

  private static Document parse(byte[] input) {
    if (input == null) {
      throw invalid(null);
    }
    try {
      var factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      return factory.newDocumentBuilder().parse(new ByteArrayInputStream(input));
    } catch (Exception ex) {
      throw invalid(ex);
    }
  }

  private static byte[] zip(Map<String, byte[]> parts) {
    var output = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(output)) {
      for (var part : parts.entrySet()) {
        zip.putNextEntry(new ZipEntry(part.getKey()));
        zip.write(part.getValue());
        zip.closeEntry();
      }
    } catch (IOException ex) {
      throw invalid(ex);
    }
    return output.toByteArray();
  }

  private static byte[] bytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }

  private static IllegalArgumentException invalid(Exception cause) {
    return new IllegalArgumentException("Expected a valid .docx document of up to 15 MB", cause);
  }

  private record TextRun(Element node, int start, int end) {}

  private record Replacement(int start, int end, String value) {}
}
