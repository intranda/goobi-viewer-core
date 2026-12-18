/*
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation; either version 2 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.controller;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.stream.FactoryConfigurationError;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.JDOMException;

import de.intranda.digiverso.normdataimporter.Utils;
import de.intranda.digiverso.ocr.alto.model.structureclasses.blocks.GraphicalElement;
import de.intranda.digiverso.ocr.alto.model.structureclasses.lineelements.Word;
import de.intranda.digiverso.ocr.alto.model.structureclasses.logical.AltoDocument;
import de.intranda.digiverso.ocr.alto.model.structureclasses.logical.AltoTags.TagType;
import de.intranda.digiverso.ocr.alto.model.structureclasses.logical.Tag;
import de.intranda.digiverso.ocr.alto.model.superclasses.GeometricData;
import de.intranda.digiverso.ocr.alto.utils.AltoCoords;
import io.goobi.viewer.api.rest.model.ner.ElementReference;
import io.goobi.viewer.api.rest.model.ner.NERTag;
import io.goobi.viewer.api.rest.model.ner.NERTag.Type;
import io.goobi.viewer.api.rest.model.ner.TagCount;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder.AnnotationStyle;
import io.goobi.viewer.controller.model.alto.AltoTextReader;
import io.goobi.viewer.controller.model.alto.CoordinateFinder;
import io.goobi.viewer.controller.model.alto.LayoutTagEnricher;
import io.goobi.viewer.controller.model.alto.NamedEntityEnricher;
import io.goobi.viewer.controller.model.alto.TextEnricher;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.search.FuzzySearchTerm;

/**
 * Utility class for parsing and processing ALTO (Analyzed Layout and Text Object) XML documents.
 */
public final class ALTOTools {

    private static final Logger logger = LogManager.getLogger(ALTOTools.class);

    /** Constant <code>TAG_LABEL_IGNORE_REGEX</code>. */
    public static final String TAG_LABEL_IGNORE_REGEX =
            "(^[^a-zA-ZÄäÁáÀàÂâÖöÓóÒòÔôÜüÚúÙùÛûëÉéÈèÊêßñ]+)|([^a-zA-ZÄäÁáÀàÂâÖöÓóÒòÔôÜüÚúÙùÛûëÉéÈèÊêßñ]+$)";
    /**
     * Characters that can cause an "Invalid UTF-8 middle byte" error in the parser. Encoded as Unicode escapes (instead of the literal glyphs) so the
     * source file stays pure ASCII; the trailing U+FFFD replacement character in particular made the SonarCloud/ECJ parser emit an "Invalid character
     * encountered" warning. The escapes compile to exactly the same characters at runtime.
     */
    public static final String ALTO_PROBLEMATIC_CHARS = "[\uFB05\uFB06\uFB03\uFB04\uFB02\uFB01\uFFFD]";
    // Pre-compiled patterns to avoid per-call Pattern.compile() in hot paths (called for every ALTO word/tag)
    private static final Pattern TAG_LABEL_IGNORE_COMPILED = Pattern.compile(TAG_LABEL_IGNORE_REGEX);
    private static final Pattern ALTO_PROBLEMATIC_CHARS_COMPILED = Pattern.compile(ALTO_PROBLEMATIC_CHARS);

    /**
     * Word-level character cleanup shared by the plain-text and the HTML path. Uses the pre-compiled pattern to
     * avoid per-call Pattern.compile() in this hot path (called for every ALTO word).
     */
    private static final TextEnricher CHAR_CLEANUP_ENRICHER =
            (string, element) -> ALTO_PROBLEMATIC_CHARS_COMPILED.matcher(string).replaceAll(" ");

    /**
     * Private constructor.
     */
    private ALTOTools() {
        //
    }

    /**
     * Reads the plain full-text from an alto file. Don't merge line breaks.
     *
     * @param path path to the ALTO file
     * @param encoding character encoding to use when reading the file
     * @return {@link String} containing plain text from ALTO at the given path
     * @throws IOException if an I/O error occurs
     * @should return non-empty text from valid ALTO file
     */
    public static String getFulltext(Path path, String encoding) throws IOException {
        String altoString = FileTools.getStringFromFile(path.toFile(), encoding);
        return getFulltext(altoString, encoding, false);
    }

