package com.zimperium.zshield.core;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Parses {@code .nwproj} files with XXE/DTD disabled and writes patched {@code <name>-ci.nwproj} copies
 * without modifying the source file or untouched XML formatting/comments.
 */
public final class NwprojEditor {
    /** Map key representing the direct child {@code <platform><sdk>} element. */
    public static final String DIRECT_PLATFORM_SDK_KEY = "platform/sdk";

    private NwprojEditor() {
    }

    /**
     * Parses the specified {@code .nwproj} file into an immutable {@link NwprojDocument}.
     *
     * @throws ZShieldException with {@link ZShieldException.Category#INVALID_INPUT} if the file is missing,
     *                          unreadable, invalid XML, or lacks a valid {@code <platform type="android|ios">}
     */
    public static NwprojDocument parse(Path nwprojPath) throws ZShieldException {
        Objects.requireNonNull(nwprojPath, "nwprojPath");
        Path normalized = nwprojPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "The .nwproj file does not exist: " + normalized);
        }

        String rawXml;
        try {
            rawXml = Files.readString(normalized, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Failed to read .nwproj file " + normalized + ": " + e.getMessage(), e);
        }

        Document document = parseXml(normalized, rawXml);
        Element platformElement = firstElement(document, "platform");
        String platformType = platformElement == null ? null : platformElement.getAttribute("type");
        Platform platform = Platform.fromXmlValue(platformType);

        String originalInput = optionalElementText(document, "originalInput");
        String javaHome = optionalElementText(document, "javaHome");
        String androidBuildTools = optionalElementText(document, "androidBuildTools");
        String platformSdk = optionalDirectChildText(platformElement, "sdk");
        String signingArgs = optionalElementText(document, "signingArgs");
        String protectedOutput = firstNonBlank(
                optionalElementText(document, "protectedOutput"),
                optionalElementText(document, "protectionOutput"));
        String buildTarget = optionalElementText(document, "buildTarget");
        String buildConfig = optionalElementText(document, "buildConfig");
        String protectedRoot = optionalElementText(document, "protectedRoot");

        return new NwprojDocument(
                normalized,
                rawXml,
                platform,
                originalInput,
                javaHome,
                androidBuildTools,
                platformSdk,
                signingArgs,
                protectedOutput,
                buildTarget,
                buildConfig,
                protectedRoot);
    }

    /**
     * Patches only the explicitly specified tag overrides and writes {@code <name>-ci.nwproj} beside the source file.
     * The source file is never modified.
     *
     * @param document parsed source document
     * @param tagReplacements map of tag name (or {@link #DIRECT_PLATFORM_SDK_KEY}) to replacement text
     * @return path to the written {@code -ci.nwproj} file
     */
    public static Path writePatchedCopy(NwprojDocument document, Map<String, String> tagReplacements)
            throws ZShieldException {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(tagReplacements, "tagReplacements");

        String xml = document.getRawXml();
        for (Map.Entry<String, String> entry : tagReplacements.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue() == null ? "" : entry.getValue();
            if (DIRECT_PLATFORM_SDK_KEY.equals(key)) {
                xml = replaceDirectChildElementText(xml, "platform", "sdk", value);
            } else {
                xml = replaceElementText(xml, key, value);
            }
        }

        Path target = ciCopyPathFor(document.getSourcePath());
        try {
            Files.writeString(target, xml, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Failed to write CI .nwproj copy to " + target + ": " + e.getMessage(), e);
        }
        return target;
    }

    /**
     * Computes the {@code <name>-ci.nwproj} path located beside {@code sourceNwproj}.
     */
    public static Path ciCopyPathFor(Path sourceNwproj) throws ZShieldException {
        Path normalized = sourceNwproj.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Unable to determine parent directory for .nwproj: " + normalized);
        }
        String fileName = normalized.getFileName().toString();
        int ext = fileName.toLowerCase(Locale.ENGLISH).lastIndexOf(".nwproj");
        String copyName = (ext < 0 ? fileName : fileName.substring(0, ext)) + "-ci.nwproj";
        return parent.resolve(copyName);
    }

    private static Document parseXml(Path path, String rawXml) throws ZShieldException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(rawXml)));
        } catch (Exception e) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "Failed to parse .nwproj XML " + path + ": " + e.getMessage(), e);
        }
    }

    static String replaceElementText(String xml, String tagName, String value) throws ZShieldException {
        Pattern pairPattern = Pattern.compile("(<" + Pattern.quote(tagName) + "(?:\\s[^>]*)?>)([^<]*)(</"
                + Pattern.quote(tagName) + "\\s*>)");
        Matcher pairMatcher = pairPattern.matcher(xml);
        if (pairMatcher.find()) {
            return pairMatcher.replaceAll("$1" + Matcher.quoteReplacement(value) + "$3");
        }
        Pattern selfClosingPattern = Pattern.compile("<" + Pattern.quote(tagName) + "(\\s[^>]*)?\\s*/>");
        Matcher selfClosingMatcher = selfClosingPattern.matcher(xml);
        if (selfClosingMatcher.find()) {
            String attrs = selfClosingMatcher.group(1) == null ? "" : selfClosingMatcher.group(1);
            String replacement = "<" + tagName + attrs + ">" + value + "</" + tagName + ">";
            return selfClosingMatcher.replaceAll(Matcher.quoteReplacement(replacement));
        }
        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "The .nwproj does not define <" + tagName + ">.");
    }

    static String replaceDirectChildElementText(String xml, String parentName, String childName, String value)
            throws ZShieldException {
        Pattern parentPattern = Pattern.compile("<\\s*" + Pattern.quote(parentName) + "(?:\\s[^>]*)?>");
        Matcher parentMatcher = parentPattern.matcher(xml);
        if (!parentMatcher.find()) {
            throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                    "The .nwproj does not define <" + parentName + ">.");
        }

        Pattern tagPattern = Pattern.compile("<\\s*(/?)\\s*([A-Za-z_][\\w:.-]*)([^>]*)>");
        Matcher tagMatcher = tagPattern.matcher(xml);
        tagMatcher.region(parentMatcher.end(), xml.length());
        int depth = 0;
        while (tagMatcher.find()) {
            boolean closing = !tagMatcher.group(1).isEmpty();
            String name = tagMatcher.group(2);
            boolean selfClosing = tagMatcher.group(3).trim().endsWith("/");
            if (closing) {
                if (depth == 0 && parentName.equals(name)) {
                    break;
                }
                depth--;
                continue;
            }
            if (depth == 0 && childName.equals(name)) {
                if (selfClosing) {
                    String attrs = tagMatcher.group(3).trim();
                    attrs = attrs.substring(0, attrs.length() - 1).trim();
                    String openTag = attrs.isEmpty() ? "<" + childName + ">" : "<" + childName + " " + attrs + ">";
                    return xml.substring(0, tagMatcher.start())
                            + openTag + value + "</" + childName + ">"
                            + xml.substring(tagMatcher.end());
                }
                Pattern closingPattern = Pattern.compile("</\\s*" + Pattern.quote(childName) + "\\s*>");
                Matcher closingMatcher = closingPattern.matcher(xml);
                closingMatcher.region(tagMatcher.end(), xml.length());
                if (!closingMatcher.find()) {
                    break;
                }
                return xml.substring(0, tagMatcher.end()) + value + xml.substring(closingMatcher.start());
            }
            if (!selfClosing) {
                depth++;
            }
        }
        throw new ZShieldException(ZShieldException.Category.INVALID_INPUT,
                "The .nwproj does not define a direct <" + parentName + "><" + childName + "> element.");
    }

    private static Element firstElement(Document document, String tagName) {
        NodeList nodes = document.getElementsByTagName(tagName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    private static String optionalElementText(Document document, String tagName) {
        Element element = firstElement(document, tagName);
        if (element == null) {
            return null;
        }
        String text = element.getTextContent();
        return text == null ? "" : text.trim();
    }

    private static String optionalDirectChildText(Element parent, String childName) {
        if (parent == null) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element && childName.equals(child.getNodeName())) {
                String text = child.getTextContent();
                return text == null ? "" : text.trim();
            }
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }
}
