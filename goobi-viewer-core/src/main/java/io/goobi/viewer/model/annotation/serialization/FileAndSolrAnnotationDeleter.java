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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.model.annotation.PersistentAnnotation;

/**
 * Deletes annotation files from the data repository ({@link AnnotationFileStore}) and the corresponding documents from the search index
 * ({@link AnnotationIndexWriter}). If the index cannot be updated, a reindexing of the affected pages is requested and
 * {@link #delete(PersistentAnnotation...)} returns false.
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
        for (PersistentAnnotation annotation : annotations) {
            if (StringUtils.isBlank(annotation.getAnnotationId())) {
                logger.warn("Cannot delete annotation without annotationId: {}", annotation);
                continue;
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
        }
        return indexUpToDate;
    }
}