    /**
     * getFullText.
     *
     * @param alto ALTO XML document as a string
     * @param charset character encoding of the ALTO document
     * @param mergeLineBreakWords merge words split across line breaks into one
     * @return the plain text extracted from the ALTO XML document, or null on error
     * @should return non-empty text from valid ALTO string
     * @should return plain text without markup
     */
    public static String getFulltext(String alto, String charset, boolean mergeLineBreakWords) {
        try {
            return alto2Txt(alto, charset, mergeLineBreakWords);
        } catch (IOException | JDOMException e) {
            logger.error(e.getMessage(), e);
        }

        return null;
    }

    /**
     * getNERTags.
     *
     * @param alto ALTO XML document as a string
     * @param inCharset character encoding of the ALTO document
     * @param type NER tag type to filter by; null returns all types
     * @return a list of NER TagCount objects extracted from the given ALTO document
     * @should add identifier to tag count
     */
    public static List<TagCount> getNERTags(String alto, final String inCharset, NERTag.Type type) {
        String charset = inCharset;
        // Make sure an empty charset value is changed to null to avoid exceptions
        if (StringUtils.isBlank(charset)) {
            charset = null;
        }
        List<TagCount> ret = new ArrayList<>();
        try {
            AltoDocument doc = AltoDocument.getDocumentFromString(alto, charset);
            for (Tag tag : doc.getTags().getTagsAsList()) {
                if (type == null || type.matches(tag.getType())) {
                    addTags(createNERTag(tag), ret);
                }
            }
        } catch (UnsupportedEncodingException e) {
            logger.error("{}: {}", e.getMessage(), charset);
        } catch (JDOMException | IOException e) {
            logger.error(e.getMessage(), e);
        }

        return ret;
    }

    /**
     * @param tags tags to add or merge into the list
     * @param list target list to add tags to
     */
    private static void addTags(List<TagCount> tags, List<TagCount> list) {
        for (TagCount tag : tags) {
            int index = list.indexOf(tag);
            if (index > -1) {
                list.get(index).addReferences(tag.getReferences());
            } else {
                list.add(tag);
            }
        }
    }

    /**
     * Extracts ALTO {@code <LayoutTag>} occurrences from the given ALTO document as a list of {@link TagCount}s (one
     * per distinct label, its references accumulated), mirroring {@link #getNERTags(String, String, NERTag.Type)} but
     * keyed on {@code Tag.getLabel()} and filtered to {@code TagType.LAYOUT_TAG}. Layout tags carry no NER type or
     * authority URI, so the reused {@link TagCount} leaf uses {@link NERTag.Type#MISC} as a placeholder type (required
     * for the value-based merge/dedupe in {@link #addTags} and in the page/range containers) and an empty URI.
     *
     * @param alto ALTO XML document as a string
     * @param inCharset character encoding of the ALTO document
     * @param label if non-null, only tags with this exact LABEL are returned; null returns all layout tags
     * @param wordTagLabels LABELs configured as word tags (see {@link #filterWordTagReferences})
     * @return list of TagCounts for the document's layout tags
     * @should return layout tags with references
     * @should filter by label
     * @should keep only graphical references for word tags
     * @should keep references of word tags without graphical reference
     * @should ignore layout tags without label
     */
    @SuppressWarnings("rawtypes")
    public static List<TagCount> getLayoutTags(String alto, final String inCharset, String label, Collection<String> wordTagLabels) {
        String charset = inCharset;
        if (StringUtils.isBlank(charset)) {
            charset = null;
        }
        List<TagCount> ret = new ArrayList<>();
        try {
            AltoDocument doc = AltoDocument.getDocumentFromString(alto, charset);
            // A LayoutTag is declared per referenced element, so a label's references must be collected across all
            // of its declarations before the word-tag filter can tell the stroke from the text it covers.
            Map<String, List<GeometricData>> referencesByLabel = new LinkedHashMap<>();
            for (Tag tag : doc.getTags().getTagsAsList()) {
                if (tag.getTagType() == TagType.LAYOUT_TAG && StringUtils.isNotEmpty(tag.getLabel())
                        && (label == null || label.equals(tag.getLabel()))) {
                    referencesByLabel.computeIfAbsent(tag.getLabel(), k -> new ArrayList<>()).addAll(tag.getReferences());
                }
            }
            for (Entry<String, List<GeometricData>> entry : referencesByLabel.entrySet()) {
                addTags(createLayoutTag(entry.getKey(), filterWordTagReferences(entry.getKey(), entry.getValue(), wordTagLabels)), ret);
            }
        } catch (UnsupportedEncodingException e) {
            logger.error("{}: {}", e.getMessage(), charset);
        } catch (JDOMException | IOException e) {
            logger.error(e.getMessage(), e);
        }

        return ret;
    }

