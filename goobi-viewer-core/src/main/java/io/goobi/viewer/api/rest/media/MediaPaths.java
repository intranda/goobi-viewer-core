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
 */
package io.goobi.viewer.api.rest.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;

/**
 * Confines resolved media files to their folder and detects GIF files.
 *
 * <p>The returned paths are the logical paths below the given folder, not the symlink-resolved ones: callers derive sibling
 * resources by relativizing against the folder, which only works with the logical path. The confinement check itself uses the
 * real paths.
 */
public final class MediaPaths {

    /**
     * Extensions of image files that may stand in for an indexed file name. Narrower than {@link #PAGE_IMAGE_EXTENSIONS}: a stand-in is only
     * looked for among the formats a page image folder usually holds.
     */
    public static final Set<String> IMAGE_EXTENSIONS = Set.of("tif", "tiff", "jpg", "jpeg", "png", "jp2", "gif", "webp");
    /** Extensions of indexed page files that the image and page pdf routes deliver, besides pdf files. */
    public static final Set<String> PAGE_IMAGE_EXTENSIONS =
            Set.of("tif", "tiff", "jpg", "jpeg", "jpe", "png", "jp2", "jpx", "j2k", "gif", "webp", "bmp");
    /** Extensions of 3D model files. */
    public static final Set<String> MODEL_EXTENSIONS = Set.of("obj", "ply", "stl", "fbx", "3ds", "gltf", "glb", "x3d", "x3dv", "x3db");
    /** Files loaded relative to a model file: OBJ materials and glTF buffers. */
    public static final Set<String> COMPANION_EXTENSIONS = Set.of("mtl", "bin");
    /**
     * Texture and environment map formats of 3D models besides {@link #IMAGE_EXTENSIONS}. Formats with active content (svg, html, xml) are left
     * out, since companion files are delivered from the viewer's own origin.
     */
    public static final Set<String> TEXTURE_EXTENSIONS = Set.of("bmp", "tga", "dds", "ktx", "ktx2", "hdr", "exr", "basis");

    private static final String PDF_EXTENSION = "pdf";
    private static final String GIF_EXTENSION = ".gif";
    private static final byte[] GIF87A = "GIF87a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] GIF89A = "GIF89a".getBytes(StandardCharsets.US_ASCII);

    private MediaPaths() {
    }

