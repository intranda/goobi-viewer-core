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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.PersistentAnnotation;

/**
 * Deletes annotation files from the data repository ({@link AnnotationFileStore}) and the corresponding documents from the search index
 * ({@link AnnotationIndexWriter}). If the index cannot be updated, a reindexing of the affected pages is requested and
 * {@link #delete(PersistentAnnotation...)} returns false.
 * <p>
 * If a published annotation is deleted, the whole record is reindexed afterwards.
 * Why: when indexing a whole record, the indexer copies the text of all published annotations into SUPERUGCTERMS of the record doc. The
 * search needs that field to combine conditions across several docs of a record (e.g. title AND annotation text), so it cannot simply be
 * dropped. Writing annotation docs directly does not touch the record doc, so the text of an annotation that is no longer published would
 * still make the record findable. Newly published text needs no reindexing: the search also queries the annotation docs themselves.
 */
public class FileAndSolrAnnotationDeleter implements AnnotationDeleter {

    private static final Logger logger = LogManager.getLogger(FileAndSolrAnnotationDeleter.class);

    private final AnnotationFileStore fileStore;
    private final AnnotationIndexWriter indexWriter;
    private final ReindexTrigger reindexTrigger;

    public FileAndSolrAnnotationDeleter() {
        this(new AnnotationFileStore(), new AnnotationIndexWriter(), ReindexTrigger.DEFAULT);
    }

    public FileAndSolrAnnotationDeleter(AnnotationFileStore fileStore, AnnotationIndexWriter indexWriter, ReindexTrigger reindexTrigger) {
        this.fileStore = fileStore;
        this.indexWriter = indexWriter;
        this.reindexTrigger = reindexTrigger;
    }

    @Override
    public boolean delete(PersistentAnnotation... annotations) throws IOException {
        Map<String, List<PersistentAnnotation>> byPi = new LinkedHashMap<>();
        Set<String> pisWithPublishedDeletions = new HashSet<>();
        for (PersistentAnnotation annotation : annotations) {
            if (StringUtils.isBlank(annotation.getAnnotationId())) {
                logger.warn("Cannot delete annotation without annotationId: {}", annotation);
                continue;
            }
            if (fileStore.read(annotation.getTargetPI(), annotation.getAnnotationId())
                    .filter(StoredAnnotationStatus::isPublishedJson)
                    .isPresent()) {
                pisWithPublishedDeletions.add(annotation.getTargetPI());
            }
            fileStore.delete(annotation.getTargetPI(), annotation.getAnnotationId());
            byPi.computeIfAbsent(annotation.getTargetPI(), k -> new ArrayList<>()).add(annotation);
        }

        boolean indexUpToDate = true;
        for (Map.Entry<String, List<PersistentAnnotation>> entry : byPi.entrySet()) {
            String pi = entry.getKey();
            try {
                indexWriter.delete(pi, entry.getValue().stream().map(PersistentAnnotation::getAnnotationId).toList());
            } catch (IndexUnreachableException e) {
                logger.error("Annotations of {} deleted, but could not be removed from the index. Requesting reindexing: {}", pi, e.toString());
                entry.getValue().stream().map(PersistentAnnotation::getTargetPageOrder).distinct().forEach(page -> reindexTrigger.reindex(pi, page));
                indexUpToDate = false;
            }
            // remove the text of deleted published annotations from SUPERUGCTERMS of the record doc (see class Javadoc)
            if (pisWithPublishedDeletions.contains(pi)) {
                logger.debug("Published annotation of {} was deleted, reindexing record to update SUPERUGCTERMS", pi);
                reindexTrigger.reindex(pi, null);
            }
        }
        return indexUpToDate;
    }
}