    /**
     * A word tag marks a drawn stroke, and the ALTO carries its LABEL twice: on the stroke itself (an ALTO
     * {@code <GraphicalElement>}) and on every word the stroke runs across. Only the strokes are occurrences, so the
     * word references are dropped - unless the page records no stroke at all, in which case they are all there is.
     *
     * @param label LABEL of the ALTO layout tag
     * @param references elements referencing it on this page
     * @param wordTagLabels LABELs configured as word tags; other labels pass through unchanged
     * @return the references to report as occurrences
     */
    @SuppressWarnings("rawtypes")
    static List<GeometricData> filterWordTagReferences(String label, List<GeometricData> references, Collection<String> wordTagLabels) {
        if (wordTagLabels == null || !wordTagLabels.contains(label)) {
            return references;
        }
        List<GeometricData> strokes =
                references.stream().filter(reference -> GraphicalElement.JDOM_NAME.equals(reference.getJDOMName())).toList();
        return strokes.isEmpty() ? references : strokes;
    }

    /**
     * @param value LABEL of the ALTO layout tag
     * @param references elements referencing it (one TagCount per reference)
     * @return List<TagCount>
     */
    @SuppressWarnings("rawtypes")
    static List<TagCount> createLayoutTag(String value, List<GeometricData> references) {
        List<TagCount> ret = new ArrayList<>(references.size());
        for (GeometricData reference : references) {
            ElementReference element = new ElementReference(reference.getId(), reference.getRect().getBounds(), reference.getContent(), null);
            // The ALTO element name tells the client whether the occurrence is a drawn stroke or a text region.
            element.setElementType(reference.getJDOMName());
            // Layout tags have no NER type; MISC is a placeholder so the value-based TagCount merge works (see javadoc).
            ret.add(new TagCount(value, Type.MISC, element));
        }
        return ret;
    }

    /**
     * @param tag ALTO named-entity tag to convert into TagCount entries
     * @return List<TagCount>
     * @should add identifier to TagCount
     */
    @SuppressWarnings("rawtypes")
    static List<TagCount> createNERTag(Tag tag) {
        String value = tag.getLabel();
        // Use pre-compiled pattern to avoid per-call Pattern.compile() in this hot path (called for every ALTO NER tag)
        value =
                TAG_LABEL_IGNORE_COMPILED.matcher(value).replaceAll(""); //NOSONAR TAG_LABEL_IGNORE_REGEX contains no lazy internal repetitions
        Type type = Type.getByLabel(tag.getType());
        if (type == null) {
            logger.trace("Unknown tag type: {}, using {}", tag.getType(), Type.MISC.name());
            type = Type.MISC;
        }
        ElementReference element = null;

        List<TagCount> ret = new ArrayList<>(tag.getReferences().size());
        for (GeometricData reference : tag.getReferences()) {
            String elementId = reference.getId();
            Rectangle elementCoordinates = reference.getRect().getBounds();
            String elementContent = reference.getContent();
            element = new ElementReference(elementId, elementCoordinates, elementContent, tag.getUri());
            TagCount nerTag = new TagCount(value, type, element);
            if (tag.getUri() != null) {
                // Parse authority identifier from URI, if available
                String identifier = Utils.getIdentifierFromURI(tag.getUri());
                if (StringUtils.isNotEmpty(identifier)) {
                    nerTag.setIdentifier(identifier);
                }
            }
            ret.add(nerTag);
        }

        return ret;
    }

    /**
     * alto2Txt.
     *
     * @param alto ALTO XML document as a string
     * @param charset character encoding of the ALTO document
     * @param mergeLineBreakWords merge words split across line breaks into one
     * @return the plain text extracted from the ALTO XML document
     * @throws java.io.IOException if any.
     * @throws javax.xml.stream.XMLStreamException if any.
     * @throws JDOMException if the XML cannot be parsed
     * @should join hyphenated words split across line breaks into complete words
     */
    protected static String alto2Txt(String alto, String charset, boolean mergeLineBreakWords)
            throws IOException, JDOMException {
        if (alto == null) {
            throw new IllegalArgumentException("alto may not be null");
        }

        // Plain-text extraction: character cleanup only, no HTML markup. Named-entity buttons and layout markup are
        // produced exclusively by the display path (see getFulltextHtml), so plain-text consumers (e.g. REST
        // plaintext endpoints, TEI conversion) receive clean text.
        AltoTextReader reader =
                new AltoTextReader(alto, charset != null ? charset : StringTools.DEFAULT_ENCODING, CHAR_CLEANUP_ENRICHER);

        return reader.extractText();
    }

