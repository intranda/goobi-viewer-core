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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.unigoettingen.sub.commons.contentlib.exceptions.ContentLibException;
import de.unigoettingen.sub.commons.contentlib.exceptions.ContentNotFoundException;
import io.goobi.viewer.api.rest.resourcebuilders.TextResourceBuilder;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.exceptions.AccessDeniedException;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.AccessConditionUtils;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.viewer.Dataset;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Utility class for locating and accessing data files (ALTO, TEI, etc.) on the viewer file system.
 */
public final class DataFileTools {

    private static final Logger logger = LogManager.getLogger(DataFileTools.class);

    /**
     * Hidden constructor to avoid instantiating the class.
     */
    private DataFileTools() {
    }

    /**
     * Retrieves the path to viewer home or repositories root, depending on the record. Used to generate a specific task client query parameter.
     *
     * @param pi Record identifier
     * @return The root folder path of the data repositories; viewer home if none are used
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static String getDataRepositoryPathForRecord(String pi) throws PresentationException, IndexUnreachableException {
        String dataRepositoryPath = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);
        return getDataRepositoryPath(dataRepositoryPath);
    }

    /**
     * Returns the absolute path to the data repository with the given name (including a slash at the end). Package private to discourage direct usage
     * by clients.
     *
     * @param dataRepositoryPath Data repository name or absolute path
     * @return Absolute path of dataRepositoryPath
     * @should return correct path for empty data repository
     * @should return correct path for data repository name
     * @should return correct path for absolute data repository path
     */
    static String getDataRepositoryPath(String dataRepositoryPath) {
        if (StringUtils.isBlank(dataRepositoryPath)) {
            return DataManager.getInstance().getConfiguration().getViewerHome();
        }

        String adapted = FileTools.adaptPathForWindows(dataRepositoryPath);
        if (Paths.get(adapted).isAbsolute()) {
            return adapted + '/';
        }

        return DataManager.getInstance().getConfiguration().getDataRepositoriesHome() + dataRepositoryPath + '/';
    }

    /**
     * Constructs the media folder path for the given pi, either directly in viewer-home or within a data repository.
     *
     * @param pi The work PI. This is both the actual name of the folder and the identifier used to look up data repository in solr
     * @return A Path to the media folder for the given PI
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getMediaFolder(String pi) throws PresentationException, IndexUnreachableException {
        return getDataFolder(pi, DataManager.getInstance().getConfiguration().getMediaFolder());
    }

    /**
     * Returns the root paths of all media directories across every configured data repository, including the viewer-home media directory for records
     * that are not assigned to any repository.
     *
     * <p>
     * Each returned path has the form {@code …/mediaFolder/} and may or may not exist on disk. Callers should check
     * {@link Files#isDirectory(Path, java.nio.file.LinkOption...)} before attempting to list contents.
     *
     * @return list of media root {@link Path}s; never {@code null}
     */
    public static List<Path> getAllMediaRoots() {
        Configuration config = DataManager.getInstance().getConfiguration();
        String mediaFolder = config.getMediaFolder();

        List<Path> roots = new java.util.ArrayList<>();

        // records stored directly in viewerHome (no data repository)
        roots.add(Paths.get(config.getViewerHome(), mediaFolder));

        // one media root per data repository sub-directory
        String reposHome = config.getDataRepositoriesHome();
        if (StringUtils.isNotBlank(reposHome)) {
            Path reposRoot = Paths.get(reposHome);
            if (Files.isDirectory(reposRoot)) {
                try (Stream<Path> repos = Files.list(reposRoot)) {
                    repos.filter(Files::isDirectory)
                            .map(repo -> repo.resolve(mediaFolder))
                            .forEach(roots::add);
                } catch (IOException e) {
                    logger.warn("Error listing data repositories in {}: {}", reposRoot, e.toString());
                }
            }
        }

        return roots;
    }

