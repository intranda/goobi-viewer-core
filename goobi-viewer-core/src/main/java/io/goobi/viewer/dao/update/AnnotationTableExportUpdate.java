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
package io.goobi.viewer.dao.update;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.sql.Clob;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;

import de.intranda.api.annotation.AgentType;
import de.intranda.api.annotation.wa.Agent;
import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.controller.DataFileTools;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.AnnotationGenerators;
import io.goobi.viewer.model.annotation.CrowdsourcingAnnotation;
import io.goobi.viewer.model.annotation.LegacyAnnotationIds;
import io.goobi.viewer.model.annotation.PersistentAnnotation;
import io.goobi.viewer.model.annotation.PublicationStatus;
import io.goobi.viewer.model.annotation.comments.Comment;
import io.goobi.viewer.model.annotation.serialization.AnnotationFileStore;
import io.goobi.viewer.model.cms.pages.CMSTemplateManager;
import io.goobi.viewer.model.crowdsourcing.questions.Question;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;

/**
 * Exports the rows of the legacy tables {@code annotations_crowdsourcing} and {@code annotations_comments} to WebAnnotation files in the data
 * repository of their record ({@code <datarepo>/annotations/<PI>/<ID>.json}).
 * <p>
 * The file id is a name based UUID of table and old id, so a repeated run (e.g. after an abort between writing a file and deleting its row)
 * does not create duplicates. Each row is deleted once its file exists; an empty table is dropped. Rows of records which are not in the index
 * are kept and retried at the next start. If the index cannot be reached, the export is aborted and retried at the next start.
 */
public class AnnotationTableExportUpdate implements IModelUpdate {

    private static final Logger logger = LogManager.getLogger(AnnotationTableExportUpdate.class);

    static final String TABLE_CROWDSOURCING = LegacyAnnotationIds.TABLE_CROWDSOURCING;
    static final String TABLE_COMMENTS = LegacyAnnotationIds.TABLE_COMMENTS;

    private static final String COLUMNS = "annotation_id, date_created, date_modified, motivation, creator_id, generator_id, body, target, target_pi,"
            + " target_page, access_condition, publication_status";
    private static final String DELETED_QUESTION_NAME = "Deleted campaign question ";
    /** Rows read per query; rows are read with keyset paging so large tables are never loaded at once */
    static final int DEFAULT_PAGE_SIZE = 500;

    private final Function<String, Optional<String>> repositoryLookup;
    /** null: created at the start of a run from the repository lookup and the configured annotation folder */
    private final AnnotationFileStore fileStore;
    /** null: created at the start of a run */
    private final AnnotationConverter converter;

    private int pageSize = DEFAULT_PAGE_SIZE;

    private int written;
    private int skipped;
    private int failed;
    /** true once a file was written, a row deleted or a table dropped in the current run */
    private boolean changed;

    /**
     * Thrown if the data repository of a record cannot be determined because the index is not available.
     */
    private static class IndexLookupException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        IndexLookupException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Creates an update which looks up the data repository of each record in the index.
     */
    public AnnotationTableExportUpdate() {
        this.repositoryLookup = AnnotationTableExportUpdate::findDataRepository;
        this.fileStore = null;
        this.converter = null;
    }

    /**
     * @param repositoryLookup maps a record identifier to its {@code DATAREPOSITORY} value (possibly empty), or to {@link Optional#empty()} if
     *            the record is not in the index; throws an {@link IllegalStateException} if the index is not available
     * @param fileStore store to write the annotation files to
     * @param converter converter from legacy rows to WebAnnotations
     */
    AnnotationTableExportUpdate(Function<String, Optional<String>> repositoryLookup, AnnotationFileStore fileStore, AnnotationConverter converter) {
        this.repositoryLookup = Objects.requireNonNull(repositoryLookup);
        this.fileStore = Objects.requireNonNull(fileStore);
        this.converter = Objects.requireNonNull(converter);
    }