    /**
     * Builds a structured HTML representation of the given ALTO document for display in the fulltext view. Applies
     * character cleanup, named-entity buttons and word-level layout markup (underline/strikethrough), and separates
     * handwritten margin annotations into dedicated side columns (see {@link AltoHtmlBuilder}).
     *
     * @param alto ALTO XML document as a string
     * @param charset character encoding of the ALTO document
     * @param locale locale for the annotation author names; null uses the current request locale
     * @return the structured HTML, or null on error
     * @should include authority data URI attributes in output
     * @should translate annotation names for the given locale
     * @should escape entity attribute values
     */
    public static String getFulltextHtml(String alto, String charset, Locale locale) {
        if (alto == null) {
            throw new IllegalArgumentException("alto may not be null");
        }
        Configuration config = DataManager.getInstance().getConfiguration();
        LayoutTagEnricher layoutEnricher = new LayoutTagEnricher(config.getAltoLayoutWordTagTypes(), config.getAltoLayoutWordTags());
        AltoHtmlBuilder builder = new AltoHtmlBuilder(config.getAltoLayoutPrintedLabel(),
                translateAnnotationTagNames(config.getAltoLayoutAnnotationTags(), locale),
                CHAR_CLEANUP_ENRICHER, new NamedEntityEnricher(), layoutEnricher);
        try {
            return builder.build(alto, charset != null ? charset : StringTools.DEFAULT_ENCODING);
        } catch (IOException | JDOMException e) {
            logger.error(e.getMessage(), e);
        }
        return null;
    }

    /**
     * Resolves the display names of the given annotation-tag mapping through the {@link ViewerResourceBundle}: a name
     * matching a message key is replaced by its translation, any other name stays as configured.
     *
     * @param annotationTags mapping of layout-tag LABEL to {@link AnnotationStyle} as configured
     * @param locale desired locale; null resolves to the current locale
     * @return a new ordered map with the same keys and style classes and translated display names
     * @should translate names that match a message key
     * @should keep literal names without a message key
     * @should pass null names through unchanged
     */
    public static Map<String, AnnotationStyle> translateAnnotationTagNames(Map<String, AnnotationStyle> annotationTags, Locale locale) {
        Map<String, AnnotationStyle> ret = LinkedHashMap.newLinkedHashMap(annotationTags.size());
        for (Map.Entry<String, AnnotationStyle> entry : annotationTags.entrySet()) {
            String name = entry.getValue().name();
            ret.put(entry.getKey(), new AnnotationStyle(entry.getValue().styleClass(),
                    name != null ? ViewerResourceBundle.getTranslation(name, locale) : null));
        }
        return ret;
    }

    public static XMLStreamReader createXmlParser(InputStream is) throws FactoryConfigurationError, XMLStreamException {
        XMLStreamReader parser;
        XMLInputFactory factory = XMLInputFactory.newInstance();
        // Disable access to external entities
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        parser = factory.createXMLStreamReader(is);
        return parser;
    }

    /**
     * getWordCoords.
     *
     * @param altoString ALTO XML document as a string
     * @param charset character encoding of the ALTO document
     * @param searchTerms set of terms whose coordinates to locate
     * @return a list of coordinate strings for words matching any of the given search terms in the ALTO document
     * @should return non empty collection for given input
     * @should match hyphenated words
     * @should match phrases
     * @should match diacritics via base letter
     * @should return collection with 3 elements
     */
    public static List<String> getWordCoords(String altoString, String charset, Set<String> searchTerms) {
        return getWordCoords(altoString, charset, searchTerms, 0);
    }

    /**
     * getRotatedCoordinates.
     *
     * @param inCoords comma-separated coordinate string to rotate
     * @param rotation rotation angle in degrees (0, 90, 180, 270)
     * @param pageSize dimensions of the page image
     * @return the rotated bounding box as a comma-separated coordinate string
     */
    public static String getRotatedCoordinates(final String inCoords, int rotation, Dimension pageSize) {
        String coords = inCoords;
        if (rotation != 0) {
            try {
                Rectangle wordRect = getRectangle(coords);
                wordRect = rotate(wordRect, rotation, pageSize);
                coords = getString(wordRect);
            } catch (NumberFormatException e) {
                logger.error("Cannot rotate coords {}: {}", coords, e.getMessage());
            }
        }
        return coords;
    }