    /**
     * Constructs the pdf folder path for the given pi, either directly in viewer-home or within a data repository.
     *
     * @param pi The work PI. This is both the actual name of the folder and the identifier used to look up data repository in solr
     * @return A Path to the pdf folder for the given PI
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getPdfFolder(String pi) throws PresentationException, IndexUnreachableException {
        return getDataFolder(pi, DataManager.getInstance().getConfiguration().getPdfFolder());
    }

    /**
     * Constructs the alto folder path for the given pi, either directly in viewer-home or within a data repository.
     *
     * @param pi The work PI. This is both the actual name of the folder and the identifier used to look up data repository in solr
     * @return A Path to the alto folder for the given PI
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getAltoFolder(String pi) throws PresentationException, IndexUnreachableException {
        return getDataFolder(pi, DataManager.getInstance().getConfiguration().getAltoFolder());
    }

    /**
     * Returns a map of Paths for each data folder name passed as an argument.
     *
     * @param pi The record identifier. This is both the actual name of the folder and the identifier used to look up data repository in Solr
     * @param dataFolderNames names of the data folders to resolve
     * @return HashMap&lt;dataFolderName,Path&gt;
     * @should return all requested data folders
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Map<String, Path> getDataFolders(String pi, String... dataFolderNames) throws PresentationException, IndexUnreachableException {
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }
        if (dataFolderNames == null) {
            throw new IllegalArgumentException("dataFolderNames may not be null");
        }

        String dataRepositoryName = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);

        Map<String, Path> ret = HashMap.newHashMap(dataFolderNames.length);
        for (String dataFolderName : dataFolderNames) {
            ret.put(dataFolderName, getDataFolder(pi, dataFolderName, dataRepositoryName));
        }

        return ret;
    }

    /**
     * Constructs the folder path for data of the given pi, either directly in viewer-home or within a data repository.
     *
     * @param pi The record identifier. This is both the actual name of the folder and the identifier used to look up data repository in Solr
     * @param dataFolderName the data folder within the repository; e.g 'media' or 'alto'
     * @return A Path to the data folder for the given PI
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return correct folder if no data repository used
     * @should return correct folder if data repository used
     */
    public static Path getDataFolder(String pi, String dataFolderName) throws PresentationException, IndexUnreachableException {
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }

        String dataRepository = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);
        return getDataFolder(pi, dataFolderName, dataRepository);
    }

    /**
     * Returns the data folder path for the given record identifier. To be used in clients that already possess the data repository name.
     *
     * @param pi persistent identifier of the record
     * @param dataFolderName name of the data subfolder (e.g. 'alto', 'media')
     * @param dataRepositoryFolder Absolute path to the data repository folder or just the folder name
     * @should return correct folder if no data repository used
     * @should return correct folder if data repository used
     * @return the resolved path to the named data subfolder for the given record
     */
    public static Path getDataFolder(String pi, String dataFolderName, String dataRepositoryFolder) {
        Path repository;
        // TODO Find a way to use absolute repo paths in unit tests
        if (StringUtils.isBlank(dataRepositoryFolder)) {
            repository = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome());
        } else if (Paths.get(FileTools.adaptPathForWindows(dataRepositoryFolder)).isAbsolute()) {
            repository = Paths.get(FileTools.adaptPathForWindows(dataRepositoryFolder));
        } else {
            repository = Paths.get(DataManager.getInstance().getConfiguration().getDataRepositoriesHome(), dataRepositoryFolder);
        }

        return repository.resolve(dataFolderName).resolve(StringTools.cleanUserGeneratedData(pi));
    }

    /**
     * Returns the path to the data file (if file name given) or data folder for the given record identifier.
     *
     * @param pi Record identifier
     * @param dataFolderName Name of the data folder (e.g. 'alto') - first choice
     * @param altDataFolderName Name of the data folder - second choice
     * @param fileName Optional name of the content file
     * @return Path to the requested file or folder
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getDataFilePath(String pi, String dataFolderName, String altDataFolderName, final String fileName)
            throws PresentationException, IndexUnreachableException {
        // Make sure fileName is a pure file name and not a path
        String useFileName = FileTools.sanitizeFileName(fileName);

        java.nio.file.Path dataFolderPath = getDataFolder(pi, dataFolderName);
        if (StringUtils.isNotBlank(useFileName)) {
            dataFolderPath = dataFolderPath.resolve(useFileName);
        }

        // If selected path doesn't exist in the primary data folder, call again with alternative data folder
        if (StringUtils.isNotBlank(altDataFolderName) && !Files.exists(dataFolderPath)) { //NOSONAR fileName is sanitized at this point
            return getDataFilePath(pi, altDataFolderName, null, useFileName);
        }

        return dataFolderPath;
    }

    /**
     * getDataFilePath.
     *
     * @param pi Record identifier
     * @param relativeFilePath File path relative to data repositories root
     * @return File represented by the relative file path
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getDataFilePath(String pi, String relativeFilePath) throws PresentationException, IndexUnreachableException {
        if (pi == null) {
            throw new IllegalArgumentException("pi may not be null");
        }

        String dataRepositoryName = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);
        String dataRepositoryPath = getDataRepositoryPath(dataRepositoryName);

        return Paths.get(dataRepositoryPath, relativeFilePath);
    }

    /**
     * Returns the absolute path to the source (METS/LIDO/etc.) file with the given file name.
     *
     * @param fileName source file name (basename is used as record identifier)
     * @param format source document format (e.g. METS, LIDO)
     * @return the absolute file system path to the source file
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @should return indexed_mets path with dataRepository when given and without when null
     * @should return indexed_lido path with dataRepository when given and without when null
     * @should return indexed_ead path with dataRepository when given and without when null
     * @should return indexed_denkxweb path with dataRepository when given and without when null
     * @should throw IllegalArgumentException if fileName is null
     * @should throw IllegalArgumentException if format is unknown
     */
    public static String getSourceFilePath(String fileName, String format) throws PresentationException, IndexUnreachableException {
        String pi = FilenameUtils.getBaseName(fileName);
        String dataRepository = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);
        return getSourceFilePath(fileName, dataRepository, format);
    }

    /**
     * Returns the absolute path to the source (METS/LIDO/DENKXWEB/DUBLINCORE) file with the given file name.
     *
     * @param fileName source file name including extension
     * @param dataRepository path or name of the data repository folder
     * @param format source document format (e.g. METS, LIDO)
     * @should construct METS file path correctly
     * @should construct METS_MARC file path correctly
     * @should construct LIDO file path correctly
     * @should construct EAD file path correctly
     * @should construct DenkXweb file path correctly
     * @should throw IllegalArgumentException if fileName is null
     * @should throw IllegalArgumentException if format is unknown
     * @return the absolute file system path to the source file in the given data repository
     */
    public static String getSourceFilePath(String fileName, String dataRepository, String format) {
        if (StringUtils.isEmpty(fileName)) {
            throw new IllegalArgumentException("fileName may not be null or empty");
        }
        if (StringUtils.isEmpty(format)) {
            throw new IllegalArgumentException("format may not be null or empty (file name: " + fileName + ")");
        }
        switch (format) {
            case SolrConstants.SOURCEDOCFORMAT_METS:
            case SolrConstants.SOURCEDOCFORMAT_METS_MARC:
            case SolrConstants.SOURCEDOCFORMAT_LIDO:
            case SolrConstants.SOURCEDOCFORMAT_EAD:
            case SolrConstants.SOURCEDOCFORMAT_DENKXWEB:
            case SolrConstants.SOURCEDOCFORMAT_WORLDVIEWS:
            case SolrConstants.SOURCEDOCFORMAT_DUBLINCORE:
                break;
            default:
                throw new IllegalArgumentException("format must be: METS | LIDO | EAD | DENKXWEB | DUBLINCORE | WORLDVIEWS");
        }

        StringBuilder sb = new StringBuilder(getDataRepositoryPath(dataRepository));
        switch (format) {
            case SolrConstants.SOURCEDOCFORMAT_METS, SolrConstants.SOURCEDOCFORMAT_METS_MARC:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedMetsFolder());
                break;
            case SolrConstants.SOURCEDOCFORMAT_LIDO:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedLidoFolder());
                break;
            case SolrConstants.SOURCEDOCFORMAT_EAD:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedEadFolder());
                break;
            case SolrConstants.SOURCEDOCFORMAT_DENKXWEB:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedDenkxwebFolder());
                break;
            case SolrConstants.SOURCEDOCFORMAT_DUBLINCORE:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedDublinCoreFolder());
                break;
            case SolrConstants.SOURCEDOCFORMAT_WORLDVIEWS:
                sb.append(DataManager.getInstance().getConfiguration().getIndexedMetsFolder());
                break;
            default:
                break;
        }
        sb.append('/').append(fileName);

        return sb.toString();
    }

    /**
     * getTextFilePath.
     *
     * @param pi persistent identifier of the record
     * @param fileName name of the text file
     * @param format text format constant (e.g. FILENAME_ALTO, FILENAME_FULLTEXT)
     * @should return correct path
     * @return the absolute file system path to the text file in the resolved data repository
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static String getTextFilePath(String pi, String fileName, String format) throws PresentationException, IndexUnreachableException {
        if (StringUtils.isEmpty(fileName)) {
            throw new IllegalArgumentException("fileName may not be null or empty");
        }
        if (StringUtils.isEmpty(format)) {
            throw new IllegalArgumentException("format may not be null or empty");
        }

        String dataFolderName = null;
        switch (format) {
            case SolrConstants.FILENAME_ALTO:
                dataFolderName = DataManager.getInstance().getConfiguration().getAltoFolder();
                break;
            case SolrConstants.FILENAME_FULLTEXT:
                dataFolderName = DataManager.getInstance().getConfiguration().getFulltextFolder();
                break;
            case SolrConstants.FILENAME_TEI:
                dataFolderName = DataManager.getInstance().getConfiguration().getTeiFolder();
                break;
            default:
                break;
        }

        return getDataFilePath(pi, dataFolderName, null, fileName).toAbsolutePath().toString();
    }

    /**
     * getTextFilePath.
     *
     * @param pi persistent identifier of the record
     * @param relativeFilePath ALTO/text file path relative to the data folder
     * @return the absolute path to the text file within the resolved data repository, or null if relativeFilePath is blank
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     */
    public static Path getTextFilePath(String pi, String relativeFilePath) throws PresentationException, IndexUnreachableException {
        if (StringUtils.isBlank(relativeFilePath)) {
            return null;
        }

        String dataRepository = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).findDataRepositoryName(pi);
        return Paths.get(getDataRepositoryPath(dataRepository), relativeFilePath);
    }

    /**
     * Extracts host (and port if present) from a configured API base URL. The viewer url configuration may omit the scheme (e.g.
     * "localhost:8080/viewer/rest"), so a scheme is prepended before parsing when none is present. Falls back to the trimmed lower-cased raw string
     * if parsing fails, so the comparison degrades gracefully instead of throwing.
     *
     * @param url configured base URL, may be null
     * @return host[:port] in lower case, or null if url is null/blank
     * @should return host for url with scheme
     * @should return host with port for schemeless url
     * @should return null when url is null
     */
    static String extractHost(String url) {
        if (StringUtils.isBlank(url)) {
            return null;
        }
        String toParse = url.contains("://") ? url : "http://" + url;
        try {
            URI uri = new URI(toParse);
            String host = uri.getHost();
            if (host == null) {
                return url.trim().toLowerCase();
            }
            String hostPort = uri.getPort() > -1 ? host + ":" + uri.getPort() : host;
            return hostPort.toLowerCase();
        } catch (URISyntaxException e) {
            return url.trim().toLowerCase();
        }
    }

    /**
     * Compares the hosts of the content api url (urls/iiif) and the data api url (urls/rest). Used as a recursion guard: an external content fallback
     * must only target a different host than the viewer itself, otherwise it would call back into the same endpoint and recurse infinitely.
     *
     * @param iiifUrl content api base url (urls/iiif)
     * @param restUrl data api base url (urls/rest)
     * @return true if both urls resolve to a non-null host and the hosts differ
     * @should return false when hosts are equal
     * @should return true when hosts differ
     * @should return false when either host is null
     */
    static boolean isDifferentHost(String iiifUrl, String restUrl) {
        String iiifHost = extractHost(iiifUrl);
        String restHost = extractHost(restUrl);
        if (iiifHost == null || restHost == null) {
            return false;
        }
        return !iiifHost.equals(restHost);
    }

    /**
     * Loads plain full-text via the REST service. ALTO is is a fallback (and converted to plain text, with a plain text fallback.
     *
     * @param altoFilePath ALTO file path relative to the repository root (e.g. "alto/PPN123/00000001.xml")
     * @param fulltextFilePath plain full-text file path relative to the repository root (e.g. "fulltext/PPN123/00000001.xml")
     * @param mergeLineBreakWords true to merge words split across line breaks
     * @should load fulltext from alto correctly
     * @should load fulltext from plain text correctly
     * @should fetch fulltext from external source when configured and local file missing
     * @return the plain text content of the page, or null if no fulltext could be loaded
     * @throws io.goobi.viewer.exceptions.AccessDeniedException if any.
     * @throws java.io.FileNotFoundException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     */
    public static String loadFulltext(String altoFilePath, String fulltextFilePath, boolean mergeLineBreakWords)
            throws IOException, IndexUnreachableException {
        TextResourceBuilder builder = new TextResourceBuilder();
        if (fulltextFilePath != null) {
            // Plain full-text file
            try {
                String fulltext = builder.getFulltext(FileTools.getBottomFolderFromPathString(fulltextFilePath),
                        FileTools.getFilenameFromPathString(fulltextFilePath));
                if (fulltext != null) {
                    return fulltext;
                }
            } catch (ContentNotFoundException e) {
                // External content fallback for plaintext, mirroring loadAlto(). The host guard prevents
                // the self-call that would recurse infinitely.
                if (isLoadFulltextFromExternalSource()) {
                    return fetchFulltextFromExternalSource(FileTools.getBottomFolderFromPathString(fulltextFilePath),
                            FileTools.getFilenameFromPathString(fulltextFilePath));
                }
                throw new FileNotFoundException(e.getMessage());
            } catch (PresentationException e) {
                logger.error(e.getMessage());
            }

        }
        if (altoFilePath != null) {
            // ALTO file
            try {
                StringPair alto = loadAlto(altoFilePath);
                if (alto != null) {
                    return ALTOTools.getFulltext(alto.getOne(), alto.getTwo(), mergeLineBreakWords);
                }
            } catch (PresentationException e) {
                logger.error(e.getMessage());
            }
        }

        return null;
    }

    /**
     * Loads plain full-text from the configured external content api (urls/iiif) when the local file is missing. Must only be called after
     * {@link #isExternalContentSourceConfigured()} returned true. Uses a read timeout so an unreachable external source cannot block the thread.
     *
     * @param pi record identifier
     * @param filename plain-text file name
     * @return plain text content
     * @throws FileNotFoundException if the external source has no such document or is unreachable
     * @should return external plaintext when remote call succeeds
     */
    static String fetchFulltextFromExternalSource(String pi, String filename) throws FileNotFoundException {
        return fetchFromExternalSource(pi, filename, ApiUrls.RECORDS_FILES_PLAINTEXT);
    }

    /**
     * Builds the content api url (urls/iiif) for the given record file and fetches its content from the external content source. Shared by
     * {@link #fetchAltoFromExternalSource(String, String)} and {@link #fetchFulltextFromExternalSource(String, String)}. A read timeout is applied
     * (via {@link NetTools#getWebContentGET(String)}) so an unreachable external source cannot block the request thread — the pre-25.01
     * implementation used a timeout-less call that could hang.
     *
     * @param pi record identifier
     * @param filename file name
     * @param filesSubPath ApiUrls files sub-path, e.g. {@link ApiUrls#RECORDS_FILES_ALTO} or {@link ApiUrls#RECORDS_FILES_PLAINTEXT}
     * @return content of the requested file
     * @throws FileNotFoundException if the external source has no such document or is unreachable
     */
    private static String fetchFromExternalSource(String pi, String filename, String filesSubPath) throws FileNotFoundException {
        String url = DataManager.getInstance()
                .getRestApiManager()
                .getContentApiManager()
                .map(urls -> urls.path(ApiUrls.RECORDS_FILES, filesSubPath).params(pi, filename).build())
                .orElseThrow(() -> new FileNotFoundException(StringConstants.EXCEPTION_RESOURCE_NOT_FOUND));
        try {
            return NetTools.getWebContentGET(url);
        } catch (IOException | HTTPException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    /**
     * Returns {@code true} when plain full-text files may be fetched from the configured external content API (urls/iiif) as a fallback for missing
     * local files. Both the per-format config flag ({@link Configuration#allowExternalFulltextUrlResolution()}) and the host guard
     * ({@link #isExternalContentSourceConfigured()}) must pass.
     *
     * @return {@code true} if external full-text source resolution is active
     * @should return true when config flag is true and external source configured
     * @should return false when config flag is false
     */
    static boolean isLoadFulltextFromExternalSource() {
        return DataManager.getInstance().getConfiguration().allowExternalFulltextUrlResolution() && isExternalContentSourceConfigured();
    }

    /**
     * Returns {@code true} when ALTO files may be fetched from the configured external content API (urls/iiif) as a fallback for missing local
     * files. Both the per-format config flag ({@link Configuration#allowExternalAltoUrlResolution()}) and the host guard
     * ({@link #isExternalContentSourceConfigured()}) must pass.
     *
     * @return {@code true} if external ALTO source resolution is active
     * @should return true when config flag is true and external source configured
     * @should return false when config flag is false
     */
    static boolean isLoadAltoFromExternalSource() {
        return DataManager.getInstance().getConfiguration().allowExternalAltoUrlResolution() && isExternalContentSourceConfigured();
    }

    /**
     * Indicates whether an external content source is configured for the ocr/fulltext fallback, i.e. urls/iiif points to a different host than
     * urls/rest. Guards against the self-call that would recurse infinitely.
     *
     * @return true if urls/iiif and urls/rest resolve to different hosts
     * @should return true when iiif and rest urls have different hosts
     */
    static boolean isExternalContentSourceConfigured() {
        Configuration config = DataManager.getInstance().getConfiguration();
        return isDifferentHost(config.getIIIFApiUrl(), config.getRestApiUrl());
    }

    /**
     * Loads an ALTO document from the configured external content api (urls/iiif) when the local file is missing. Must only be called after
     * {@link #isExternalContentSourceConfigured()} returned true. A read timeout is applied (via {@link NetTools#getWebContentGET(String)}) so an
     * unreachable external source cannot block the request thread — the pre-25.01 implementation used a timeout-less call that could hang.
     *
     * @param pi record identifier
     * @param filename ALTO file name
     * @return StringPair(alto, null)
     * @throws FileNotFoundException if the external source has no such document or is unreachable
     * @should return external alto content when remote call succeeds
     * @should throw FileNotFoundException when remote call fails
     */
    static StringPair fetchAltoFromExternalSource(String pi, String filename) throws FileNotFoundException {
        // ALTO content from the external source is returned with unknown charset (null).
        return new StringPair(fetchFromExternalSource(pi, filename, ApiUrls.RECORDS_FILES_ALTO), null);
    }

    /**
     *
     * @param altoFilePath the path to the ALTO file
     * @return StringPair(ALTO,charset), or null if altoFilePath is null
     * @throws ContentNotFoundException if the requested content cannot be found
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws FileNotFoundException if the file cannot be found
     * @should throw ContentNotFoundException
     */
    public static StringPair loadAlto(String altoFilePath)
            throws IndexUnreachableException, PresentationException, FileNotFoundException {
        if (altoFilePath == null) {
            return null;
        }

        String filename = FileTools.getFilenameFromPathString(altoFilePath);
        String pi = FileTools.getBottomFolderFromPathString(altoFilePath);
        // ALTO file
        try {
            TextResourceBuilder builder = new TextResourceBuilder();
            return builder.getAltoDocument(pi, filename);
        } catch (ContentNotFoundException e) {
            // External content fallback: when the ALTO file is missing locally and urls/iiif points
            // to a different host than urls/rest, fetch it from that external goobi content server.
            // The host guard prevents the self-call that would recurse infinitely.
            if (isLoadAltoFromExternalSource()) {
                return fetchAltoFromExternalSource(pi, filename);
            }
            throw new FileNotFoundException(e.getMessage());
        }
    }

    /**
     * loadTei.
     *
     * @param pi persistent identifier of the record
     * @param language ISO language code for the requested TEI document
     * @return the TEI document content as a string, or null if not available
     * @throws io.goobi.viewer.exceptions.AccessDeniedException if any.
     * @throws java.io.IOException if any.
     * @throws io.goobi.viewer.exceptions.ViewerConfigurationException if any.
     * @should return TEI XML string containing TEI namespace for given document and language
     */
    public static String loadTei(String pi, String language) throws IOException {
        logger.trace("loadTei: {}/{}", pi, language);
        if (pi == null) {
            return null;
        }
        TextResourceBuilder builder = new TextResourceBuilder();
        try {
            return builder.getTeiDocument(pi, language, BeanUtils.getRequest());
        } catch (PresentationException | IndexUnreachableException | ContentLibException e) {
            logger.error(e.toString());
            return null;
        }
    }

    /**
     * 
     * @param pi persistent identifier of the record
     * @param servletRequest the HTTP servlet request
     * @return MEI content string; null if none available
     * @throws AccessDeniedException if the user lacks permission to access the resource
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws IOException if an I/O error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws RecordNotFoundException if the record cannot be found in the index
     * @should return null if record has no mei
     * @should throw record not found exception if pi not found
     */
    public static String loadMei(String pi, HttpServletRequest servletRequest)
            throws AccessDeniedException, DAOException, IndexUnreachableException, IOException, PresentationException, RecordNotFoundException {
        if (!AccessConditionUtils.checkAccessPermissionByIdentifierAndLogId(pi, null, IPrivilegeHolder.PRIV_DOWNLOAD_METADATA, servletRequest)
                .isGranted()) {
            throw new AccessDeniedException("Access to MEI file for '" + pi + "' not allowed");
        }
        SolrDocument solrDoc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getDocumentByPI(pi);
        if (solrDoc == null) {
            throw new RecordNotFoundException("Record not found: " + pi);
        }

        String meiFileName = SolrTools.getSingleFieldStringValue(solrDoc, SolrConstants.FILENAME_MEI);
        if (meiFileName == null) {
            return null;
        }

        Path file = DataFileTools.getDataFilePath(pi, "mei", null, meiFileName);
        logger.trace("MEI file: {}", file.toAbsolutePath());
        if (!Files.isRegularFile(file)) {
            throw new FileNotFoundException("MEI file not found: " + file);
        }

        return FileTools.getStringFromFile(file.toFile(), null);
    }

    /**
     * Creates a Dataset object, containing all relevant file paths.
     * 
     * @param pi persistent identifier of the record to build the dataset for
     * @return the Dataset containing all relevant file paths for the given record
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws RecordNotFoundException if the record cannot be found in the index
     * @throws IOException if an I/O error occurs
     */

    public static Dataset getDataset(String pi) throws PresentationException, IndexUnreachableException, RecordNotFoundException, IOException {

        SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.RECORD_LOOKUP).getFirstDoc(SolrConstants.PI + ":" + pi, null);
        if (doc == null) {
            throw new RecordNotFoundException(pi);
        }

        Dataset work = new Dataset();
        work.setPi(pi);

        String iddoc = (String) doc.getFieldValue(SolrConstants.IDDOC);
        StructElement se = new StructElement(iddoc, doc);

        String format = se.getSourceDocFormat();
        String dataRepository = se.getDataRepository();

        Path repository;
        if (StringUtils.isBlank(dataRepository)) {
            repository = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome());
        } else if (Paths.get(FileTools.adaptPathForWindows(dataRepository)).isAbsolute()) {
            repository = Paths.get(FileTools.adaptPathForWindows(dataRepository));
        } else {
            repository = Paths.get(DataManager.getInstance().getConfiguration().getDataRepositoriesHome(), dataRepository);
        }

        // path to metadata file
        work.setMetadataFilePath(Paths.get(DataFileTools.getSourceFilePath(pi + ".xml", dataRepository,
                format != null ? format.toUpperCase() : SolrConstants.SOURCEDOCFORMAT_METS)));

        // path to images
        work.setMediaFolderPath(repository.resolve(DataManager.getInstance().getConfiguration().getMediaFolder()).resolve(pi));

        // alto folder
        work.setAltoFolderPath(repository.resolve(DataManager.getInstance().getConfiguration().getAltoFolder()).resolve(pi));

        // pdf folder
        work.setPdfFolderPath(repository.resolve(DataManager.getInstance().getConfiguration().getPdfFolder()).resolve(pi));

        // collect files
        if (work.getMediaFolderPath() != null && Files.exists(work.getMediaFolderPath())) {
            try (Stream<Path> stream = Files.list(work.getMediaFolderPath())) {
                List<Path> media = stream.sorted().collect(Collectors.toList());
                work.setMediaFiles(media);
            }
        }
        if (work.getPdfFolderPath() != null && Files.exists(work.getPdfFolderPath())) {
            try (Stream<Path> stream = Files.list(work.getPdfFolderPath())) {
                List<Path> pdfs = stream.sorted().collect(Collectors.toList());
                work.setPdfFiles(pdfs);
            }
        }
        return work;
    }

}