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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.intranda.api.annotation.wa.WebAnnotation;
import de.intranda.api.annotation.wa.index.AnnotationTargets;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;

class FileAndSolrAnnotationSaverTest extends AbstractTest {

    @TempDir
    Path tmp;

    private AnnotationFileStore fileStore;
    private AnnotationIndexWriter writer;
    private ReindexTrigger trigger;
    private AnnotationConverter converter;
    private FileAndSolrAnnotationSaver saver;

    @BeforeEach
    void setUpSaver() {
        fileStore = new AnnotationFileStore(pi -> tmp.resolve("annotations").resolve(pi));
        writer = mock(AnnotationIndexWriter.class);
        trigger = mock(ReindexTrigger.class);
        converter = new AnnotationConverter(new ApiUrls(DataManager.getInstance().getConfiguration().getRestApiUrl()));
        saver = new FileAndSolrAnnotationSaver(fileStore, writer, converter, trigger);
    }

    private Comment comment(String text) {
        Comment comment = new Comment();
        comment.setText(text);
        comment.setTarget(DataManager.getInstance().getConfiguration().getRestApiUrl() + "records/PPN1/pages/3/canvas/");
        comment.setTargetPI("PPN1");
        comment.setTargetPageOrder(3);
        comment.setMotivation("commenting");
        comment.setPublicationStatus(PublicationStatus.PUBLISHED);
        return comment;
    }

    /**
     * Writes an existing annotation file with the given modified date and returns its id.
     */
    private String writeExistingFile(String modified) throws IOException {
        Comment existing = comment("original");
        existing.setAnnotationId(UUID.randomUUID().toString());
        existing.setDateCreated(LocalDateTime.of(2025, 12, 1, 0, 0));
        WebAnnotation wa = converter.getAsWebAnnotation(existing);
        String json = converter.getMapper().writeValueAsString(wa).replace("\"created\"", "\"modified\":\"" + modified + "\",\"created\"");
        fileStore.write("PPN1", existing.getAnnotationId(), json);
        return existing.getAnnotationId();
    }

    /**
     * @verifies assign uuid and write file
     */
    @Test
    void save_shouldAssignUuidAndWriteFile() throws Exception {
        Comment comment = comment("Hallo");

        assertTrue(saver.save(comment));

        assertNotNull(comment.getAnnotationId());
        assertEquals(comment.getAnnotationId(), UUID.fromString(comment.getAnnotationId()).toString());
        Path file = tmp.resolve("annotations").resolve("PPN1").resolve(comment.getAnnotationId() + ".json");
        assertTrue(Files.isRegularFile(file));
        WebAnnotation written = converter.getMapper().readValue(Files.readString(file), WebAnnotation.class);
        assertEquals(comment.getAnnotationId(), AnnotationTargets.annotationId(written.getId()));
        assertEquals("PUBLISHED", written.getStatus());
        verify(writer).write(eq("PPN1"), argThat((Collection<WebAnnotation> c) -> c.size() == 1));
    }

    /**
     * @verifies throw conflict if file changed
     */
    @Test
    void save_shouldThrowConflictIfFileChanged() throws Exception {
        String id = writeExistingFile("2026-01-02T00:00:00Z");
        String before = fileStore.read("PPN1", id).orElseThrow();

        Comment edited = comment("edited");
        edited.setAnnotationId(id);
        edited.setLoadedVersion(LocalDateTime.of(2026, 1, 1, 0, 0, 0));

        assertThrows(AnnotationConflictException.class, () -> saver.save(edited));
        assertEquals(before, fileStore.read("PPN1", id).orElseThrow());
        verifyNoInteractions(writer);
    }

    /**
     * @verifies save if loaded version matches file
     */
    @Test
    void save_shouldSaveIfLoadedVersionMatches() throws Exception {
        String id = writeExistingFile("2026-01-02T00:00:00Z");

        Comment edited = comment("edited");
        edited.setAnnotationId(id);
        edited.setLoadedVersion(LocalDateTime.of(2026, 1, 2, 0, 0, 0));

        assertTrue(saver.save(edited));
        assertTrue(fileStore.read("PPN1", id).orElseThrow().contains("edited"));
        assertNotNull(edited.getDateModified());
        assertEquals(edited.getDateModified().truncatedTo(ChronoUnit.SECONDS), edited.getDateModified());
        assertEquals(edited.getDateModified(), edited.getLoadedVersion());

        // a second save with the updated version stamp is no conflict
        edited.setText("edited again");
        assertTrue(saver.save(edited));
    }

    /**
     * @verifies not check without loaded version
     */
    @Test
    void save_shouldNotCheckWithoutLoadedVersion() throws Exception {
        String id = writeExistingFile("2026-01-02T00:00:00Z");

        Comment edited = comment("edited");
        edited.setAnnotationId(id);

        assertTrue(saver.save(edited));
        assertTrue(fileStore.read("PPN1", id).orElseThrow().contains("edited"));
    }

