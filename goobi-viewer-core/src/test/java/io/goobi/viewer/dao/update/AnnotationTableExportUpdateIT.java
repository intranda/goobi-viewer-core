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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.dao.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
import io.goobi.viewer.model.annotation.serialization.AnnotationFileStore;

class AnnotationTableExportUpdateIT extends AbstractDatabaseEnabledTest {

    private static final String API = "https://viewer.goobi.io/api/v1/";
    private static final String PI = "PPN_EXPORT_TEST";
    private static final String CROWDSOURCING = "annotations_crowdsourcing";
    private static final String COMMENTS = "annotations_comments";
    private static final String COLUMNS = "(annotation_id BIGINT PRIMARY KEY, date_created TIMESTAMP, date_modified TIMESTAMP, motivation VARCHAR(255),"
            + " creator_id BIGINT, reviewer_id BIGINT, generator_id BIGINT, body LONGTEXT, target LONGTEXT, target_pi VARCHAR(255), target_page INT,"
            + " access_condition VARCHAR(255), publication_status VARCHAR(255))";
    private static final String TEXT_BODY = "{\"type\":\"TextualBody\",\"format\":\"text/plain\",\"value\":\"Some text\"}";
    private static final String TARGET = API + "records/" + PI + "/pages/1/canvas/";