    /**
     * Resolves the segments below the folder and checks that the file really lies inside it.
     *
     * <p>The folder itself may be a symlink (including a media root on another mount); a file whose real path leaves the real
     * folder is rejected.
     *
     * @param folder base folder
     * @param segments file name segments below the folder
     * @return the logical path folder/segments if it is a readable regular file inside the folder, otherwise empty
     * @throws IOException on I/O errors other than a missing file (e.g. AccessDeniedException, symlink loops); the message may contain a
     *             path, so callers must not expose it
     * @should return logical path of a file inside the folder
     * @should return logical path for multi-segment lists
     * @should allow a folder that is a symlink
     * @should allow a media root on another mount
     * @should reject a file symlink leaving the folder
     * @should reject a symlinked subdirectory leaving the folder
     * @should reject a missing file
     * @should reject a directory
     */
    public static Optional<Path> confine(Path folder, List<String> segments) throws IOException {
        Path logical = folder;
        for (String segment : segments) {
            logical = logical.resolve(segment);
        }
        try {
            Path base = folder.toRealPath();
            Path real = logical.toRealPath();
            if (real.startsWith(base) && Files.isRegularFile(real) && Files.isReadable(real)) {
                return Optional.of(logical);
            }
        } catch (NoSuchFileException | NotDirectoryException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Resolves the indexed file name, or else an image file with the same base name.
     *
     * @param folder base folder
     * @param indexedName indexed file name
     * @param imageExtensions lower-case extensions accepted for the fallback
     * @return the confined path of the exact name or the first same-named image sorted by file name, otherwise empty
     * @throws IOException on I/O errors other than a missing file (e.g. AccessDeniedException, symlink loops, failures while listing the
     *             folder); the message may contain a path, so callers must not expose it
     * @should find a jpg for an indexed tif
     * @should prefer the exact name
     * @should ignore non-image extensions
     * @should skip a directory named like an image
     * @should be deterministic with several candidates
     */
    public static Optional<Path> confineWithBaseNameFallback(Path folder, String indexedName, Set<String> imageExtensions) throws IOException {
        Optional<Path> exact = confine(folder, List.of(indexedName));
        if (exact.isPresent()) {
            return exact;
        }
        for (String candidate : baseNameCandidates(folder, indexedName, imageExtensions)) {
            Optional<Path> confined = confine(folder, List.of(candidate));
            if (confined.isPresent()) {
                return confined;
            }
        }
        return Optional.empty();
    }

    /**
     * Lists the names of the entries in the folder that have the base name of the indexed name and one of the given extensions.
     *
     * @param folder base folder
     * @param indexedName indexed file name
     * @param imageExtensions lower-case extensions accepted for the fallback
     * @return the names sorted, without the indexed name itself; empty if the folder does not exist. The entries are not confined yet.
     * @throws IOException on I/O errors other than a missing folder; the message may contain a path, so callers must not expose it
     * @should list same named images sorted
     */
    public static List<String> baseNameCandidates(Path folder, String indexedName, Set<String> imageExtensions) throws IOException {
        String baseName = baseName(indexedName);
        List<String> candidates = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                int dot = name.lastIndexOf('.');
                if (dot > 0 && !name.equals(indexedName) && baseName(name).equalsIgnoreCase(baseName)
                        && imageExtensions.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) {
                    candidates.add(name);
                }
            }
        } catch (NoSuchFileException | NotDirectoryException e) {
            return List.of();
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        candidates.sort(null);
        return candidates;
    }

    /**
     * Returns the name of the first entry of the folder, sorted by name, that ends with one of the suffixes; an earlier suffix takes precedence
     * over a later one.
     *
     * @param folder folder to list
     * @param suffixes file name suffixes in order of precedence
     * @return the entry name; empty if no entry matches or the folder does not exist. The entry is not confined yet.
     * @throws IOException on I/O errors other than a missing folder; the message may contain a path, so callers must not expose it
     * @should prefer earlier suffix and sort names
     * @should return empty for missing folder
     */
    public static Optional<String> firstNameWithSuffix(Path folder, List<String> suffixes) throws IOException {
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                names.add(entry.getFileName().toString());
            }
        } catch (NoSuchFileException | NotDirectoryException e) {
            return Optional.empty();
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        names.sort(null);
        for (String suffix : suffixes) {
            for (String name : names) {
                if (name.endsWith(suffix)) {
                    return Optional.of(name);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Checks whether a file name has the extension of a page file: an image ({@link #PAGE_IMAGE_EXTENSIONS}) or a pdf file.
     *
     * @param fileName file name
     * @return true if the extension, ignoring case, is one of these
     * @should accept page images including jpe and pdf files
     * @should reject other files
     */
    public static boolean isPageFileName(String fileName) {
        String extension = FilenameUtils.getExtension(fileName).toLowerCase(Locale.ROOT);
        return PAGE_IMAGE_EXTENSIONS.contains(extension) || PDF_EXTENSION.equals(extension);
    }

    /**
     * Checks whether a file name has the extension of a file that a 3D model loads relative to itself: a material or buffer file
     * ({@link #COMPANION_EXTENSIONS}), an image ({@link #IMAGE_EXTENSIONS}) or a texture ({@link #TEXTURE_EXTENSIONS}).
     *
     * @param fileName file name
     * @return true if the extension, ignoring case, is one of these
     * @should accept material buffer image and texture files
     * @should reject active content and other files
     */
    public static boolean isCompanionFileName(String fileName) {
        String extension = FilenameUtils.getExtension(fileName).toLowerCase(Locale.ROOT);
        return COMPANION_EXTENSIONS.contains(extension) || IMAGE_EXTENSIONS.contains(extension) || TEXTURE_EXTENSIONS.contains(extension);
    }

    /**
     * Opens a confined file for reading without following a symbolic link at the file itself. Folders on the way may be symbolic links, such
     * as a record folder that links to the folder of another identifier; {@link #confine(Path, List)} has checked that the file lies inside
     * its real folder.
     *
     * @param file confined file
     * @return the input stream
     * @throws IOException if the file cannot be opened, also if it is a symbolic link
     * @should open file in linked folder
     * @should refuse file that is a symbolic link
     */
    public static InputStream openNoFollow(Path file) throws IOException {
        return Channels.newInputStream(FileChannel.open(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
    }

    /**
     * Lists the names of the entries of a folder.
     *
     * @param folder folder to list
     * @return the entry names sorted; empty if the folder does not exist. The entries are not confined yet.
     * @throws IOException on I/O errors other than a missing folder; the message may contain a path, so callers must not expose it
     * @should list names sorted and return empty for missing folder
     */
    public static List<String> listNames(Path folder) throws IOException {
        List<String> ret = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                ret.add(entry.getFileName().toString());
            }
        } catch (NoSuchFileException | NotDirectoryException e) {
            return List.of();
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        ret.sort(null);
        return ret;
    }

    /**
     * Checks whether the file has a .gif extension and starts with a GIF signature.
     *
     * @param file file to check
     * @return true if the extension is gif (case-insensitive) and the first six bytes are GIF87a or GIF89a
     * @throws IOException on I/O errors
     * @should require extension and signature
     */
    public static boolean isGif(Path file) throws IOException {
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(GIF_EXTENSION)) {
            return false;
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] head = in.readNBytes(GIF87A.length);
            return Arrays.equals(head, GIF87A) || Arrays.equals(head, GIF89A);
        }
    }

    private static String baseName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
