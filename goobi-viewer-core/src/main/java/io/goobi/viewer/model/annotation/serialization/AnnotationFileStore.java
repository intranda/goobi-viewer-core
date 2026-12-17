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
package io.goobi.viewer.model.annotation.serialization;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;

/**
 * Reads, writes and deletes WebAnnotation JSON files at {@code <datarepo>/annotations/<PI>/<ID>.json}.
 */
public class AnnotationFileStore {

    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,128}$");

    private final Function<String, Path> folderResolver;

    /**
     * Creates a store which resolves the annotation folder of a record via the data repository configuration.
     */
    public AnnotationFileStore() {
        this(pi -> {
            try {
                return DataFileTools.getDataFolder(pi, DataManager.getInstance().getConfiguration().getAnnotationFolder());
            } catch (PresentationException | IndexUnreachableException e) {
                throw new UncheckedIOException(new IOException("Cannot resolve annotation folder for " + pi, e));
            }
        });
    }

    /**
     * @param folderResolver maps a record identifier to its annotation folder
     */
    public AnnotationFileStore(Function<String, Path> folderResolver) {
        this.folderResolver = folderResolver;
    }

    /**
     * @param id annotation id to check
     * @return id
     * @throws IllegalArgumentException if id is not a valid annotation id
     */
    public static String checkAnnotationId(String id) {
        if (id == null || !ID_PATTERN.matcher(id).matches() || ".".equals(id) || "..".equals(id)) {
            throw new IllegalArgumentException("Invalid annotation id: " + id);
        }
        return id;
    }

    /**
     * @param pi record identifier to check
     * @return pi
     * @throws IllegalArgumentException if pi is blank, "." or "..", or contains a path separator
     */
    static String checkPi(String pi) {
        if (pi == null || pi.isBlank() || ".".equals(pi) || "..".equals(pi) || pi.contains("/") || pi.contains("\\")) {
            throw new IllegalArgumentException("Invalid pi: " + pi);
        }
        return pi;
    }

    private Path getFolder(String pi) throws IOException {
        checkPi(pi);
        Path folder;
        try {
            folder = folderResolver.apply(pi);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        // defense in depth: the annotation folder of a record must be named exactly like the record
        if (folder == null || folder.getFileName() == null || !pi.equals(folder.getFileName().toString())) {
            throw new IllegalArgumentException("Annotation folder " + folder + " does not match pi " + pi);
        }
        return folder;
    }

    /**
     * @param pi record identifier
     * @param annotationId annotation id
     * @return path of the annotation file
     * @throws IOException if the folder cannot be resolved
     * @throws IllegalArgumentException if annotationId is invalid
     */
    public Path getFile(String pi, String annotationId) throws IOException {
        checkAnnotationId(annotationId);
        return getFolder(pi).resolve(annotationId + ".json");
    }

    /**
     * Writes the JSON atomically (temporary file in the same folder, then move).
     *
     * @param pi record identifier
     * @param annotationId annotation id
     * @param json file content
     * @throws IOException on write errors
     */
    public void write(String pi, String annotationId, String json) throws IOException {
        Path target = getFile(pi, annotationId);
        Path folder = target.getParent();
        Files.createDirectories(folder);
        Path tmp = folder.resolve("." + annotationId + ".json.tmp");
        try {
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * @param pi record identifier
     * @param annotationId annotation id
     * @return file content, or empty if the file does not exist
     * @throws IOException on read errors
     */
    public Optional<String> read(String pi, String annotationId) throws IOException {
        Path file = getFile(pi, annotationId);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
    }

    /**
     * Deletes the file and the record's annotation folder if it is empty afterwards.
     *
     * @param pi record identifier
     * @param annotationId annotation id
     * @return true if a file was deleted
     * @throws IOException on delete errors
     */
    public boolean delete(String pi, String annotationId) throws IOException {
        Path file = getFile(pi, annotationId);
        boolean deleted = Files.deleteIfExists(file);
        if (deleted) {
            // Best effort: deleting a non-empty folder fails atomically, so concurrent writes are safe
            try {
                Files.deleteIfExists(file.getParent());
            } catch (DirectoryNotEmptyException e) {
                // other annotations of this record exist (or were just written): keep the folder
            }
        }
        return deleted;
    }
}