    /**
     *
     * @param altoString String containing the ALTO XML document
     * @param charset character encoding of the ALTO document
     * @param searchTerms Set of search terms
     * @param rotation Image rotation in degrees
     * @return a list of coordinate strings for words matching any of the given search terms, rotated to match the image orientation
     * @should match hyphenated words
     * @should match phrases
     * @should match diacritics via base letter
     */
    public static List<String> getWordCoords(String altoString, String charset, Set<String> searchTerms, int rotation) {
        return getWordCoords(altoString, charset, searchTerms, 0, rotation);
    }

    public static List<String> getWordCoords(String altoString, String charset, Set<String> searchTerms, int proximitySearchDistance, int rotation) {
        return getWordCoords(altoString, charset, searchTerms, proximitySearchDistance, rotation, null);
    }

    /**
     * Returns word coordinates scaled to the given actual image size.
     *
     * @param altoString ALTO XML document as a string
     * @param charset character encoding of the ALTO document
     * @param searchTerms set of terms whose coordinates to locate
     * @param proximitySearchDistance maximum word distance for proximity search
     * @param rotation image rotation in degrees
     * @param imageSize actual image dimensions; if non-null and different from the ALTO page dimensions, coordinates are scaled proportionally
     * @return a list of coordinate strings scaled to the actual image size
     * @should scale coords when actual image size differs from ALTO page size
     */
    public static List<String> getWordCoords(String altoString, String charset, Set<String> searchTerms, int proximitySearchDistance, int rotation,
            Dimension imageSize) {
        try {
            CoordinateFinder finder = new CoordinateFinder(altoString, charset);
            List<String> coords = finder.getWordCoords(searchTerms, proximitySearchDistance, rotation);
            if (imageSize != null && !coords.isEmpty()) {
                Dimension pageSize = finder.getPageSize();
                if (pageSize.width > 0 && pageSize.height > 0
                        && (pageSize.width != imageSize.width || pageSize.height != imageSize.height)) {
                    coords = scaleCoords(coords, pageSize, imageSize);
                }
            }
            return coords;
        } catch (IOException | JDOMException e) {
            logger.error("Could not parse alto: {}", e.toString());
            return Collections.emptyList();
        }
    }

    /**
     * Scales a list of coordinate strings from one page size to another.
     *
     * @param coords list of coordinate strings in "x1,y1,x2,y2" format
     * @param fromSize source page dimensions (ALTO page size)
     * @param toSize target image dimensions
     * @return list of scaled coordinate strings
     */
    static List<String> scaleCoords(List<String> coords, Dimension fromSize, Dimension toSize) {
        double scaleX = (double) toSize.width / fromSize.width;
        double scaleY = (double) toSize.height / fromSize.height;
        List<String> scaled = new ArrayList<>(coords.size());
        for (String coord : coords) {
            try {
                Rectangle rect = getRectangle(coord);
                // Scale all four corners independently to avoid accumulated rounding errors
                int x1 = (int) (rect.x * scaleX);
                int y1 = (int) (rect.y * scaleY);
                int x2 = (int) ((rect.x + rect.width) * scaleX);
                int y2 = (int) ((rect.y + rect.height) * scaleY);
                scaled.add(getString(new Rectangle(x1, y1, x2 - x1, y2 - y1)));
            } catch (NumberFormatException e) {
                logger.error("Cannot scale coords {}: {}", coord, e.getMessage());
                scaled.add(coord);
            }
        }
        return scaled;
    }

    /**
     * @param rect rectangle whose coordinates to format
     * @return ALTO word coordinates as a {@link String}
     */
    private static String getString(Rectangle rect) {
        StringBuilder sb = new StringBuilder();
        sb.append(rect.x).append(",").append(rect.y).append(",").append(rect.x + rect.width).append(",").append(rect.y + rect.height);
        return sb.toString();
    }

