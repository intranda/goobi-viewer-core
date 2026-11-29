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
package io.goobi.viewer.api.rest.resourcebuilders;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.jdom2.Document;
import org.jdom2.JDOMException;
import org.jdom2.output.Format;

import de.intranda.digiverso.ocr.tei.TEIBuilder;
import de.intranda.digiverso.ocr.tei.convert.AbstractTEIConvert;
import de.intranda.digiverso.ocr.tei.convert.HtmlToTEIConvert;
import de.intranda.digiverso.ocr.tei.header.Identifier;
import de.intranda.digiverso.ocr.tei.header.Person;
import de.intranda.digiverso.ocr.tei.header.TEIHeaderBuilder;
import de.intranda.digiverso.ocr.tei.header.Title;
import de.intranda.digiverso.ocr.xml.DocumentReader;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ServiceNotAllowedException;
import io.goobi.viewer.api.rest.media.MediaFileResolver;
import io.goobi.viewer.controller.ALTOTools;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.exceptions.UncheckedPresentationException;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.translations.language.Language;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.StreamingOutput;

/**
 * @author Florian Alpers
 */
public class TextResourceBuilder {

    private static final Logger logger = LogManager.getLogger(TextResourceBuilder.class);

    private static final String EXCEPTION_NO_DOCUMENT_FOUND = "No document found with pi ";

    /**
     * Zero-arg constructor.
     */
    public TextResourceBuilder() {
        //
    }

    /**
     * Aggregate plain-text endpoint: concatenates the plain-text representation of every page of a record. Guarded against OOM via
     * {@link Configuration#getMaxAggregateFulltextSize()}.
     *
     * @should throw IllegalRequestException if aggregate fulltext size exceeds limit
     */
    public String getFulltext(String pi, HttpServletRequest request)
            throws IOException, PresentationException, IndexUnreachableException, IllegalRequestException {
        Map<Path, String> map = this.getFulltextMap(pi, request);

        // Cap aggregate response size to avoid OOM on very large works (same failure mode as
        // getAltoDocument). We use length()*2 as a conservative UTF-16 byte upper bound for the
        // in-heap cost (Java compact-strings may store as Latin-1, but the OOM-relevant peak is
        // the UTF-16 size).
        long limit = DataManager.getInstance().getConfiguration().getMaxAggregateFulltextSize();
        long total = sumStringSizesOrThrow(pi, map.values(), limit, "plaintext.zip");

        // 16L (not 16): keep the subtraction in long arithmetic so Math.min has two long operands.
        // Result never overflows numerically (MAX_VALUE - 16 fits in int), but the long literal
        // silences Sonar S2184 without changing semantics — the surrounding (int) cast is safe
        // because Math.min caps the value at Integer.MAX_VALUE - 16L.
        StringBuilder sb = new StringBuilder((int) Math.min(total, Integer.MAX_VALUE - 16L));
        for (String pageText : map.values()) {
            sb.append(pageText).append("\n\n");
        }
        // .trim() removed (peak-heap doubler on multi-MB strings).
        return sb.toString();
    }

    /**
     * String-list counterpart to {@link #sumFileSizesOrThrow(String, List, long, String)}: sums an UTF-16 byte upper bound (length() * 2 + 4 for the
     * {@code "\n\n"} separator) and throws if the running total exceeds the limit.
     *
     * Package-private for direct unit testing.
     *
     * @param pi persistent identifier (used only in the error message)
     * @param pages page-text Strings to sum
     * @param limit maximum allowed total bytes
     * @param zipFallback short suffix of the streaming alternative endpoint, e.g. {@code "plaintext.zip"}
     * @return total in bytes if the limit was not exceeded
     * @throws IllegalRequestException if the running total exceeds {@code limit}
     * @should throw IllegalRequestException when sum exceeds limit
     * @should return total when sum stays within limit
     */
    static long sumStringSizesOrThrow(String pi, java.util.Collection<String> pages, long limit, String zipFallback)
            throws IllegalRequestException {
        long total = 0;
        for (String page : pages) {
            total += (long) page.length() * 2 + 4; // *2 for UTF-16, +4 for "\n\n" separator
            if (total > limit) {
                throw new IllegalRequestException(String.format(
                        "Aggregate text size for record %s exceeds the configured limit of %d bytes (%d pages)."
                                + " Use /api/v1/records/%s/%s instead.",
                        pi, limit, pages.size(), pi, zipFallback));
            }
        }
        return total;
    }

