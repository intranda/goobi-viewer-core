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
package io.goobi.viewer.api.rest.media;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.JavaSourceScan.MethodSpan;
import io.goobi.viewer.api.rest.media.JavaSourceScan.SourceFile;

/**
 * Keeps the decoding and resolving of client supplied names in the delivery packages (REST APIs and servlets) inside the media package, where
 * {@link MediaFileName} decodes each file name exactly once and {@link MediaFileResolver} resolves it.
 *
 * <p>Uses outside the media package are only allowed for names that are no file names; they are listed in {@link #ALLOWED} as
 * <code>&lt;source file&gt;#&lt;method&gt; &lt;call&gt;</code> with the reason.
 */
class MediaFileDecodeUsageArchitectureTest {

    private static final List<String> DELIVERY_PACKAGES = List.of("io/goobi/viewer/api/rest", "io/goobi/viewer/servlets");
    private static final Path MEDIA_PACKAGE = Path.of("io/goobi/viewer/api/rest/media");
    private static final Pattern CALL = Pattern.compile("\\b(ImageLocator\\.decode|ImageLocator\\.resolveImageUri|StringTools\\.decodeUrl"
            + "|URLDecoder\\.decode|FileTools\\.sanitizeFileName|PathConverter\\.toURI|PathConverter\\.getPath|UriComponent\\.decode"
            + "|StringTools\\.unescapeCriticalUrlChracters)\\b");
    private static final Pattern STATIC_IMPORT = Pattern.compile("import\\s+static\\s+[\\w.]*(ImageLocator|StringTools|URLDecoder|FileTools"
            + "|PathConverter|UriComponent)\\.(\\*|decode\\w*|resolveImageUri|sanitize\\w*|toURI|getPath|unescape\\w*)\\s*;");

    private static final Map<String, String> ALLOWED = Map.ofEntries(
            entry("io/goobi/viewer/api/rest/resourcebuilders/IcsParameterAllowlistRequest.java#decode URLDecoder.decode",
                    "decodes query parameter names for the content server parameter allowlist, no file name"),
            entry("io/goobi/viewer/api/rest/v1/collections/CollectionsResource.java#getCollection StringTools.decodeUrl",
                    "decodes a collection name for the index query, no file name"),
            entry("io/goobi/viewer/api/rest/v1/cms/CMSMediaResource.java#validateUploadMediaFiles StringTools.decodeUrl",
                    "looks up the cms media item of an upload name in the database, delivers no file"),
            entry("io/goobi/viewer/api/rest/v2/cms/CMSMediaResource.java#validateUploadMediaFiles StringTools.decodeUrl",
                    "looks up the cms media item of an upload name in the database, delivers no file"),
            entry("io/goobi/viewer/api/rest/v1/cms/CMSMediaResource.java#uploadMediaFiles StringTools.decodeUrl",
                    "write route: decodes the name an upload is stored under, which is then checked with the strict media file name rules"),
            entry("io/goobi/viewer/api/rest/v2/cms/CMSMediaResource.java#uploadMediaFiles StringTools.decodeUrl",
                    "write route: decodes the name an upload is stored under, which is then checked with the strict media file name rules"),
            entry("io/goobi/viewer/api/rest/v1/media/TempMediaFileResource.java#uploadMediaFiles FileTools.sanitizeFileName",
                    "write route: reduces the name an upload is stored under, which is then checked with the strict media file name rules"),
            entry("io/goobi/viewer/servlets/IdentifierResolver.java#doGet URLDecoder.decode",
                    "decodes an identifier value for the index query, no file name"),
            entry("io/goobi/viewer/api/rest/v1/authorities/AuthorityResource.java#getIdentity StringTools.unescapeCriticalUrlChracters",
                    "unescapes the url of an authority record, no file name"),
            entry("io/goobi/viewer/api/rest/v1/cms/CMSMediaImageResource.java#cmsMediaFolderUri PathConverter.toURI",
                    "uri of the configured cms media folder, no client name"),
            entry("io/goobi/viewer/api/rest/v2/cms/CMSMediaImageResource3.java#cmsMediaFolderUri PathConverter.toURI",
                    "uri of the configured cms media folder, no client name"),
            entry("io/goobi/viewer/api/rest/v1/index/IndexResource.java#getGeoJsonResuls StringTools.unescapeCriticalUrlChracters",
                    "unescapes a filter query for the index, no file name"),
            entry("io/goobi/viewer/api/rest/v1/index/IndexResource.java#getHeatmap StringTools.unescapeCriticalUrlChracters",
                    "unescapes a filter query for the index, no file name"),
            entry("io/goobi/viewer/api/rest/v1/media/TempMediaImageResource.java#TempMediaImageResource PathConverter.toURI",
                    "uri of the configured temp media folder, no client name"),
            entry("io/goobi/viewer/api/rest/v1/records/media/RecordsFilesImageResource.java#getPdf PathConverter.getPath",
                    "path of the configured METS source folder, no client name"),
            entry("io/goobi/viewer/api/rest/v1/records/media/RecordsFilesImageResource.java#getPdf PathConverter.toURI",
                    "uri of the configured METS source folder, no client name"),
            entry("io/goobi/viewer/api/rest/v2/records/media/RecordsFilesImageResource.java#getPdf PathConverter.getPath",
                    "path of the configured METS source folder, no client name"),
            entry("io/goobi/viewer/api/rest/v2/records/media/RecordsFilesImageResource.java#getPdf PathConverter.toURI",
                    "uri of the configured METS source folder, no client name"),
            entry("io/goobi/viewer/api/rest/v1/records/media/RecordsImageResource.java#getImageBase PathConverter.toURI",
                    "redirect uri built from the api url of the record, no file name"),
            entry("io/goobi/viewer/api/rest/v2/records/media/RecordsImageResource.java#getImageBase PathConverter.toURI",
                    "redirect uri built from the api url of the record, no file name"),
            entry("io/goobi/viewer/servlets/oembed/OEmbedRecord.java#OEmbedRecord PathConverter.toURI",
                    "parses the record url of an oEmbed request to find the record, delivers no file"));

    /**
     * @see MediaFileResolutionFilter#filter(jakarta.ws.rs.container.ContainerRequestContext)
     * @verifies not decode or resolve client names outside media package
     */
    @Test
    void deliveryPackages_shouldNotDecodeOrResolveClientNamesOutsideMediaPackage() throws IOException {
        List<String> problems = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (String directory : DELIVERY_PACKAGES) {
            for (SourceFile source : JavaSourceScan.read(directory)) {
                if (source.file().startsWith(MEDIA_PACKAGE)) {
                    continue;
                }
                String file = source.file().toString().replace(source.file().getFileSystem().getSeparator(), "/");
                Matcher imports = STATIC_IMPORT.matcher(source.code());
                if (imports.find()) {
                    problems.add("Static import of a decode or resolve method, call it qualified instead: " + file + ":"
                            + source.line(imports.start()));
                }
                Matcher matcher = CALL.matcher(source.code());
                while (matcher.find()) {
                    String method = source.enclosingMethod(matcher.start()).map(MethodSpan::name).orElse("<no method>");
                    String key = file + "#" + method + " " + matcher.group(1);
                    if (ALLOWED.containsKey(key)) {
                        used.add(key);
                    } else {
                        problems.add("Decodes or resolves a client name outside the media package: " + key + " (line "
                                + source.line(matcher.start()) + ")");
                    }
                }
            }
        }
        for (String key : ALLOWED.keySet()) {
            if (!used.contains(key)) {
                problems.add("Allowed use does not exist any more: " + key);
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }
}