    /**
     * @verifies write nothing if one of several conflicts
     */
    @Test
    void save_shouldWriteNothingIfOneOfSeveralConflicts() throws Exception {
        String id = writeExistingFile("2026-01-02T00:00:00Z");
        String before = fileStore.read("PPN1", id).orElseThrow();

        Comment fresh = comment("new");
        Comment edited = comment("edited");
        edited.setAnnotationId(id);
        edited.setLoadedVersion(LocalDateTime.of(2026, 1, 1, 0, 0, 0));

        assertThrows(AnnotationConflictException.class, () -> saver.save(fresh, edited));
        assertEquals(before, fileStore.read("PPN1", id).orElseThrow());
        if (fresh.getAnnotationId() != null) {
            assertFalse(Files.exists(fileStore.getFile("PPN1", fresh.getAnnotationId())));
        }
        try (var files = Files.list(tmp.resolve("annotations").resolve("PPN1"))) {
            assertEquals(1, files.count());
        }
        verifyNoInteractions(writer);
    }

    /**
     * @verifies return false and trigger reindex if index fails
     */
    @Test
    void save_shouldReturnFalseAndTriggerReindexIfIndexFails() throws Exception {
        doThrow(new IndexUnreachableException("offline")).when(writer).write(any(), anyCollection());
        Comment comment = comment("Hallo");

        assertFalse(saver.save(comment));

        verify(trigger).reindex("PPN1", 3);
        assertTrue(Files.isRegularFile(fileStore.getFile("PPN1", comment.getAnnotationId())));
    }

    /**
     * @verifies not touch index if file write fails
     */
    @Test
    void save_shouldNotTouchIndexIfFileWriteFails() throws Exception {
        Path notAFolder = Files.writeString(tmp.resolve("file"), "x");
        saver = new FileAndSolrAnnotationSaver(new AnnotationFileStore(pi -> notAFolder.resolve(pi)), writer, converter, trigger);

        assertThrows(IOException.class, () -> saver.save(comment("Hallo")));
        verify(writer, never()).write(any(), any());
        verifyNoInteractions(trigger);
    }

    /**
     * @verifies set date created for new annotations
     */
    @Test
    void save_shouldSetDateCreatedAndKeepModifiedEmptyForNewAnnotations() throws Exception {
        Comment comment = comment("Hallo");
        comment.setDateCreated(null);

        saver.save(comment);

        assertNotNull(comment.getDateCreated());
        assertEquals(null, comment.getDateModified());
        assertNotEquals(null, comment.getLoadedVersion());
    }

    /**
     * @verifies write nothing if body cannot be converted
     */
    @Test
    void save_shouldWriteNothingIfBodyCannotBeConverted() throws Exception {
        String id = writeExistingFile("2026-01-02T00:00:00Z");
        String before = fileStore.read("PPN1", id).orElseThrow();

        Comment edited = comment("edited");
        edited.setAnnotationId(id);
        edited.setLoadedVersion(LocalDateTime.of(2026, 1, 2, 0, 0, 0));
        edited.setBody("{\"type\":\"AuthorityResource\"}");
        Comment fresh = comment("new");
        fresh.setBody("{\"type\":\"AuthorityResource\"}");

        assertThrows(IOException.class, () -> saver.save(edited, fresh));

        assertEquals(before, fileStore.read("PPN1", id).orElseThrow());
        try (var files = Files.list(tmp.resolve("annotations").resolve("PPN1"))) {
            assertEquals(1, files.count());
        }
        // version stamp is untouched, so a corrected retry is no conflict
        assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0, 0), edited.getLoadedVersion());
        assertEquals(null, edited.getDateModified());
        verifyNoInteractions(writer);
        verifyNoInteractions(trigger);
    }

    /**
     * @verifies reindex record if published annotation is unpublished
     */
    @Test
    void save_shouldReindexRecordIfPublishedAnnotationIsUnpublished() throws Exception {
        String id = writeExistingFile("2026-01-01T00:00:00Z");
        Comment comment = comment("geändert");
        comment.setAnnotationId(id);
        comment.setPublicationStatus(PublicationStatus.REVIEW);

        assertTrue(saver.save(comment));

        verify(trigger).reindex("PPN1", null);
    }

    /**
     * @verifies not reindex record if status stays published or annotation is new
     */
    @Test
    void save_shouldNotReindexRecordIfStatusStaysPublishedOrAnnotationIsNew() throws Exception {
        String id = writeExistingFile("2026-01-01T00:00:00Z");
        Comment comment = comment("geändert");
        comment.setAnnotationId(id);
        Comment fresh = comment("neu");
        fresh.setPublicationStatus(PublicationStatus.REVIEW);

        assertTrue(saver.save(comment, fresh));

        verifyNoInteractions(trigger);
    }

    /**
     * @verifies not save annotations of unindexed record
     */
    @Test
    void save_shouldNotSaveAnnotationsOfUnindexedRecord() throws Exception {
        when(writer.isRecordMissing("PPN1")).thenReturn(true);
        Comment comment = comment("Hallo");

        assertThrows(AnnotationRecordNotIndexedException.class, () -> saver.save(comment));
        // version stamp is untouched, so a retry after the record has been indexed is no conflict
        assertNull(comment.getLoadedVersion());

        assertFalse(Files.exists(tmp.resolve("annotations").resolve("PPN1")));
        verify(writer, never()).write(any(), any());
        verifyNoInteractions(trigger);
    }

    /**
     * @verifies save annotations if the record check fails
     */
    @Test
    void save_shouldSaveAnnotationsIfTheRecordCheckFails() throws Exception {
        when(writer.isRecordMissing("PPN1")).thenThrow(new IndexUnreachableException("down"));
        Comment comment = comment("Hallo");

        assertTrue(saver.save(comment));

        assertTrue(Files.isRegularFile(tmp.resolve("annotations").resolve("PPN1").resolve(comment.getAnnotationId() + ".json")));
    }
}