    private IDAO dao;
    private Path repo;
    private AnnotationFileStore fileStore;
    private AnnotationConverter converter;

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        dao = DataManager.getInstance().getDao();
        repo = Paths.get("target", "annotationTableExportUpdateTest", UUID.randomUUID().toString()).toAbsolutePath();
        String repoName = repo.toString();
        fileStore = new AnnotationFileStore(pi -> DataFileTools.getDataFolder(pi, "annotations", repoName));
        converter = new AnnotationConverter(new ApiUrls(API));
    }

    @Override
    @AfterEach
    public void tearDown() throws Exception {
        dao.executeUpdate("DROP TABLE IF EXISTS " + CROWDSOURCING);
        dao.executeUpdate("DROP TABLE IF EXISTS " + COMMENTS);
        deleteRecursively(repo.getParent());
        super.tearDown();
    }

    private static void deleteRecursively(Path folder) throws IOException {
        if (Files.exists(folder)) {
            try (Stream<Path> files = Files.walk(folder)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    private AnnotationTableExportUpdate createUpdate(Function<String, Optional<String>> lookup) {
        return new AnnotationTableExportUpdate(lookup, fileStore, converter);
    }

    private AnnotationTableExportUpdate createUpdate() {
        return createUpdate(pi -> Optional.of(repo.toString()));
    }

    private void createTable(String table) throws Exception {
        dao.executeUpdate("CREATE TABLE " + table + " " + COLUMNS);
    }

    private void insertRow(String table, long id, Long generatorId, String body, String status) throws Exception {
        insertRow(table, id, generatorId, body, status, PI);
    }

    private void insertRow(String table, long id, Long generatorId, String body, String status, String pi) throws Exception {
        dao.executeUpdate("INSERT INTO " + table + " (annotation_id, date_created, date_modified, motivation, creator_id, generator_id, body, target,"
                + " target_pi, target_page, access_condition, publication_status) VALUES (" + id + ", TIMESTAMP '2021-08-03 12:03:00', NULL,"
                + " 'commenting', 1, " + generatorId + ", '" + body + "', '" + TARGET + "', '" + pi + "', 1, NULL, '" + status + "')");
    }

    /** H2 stores unquoted table names in upper case, MySQL/MariaDB as created */
    private boolean tableExists(String table) throws Exception {
        return dao.tableExists(table) || dao.tableExists(table.toUpperCase(Locale.ROOT));
    }

    private long countRows(String table) throws Exception {
        return ((Number) dao.getNativeQueryResults("SELECT COUNT(*) FROM " + table).get(0)).longValue();
    }

    private static String exportId(String table, long id) {
        return UUID.nameUUIDFromBytes((table + ":" + id).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private Path exportFile(String table, long id) {
        return repo.resolve("annotations").resolve(PI).resolve(exportId(table, id) + ".json");
    }

    private WebAnnotation readFile(Path file) throws IOException {
        return converter.getMapper().readValue(Files.readString(file), WebAnnotation.class);
    }

    /**
     * @verifies export comments and campaign annotations
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldExportCommentsAndCampaignAnnotations() throws Exception {
        createTable(CROWDSOURCING);
        createTable(COMMENTS);
        insertRow(CROWDSOURCING, 5, 1L, TEXT_BODY, "REVIEW");
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");

        assertTrue(createUpdate().update(dao, null));

        Path campaignFile = exportFile(CROWDSOURCING, 5);
        Path commentFile = exportFile(COMMENTS, 7);
        assertTrue(Files.isRegularFile(campaignFile));
        assertTrue(Files.isRegularFile(commentFile));

        WebAnnotation campaign = readFile(campaignFile);
        assertEquals("5", campaign.getLegacyId());
        assertEquals("REVIEW", campaign.getStatus());
        assertTrue(campaign.getId().toString().contains(exportId(CROWDSOURCING, 5)));
        assertTrue(campaign.getGenerator().getId().toString().contains("questions/1"), campaign.getGenerator().getId().toString());

        WebAnnotation comment = readFile(commentFile);
        assertEquals("7", comment.getLegacyId());
        assertEquals("PUBLISHED", comment.getStatus());
        assertEquals(AnnotationGenerators.COMMENTS, comment.getGenerator().getId());

        assertFalse(tableExists(CROWDSOURCING));
        assertFalse(tableExists(COMMENTS));
    }

    /**
     * @verifies not create duplicates when run twice
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldNotCreateDuplicatesWhenRunTwice() throws Exception {
        createTable(COMMENTS);
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");
        insertRow(COMMENTS, 8, null, "Another comment", "PUBLISHED");
        Path existing = exportFile(COMMENTS, 7);
        Files.createDirectories(existing.getParent());
        Files.writeString(existing, "{\"existing\":true}");

        AnnotationTableExportUpdate update = createUpdate();
        assertTrue(update.update(dao, null));

        assertEquals("{\"existing\":true}", Files.readString(existing));
        try (Stream<Path> files = Files.list(existing.getParent())) {
            assertEquals(2, files.count());
        }
        assertEquals(1, update.getWritten());
        assertEquals(1, update.getSkipped());
        assertEquals(0, update.getFailed());
        assertFalse(tableExists(COMMENTS));
    }

    /**
     * @verifies skip records missing from index
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldSkipRecordsMissingFromIndex() throws Exception {
        createTable(COMMENTS);
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");

        AnnotationTableExportUpdate update = createUpdate(pi -> Optional.empty());
        assertFalse(update.update(dao, null));

        assertFalse(Files.exists(repo.resolve("annotations").resolve(PI)));
        assertFalse(Files.exists(DataFileTools.getDataFolder(PI, "annotations", null)));
        assertTrue(tableExists(COMMENTS));
        assertEquals(1, countRows(COMMENTS));
        assertEquals(1, update.getSkipped());
    }

    /**
     * @verifies export missing question with deleted question generator
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldExportMissingQuestionWithDeletedQuestionGenerator() throws Exception {
        createTable(CROWDSOURCING);
        insertRow(CROWDSOURCING, 5, 99L, TEXT_BODY, "PUBLISHED");

        AnnotationTableExportUpdate update = createUpdate();
        assertTrue(update.update(dao, null));

        WebAnnotation anno = readFile(exportFile(CROWDSOURCING, 5));
        assertEquals(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, anno.getGenerator().getId());
        assertEquals("Deleted campaign question 99", anno.getGenerator().getName());
        assertEquals("5", anno.getLegacyId());
        assertEquals(1, update.getWritten());
        assertFalse(tableExists(CROWDSOURCING));
    }

    /**
     * @verifies count unreadable body as failed
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldCountUnreadableBodyAsFailed() throws Exception {
        createTable(CROWDSOURCING);
        insertRow(CROWDSOURCING, 5, 1L, "{\"type\":\"TextualBody\",", "REVIEW");

        AnnotationTableExportUpdate update = createUpdate();
        assertFalse(update.update(dao, null));

        assertFalse(Files.exists(exportFile(CROWDSOURCING, 5)));
        assertTrue(tableExists(CROWDSOURCING));
        assertEquals(1, countRows(CROWDSOURCING));
        assertEquals(1, update.getFailed());
    }

    /**
     * @verifies do nothing if tables missing
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldDoNothingIfTablesMissing() throws Exception {
        AnnotationTableExportUpdate update = createUpdate(pi -> {
            throw new IllegalStateException("must not be called");
        });
        assertFalse(update.update(dao, null));
        assertFalse(Files.exists(repo));
    }

    /**
     * @verifies abort if index unreachable
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldAbortIfIndexUnreachable() throws Exception {
        createTable(CROWDSOURCING);
        createTable(COMMENTS);
        insertRow(CROWDSOURCING, 5, 1L, TEXT_BODY, "REVIEW");
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");

        AnnotationTableExportUpdate update = createUpdate(pi -> {
            throw new IllegalStateException("Solr offline");
        });
        assertFalse(update.update(dao, null));

        assertFalse(Files.exists(repo));
        assertEquals(1, countRows(CROWDSOURCING));
        assertEquals(1, countRows(COMMENTS));
    }

    /**
     * @verifies not propagate runtime exceptions and continue with the next table
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldNotPropagateRuntimeExceptionsAndContinueWithNextTable() throws Exception {
        // legacy table without the column publication_status: the SELECT fails with a PersistenceException
        dao.executeUpdate("CREATE TABLE " + CROWDSOURCING + " (annotation_id BIGINT PRIMARY KEY, date_created TIMESTAMP, date_modified TIMESTAMP,"
                + " motivation VARCHAR(255), creator_id BIGINT, generator_id BIGINT, body LONGTEXT, target LONGTEXT, target_pi VARCHAR(255),"
                + " target_page INT, access_condition VARCHAR(255))");
        dao.executeUpdate("INSERT INTO " + CROWDSOURCING + " (annotation_id, generator_id, body, target, target_pi, target_page) VALUES (5, 1, '"
                + TEXT_BODY + "', '" + TARGET + "', '" + PI + "', 1)");
        createTable(COMMENTS);
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");

        AnnotationTableExportUpdate update = createUpdate();
        assertTrue(update.update(dao, null));

        assertFalse(Files.exists(exportFile(CROWDSOURCING, 5)));
        assertEquals(1, countRows(CROWDSOURCING));
        assertTrue(Files.isRegularFile(exportFile(COMMENTS, 7)));
        assertFalse(tableExists(COMMENTS));
    }

    /**
     * @verifies export all rows across several pages
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void update_shouldExportAllRowsAcrossSeveralPages() throws Exception {
        createTable(COMMENTS);
        for (long id = 1; id <= 7; id++) {
            insertRow(COMMENTS, id, null, "Comment " + id, "PUBLISHED", id % 3 == 0 ? "PPN_NOT_INDEXED" : PI);
        }

        AnnotationTableExportUpdate update = createUpdate(pi -> PI.equals(pi) ? Optional.of(repo.toString()) : Optional.empty());
        update.setPageSize(2);
        assertTrue(update.update(dao, null));

        for (long id : new long[] { 1, 2, 4, 5, 7 }) {
            assertTrue(Files.isRegularFile(exportFile(COMMENTS, id)), "missing file for " + id);
        }
        assertEquals(5, update.getWritten());
        assertEquals(2, update.getSkipped());
        assertEquals(2, countRows(COMMENTS));
        assertTrue(tableExists(COMMENTS));
    }

    /**
     * @verifies count write failure as failed
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldCountWriteFailureAsFailed() throws Exception {
        createTable(COMMENTS);
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");
        // a regular file in place of the record folder: creating the folder fails
        Path recordFolder = repo.resolve("annotations").resolve(PI);
        Files.createDirectories(recordFolder.getParent());
        Files.writeString(recordFolder, "not a folder");

        AnnotationTableExportUpdate update = createUpdate();
        assertFalse(update.update(dao, null));

        assertEquals(1, update.getFailed());
        assertEquals(0, update.getWritten());
        assertEquals(1, countRows(COMMENTS));
        assertTrue(tableExists(COMMENTS));
    }

    /**
     * @verifies export question without campaign with deleted question generator
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldExportQuestionWithoutCampaignWithDeletedQuestionGenerator() throws Exception {
        dao.executeUpdate("INSERT INTO cs_questions (question_id, owner_id, question_type, target_selector, target_frequency)"
                + " VALUES (999, NULL, 'PLAINTEXT', 'RECTANGLE', 0)");
        try {
            createTable(CROWDSOURCING);
            insertRow(CROWDSOURCING, 5, 999L, TEXT_BODY, "PUBLISHED");

            AnnotationTableExportUpdate update = createUpdate();
            assertTrue(update.update(dao, null));

            WebAnnotation anno = readFile(exportFile(CROWDSOURCING, 5));
            assertEquals(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, anno.getGenerator().getId());
            assertEquals("Deleted campaign question 999", anno.getGenerator().getName());
            assertEquals(1, update.getWritten());
        } finally {
            dao.executeUpdate("DELETE FROM cs_questions WHERE question_id = 999");
        }
    }

    /**
     * @verifies keep remaining rows if index becomes unreachable during the run
     * @see AnnotationTableExportUpdate#update
     */
    @Test
    void update_shouldKeepRemainingRowsIfIndexBecomesUnreachableDuringRun() throws Exception {
        createTable(COMMENTS);
        insertRow(COMMENTS, 7, null, "A comment", "PUBLISHED");
        insertRow(COMMENTS, 8, null, "Another comment", "PUBLISHED", "PPN_SOLR_FAILS");

        AnnotationTableExportUpdate update = createUpdate(pi -> {
            if (PI.equals(pi)) {
                return Optional.of(repo.toString());
            }
            throw new IllegalStateException("Solr offline");
        });
        assertTrue(update.update(dao, null));

        assertTrue(Files.isRegularFile(exportFile(COMMENTS, 7)));
        assertEquals(1, countRows(COMMENTS));
        assertTrue(tableExists(COMMENTS));
        assertEquals(1, update.getWritten());
    }
}
