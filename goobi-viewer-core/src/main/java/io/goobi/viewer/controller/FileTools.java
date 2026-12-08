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

import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Scanner;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.output.FileWriterWithEncoding;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.ibm.icu.text.CharsetDetector;
import com.ibm.icu.text.CharsetMatch;

import de.unigoettingen.sub.commons.util.PathConverter;

/**
 * File I/O utilities.
 */
public final class FileTools {

    private static final Logger logger = LogManager.getLogger(FileTools.class);

    /** Private constructor. */
    private FileTools() {
    }

    public static final DirectoryStream.Filter<Path> IMAGE_NAME_FILTER =
            (Path path) -> path.getFileName().toString().matches("(?i)[^.]+\\.(jpe?g|tiff?|png|jp2)");

    public static final DirectoryStream.Filter<Path> PDF_NAME_FILTER = (Path path) -> path.getFileName().toString().matches("(?i)[^.]+\\.(pdf)");

    /**
     * getStringFromFilePath.
     *
     * @param filePath absolute or relative path to the file
     * @should throw FileNotFoundException if file not found
     * @return the complete file content as a string
     * @throws java.io.IOException if any.
     * @should return non blank string when given a valid file path
     */
    public static String getStringFromFilePath(String filePath) throws IOException {
        return getStringFromFile(new File(filePath), null);
    }

    /**
     * Reads a text file and return content as String.
     *
     * @param file text file to read
     * @param encoding The character encoding to use. If null, a standard utf-8 encoding will be used
     * @should throw FileNotFoundException if file not found
     * @return the complete file content as a trimmed string
     * @throws java.io.IOException if any.
     * @should return non blank string when reading existing text file
     */
    public static String getStringFromFile(File file, String encoding) throws IOException {
        return getStringFromFile(file, encoding, null);
    }

    /**
     * Reads a text file and return content as String.
     *
     * @param file text file to read
     * @param encoding The character encoding to use. If null, a standard utf-8 encoding will be used
     * @param convertToEncoding Optional target encoding for conversion
     * @return the complete file content as a trimmed string, optionally re-encoded
     * @throws java.io.IOException if any.
     */
    public static String getStringFromFile(File file, final String encoding, String convertToEncoding) throws IOException {
        if (file == null) {
            throw new IllegalArgumentException("file may not be null");
        }

        String useEncoding = encoding;
        if (useEncoding == null) {
            try (FileInputStream fis = new FileInputStream(file)) {
                useEncoding = getCharset(fis);
                logger.trace("'{}' encoding detected: {}", file.getName(), useEncoding);
            }
            if (useEncoding == null) {
                useEncoding = StringTools.DEFAULT_ENCODING;
            }
        }

        // Use Files.readString() instead of Scanner+StringBuilder to avoid Scanner's growing
        // internal char buffers and the intermediate StringBuilder — halves heap allocations
        // for the same file content and prevents OOM on large ALTO files
        String ret = Files.readString(file.toPath(), Charset.forName(useEncoding));
        // Convert to target encoding
        if (StringUtils.isNotEmpty(convertToEncoding) && !convertToEncoding.equals(useEncoding)) {
            ret = StringTools.convertStringEncoding(ret, useEncoding, convertToEncoding);
        }

        return ret.trim();
    }

