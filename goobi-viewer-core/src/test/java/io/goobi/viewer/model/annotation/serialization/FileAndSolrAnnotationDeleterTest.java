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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.comments.Comment;

class FileAndSolrAnnotationDeleterTest {

    @TempDir
    Path tmp;

    private AnnotationFileStore fileStore;
    private AnnotationIndexWriter writer;
    private ReindexTrigger trigger;
    private FileAndSolrAnnotationDeleter deleter;

    @BeforeEach
    void setUp() {
        fileStore = new AnnotationFileStore(pi -> tmp.resolve("annotations").resolve(pi));
        writer = mock(AnnotationIndexWriter.class);
        trigger = mock(ReindexTrigger.class);
        deleter = new FileAndSolrAnnotationDeleter(fileStore, writer, trigger);
    }

    private static Comment comment(String id, Integer page) {
        Comment comment = new Comment();
        comment.setAnnotationId(id);
        comment.setTargetPI("PPN1");
        comment.setTargetPageOrder(page);
        return comment;
    }

    /**
     * @verifies remove file and index doc
     */
    @Test
    void delete_shouldRemoveFileAndIndexDoc() throws Exception {
        fileStore.write("PPN1", "a1", "{}");
        fileStore.write("PPN1", "a2", "{}");

        assertTrue(deleter.delete(comment("a1", 3)));

        assertFalse(Files.exists(fileStore.getFile("PPN1", "a1")));
        assertTrue(Files.exists(fileStore.getFile("PPN1", "a2")));
        verify(writer).delete("PPN1", List.of("a1"));
    }

    /**
     * @verifies delete from index even if file missing
     */
    @Test
    void delete_shouldDeleteFromIndexEvenIfFileMissing() throws Exception {
        CrowdsourcingAnnotation anno = new CrowdsourcingAnnotation();
        anno.setAnnotationId("missing");
        anno.setTargetPI("PPN2");

        assertTrue(deleter.delete(anno));

        verify(writer).delete("PPN2", List.of("missing"));
    }

    /**
     * @verifies trigger reindex if index fails
     */
    @Test
    void delete_shouldTriggerReindexIfIndexFails() throws Exception {
        fileStore.write("PPN1", "a1", "{}");
        doThrow(new IndexUnreachableException("offline")).when(writer).delete(any(), anyCollection());

        assertFalse(deleter.delete(comment("a1", 3)));

        assertFalse(Files.exists(fileStore.getFile("PPN1", "a1")));
        verify(trigger).reindex("PPN1", 3);
    }

    /**
     * @verifies reindex record if published annotation deleted
     */
    @Test
    void delete_shouldReindexRecordIfPublishedAnnotationDeleted() throws Exception {
        fileStore.write("PPN1", "a1", "{\"status\":\"PUBLISHED\"}");
        fileStore.write("PPN1", "a2", "{}");

        assertTrue(deleter.delete(comment("a1", 3), comment("a2", 4)));

        verify(trigger, times(1)).reindex("PPN1", null);
    }

    /**
     * @verifies not reindex record if no published annotation deleted
     */
    @Test
    void delete_shouldNotReindexRecordIfNoPublishedAnnotationDeleted() throws Exception {
        fileStore.write("PPN1", "a1", "{\"status\":\"REVIEW\"}");

        assertTrue(deleter.delete(comment("a1", 3), comment("missing", 4)));

        verifyNoInteractions(trigger);
    }
}