    /**
     * @param pi record identifier
     * @return {@code DATAREPOSITORY} of the record (empty string if not set), or empty if the record is not in the index
     * @throws IllegalStateException if the index cannot be queried
     */
    private static Optional<String> findDataRepository(String pi) {
        try {
            SolrDocument doc = IndexAccess.unrestricted(UnrestrictedUse.INDEX_MAINTENANCE)
                    .getFirstDoc("+" + SolrConstants.PI + ":\"" + SolrTools.escapeSpecialCharacters(pi) + "\"",
                            List.of(SolrConstants.DATAREPOSITORY));
            if (doc == null) {
                return Optional.empty();
            }
            return Optional.of(Optional.ofNullable(SolrTools.getSingleFieldStringValue(doc, SolrConstants.DATAREPOSITORY)).orElse(""));
        } catch (PresentationException | IndexUnreachableException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * @should export comments and campaign annotations
     * @should not create duplicates when run twice
     * @should skip records missing from index
     * @should export missing question with deleted question generator
     * @should count unreadable body as failed
     * @should do nothing if tables missing
     * @should abort if index unreachable
     * @should not propagate runtime exceptions and continue with the next table
     * @should export all rows across several pages
     * @should count write failure as failed
     * @should export question without campaign with deleted question generator
     * @should keep remaining rows if index becomes unreachable during the run
     * @return true if annotation files were written, rows deleted or a table dropped
     */
    @Override
    public boolean update(IDAO dao, CMSTemplateManager templateManager) throws DAOException, SQLException {
        written = 0;
        skipped = 0;
        failed = 0;
        changed = false;
        List<String> tables = new ArrayList<>();
        for (String table : List.of(TABLE_CROWDSOURCING, TABLE_COMMENTS)) {
            if (tableExists(dao, table)) {
                tables.add(table);
            }
        }
        if (tables.isEmpty()) {
            return false;
        }

        logger.info("Annotation export started");
        Map<String, Optional<String>> repositories = new HashMap<>();
        Function<String, Optional<String>> lookup = pi -> {
            try {
                return repositories.computeIfAbsent(pi, repositoryLookup);
            } catch (IllegalStateException e) {
                // findDataRepository wraps the checked exceptions of the index in IllegalStateException
                throw new IndexLookupException("Cannot look up data repository of " + pi + ": " + e.getMessage(), e);
            }
        };
        // Nothing may escape into the DatabaseUpdater: an exception there would prevent the viewer start at every start
        try {
            AnnotationFileStore store = this.fileStore != null ? this.fileStore
                    : new AnnotationFileStore(pi -> DataFileTools.getDataFolder(pi,
                            DataManager.getInstance().getConfiguration().getAnnotationFolder(), lookup.apply(pi).orElse(null)));
            AnnotationConverter conv = this.converter != null ? this.converter : new AnnotationConverter();
            for (String table : tables) {
                try {
                    exportTable(dao, table, lookup, store, conv);
                } catch (IndexLookupException e) {
                    throw e;
                } catch (DAOException | SQLException | RuntimeException e) {
                    logger.error("Annotation export of table {} aborted, the remaining rows are kept and exported at the next start: {}", table,
                            e.toString(), e);
                }
            }
        } catch (IndexLookupException e) {
            logger.error("Annotation export aborted, it will be repeated at the next start: {}", e.getMessage());
        } catch (RuntimeException e) {
            logger.error("Annotation export aborted, it will be repeated at the next start: {}", e.toString(), e);
        } finally {
            logger.info("Annotation export finished: {} written, {} skipped, {} failed", written, skipped, failed);
        }
        return changed;
    }

    /**
     * H2 stores unquoted table names in upper case, MySQL/MariaDB as created.
     */
    private static boolean tableExists(IDAO dao, String table) throws DAOException, SQLException {
        return dao.tableExists(table) || dao.tableExists(table.toUpperCase(Locale.ROOT));
    }

    /**
     * Exports all rows of the table page by page (keyset paging on annotation_id; rows which are kept do not shift later pages) and drops the
     * table if it is empty afterwards.
     *
     * @throws IndexLookupException if the index is not available
     */
    private void exportTable(IDAO dao, String table, Function<String, Optional<String>> lookup, AnnotationFileStore store,
            AnnotationConverter conv) throws DAOException, SQLException {
        long lastId = Long.MIN_VALUE;
        while (true) {
            List<?> rows = dao.getNativeQueryResults(
                    "SELECT " + COLUMNS + " FROM " + table + " WHERE annotation_id > " + lastId + " ORDER BY annotation_id LIMIT " + pageSize);
            for (Object result : rows) {
                Object[] row = (Object[]) result;
                // annotation_id is the primary key and never null
                long id = toLong(row[0]);
                lastId = id;
                exportRow(dao, table, id, row, lookup, store, conv);
            }
            if (rows.size() < pageSize) {
                break;
            }
        }

        long remaining = toLong(dao.getNativeQueryResults("SELECT COUNT(*) FROM " + table).get(0));
        if (remaining == 0) {
            dao.executeUpdate("DROP TABLE " + table);
            if (tableExists(dao, table)) {
                logger.error("Table {} is empty but could not be removed", table);
            } else {
                logger.info("Table {} is empty and has been removed", table);
                changed = true;
            }
        } else {
            logger.warn("{} rows remain in table {} (records not in the index or rows which could not be exported, see above). The table is kept and"
                    + " the export of these rows is repeated at every start.", remaining, table);
        }
    }

    /**
     * @throws IndexLookupException if the index is not available
     */
    private void exportRow(IDAO dao, String table, long id, Object[] row, Function<String, Optional<String>> lookup, AnnotationFileStore store,
            AnnotationConverter conv) {
        String pi = toText(row[8]);
        if (StringUtils.isBlank(pi)) {
            failed++;
            logger.error("Annotation {} ({}) could not be exported: no record identifier", id, table);
            return;
        }
        // throws IndexLookupException and aborts the run if the index is not available
        if (lookup.apply(pi).isEmpty()) {
            skipped++;
            logger.warn("Annotation {} ({}) not exported: record {} is not in the index", id, table, pi);
            return;
        }
        String annotationId = LegacyAnnotationIds.toAnnotationId(table, id);
        try {
            if (Files.exists(store.getFile(pi, annotationId))) {
                // exported by an earlier run which was aborted before the row was deleted
                if (deleteRow(dao, table, id)) {
                    skipped++;
                    changed = true;
                } else {
                    failed++;
                    logger.warn("Annotation {} ({}) of record {}: file {} exists, but the row could not be deleted", id, table, pi, annotationId);
                }
                return;
            }
            PersistentAnnotation anno = toAnnotation(table, row, annotationId);
            Agent deletedQuestionGenerator = null;
            if (anno instanceof CrowdsourcingAnnotation && anno.getGeneratorId() != null && !hasCampaign(dao.getQuestion(anno.getGeneratorId()))) {
                logger.warn("Annotation {} ({}) of record {}: campaign question {} does not exist any more, exporting it with generator {}", id,
                        table, pi, anno.getGeneratorId(), AnnotationGenerators.DELETED_CAMPAIGN_QUESTION);
                deletedQuestionGenerator =
                        new Agent(AnnotationGenerators.DELETED_CAMPAIGN_QUESTION, AgentType.SOFTWARE, DELETED_QUESTION_NAME + anno.getGeneratorId());
                anno.setGeneratorId(null);
            }
            WebAnnotation webAnnotation = conv.getAsWebAnnotationStrict(anno);
            if (deletedQuestionGenerator != null) {
                webAnnotation.setGenerator(deletedQuestionGenerator);
            }
            webAnnotation.setLegacyId(String.valueOf(id));
            store.write(pi, annotationId, conv.getMapper().writeValueAsString(webAnnotation));
            changed = true;
            if (deleteRow(dao, table, id)) {
                written++;
            } else {
                // the file exists, so the next start deletes the row
                failed++;
                logger.warn("Annotation {} ({}) of record {} was written to file {}, but the row could not be deleted", id, table, pi,
                        annotationId);
            }
        } catch (IOException | DAOException | RuntimeException e) {
            failed++;
            logger.error("Annotation {} ({}) of record {} could not be exported: {}", id, table, pi, e.toString());
        }
    }

    private static boolean hasCampaign(Question question) {
        return question != null && question.getOwner() != null && question.getOwner().getId() != null;
    }

    /**
     * @return true if the row was deleted ({@link IDAO#executeUpdate(String)} returns 0 on errors)
     */
    private static boolean deleteRow(IDAO dao, String table, long id) throws DAOException {
        return dao.executeUpdate("DELETE FROM " + table + " WHERE annotation_id = " + id) == 1;
    }

    /**
     * @param row columns in the order of {@link #COLUMNS}
     */
    private static PersistentAnnotation toAnnotation(String table, Object[] row, String annotationId) {
        PersistentAnnotation anno = TABLE_COMMENTS.equals(table) ? new Comment() : new CrowdsourcingAnnotation();
        anno.setAnnotationId(annotationId);
        LocalDateTime created = toDateTime(row[1]);
        if (created != null) {
            anno.setDateCreated(created);
        }
        anno.setDateModified(toDateTime(row[2]));
        anno.setMotivation(toText(row[3]));
        anno.setCreatorId(toLong(row[4]));
        anno.setGeneratorId(toLong(row[5]));
        anno.setBody(toText(row[6]));
        anno.setTarget(toText(row[7]));
        anno.setTargetPI(toText(row[8]));
        Long page = toLong(row[9]);
        anno.setTargetPageOrder(page != null ? page.intValue() : null);
        anno.setAccessCondition(toText(row[10]));
        String status = toText(row[11]);
        anno.setPublicationStatus(StringUtils.isNotBlank(status) ? PublicationStatus.valueOf(status.trim()) : null);
        return anno;
    }

    private static Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigInteger bigInteger) {
            return bigInteger.longValueExact();
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.valueOf(value.toString().trim());
    }

    private static LocalDateTime toDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime;
        }
        if (value instanceof java.util.Date date) {
            return new Timestamp(date.getTime()).toLocalDateTime();
        }
        throw new IllegalArgumentException("Unsupported date value: " + value.getClass());
    }

    private static String toText(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Clob clob) {
            try {
                return clob.getSubString(1, (int) clob.length());
            } catch (SQLException e) {
                throw new IllegalArgumentException("Cannot read text value: " + e.getMessage(), e);
            }
        }
        return value.toString();
    }

    /**
     * @param pageSize number of rows read per query
     */
    void setPageSize(int pageSize) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize must be positive: " + pageSize);
        }
        this.pageSize = pageSize;
    }

    int getWritten() {
        return written;
    }

    int getSkipped() {
        return skipped;
    }

    int getFailed() {
        return failed;
    }
}