    /**
     * rotate.
     *
     * @param rect rectangle to rotate around the image center
     * @param rotation rotation angle in degrees (90, 180, 270)
     * @param imageSize dimensions of the image for computing the rotation
     * @return the rotated bounding rectangle
     * @should return expected value for given input
     */
    protected static Rectangle rotate(Rectangle rect, int rotation, Dimension imageSize) {

        double x1 = rect.getMinX();
        double y1 = rect.getMinY();
        double x2 = rect.getMaxX();
        double y2 = rect.getMaxY();

        double w = imageSize.getWidth();
        double h = imageSize.getHeight();

        double x1r = x1;
        double y1r = y1;
        double x2r = x2;
        double y2r = y2;

        switch (rotation) {
            case 270:
                x1r = y1;
                y1r = w - x2;
                x2r = y2;
                y2r = w - x1;
                break;
            case 90:
                x1r = h - y2;
                y1r = x1;
                x2r = h - y1;
                y2r = x2;
                break;
            case 180:
                x1r = w - x2;
                y1r = h - y2;
                x2r = w - x1;
                y2r = h - y1;
                break;
            default:
                // coordinates unchanged
                break;
        }

        return new Rectangle((int) x1r, (int) y1r, (int) (x2r - x1r), (int) (y2r - y1r));

    }

    /**
     * Reads rectangle coordinates from the given String. The String-coordinates are assumed to be int coordinates for left, top, right, bottom in
     * that order
     *
     * @param string comma-separated left, top, right, bottom coordinate string
     * @return {@link Rectangle} from the given coordinates string
     */
    private static Rectangle getRectangle(String string) throws NumberFormatException {
        String[] parts = string.split(",\\s*");
        if (parts.length != 4) {
            throw new NumberFormatException("Rectangle coordinates must consist of four integer numbers");
        }
        int left = (int) Double.parseDouble(parts[0]);
        int top = (int) Double.parseDouble(parts[1]);
        int right = (int) Double.parseDouble(parts[2]);
        int bottom = (int) Double.parseDouble(parts[3]);

        return new Rectangle(left, top, right - left, bottom - top);
    }

    /**
     * getMatchALTOWord.
     *
     * @param eleWord ALTO word element whose content to match against
     * @param words array of search words to match against the element
     * @return 1 if there is a match; 0 otherwise
     * @should find fuzzy terms
     */
    public static int getMatchALTOWord(Word eleWord, String[] words) {
        if (eleWord == null) {
            throw new IllegalArgumentException("eleWord may not be null");
        }
        if (words == null || words.length == 0) {
            return 0;
        }

        // Word exists and has content
        String content = eleWord.getContent();
        // Normalize (remove diacritical marks)
        content = StringTools.removeDiacriticalMarks(content);
        // Clean up leading non-alphanumeric characters so that matching works
        while (!content.isEmpty() && !StringUtils.isAlphanumeric(content.substring(0, 1))) {
            content = content.substring(1);
        }
        // replace content with complete content of hyphenated word if applicable
        if (content.matches("\\S+")) {
            String subsContent = eleWord.getSubsContent();
            if (subsContent != null && !subsContent.isEmpty()) {
                content = subsContent;
            }
        }

        String[] contents = content.trim().split("\\s+");
        int hits = 0;
        for (String altoWord : contents) {
            for (String searchWord : words) {
                FuzzySearchTerm fuzzy = new FuzzySearchTerm(searchWord);
                if (fuzzy.matches(altoWord)) {
                    hits++;
                }
            }
        }
        return hits;

    }

    /**
     * getALTOCoords.
     *
     * @param element ALTO geometric element whose bounding box to extract
     * @return the bounding box of the given element as a comma-separated coordinate string (x, y, width, height)
     */
    public static String getALTOCoords(GeometricData element) {
        if (element == null) {
            throw new IllegalArgumentException("eleWord may not be null");
        }
        String coords = null;
        try {
            int hpos = (int) element.getRect().x;
            int vpos = (int) element.getRect().y;
            int height = (int) element.getRect().height;
            if (height <= 0) {
                int parentHeight = (int) Optional.ofNullable(element.getParent())
                        .filter(p -> p instanceof GeometricData)
                        .map(p -> (GeometricData) p)
                        .map(GeometricData::getRect)
                        .map(AltoCoords::getHeight)
                        .orElse(0.0)
                        .intValue();
                height = parentHeight;
            }
            int width = (int) element.getRect().width;
            coords = new StringBuilder().append(hpos)
                    .append(",")
                    .append(vpos)
                    .append(",")
                    .append(hpos + width)
                    .append(",")
                    .append(vpos + height)
                    .toString();
        } catch (NumberFormatException e) {
            logger.error(e.getMessage());
        }

        return coords;
    }
}