    /**
     * @param file Path to the file whose charset should be detected
     * @return Charset of the given file
     * @throws IOException
     * @should return UTF-8 for a UTF-8 encoded file input stream
     */
    public static String getCharset(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return getCharset(in);
        }
    }

    /**
     * Uses ICU4J to determine the charset of the given InputStream. Clients are responsible for closing the input stream. Do not re-use this stream
     * for any other operations.
     *
     * @param input open stream whose charset should be detected
     * @return Detected charset name; null if not detected.
     * @throws java.io.IOException if any.
     * @should detect charset correctly
     * @should not close stream
     * @should detect UTF-8 with byte order mark
     * @should detect UTF-16 by byte order mark
     * @should detect UTF-16LE without byte order mark
     * @should detect ISO-8859-1 for Latin-1 text
     * @should detect windows-1252 if C1 range bytes present
     */
    static String getCharset(InputStream input) throws IOException {
        CharsetDetector cd = new CharsetDetector();
        try (BufferedInputStream bis = new BufferedInputStream(input)) {
            cd.setText(bis);
            CharsetMatch cm = cd.detect();
            if (cm != null) {
                return cm.getName();
            }
        }

        return null;
    }

    /**
     * Reads a String from a byte array.
     *
     * @param bytes raw byte array to read as text
     * @param encoding character encoding to apply when reading bytes
     * @return the string decoded from the given byte array using the specified encoding
     */
    public static String getStringFromByteArray(byte[] bytes, final String encoding) {
        String result = "";
        StringBuilder text = new StringBuilder();
        String nl = System.getProperty("line.separator");
        try (Scanner scanner = new Scanner(new ByteArrayInputStream(bytes), encoding == null ? StringTools.DEFAULT_ENCODING : encoding)) {
            while (scanner.hasNextLine()) {
                text.append(scanner.nextLine()).append(nl);
            }
        }
        result = text.toString();
        return result.trim();
    }

    /**
     * Simply write a String into a text file.
     *
     * @param string The String to write
     * @param filePath The file path to write to (will be created if it doesn't exist)
     * @param encoding The character encoding to use. If null, a standard utf-8 encoding will be used
     * @param append Whether to append the text to an existing file (true), or to overwrite it (false)
     * @should create file on disk from string content
     * @should append string to existing file content when append flag is true
     * @return the written file
     * @throws java.io.IOException if any.
     */
    public static File getFileFromString(String string, String filePath, final String encoding, boolean append) throws IOException {
        if (string == null) {
            throw new IllegalArgumentException("string may not be null");
        }

        File file = new File(filePath);
        String useEncoding = encoding == null ? StringTools.DEFAULT_ENCODING : encoding;
        try (FileWriterWithEncoding writer = FileWriterWithEncoding.builder()
                .setFile(file)
                .setCharset(useEncoding)
                .setCharsetEncoder(Charset.forName(useEncoding).newEncoder())
                .setAppend(append)
                .get()) {
            writer.write(string);
        }

        return file;
    }

    /**
     * decompressGzipFile.
     *
     * @param gzipFile compressed source file to decompress
     * @param newFile destination file for the decompressed content
     * @should throw FileNotFoundException if file not found
     * @throws java.io.IOException if any.
     */
    public static void decompressGzipFile(File gzipFile, File newFile) throws IOException {
        try (FileInputStream fis = new FileInputStream(gzipFile); GZIPInputStream gis = new GZIPInputStream(fis);
                FileOutputStream fos = new FileOutputStream(newFile)) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = gis.read(buffer)) != -1) {
                fos.write(buffer, 0, len);
            }
        }
    }

    /**
     * compressGzipFile.
     *
     * @param file source file to compress
     * @param gzipFile target file to write the compressed output to
     * @should throw FileNotFoundException if file not found
     * @throws java.io.IOException if any.
     */
    public static void compressGzipFile(File file, File gzipFile) throws IOException {
        try (FileInputStream fis = new FileInputStream(file); FileOutputStream fos = new FileOutputStream(gzipFile);
                GZIPOutputStream gzipOS = new GZIPOutputStream(fos)) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = fis.read(buffer)) != -1) {
                gzipOS.write(buffer, 0, len);
            }
        }
    }

    /**
     * compressZipFile.
     *
     * @param files Source files
     * @param zipFile Target file
     * @param level The compression level of the zip archive. Must be an integer in the range from 0 to 9
     * @should throw FileNotFoundException if file not found
     * @throws java.io.IOException if any.
     */
    public static void compressZipFile(List<File> files, File zipFile, Integer level) throws IOException {
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("files may not be empty or null");
        }
        if (zipFile == null) {
            throw new IllegalArgumentException("zipFile may not be empty or null");
        }

        try (FileOutputStream fos = new FileOutputStream(zipFile); ZipOutputStream zos = new ZipOutputStream(fos)) {
            if (level != null) {
                zos.setLevel(level);
            }
            for (File file : files) {
                try (FileInputStream fis = new FileInputStream(file)) {
                    zos.putNextEntry(new ZipEntry(file.getName()));
                    byte[] buffer = new byte[1024];
                    int len;
                    while ((len = fis.read(buffer)) != -1) {
                        zos.write(buffer, 0, len);
                    }
                }
            }
        }
    }

    /**
     * compressZipFile.
     *
     * @param contentMap map of entry paths to their text content
     * @param zipFile target ZIP file to write
     * @param level The compression level of the zip archive. Must be an integer in the range from 0 to 9
     * @throws java.io.IOException if any.
     * @should throw FileNotFoundException if file not found
     */
    public static void compressZipFile(Map<Path, String> contentMap, File zipFile, Integer level) throws IOException {
        if (contentMap == null || contentMap.isEmpty()) {
            throw new IllegalArgumentException("texts may not be empty or null");
        }
        if (zipFile == null) {
            throw new IllegalArgumentException("zipFile may not be empty or null");
        }

        try (FileOutputStream fos = new FileOutputStream(zipFile); ZipOutputStream zos = new ZipOutputStream(fos)) {
            if (level != null) {
                zos.setLevel(level);
            }
            for (Entry<Path, String> entry : contentMap.entrySet()) {
                try (InputStream in = IOUtils.toInputStream(entry.getValue(), StandardCharsets.UTF_8.name())) {
                    zos.putNextEntry(new ZipEntry(entry.getKey().toString()));
                    byte[] buffer = new byte[1024];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        zos.write(buffer, 0, len);
                    }
                }
            }
        }
    }

    /**
     * compressZipFile.
     *
     * @param output OutputStream to write the ZIP data into
     * @param contentMap map of entry paths to their text content
     * @param level The compression level of the zip archive. Must be an integer in the range from 0 to 9
     * @throws java.io.IOException if any.
     * @should throw FileNotFoundException if file not found
     */
    public static void compressZip(OutputStream output, Map<Path, String> contentMap, Integer level) throws IOException {
        if (contentMap == null || contentMap.isEmpty()) {
            throw new IllegalArgumentException("texts may not be empty or null");
        }
        try (ZipOutputStream zos = new ZipOutputStream(output)) {
            if (level != null) {
                zos.setLevel(level);
            }
            for (Entry<Path, String> entry : contentMap.entrySet()) {
                try (InputStream in = IOUtils.toInputStream(entry.getValue(), StandardCharsets.UTF_8.name())) {
                    zos.putNextEntry(new ZipEntry(entry.getKey().toString()));
                    byte[] buffer = new byte[1024];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        zos.write(buffer, 0, len);
                    }
                }
            }
        }
    }

    /**
     * checkPathExistance.
     *
     * @param path filesystem path to check for existence
     * @param create true to create the directory if it does not exist
     * @return true if the path exists (or was successfully created), false otherwise
     * @throws java.io.IOException if any.
     */
    public static boolean checkPathExistance(Path path, boolean create) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("path may not be null");
        }

        if (Files.exists(path)) {
            return true;
        }
        if (create) {
            Files.createDirectory(path);
            logger.info("Created folder: {}", path.toAbsolutePath());
            return true;
        }
        logger.error("Folder not found: {}", path.toAbsolutePath());
        return false;
    }

    /**
     * copyStream.
     *
     * @param output destination stream to write bytes to
     * @param input source stream to read bytes from
     * @throws java.io.IOException if any.
     */
    public static void copyStream(OutputStream output, InputStream input) throws IOException {
        byte[] buf = new byte[1024];
        int len;
        while ((len = input.read(buf)) > 0) {
            output.write(buf, 0, len);
        }
    }

    /**
     * isFolderEmpty.
     *
     * @param folder directory path to check for contents
     * @return true if folder empty; false otherwise
     * @throws java.io.IOException if any.
     */
    public static boolean isFolderEmpty(final Path folder) throws IOException {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            return !ds.iterator().hasNext();
        }
    }

    /**
     * adaptPathForWindows.
     *
     * @param path Absolute path to adapt
     * @return Windows-compatible path on Windows; unchanged path elsewhere
     */
    public static String adaptPathForWindows(final String path) {
        String os = System.getProperty("os.name").toLowerCase();

        String ret = path;
        if (os.indexOf("win") >= 0 && ret.startsWith("/opt/")) {
            ret = "C:" + ret;
        }
        //        else if (os.indexOf("win") >= 0 && ret.startsWith("file:///C:/opt/")) {
        //            // In case Paths.get() automatically adds "C:" to Unix paths on Windows machines, remove the "C:"
        //            ret = ret.replace("/C:", "");
        //        }
        return ret;
    }

    /**
     * Guess the content type (mimeType) of the resource found at the given uri. Content type if primarily guessed from the file extension of the last
     * url path part. If that type is 'text/plain' further analysis is done using the actual content to determine if the actual type is html or xml If
     * the type could not be determined from the file extension, the url response header is probed to return its 'Content-type'
     *
     * @param uri uri of the resource. May be a file uri, a relative uri (then assumed to be a relative file path) or a http(s) uri
     * @return The most likely mimeType of the resource found at the given uri
     * @throws IOException
     */
    public static String probeContentType(URI uri) throws IOException {
        String type = URLConnection.guessContentTypeFromName(uri.toString());
        if (StringConstants.MIMETYPE_TEXT_PLAIN.equals(type)) {
            if (!uri.isAbsolute() || uri.getScheme().equals("file")) {
                Path path = PathConverter.getPath(uri);
                try (InputStream in = Files.newInputStream(path)) {
                    type = URLConnection.guessContentTypeFromStream(in);
                    if (type == null) {
                        String content = new String(in.readAllBytes());
                        type = probeContentType(content);
                    }
                }
            } else if (uri.isAbsolute() && uri.getScheme().matches("https?")) {
                HttpURLConnection con = (HttpURLConnection) uri.toURL().openConnection();
                try {
                    con.connect();
                    try (InputStream in = con.getInputStream()) {
                        type = URLConnection.guessContentTypeFromStream(in);
                        if (type == null) {
                            type = StringConstants.MIMETYPE_TEXT_PLAIN;
                        }
                    }
                } finally {
                    con.disconnect();
                }
            }
        } else if (StringUtils.isBlank(type) && uri.isAbsolute() && uri.getScheme().matches("https?")) {
            HttpURLConnection con = (HttpURLConnection) uri.toURL().openConnection();
            type = con.getContentType();
            if (type != null && type.contains(";")) {
                type = type.substring(0, type.indexOf(";"));
            }
        }
        return type;
    }

    public static String getMimeTypeFromFile(Path path) throws IOException {
        String mimeType = "";
        String fileExtension = path.getFileName().toString();
        if (!fileExtension.contains(".")) {
            return mimeType;
        }
        fileExtension = fileExtension.substring(fileExtension.lastIndexOf(".") + 1).toLowerCase(); // .tar.gz will not work
        // first try to detect mimetype from OS map
        mimeType = Files.probeContentType(path);
        // if this didn't work, try to get it from the internal FileNameMap to resolve the type from the extension
        if (StringUtils.isBlank(mimeType)) {
            mimeType = URLConnection.guessContentTypeFromName(path.getFileName().toString());
        }
        // we are on a mac, compare against list of known file formats
        if (StringUtils.isBlank(mimeType) || "application/octet-stream".equals(mimeType)) {

            switch (fileExtension) {
                case "jpg":
                case "jpeg":
                case "jpe":
                    mimeType = "image/jpeg";
                    break;
                case "jp2":
                    mimeType = "image/jp2";
                    break;
                case "tif":
                case "tiff":
                    mimeType = "image/tiff";
                    break;
                case "png":
                    mimeType = "image/png";
                    break;
                case "gif":
                    mimeType = "image/gif";
                    break;
                case "pdf":
                    mimeType = "application/pdf";
                    break;
                case "mp3":
                    mimeType = "audio/mpeg";
                    break;
                case "wav":
                    mimeType = "audio/wav";
                    break;
                case "mpeg":
                case "mpg":
                case "mpe":
                    mimeType = " video/mpeg ";
                    break;
                case "mp4":
                    mimeType = "video/mp4";
                    break;
                case "mxf":
                    mimeType = "video/mxf";
                    break;
                case "ogg":
                    mimeType = "video/ogg";
                    break;
                case "webm":
                    mimeType = "video/webm";
                    break;
                case "mov":
                    mimeType = "video/quicktime";
                    break;
                case "avi":
                    mimeType = "video/x-msvideo";
                    break;
                case "xml":
                    mimeType = "application/xml";
                    break;
                case "txt":
                    mimeType = "text/plain";
                    break;
                case "x3d":
                case "x3dv":
                case "x3db":
                    mimeType = "model/x3d+XXX";
                    break;
                case "obj":
                case "ply":
                case "stl":
                case "fbx":
                case "gltf":
                case "glb":
                    mimeType = "object/" + fileExtension;
                    break;
                case "epub":
                    mimeType = "application/epub+zip";
                    break;
                case "mei":
                    mimeType = "application/mei+xml";
                    break;
                case "warc":
                case "wacz":
                    mimeType = "application/warc";
                    break;
                default:
                    // use a default value, if file extension is not mapped
                    mimeType = "image/tiff";
            }

        }

        return mimeType;
    }

    /**
     * Guess the content type of the given text, using {@link URLConnection#guessContentTypeFromName(String)} If no content type could be determined,
     * 'text/plain' is assumed.
     *
     * @param content Text content whose MIME type should be guessed
     * @return Content mime type
     */
    public static String probeContentType(String content) {
        try (InputStream in = IOUtils.toInputStream(content, StringTools.getCharset(content))) {
            String type = URLConnection.guessContentTypeFromStream(in);
            if (type == null) {
                type = StringConstants.MIMETYPE_TEXT_PLAIN;
            }
            return type;
        } catch (IOException e) {
            logger.error("Error reading text to stream", e);
            return null;
        }
    }

    /**
     *
     * Parses the given String as {@link java.nio.file.Path Path} and returns the lowest folder name as String. Returns an empty String if the given
     * path is empty or null
     *
     * @param pathString Path string from which to extract the parent folder name
     * @return The folder name, or an empty String if it could not be determined
     * @should return the parent folder name from a file path string
     * @should return empty string if no folder in path
     */
    public static String getBottomFolderFromPathString(String pathString) {
        if (StringUtils.isBlank(pathString)) {
            return "";
        }

        Path path = Paths.get(pathString);
        return path.getParent() != null ? path.getParent().getFileName().toString() : "";
    }

    /**
     *
     * Parses the given String as {@link java.nio.file.Path Path} and returns the last path element (the filename) as String. Returns an empty String
     * if the given path is empty or null
     *
     * @param pathString Path or URL string from which to extract the file name
     * @return The filename, or an empty String if it could not be determined
     * @throws FileNotFoundException
     * @should extract filename from a full path string
     */
    public static String getFilenameFromPathString(String pathString) throws FileNotFoundException {
        if (StringUtils.isBlank(pathString)) {
            return "";
        }

        Path path = getPathFromUrlString(pathString);
        if (path == null) {
            throw new FileNotFoundException(pathString);
        }
        return path.getFileName().toString();
    }

    /**
     * Creates a Path from the given URL in a way that word on Windows machines.
     *
     * @param urlString Relative or absolute path or URL, with or without protocol. If a URL parameter is in itself a complete URL, it must be escaped
     *            first!
     * @return Constructed Path
     * @should return path of url with protocol
     * @should return plain path if string with colon is no valid url
     */
    public static Path getPathFromUrlString(final String urlString) {
        if (StringUtils.isEmpty(urlString)) {
            return null;
        }

        Path path = null;
        // URL with protocol will cause an exception in Windows if a Path is created directly
        String urlStringLocal = urlString;
        if (urlStringLocal.contains(":")) {
            try {
                // logger.trace("url string: {}", urlStringLocal); //NOSONAR Debug
                URL url = new URI(urlStringLocal.replace(" ", "+")).toURL();
                URI uri = new URI(url.getProtocol(), url.getUserInfo(), url.getHost(), url.getPort(), url.getPath(),
                        url.getQuery(), url.getRef());
                if (urlStringLocal.endsWith("/") && Paths.get(uri.getPath()).getFileName().toString().contains(".")) {
                    urlStringLocal = urlStringLocal.substring(0, urlStringLocal.length() - 1);
                }
                path = Paths.get(uri.getPath());
            } catch (URISyntaxException | MalformedURLException e) {
                logger.debug("Not a URL, using it as plain path: {}", e.getMessage());
            }
        }
        // URL without protocol
        if (path == null) {
            path = Paths.get(urlStringLocal);
        }

        return path;
    }

    public static List<Path> listFiles(Path folder, DirectoryStream.Filter<Path> filter) {
        List<Path> fileNames = new ArrayList<>();
        try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(folder, filter)) {
            for (Path path : directoryStream) {
                if (!path.getFileName().toString().startsWith(".")) {
                    fileNames.add(path);
                }
            }
        } catch (IOException ex) {
            //
        }
        Collections.sort(fileNames);
        return fileNames;
    }

    /**
     * Returns a path which equals the given path but using the given extension in place of the original one.
     * 
     * @param path any file path
     * @param extension the extension, without leading '.'
     * @return Given path with replaced file extension
     */
    public static Path replaceExtension(Path path, String extension) {
        String filename = path.getFileName().toString();
        String basename = FilenameUtils.getBaseName(filename);
        Path relativeFile = Paths.get(basename + "." + extension);
        if (path.getParent() != null) {
            return path.getParent().resolve(relativeFile);
        }
        return relativeFile;
    }

    /**
     * Check if a path is a real descendant of the parent path.
     * 
     * @param path Path to check for containment within parent
     * @param parent Ancestor path that should contain path
     * @return true if path is a descendant of parent, first resolving any path backtracking with '../' or similar
     */
    public static boolean isWithin(Path path, Path parent) {
        Path normalized = path.toAbsolutePath().normalize();
        return normalized.startsWith(parent.toAbsolutePath().normalize());
    }

    public static boolean isYoungerThan(Path path, Path reference) {
        FileTime pathDate;
        try {
            pathDate = getDateModified(path);
            FileTime referenceDate = getDateModified(reference);
            return pathDate.toInstant().isAfter(referenceDate.toInstant());
        } catch (IOException e) {
            logger.error("Cannot compare ages of {} and {}: {}", path, reference, e.toString());
            return false;
        }
    }

    public static FileTime getDateCreated(Path path) throws IOException {
        BasicFileAttributes attr = Files.readAttributes(path, BasicFileAttributes.class);
        return attr.creationTime();
    }

    public static FileTime getDateModified(Path path) throws IOException {
        BasicFileAttributes attr = Files.readAttributes(path, BasicFileAttributes.class);
        return attr.lastModifiedTime() != null ? attr.lastModifiedTime() : attr.lastAccessTime();
    }

    /**
     * Removes any path elements from the given file name.
     *
     * @param fileName File name or path to sanitize
     * @return Lowest level file name
     * @should return unchanged string if string blank
     * @should remove everything but the file name from given path
     * @should throw IllegalArgumentException given invalid file name
     * @should accept file names containing Unicode characters
     * @should accept file names containing common punctuation characters
     */
    public static String sanitizeFileName(String fileName) {
        if (StringUtils.isBlank(fileName)) {
            return fileName;
        }

        final String sanitizedFileName = Paths.get(fileName).getFileName().toString();
        // Use (?U) to enable Unicode-aware \w so that file names with non-ASCII
        // letters (e.g. umlauts like ü) are accepted. Without (?U), \w only
        // matches [a-zA-Z_0-9] and rejects valid Unicode file names.
        // Allow !, (, ), ' in addition to word chars and basic punctuation because
        // these characters appear in real document/newspaper titles (e.g. "Nieder mit
        // Spartakus!") and are safe for filesystem use after path components have
        // already been stripped by Paths.get().getFileName() above.
        if (sanitizedFileName == null || !sanitizedFileName.matches("(?U)[\\w.,\\-!()' ]+")) {
            throw new IllegalArgumentException("Illegal fileName: " + fileName);
        }

        return sanitizedFileName;
    }

    /**
     * Convenience overload without size limit. Delegates to {@link #copyRejectingSymlinks(InputStream, Path, long)} with {@code maxBytes = -1}
     * (unlimited).
     *
     * @param source input stream of bytes to write; not closed by this method
     * @param targetFile target file path to write to
     * @throws IOException if {@code targetFile} or its parent is a symbolic link, if the target is a directory, or if the write fails
     * @should reject symbolic link at target path
     * @should reject symbolic link to nonexistent target
     * @should reject symbolic link at parent directory
     * @should write bytes when target is regular file
     * @should write zero byte file when source is empty
     * @should copy large payload completely across multiple buffer reads
     * @should overwrite existing regular file at target
     * @should fail when target is an existing directory
     * @should not close the source input stream
     */
    public static void copyRejectingSymlinks(
            final InputStream source, final Path targetFile)
            throws IOException {
        copyRejectingSymlinks(source, targetFile, -1);
    }

    /**
     * Copies bytes from the given input stream to the given target file (replacing it if it exists), but refuses to follow symbolic links at the
     * target path or its immediate parent directory. If {@code maxBytes} is positive the copy is aborted as soon as the byte count exceeds the limit,
     * the partial file is deleted, and an {@link IOException} is thrown.
     *
     * <p>
     * Defense-in-depth against symlink-based file overwrite attacks (CWE-59 / OWASP A05) and unbounded uploads (DoS via disk exhaustion). The target
     * file is opened via {@link FileChannel#open(Path, java.nio.file.OpenOption...)} with {@link LinkOption#NOFOLLOW_LINKS}, so the operating system
     * rejects the open if the leaf path element is a symbolic link (Linux: {@code O_NOFOLLOW}). The parent directory is checked separately via
     * {@link Files#isSymbolicLink(Path)} because {@code NOFOLLOW_LINKS} only constrains the last path element.
     *
     * <p>
     * The input stream is not closed by this method, matching the semantics of {@link Files#copy(InputStream, Path, java.nio.file.CopyOption...)};
     * the caller is responsible for closing it.
     *
     * @param source input stream of bytes to write; not closed by this method
     * @param targetFile target file path to write to
     * @param maxBytes maximum number of bytes allowed; {@code <= 0} means unlimited
     * @throws IOException if {@code targetFile} or its parent is a symbolic link, if the target is a directory, if the input exceeds
     *             {@code maxBytes}, or if the write itself fails
     * @should write small file completely with size limit
     * @should throw IOException when input exceeds maxBytes
     * @should delete partial file on size limit abort
     * @should reject symbolic link at target path with size limit
     * @should copy without limit when maxBytes is negative
     */
    public static void copyRejectingSymlinks(final InputStream source, final Path targetFile, final long maxBytes) throws IOException {
        rejectIfParentIsSymlink(targetFile, "write");
        try (FileChannel ch = FileChannel.open(targetFile,
                StandardOpenOption.WRITE,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS);
                OutputStream out = Channels.newOutputStream(ch)) {
            if (maxBytes <= 0) {
                source.transferTo(out);
            } else {
                byte[] buffer = new byte[8192];
                long total = 0;
                int read;
                while ((read = source.read(buffer)) >= 0) {
                    total += read;
                    if (total > maxBytes) {
                        throw new IOException(
                                "Upload exceeds maximum allowed size of " + maxBytes + " bytes");
                    }
                    out.write(buffer, 0, read);
                }
            }
        } catch (IOException e) {
            if (maxBytes > 0) {
                Files.deleteIfExists(targetFile);
            }
            throw e;
        }
    }

    /**
     * Opens an {@link InputStream} on the given regular file, refusing to follow symbolic links at the target path or its immediate parent directory.
     * Defence-in-depth against symlink-based file exfiltration (CWE-59).
     *
     * <p>
     * The file is opened via {@link FileChannel#open(Path, java.nio.file.OpenOption...)} with {@link LinkOption#NOFOLLOW_LINKS}, which on Linux maps
     * to the {@code O_NOFOLLOW} open flag. The parent directory is checked separately because {@code NOFOLLOW_LINKS} only constrains the leaf path
     * element.
     *
     * <p>
     * Caller is responsible for closing the returned stream. Closing it also closes the underlying {@link FileChannel} (see
     * {@link Channels#newInputStream(java.nio.channels.ReadableByteChannel)}).
     *
     * @param sourceFile regular file to read
     * @return a fresh {@code InputStream} backed by a NOFOLLOW-opened {@link FileChannel}
     * @throws IOException if {@code sourceFile} or its parent is a symbolic link, if the file is missing, or if open fails
     * @should reject symbolic link at source path
     * @should reject symbolic link at parent directory
     * @should read bytes when source is regular file
     * @should propagate NoSuchFileException when source is missing
     */
    public static InputStream openRejectingSymlinks(final Path sourceFile) throws IOException {
        rejectIfParentIsSymlink(sourceFile, "read");
        FileChannel ch = FileChannel.open(sourceFile, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
        return Channels.newInputStream(ch);
    }

    /**
     * Moves a file, refusing to follow symbolic links at the source, target, or either parent. Defence-in-depth against symlink-based file overwrite
     * (CWE-59).
     *
     * <p>
     * Both endpoints are pre-checked with {@link Files#isSymbolicLink}; {@link Files#move} does not accept {@link LinkOption#NOFOLLOW_LINKS} as a
     * {@link CopyOption} (only {@code REPLACE_EXISTING}, {@code ATOMIC_MOVE}, {@code COPY_ATTRIBUTES}), so the pre-check is the practical mitigation.
     * A residual TOCTOU race between the pre-check and the move itself is acknowledged — see audit memo FS-SYMLINK-READ.
     *
     * <p>
     * Hard links at the source are intentionally not detected (out of scope).
     *
     * @param source existing source path
     * @param target target path
     * @param options copy options forwarded to {@link Files#move}
     * @return the path returned by {@link Files#move}
     * @throws IOException if source, target, or either parent is a symbolic link
     * @should reject symbolic link at source
     * @should reject symbolic link at target
     * @should reject symbolic link at source parent
     * @should reject symbolic link at target parent
     * @should move regular file when neither side is symlinked
     * @should support atomic move for regular files
     */
    public static Path moveRejectingSymlinks(final Path source, final Path target, final CopyOption... options) throws IOException {
        if (Files.isSymbolicLink(source)) {
            throw new IOException("Refusing to move symlinked source: " + source);
        }
        rejectIfParentIsSymlink(source, "move from");
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to overwrite symlinked target: " + target);
        }
        rejectIfParentIsSymlink(target, "move to");
        return Files.move(source, target, options);
    }

    /**
     * Opens a {@link BufferedWriter} on the given path with UTF-8 encoding, refusing to follow symbolic links at the target path or its parent.
     * Truncates an existing file; creates one if it does not exist. Defence-in-depth against symlink-based file overwrite (CWE-59).
     *
     * <p>
     * The file is opened via {@link FileChannel#open(Path, java.nio.file.OpenOption...)} with {@code WRITE}, {@code CREATE},
     * {@code TRUNCATE_EXISTING} and {@link LinkOption#NOFOLLOW_LINKS}. Parent symlinks are rejected separately.
     *
     * <p>
     * Caller is responsible for closing the returned writer. Closing it also closes the underlying {@link FileChannel}.
     *
     * @param targetFile target file path
     * @return a {@code BufferedWriter} wrapping a NOFOLLOW-opened {@link FileChannel} with UTF-8 encoding
     * @throws IOException if {@code targetFile} or its parent is a symbolic link, or open fails
     * @should reject symbolic link at target path
     * @should reject symbolic link at parent directory
     * @should write bytes when target is regular file
     * @should truncate existing regular file
     */
    public static BufferedWriter newBufferedWriterRejectingSymlinks(final Path targetFile) throws IOException {
        rejectIfParentIsSymlink(targetFile, "write");
        if (Files.isSymbolicLink(targetFile)) {
            throw new IOException("Refusing to write through symlinked target: " + targetFile);
        }
        FileChannel ch = FileChannel.open(targetFile,
                StandardOpenOption.WRITE,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS);
        return new BufferedWriter(new OutputStreamWriter(Channels.newOutputStream(ch), StandardCharsets.UTF_8));
    }

    /**
     * Throws {@link IOException} if the immediate parent directory of {@code path} is a symbolic link. The four {@code *RejectingSymlinks} helpers
     * use this as a uniform pre-check; {@link LinkOption#NOFOLLOW_LINKS} on the leaf does not constrain the parent path element.
     *
     * @param path path whose parent is to be checked
     * @param operation short verb describing the IO operation (e.g. {@code "write"}, {@code "read"}, {@code "move from"}, {@code "move to"})
     * @throws IOException if the parent of {@code path} is a symbolic link
     */
    static void rejectIfParentIsSymlink(final Path path, final String operation) throws IOException {
        Path parent = path.getParent();
        if (parent != null && Files.isSymbolicLink(parent)) {
            throw new IOException(
                    "Refusing to " + operation + " through symlinked parent directory: " + parent);
        }
    }
}