    /**
     *
     * @param pi persistent identifier of the work
     * @param request {@link HttpServletRequest}
     * @return {@link StreamingOutput}
     * @throws IOException
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws ContentLibException
     * @should throw ContentNotFoundException if no fulltext files found
     */
    public StreamingOutput getFulltextAsZip(String pi, HttpServletRequest request)
            throws IOException, PresentationException, IndexUnreachableException, ContentLibException {
        logger.trace("getFulltextAsZip: {}", pi);
        String filename = pi + "_plaintext.zip";
        //        String foldername = DataManager.getInstance().getConfiguration().getFulltextFolder();
        //        String crowdsourcingFolderName = DataManager.getInstance().getConfiguration().getFulltextCrowdsourcingFolder();
        //        List<Path> files = getFiles(pi, foldername, crowdsourcingFolderName, null);
        //        if (files.isEmpty()) {
        // Fallback if no plaintext files found
        File tempFolder = new File(DataManager.getInstance().getConfiguration().getTempFolder(), pi + "_fulltext_" + System.currentTimeMillis());
        tempFolder.mkdir();
        Map<Path, String> map = this.getFulltextMap(pi, request);
        List<Path> tempFiles = new ArrayList<>();
        for (Entry<Path, String> entry : map.entrySet()) {
            String text = entry.getValue();
            File tempFile = new File(tempFolder, FilenameUtils.getBaseName(entry.getKey().getFileName().toString()) + ".txt");
            FileUtils.write(tempFile, text, StandardCharsets.UTF_8.name());
            tempFiles.add(tempFile.toPath());
        }
        tempFiles.sort((f1, f2) -> f1.getFileName().toString().compareTo(f2.getFileName().toString()));

        // Return 404 if no fulltext files exist for this record instead of letting
        // FileTools.compressZipFile throw an IllegalArgumentException
        if (tempFiles.isEmpty()) {
            throw new ContentNotFoundException("No fulltext files found for record " + pi);
        }

        try {
            return writeZipFile(tempFiles, filename);
        } finally {
            tempFiles.forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    logger.error("Error deleting temporary file {}", file);
                }
            });
            Files.deleteIfExists(tempFolder.toPath());
        }

    }

    public StreamingOutput getAltoAsZip(String pi, HttpServletRequest request)
            throws IOException, PresentationException, IndexUnreachableException, ContentLibException {
        String zipFileName = pi + "_alto.zip";
        String foldername = DataManager.getInstance().getConfiguration().getAltoFolder();
        String crowdsourcingFolderName = DataManager.getInstance().getConfiguration().getAltoCrowdsourcingFolder();
        // Replaced filesystem iteration with single Solr batch query to avoid O(n) per-file
        // permission checks and to exclude legacy filenames no longer known to the index.
        List<Path> files = getFilesFromSolr(pi, SolrConstants.FILENAME_ALTO, foldername, crowdsourcingFolderName, request);

        // Return 404 if no ALTO files exist for this record instead of letting
        // FileTools.compressZipFile throw an IllegalArgumentException
        if (files.isEmpty()) {
            throw new ContentNotFoundException("No ALTO files found for record " + pi);
        }

        return writeZipFile(files, zipFileName);
    }

    /**
     * Aggregate ALTO endpoint: returns concatenated ALTO XML for all pages of a record. Note: the result is NOT well-formed XML (multiple XML
     * declarations and root <code>&lt;alto&gt;</code> elements). Use {@link #getAltoAsZip(String, HttpServletRequest)} for parsable output.
     *
     * Guarded against OOM via {@link Configuration#getMaxAggregateAltoSize()}: rejects requests whose summed page-file size exceeds the configured
     * cap with HTTP 400 (via {@link IllegalRequestException}).
     *
     * @should throw IllegalRequestException if aggregate ALTO size exceeds limit
     */
    public String getAltoDocument(String pi, HttpServletRequest request)
            throws IOException, PresentationException, IndexUnreachableException, IllegalRequestException {
        String foldername = DataManager.getInstance().getConfiguration().getAltoFolder();
        String crowdsourcingFolderName = DataManager.getInstance().getConfiguration().getAltoCrowdsourcingFolder();
        // Replaced filesystem iteration with single Solr batch query (see getAltoAsZip).
        List<Path> files = getFilesFromSolr(pi, SolrConstants.FILENAME_ALTO, foldername, crowdsourcingFolderName, request);

        // Reject requests whose aggregate response would exceed the configured cap. Background:
        // a single concatenated String for a multi-thousand-page work allocates several hundred
        // MB of UTF-16 in the JVM heap and was previously doubled by .trim(). We've seen this
        // OOM Tomcat in production with a 419 MB / 2129-page ALTO set. Clients should use
        // /api/v1/records/{pi}/alto.zip for large works.
        long limit = DataManager.getInstance().getConfiguration().getMaxAggregateAltoSize();
        long total = sumFileSizesOrThrow(pi, files, limit, "alto.zip");

        // Pre-size the StringBuilder so it doesn't grow & copy. +files.size() reserves room for
        // the per-file '\n' separators.
        // 16L (not 16): keep the subtraction in long arithmetic so all Math.min operands are
        // long-typed. Numerically the constant subtraction never overflows; the suffix exists to
        // silence Sonar S2184 without semantic change.
        StringBuilder sb = new StringBuilder((int) Math.min(total + files.size(), Integer.MAX_VALUE - 16L));
        for (Path path : files) {
            String xmlString = FileTools.getStringFromFile(path.toFile(), StringTools.DEFAULT_ENCODING);
            sb.append(xmlString).append("\n");
        }
        // .trim() removed: on a multi-MB String it allocates a second copy of the same size and
        // was unnecessary here — page-level ALTO content does not have leading or trailing
        // whitespace that needs trimming at the aggregate level.
        return sb.toString();
    }

    /**
     * Sums the on-disk size of the given file paths and throws as soon as the running total exceeds the limit. Used by the aggregate ALTO endpoint to
     * fail fast before allocating the concatenated response.
     *
     * Package-private for direct unit testing — exercising this path through the public method requires Solr fixtures with FILENAME_ALTO entries that
     * the embedded test index does not carry for the bundled records.
     *
     * @param pi persistent identifier (used only in the error message)
     * @param files files to sum
     * @param limit maximum allowed total bytes
     * @param zipFallback short suffix of the streaming alternative endpoint, e.g. {@code "alto.zip"} or {@code "plaintext.zip"}
     * @return total size in bytes if the limit was not exceeded
     * @throws IOException on IO failure reading file metadata
     * @throws IllegalRequestException if the running total exceeds {@code limit}
     * @should throw IllegalRequestException when sum exceeds limit
     * @should return total when sum stays within limit
     */
    static long sumFileSizesOrThrow(String pi, List<Path> files, long limit, String zipFallback)
            throws IOException, IllegalRequestException {
        long total = 0;
        for (Path p : files) {
            total += Files.size(p);
            if (total > limit) {
                throw new IllegalRequestException(String.format(
                        "Aggregate text size for record %s exceeds the configured limit of %d bytes (%d files)."
                                + " Use /api/v1/records/%s/%s instead.",
                        pi, limit, files.size(), pi, zipFallback));
            }
        }
        return total;
    }

    /**
     *
     * @param pi persistent identifier of the work
     * @param fileName file name of the ALTO document to retrieve
     * @return StringPair(ALTO,charset)
     * @throws PresentationException
     * @throws IndexUnreachableException
     * @throws ContentNotFoundException
     */
    public StringPair getAltoDocument(String pi, String fileName) throws PresentationException,
            IndexUnreachableException, ContentNotFoundException {
        // logger.trace("getAltoDocument: {}/{}", pi, fileName); //NOSONAR Debug
        java.nio.file.Path file = DataFileTools.getDataFilePath(pi, DataManager.getInstance().getConfiguration().getAltoCrowdsourcingFolder(),
                DataManager.getInstance().getConfiguration().getAltoFolder(), fileName);

        if (file == null) {
            throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
        }
        if (!Files.isRegularFile(file)) {
            logger.warn("ALTO file not found: {}", file.toAbsolutePath());
            throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
        }

        try {
            // String charset = FileTools.getCharset(file);
            // logger.debug("ALTO file '{}' charset detected: {}", file.getFileName(), charset);
            String charset = StringTools.DEFAULT_ENCODING;
            String alto = FileTools.getStringFromFile(file.toFile(), charset);
            return new StringPair(alto, charset);
        } catch (FileNotFoundException e) {
            logger.debug(e.getMessage());
            throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
            throw new PresentationException("Error reading resource");
        }
    }

    /**
     * Returns the plain text of one page, read with {@link #getFulltext(Path)}, as TEI document with a header built from the record.
     *
     * @param pi persistent identifier of the work
     * @param file resolved plain text or ALTO file of the page
     * @return the TEI document
     * @throws PresentationException if the index rejects the query
     * @throws ContentLibException if the record does not exist or the text cannot be read or converted
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public String getFulltextAsTEI(String pi, Path file)
            throws PresentationException, ContentLibException, IndexUnreachableException {

        SolrDocument solrDoc = DataManager.getInstance().getSearchIndex().getDocumentByPI(pi);
        if (solrDoc != null) {

            String filename = file.getFileName().toString();
            try {
                String text = getFulltext(file);
                HtmlToTEIConvert textConverter = new HtmlToTEIConvert();
                text = convert(textConverter, text, filename);

                TEIHeaderBuilder header = createTEIHeader(solrDoc);

                TEIBuilder builder = new TEIBuilder();
                Document xmlDoc = builder.build(header, text);
                return DocumentReader.getAsString(xmlDoc, Format.getPrettyFormat());
            } catch (JDOMException e) {
                throw new ContentLibException("Unable to parse xml from alto file " + pi + ", " + filename, e);
            } catch (UncheckedPresentationException e) {
                throw new ContentLibException(e);
            }

        }

        throw new ContentNotFoundException(EXCEPTION_NO_DOCUMENT_FOUND + pi);
    }

    /**
     * Returns the TEI document of the record in the given language, or the full texts of its pages converted to TEI if it has none.
     *
     * <p>Requires {@link IPrivilegeHolder#PRIV_VIEW_FULLTEXT} for the record, like the routes that deliver the TEI document.
     *
     * @param pi persistent identifier of the work
     * @param langCode ISO language code for the requested TEI version
     * @param request {@link HttpServletRequest}; its user, client and address are checked
     * @return TEI document as {@link String}
     * @throws PresentationException if the index rejects a query or the access cannot be checked
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the TEI folder cannot be read
     * @throws ContentLibException if access is denied, the record does not exist or no text is found
     * @should deny tei of restricted record
     */
    public String getTeiDocument(String pi, String langCode, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {
        try {
            if (!AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, request)
                    .isGranted()) {
                throw new ServiceNotAllowedException("Access to fulltext of " + pi + " not allowed");
            }
        } catch (RecordNotFoundException e) {
            throw new ContentNotFoundException(EXCEPTION_NO_DOCUMENT_FOUND + pi);
        } catch (DAOException e) {
            throw new PresentationException("Access to fulltext cannot be checked: " + e.getMessage());
        }
        final Language language = DataManager.getInstance().getLanguageHelper().getLanguage(langCode);
        java.nio.file.Path teiPath = DataFileTools.getDataFilePath(pi, DataManager.getInstance().getConfiguration().getTeiFolder(), null, null);
        java.nio.file.Path filePath = getDocumentLanguageVersion(teiPath, language);
        return getTeiDocument(pi, filePath != null && Files.isRegularFile(filePath) ? filePath : null, request);
    }

    /**
     * Returns the given TEI document of the record, or the full texts of its pages converted to TEI if there is none. Access to the record is not
     * checked here; the full texts are only taken from pages whose {@link IPrivilegeHolder#PRIV_VIEW_FULLTEXT} is granted.
     *
     * @param pi persistent identifier of the work
     * @param teiFile resolved TEI file of the record; null if the record has none in the requested language
     * @param request {@link HttpServletRequest}
     * @return TEI document as {@link String}
     * @throws PresentationException if the index rejects a query
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the full texts cannot be read
     * @throws ContentLibException if the record does not exist or no text is found
     */
    public String getTeiDocument(String pi, Path teiFile, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {

        if (teiFile != null) {
            // TEI-based records
            try {
                Document doc = XmlTools.readXmlFile(teiFile);
                return XmlTools.getXMLOutputter().outputString(doc);
            } catch (FileNotFoundException e) {
                logger.debug(e.getMessage());
            } catch (IOException | JDOMException e) {
                logger.error(e.getMessage(), e);
            }
        } else {
            // All full-text pages as TEI (permission check for each page required)
            SolrDocument solrDoc = DataManager.getInstance().getSearchIndex().getDocumentByPI(pi);
            if (solrDoc == null) {
                throw new ContentNotFoundException(EXCEPTION_NO_DOCUMENT_FOUND + pi);
            }

            Map<java.nio.file.Path, String> fulltexts = getFulltextMap(pi, request);
            if (fulltexts.isEmpty()) {
                throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
            }

            TEIBuilder builder = new TEIBuilder();
            TEIHeaderBuilder header = createTEIHeader(solrDoc);
            HtmlToTEIConvert textConverter = new HtmlToTEIConvert();
            try {
                List<String> pages = fulltexts.entrySet()
                        .stream()
                        .sorted(Comparator.comparing(Map.Entry::getKey))
                        .map(entry -> convert(textConverter, entry.getValue(), entry.getKey().toString()))
                        .toList();

                Document xmlDoc = builder.build(header, pages);
                return DocumentReader.getAsString(xmlDoc, Format.getPrettyFormat());
            } catch (JDOMException e) {
                throw new ContentLibException("Unable to parse xml from alto file in " + pi, e);
            } catch (UncheckedPresentationException e) {
                throw new ContentLibException(e);
            }

        }

        throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
    }

    /**
     * Returns the given TEI document of the record as zip archive, or the full texts of its pages converted to TEI, one document per page, if
     * there is none. Access to the record is not checked here; the full texts are only taken from pages whose
     * {@link IPrivilegeHolder#PRIV_VIEW_FULLTEXT} is granted.
     *
     * @param pi persistent identifier of the work
     * @param teiFile resolved TEI file of the record; null if the record has none in the requested language
     * @param request {@link HttpServletRequest}
     * @return {@link StreamingOutput}
     * @throws PresentationException if the index rejects a query
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if the full texts cannot be read
     * @throws ContentLibException if the record does not exist, no text is found or the archive cannot be written
     */
    public StreamingOutput getTeiAsZip(String pi, Path teiFile, HttpServletRequest request)
            throws PresentationException, IndexUnreachableException, IOException, ContentLibException {

        if (teiFile != null) {
            String filename = pi + "_tei.zip";
            return writeZipFile(Collections.singletonList(teiFile), filename);
        }

        // All full-text pages as TEI
        SolrDocument solrDoc = DataManager.getInstance().getSearchIndex().getDocumentByPI(pi);
        if (solrDoc == null) {
            throw new ContentNotFoundException(EXCEPTION_NO_DOCUMENT_FOUND + pi);
        }

        Map<java.nio.file.Path, String> fulltexts = getFulltextMap(pi, request);
        if (fulltexts.isEmpty()) {
            throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
        }

        TEIBuilder builder = new TEIBuilder();
        TEIHeaderBuilder header = createTEIHeader(solrDoc);
        HtmlToTEIConvert textConverter = new HtmlToTEIConvert();
        Map<java.nio.file.Path, String> teis = new LinkedHashMap<>();

        try {
            for (Entry<Path, String> entry : fulltexts.entrySet()) {
                String filename = entry.getKey().getFileName().toString();
                filename = FilenameUtils.removeExtension(filename) + ".xml";
                String content = entry.getValue();
                content = convert(textConverter, content, filename);
                Document xmlDoc;
                xmlDoc = builder.build(header, content);
                String tei = DocumentReader.getAsString(xmlDoc, Format.getPrettyFormat());
                teis.put(Paths.get(filename), tei);
            }
            String filename = pi + "_tei.zip";
            return writeZipFile(teis, filename);
        } catch (JDOMException e) {
            throw new ContentLibException("Unable to parse xml from tei content in " + pi, e);
        } catch (UncheckedPresentationException e) {
            throw new ContentLibException(e);
        }

    }

    /**
     * Returns the given CMDI document.
     *
     * @param cmdiFile resolved CMDI file of the record
     * @return CMDI document as {@link String}
     * @throws ContentNotFoundException if the file cannot be read as XML
     */
    public String getCmdiDocument(Path cmdiFile) throws ContentNotFoundException {
        try {
            Document doc = XmlTools.readXmlFile(cmdiFile);
            return XmlTools.getXMLOutputter().outputString(doc);
        } catch (FileNotFoundException e) {
            logger.debug(e.getMessage());
        } catch (IOException | JDOMException e) {
            logger.error(e.getMessage(), e);
        }
        throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
    }

    /**
     * Returns the content of a resolved text file.
     *
     * @param file resolved file
     * @return the content, read as UTF-8
     * @throws ContentNotFoundException if the file cannot be read
     */
    public String getContentAsText(Path file) throws ContentNotFoundException {
        try {
            return FileTools.getStringFromFile(file.toFile(), StringTools.DEFAULT_ENCODING);
        } catch (FileNotFoundException e) {
            logger.debug(e.getMessage());
        } catch (IOException e) {
            logger.error(e.getMessage(), e);
        }
        throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
    }

    /**
     * Returns the ALTO document of a resolved ALTO file.
     *
     * @param file resolved ALTO file
     * @return StringPair(ALTO,charset)
     * @throws ContentNotFoundException if the file cannot be read
     */
    public StringPair getAltoDocument(Path file) throws ContentNotFoundException {
        return new StringPair(getContentAsText(file), StringTools.DEFAULT_ENCODING);
    }

    /**
     * Returns the plain text of a page from a resolved file: the content of a plain text file, or the text of an ALTO file (name ending in
     * <code>.xml</code>).
     *
     * @param file resolved plain text or ALTO file
     * @return plain text of the page
     * @throws ContentNotFoundException if the file cannot be read
     * @should read stored text and convert alto
     */
    public String getFulltext(Path file) throws ContentNotFoundException {
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) {
            try {
                return ALTOTools.getFulltext(file, StringTools.DEFAULT_ENCODING);
            } catch (IOException e) {
                logger.error(e.getMessage(), e);
                throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);
            }
        }
        return getContentAsText(file);
    }

    /**
     * getFulltext.
     *
     * @param pi persistent identifier of the work
     * @param fileName file name of the plain-text or ALTO page to retrieve
     * @return plain text content of the requested page
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException if any.
     * @throws DAOException
     * @throws ServiceNotAllowedException
     */
    public String getFulltext(String pi, String fileName) throws PresentationException, IndexUnreachableException, ContentNotFoundException {

        java.nio.file.Path file = DataFileTools.getDataFilePath(pi, DataManager.getInstance().getConfiguration().getFulltextCrowdsourcingFolder(),
                DataManager.getInstance().getConfiguration().getFulltextFolder(), fileName);
        if (file != null && Files.isRegularFile(file)) {
            try {
                return FileTools.getStringFromFile(file.toFile(), StringTools.DEFAULT_ENCODING);
            } catch (FileNotFoundException e) {
                logger.debug(e.getMessage());
            } catch (IOException e) {
                logger.error(e.getMessage(), e);
            }
        } else {
            // Fallback: look for corresponding ALTO file when no plaintext exists
            file = DataFileTools.getDataFilePath(pi, DataManager.getInstance().getConfiguration().getAltoFolder(),
                    DataManager.getInstance().getConfiguration().getAltoFolder(), fileName.replaceAll("(?i)\\.txt", ".xml"));
            if (file != null && Files.isRegularFile(file)) {
                try {
                    return ALTOTools.getFulltext(file, StringTools.DEFAULT_ENCODING);
                } catch (IOException e) {
                    logger.error(e.getMessage(), e);
                }
            }
        }
        throw new ContentNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND);

    }

    /**
     * Collects full-text file paths and content in a map. Priority is given to files from plaintext resources, with missing files being stuffed with
     * converted ALTO.
     *
     * @param pi persistent identifier of the work
     * @param request current HTTP servlet request for access checking
     * @return map of page file paths to their full-text content
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should prioritize plaintext files over alto
     */
    public Map<java.nio.file.Path, String> getFulltextMap(String pi, HttpServletRequest request)
            throws IOException, PresentationException, IndexUnreachableException {
        Map<java.nio.file.Path, String> ret = new TreeMap<>();
        // Replaced filesystem iteration with single Solr batch query for fulltext files.
        List<java.nio.file.Path> fulltextFiles = getFilesFromSolr(pi, SolrConstants.FILENAME_FULLTEXT,
                DataManager.getInstance().getConfiguration().getFulltextCrowdsourcingFolder(),
                DataManager.getInstance().getConfiguration().getFulltextFolder(), request);

        Map<java.nio.file.Path, String> fileMapFromPlaintext = null;
        if (!fulltextFiles.isEmpty()) {
            logger.debug("{}: Collecting {} plaintext files from {}", pi, fulltextFiles.size(),
                    fulltextFiles.get(0).getParent().toAbsolutePath());
            fileMapFromPlaintext = fulltextFiles.stream().collect(Collectors.toMap(p -> p, p -> {
                try {
                    return FileTools.getStringFromFile(p.toFile(), StringTools.DEFAULT_ENCODING);
                } catch (IOException e) {
                    logger.error("Error reading file {}", p, e);
                    return "";
                }
            }));
        }

        // Add collected plaintext files first to know which pages already have text
        final Set<String> fileNames = new HashSet<>();
        if (fileMapFromPlaintext != null && !fileMapFromPlaintext.isEmpty()) {
            for (Entry<Path, String> entry : fileMapFromPlaintext.entrySet()) {
                ret.put(entry.getKey(), entry.getValue());
                fileNames.add(entry.getKey().getFileName().toString());
                logger.trace("Added {} from plain text", entry.getKey());
            }
        }

        // Only parse ALTO files for pages that have no plaintext yet (skip expensive XML parsing for pages with existing plaintext)
        List<java.nio.file.Path> altoFiles = getFilesFromSolr(pi, SolrConstants.FILENAME_ALTO,
                DataManager.getInstance().getConfiguration().getAltoFolder(),
                DataManager.getInstance().getConfiguration().getAltoFolder(), request);
        if (!altoFiles.isEmpty()) {
            // Filter out ALTO files for which plaintext already exists before parsing
            List<java.nio.file.Path> altoFilesToConvert = altoFiles.stream()
                    .filter(p -> {
                        String txtName = p.getFileName().toString().replaceAll("(?i)\\.(alto|xml)", ".txt");
                        return !fileNames.contains(txtName);
                    })
                    .toList();
            logger.debug("{}: {} ALTO files found, {} need conversion ({} skipped due to existing plaintext)",
                    pi, altoFiles.size(), altoFilesToConvert.size(), altoFiles.size() - altoFilesToConvert.size());
            altoFilesToConvert.forEach(p -> {
                try {
                    String text = ALTOTools.getFulltext(p, StringTools.DEFAULT_ENCODING);
                    ret.put(Paths.get(p.toString().replaceAll("(?i)\\.(alto|xml)", ".txt")), text);
                } catch (IOException e) {
                    logger.error("Error reading file {}", p, e);
                }
            });
        }

        return ret;
    }

    /**
     * Fetches the accessible file paths for a record by querying Solr for canonical filenames, evaluating access conditions in memory (one batch Solr
     * query total), and resolving each bare filename to a filesystem {@link java.nio.file.Path}.
     *
     * <p>
     * Files present in Solr but absent from disk or outside their folder are silently skipped. Legacy filenames on disk that are absent from Solr
     * are never returned.
     *
     * @param pi persistent identifier of the record
     * @param filenameField Solr field to query, e.g. {@code SolrConstants.FILENAME_ALTO}
     * @param foldername primary data folder name (e.g. alto, fulltext)
     * @param altFoldername fallback folder name (e.g. alto_crowdsourcing)
     * @param request current HTTP servlet request for access checking
     * @return accessible file paths ordered by Solr page ORDER; empty list if none accessible
     */
    private static List<java.nio.file.Path> getFilesFromSolr(String pi, String filenameField,
            String foldername, String altFoldername, HttpServletRequest request) {
        List<String> filenames = AccessConditionUtils.fetchAccessibleFileNames(
                pi, filenameField, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, request);
        List<java.nio.file.Path> result = new ArrayList<>(filenames.size());
        List<String> folderNames =
                altFoldername != null && !altFoldername.equals(foldername) ? List.of(foldername, altFoldername) : List.of(foldername);
        for (String filename : filenames) {
            try {
                // Files that Solr knows about but which no longer exist on disk or lie outside their folder are skipped
                MediaFileResolver.locateRecordFile(pi, folderNames, filename).ifPresent(result::add);
            } catch (PresentationException | IndexUnreachableException | IOException e) {
                // Log and skip individual files that cannot be resolved; do not abort the whole list
                logger.error("Error resolving data file path for {}/{}: {}", pi, filename, e.getMessage());
            }
        }
        return result;
    }

    /**
     * getFiles.
     *
     * @param folder primary directory path to list files from
     * @param altFolder fallback directory path merged with primary results
     * @param filter optional filename regex pattern; null matches all files
     * @param request current HTTP servlet request for access checking
     * @return sorted, access-filtered, deduplicated list of file paths
     * @throws java.io.IOException if any.
     */
    private static List<java.nio.file.Path> getFiles(java.nio.file.Path folder, java.nio.file.Path altFolder, String filter,
            HttpServletRequest request) throws IOException {

        List<java.nio.file.Path> files = new ArrayList<>();
        // Resolve the current user once for all access checks in this method to avoid
        // repeated expensive session attribute scans (findInstanceInSessionAttributes) per file.
        User currentUser = AccessConditionUtils.retrieveUserFromContext(request != null ? request.getSession(false) : null);

        if (folder != null && Files.isDirectory(folder)) {
            try (Stream<java.nio.file.Path> paths = Files.list(folder)
                    .filter(p -> p.getFileName().toString().toLowerCase().matches(StringUtils.isBlank(filter) ? ".*" : filter))
                    .filter(p -> {
                        try {
                            return AccessConditionUtils
                                    .checkAccessPermissionByIdentifierAndFileNameWithSessionMap(request != null ? request.getSession(false) : null,
                                            p.getParent().getFileName().toString(), p.getFileName().toString(),
                                            IPrivilegeHolder.PRIV_VIEW_FULLTEXT, NetTools.getIpAddress(request), currentUser)
                                    .isGranted();
                        } catch (IndexUnreachableException | DAOException e) {
                            logger.error(e.getMessage());
                            return false;
                        }
                    })
                    .sorted((p1, p2) -> p1.getFileName().toString().compareTo(p2.getFileName().toString()))) {

                files = paths.toList();
            }
        }

        if (altFolder != null && Files.isDirectory(altFolder)) {
            try (Stream<java.nio.file.Path> paths = Files.list(altFolder)
                    .filter(p -> p.getFileName().toString().toLowerCase().matches(StringUtils.isBlank(filter) ? ".*" : filter))
                    .filter(p -> {
                        try {
                            return AccessConditionUtils
                                    .checkAccessPermissionByIdentifierAndFileNameWithSessionMap(request != null ? request.getSession(false) : null,
                                            p.getParent().getFileName().toString(), p.getFileName().toString(),
                                            IPrivilegeHolder.PRIV_VIEW_FULLTEXT, NetTools.getIpAddress(request), currentUser)
                                    .isGranted();
                        } catch (IndexUnreachableException | DAOException e) {
                            logger.error(e.getMessage());
                            return false;
                        }
                    })
                    .sorted((p1, p2) -> p1.getFileName().toString().compareTo(p2.getFileName().toString()))) {
                List<java.nio.file.Path> altFiles = paths.toList();

                files = new ArrayList<>(Stream.of(files, altFiles)
                        .flatMap(List::stream)
                        .collect(Collectors.toMap(java.nio.file.Path::getFileName, path -> path,
                                (java.nio.file.Path path1, java.nio.file.Path path2) -> path1 == null ? path2 : path1))
                        .values());
            }

        }
        return files;
    }

    /**
     * createTEIHeader.
     *
     * @param solrDoc Solr document providing title, author, and identifier metadata
     * @return TEI header builder populated with metadata from the Solr document
     */
    private static TEIHeaderBuilder createTEIHeader(SolrDocument solrDoc) {
        TEIHeaderBuilder header = new TEIHeaderBuilder();

        Optional.ofNullable(solrDoc.getFieldValue(SolrConstants.LABEL))
                .map(SolrTools::getAsString)
                .map(Title::new)
                .ifPresent(header::setTitle);

        List<String> authors = Optional.ofNullable(solrDoc.getFieldValues("MD_AUTHOR"))
                .orElse(Collections.emptyList())
                .stream()
                .map(SolrTools::getAsString)
                .toList();
        for (String name : authors) {
            if (name.contains(",")) {
                String[] parts = name.split(",");
                header.addAuthor(new Person(parts[1], parts[0]));
            } else {
                header.addAuthor(new Person(name));
            }
        }

        Optional.ofNullable(solrDoc.getFieldValue(SolrConstants.PI))
                .map(SolrTools::getAsString)
                .map(Identifier::new)
                .ifPresent(header::addIdentifier);
        return header;
    }

    /**
     * Returns the first file on the given folder path that contains the requested language code in its name. ISO-3 files are preferred, with a
     * fallback to ISO-2.
     *
     * @param folder directory path to search for language-specific files
     * @param language the requested document language
     * @return Path of the requested file; null if not found
     * @throws IOException
     */
    private static java.nio.file.Path getDocumentLanguageVersion(java.nio.file.Path folder, Language language) throws IOException {
        if (language == null) {
            throw new IllegalArgumentException("language may not be null");
        }
        if (folder == null || !Files.isDirectory(folder)) {
            return null;
        }

        java.nio.file.Path ret;
        // This will return the file with the requested language or alternatively the first file in the TEI folder
        try (Stream<java.nio.file.Path> teiFiles = Files.list(folder)) {
            ret = teiFiles.filter(path -> path.getFileName().toString().endsWith("_" + language.getIsoCode() + ".xml")).findFirst().orElse(null);
        }
        // Fallback to ISO-2
        if (ret == null) {
            try (Stream<java.nio.file.Path> teiFiles = Files.list(folder)) {
                ret = teiFiles.filter(path -> path.getFileName().toString().endsWith("_" + language.getIsoCodeOld() + ".xml"))
                        .findFirst()
                        .orElse(null);
            }
        }

        return ret;
    }

    /**
     * getTEIFiles.
     *
     * @param pi persistent identifier used to locate the TEI folder
     * @return list of all language-specific TEI file paths for the record
     */
    public List<java.nio.file.Path> getTEIFiles(String pi) {
        try {
            java.nio.file.Path teiPath = DataFileTools.getDataFolder(pi, DataManager.getInstance().getConfiguration().getTeiFolder());
            List<java.nio.file.Path> filePaths = new ArrayList<>();
            if (Files.exists(teiPath)) {
                // This will return the file with the requested language or alternatively the first file in the TEI folder
                try (Stream<java.nio.file.Path> teiFiles = Files.list(teiPath)) {
                    filePaths = teiFiles.filter(path -> path.getFileName().toString().matches(".*_[a-z]{1,3}\\.xml")).toList();
                } catch (IOException e) {
                    logger.error(e.toString(), e);
                }
            }

            return filePaths;
        } catch (PresentationException e) {
            logger.error(e.getMessage());
        } catch (IndexUnreachableException e) {
            logger.error(e.getMessage(), e);
        }

        return Collections.emptyList();
    }

    /**
     * getTEIFiles.
     *
     * @param pi persistent identifier used to locate the TEI folder
     * @param langCode ISO language code to filter TEI files by
     * @return list of TEI file paths matching the requested language
     */
    public List<java.nio.file.Path> getTEIFiles(String pi, String langCode) {
        try {
            java.nio.file.Path teiPath = DataFileTools.getDataFolder(pi, DataManager.getInstance().getConfiguration().getTeiFolder());
            List<java.nio.file.Path> filePaths = new ArrayList<>();
            if (Files.exists(teiPath)) {
                Language language = DataManager.getInstance().getLanguageHelper().getLanguage(langCode);
                if (language == null) {
                    return Collections.emptyList();
                }
                // This will return the file with the requested language or alternatively the first file in the TEI folder
                try (Stream<java.nio.file.Path> teiFiles = Files.list(teiPath)) {
                    filePaths = teiFiles
                            .filter(path -> path.getFileName().toString().endsWith("_" + language.getIsoCode() + ".xml"))
                            .toList();
                } catch (IOException e) {
                    logger.error(e.toString(), e);
                }
            }

            return filePaths;
        } catch (PresentationException e) {
            logger.error(e.getMessage());
        } catch (IndexUnreachableException e) {
            logger.error(e.getMessage(), e);
        }

        return Collections.emptyList();
    }

    /**
     * getCMDIFile.
     *
     * @param pi persistent identifier used to locate the CMDI folder
     * @param langCode ISO language code to select the matching CMDI file
     * @return path to the language-specific CMDI file, or null if not found
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public java.nio.file.Path getCMDIFile(String pi, String langCode) throws IOException, PresentationException, IndexUnreachableException {
        java.nio.file.Path cmdiPath = DataFileTools.getDataFolder(pi, DataManager.getInstance().getConfiguration().getCmdiFolder());
        java.nio.file.Path filePath = null;
        logger.trace("CMDI: {}", cmdiPath.toAbsolutePath());
        if (Files.exists(cmdiPath)) {
            // This will return the file with the requested language or alternatively the first file in the CMDI folder
            try (Stream<java.nio.file.Path> cmdiFiles = Files.list(cmdiPath)) {
                final Language language = DataManager.getInstance().getLanguageHelper().getLanguage(langCode);
                if (language == null) {
                    return null;
                }
                filePath = cmdiFiles.filter(path -> path.getFileName().toString().endsWith("_" + language.getIsoCode() + ".xml"))
                        .findFirst()
                        .orElse(null);
            }
        }

        return filePath;
    }

    /**
     * getCMDIFiles.
     *
     * @param pi persistent identifier used to locate the CMDI folder
     * @return list of all language-specific CMDI file paths for the record
     */
    public List<java.nio.file.Path> getCMDIFiles(String pi) {

        try {
            java.nio.file.Path cdmiPath = DataFileTools.getDataFolder(pi, DataManager.getInstance().getConfiguration().getCmdiFolder());
            List<java.nio.file.Path> filePaths = new ArrayList<>();
            if (Files.exists(cdmiPath)) {
                // This will return the file with the requested language or alternatively the first file in the CMDI folder
                try (Stream<java.nio.file.Path> teiFiles = Files.list(cdmiPath)) {
                    filePaths = teiFiles.filter(path -> path.getFileName().toString().matches(".*_[a-z]{1,3}\\.xml")).toList();
                } catch (IOException e) {
                    logger.error(e.toString(), e);
                }
            }
            return filePaths;
        } catch (PresentationException e) {
            logger.error(e.getMessage());
        } catch (IndexUnreachableException e) {
            logger.error(e.getMessage(), e);
        }

        return Collections.emptyList();
    }

    /**
     *
     * @param contentMap map of file paths to their text content to include in the ZIP
     * @param filename desired name of the resulting ZIP file
     * @return {@link StreamingOutput}
     * @throws ContentLibException
     */
    private static StreamingOutput writeZipFile(Map<Path, String> contentMap, String filename) throws ContentLibException {
        File tempFile = new File(DataManager.getInstance().getConfiguration().getTempFolder(), filename);
        try {
            if (!tempFile.getParentFile().exists() && !tempFile.getParentFile().mkdirs()) {
                throw new ContentLibException("Not allowed to create temp file directory " + tempFile.getParentFile());
            }

            FileTools.compressZipFile(contentMap, tempFile, 9);
            return out -> {
                try (FileInputStream in = new FileInputStream(tempFile)) {
                    FileTools.copyStream(out, in);
                    out.flush();
                    out.close();
                } catch (IOException e) {
                    logger.trace(e.getMessage(), e);
                } finally {
                    if (tempFile.exists()) {
                        FileUtils.deleteQuietly(tempFile);
                    }
                }
            };
        } catch (IOException e) {
            if (tempFile.exists()) {
                FileUtils.deleteQuietly(tempFile);
            }
            throw new ContentNotFoundException("Resource not found or not accessible", e);
        }
    }

    /**
     *
     * @param files list of file paths to include in the ZIP
     * @param filename desired name of the resulting ZIP file
     * @return {@link StreamingOutput}
     * @throws ContentLibException
     */
    private static StreamingOutput writeZipFile(List<Path> files, String filename) throws ContentLibException {
        File tempFile = new File(DataManager.getInstance().getConfiguration().getTempFolder(), filename);
        try {
            if (!tempFile.getParentFile().exists() && !tempFile.getParentFile().mkdirs()) {
                throw new ContentLibException("Not allowed to create temp file directory " + tempFile.getParentFile());
            }

            FileTools.compressZipFile(files.stream().map(Path::toFile).toList(), tempFile, 9);
            return out -> {
                try (FileInputStream in = new FileInputStream(tempFile)) {
                    FileTools.copyStream(out, in);
                    out.flush();
                    out.close();
                } catch (IOException e) {
                    logger.trace(e.getMessage(), e);
                } finally {
                    if (tempFile.exists()) {
                        FileUtils.deleteQuietly(tempFile);
                    }
                }
            };
        } catch (IOException e) {
            if (tempFile.exists()) {
                FileUtils.deleteQuietly(tempFile);
            }
            throw new ContentNotFoundException("Resource not found or not accessible", e);
        }
    }

    /**
     *
     * @param converter the TEI converter to apply
     * @param input the raw text input to convert
     * @param identifier source identifier used in error messages
     * @return Converted input
     * @throws UncheckedPresentationException
     */
    private static String convert(AbstractTEIConvert converter, String input, String identifier) throws UncheckedPresentationException {
        try {
            return converter.convert(input);
        } catch (NullPointerException | IllegalArgumentException e) {
            throw new UncheckedPresentationException("Error converting the input from " + identifier, e);
        }
    }
}
