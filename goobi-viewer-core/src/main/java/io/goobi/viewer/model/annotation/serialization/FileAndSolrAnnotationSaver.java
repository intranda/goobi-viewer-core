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
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;

import de.intranda.api.annotation.wa.WebAnnotation;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.annotation.AnnotationConverter;
import io.goobi.viewer.model.annotation.PersistentAnnotation;

/**
 * Saves annotations as WebAnnotation JSON files in the data repository ({@link AnnotationFileStore}) and writes them to the search index
 * ({@link AnnotationIndexWriter}). The file is the primary storage: if the index cannot be updated, a reindexing of the affected pages is
 * requested and {@link #save(PersistentAnnotation...)} returns false. Annotations of records that are not indexed are not saved at all. If a
 * published annotation is saved with another status, the whole record is
 * reindexed (see {@link #save(PersistentAnnotation...)}).
 */
public class FileAndSolrAnnotationSaver implements AnnotationSaver {

    private static final Logger logger = LogManager.getLogger(FileAndSolrAnnotationSaver.class);

    private final AnnotationFileStore fileStore;
    private final AnnotationIndexWriter indexWriter;
    private final AnnotationConverter converter;
    private final ReindexTrigger reindexTrigger;

    public FileAndSolrAnnotationSaver() {
        this(new AnnotationFileStore(), new AnnotationIndexWriter(), new AnnotationConverter(), ReindexTrigger.DEFAULT);
    }

    public FileAndSolrAnnotationSaver(AnnotationFileStore fileStore, AnnotationIndexWriter indexWriter, AnnotationConverter converter,
            ReindexTrigger reindexTrigger) {
        this.fileStore = fileStore;
        this.indexWriter = indexWriter;
        this.converter = converter;
        this.reindexTrigger = reindexTrigger;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * If a stored annotation was published and is saved with another status, the whole record is reindexed afterwards.
     * Why: when indexing a whole record, the indexer copies the text of all published annotations into SUPERUGCTERMS of the record doc. The
     * search needs that field to combine conditions across several docs of a record (e.g. title AND annotation text), so it cannot simply be
     * dropped. Writing annotation docs directly does not touch the record doc, so the text of an annotation that is no longer published would
     * still make the record findable. Newly published text needs no reindexing: the search also queries the annotation docs themselves.
     *
     * @throws AnnotationConflictException if any of the annotations was changed in the file store since it was loaded; nothing is saved then
     * @throws AnnotationRecordNotIndexedException if the record of any of the annotations is not indexed; nothing is saved then
     */
    @Override
    public boolean save(PersistentAnnotation... annotations) throws IOException {
        LocalDateTime now = DateTools.now().truncatedTo(ChronoUnit.SECONDS);

        // 1. identity and creation date
        for (PersistentAnnotation annotation : annotations) {
            if (StringUtils.isBlank(annotation.getAnnotationId())) {
                annotation.setAnnotationId(UUID.randomUUID().toString());
            }
            if (annotation.getDateCreated() == null) {
                annotation.setDateCreated(now);
            }
        }

        // 2. check all annotations for conflicts before writing anything
        // identity based: equals() of PersistentAnnotation compares content
        Set<PersistentAnnotation> existing = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<PersistentAnnotation> storedAsPublished = Collections.newSetFromMap(new IdentityHashMap<>());
        List<String> conflicts = new ArrayList<>();
        for (PersistentAnnotation annotation : annotations) {
            Optional<String> file = fileStore.read(annotation.getTargetPI(), annotation.getAnnotationId());
            if (file.isPresent()) {
                existing.add(annotation);
                if (StoredAnnotationStatus.isPublishedJson(file.get())) {
                    storedAsPublished.add(annotation);
                }
                if (annotation.getLoadedVersion() != null
                        && !Objects.equals(readVersion(file.get(), annotation), truncate(annotation.getLoadedVersion()))) {
                    conflicts.add(annotation.getAnnotationId());
                }
            }
        }
        if (!conflicts.isEmpty()) {
            throw new AnnotationConflictException("Annotations have been changed since they were loaded: " + conflicts);
        }

        // 3. modification date and new version stamp (previous values are kept to undo the change if the conversion fails)
        Map<PersistentAnnotation, LocalDateTime[]> previous = new IdentityHashMap<>();
        for (PersistentAnnotation annotation : annotations) {
            previous.put(annotation, new LocalDateTime[] { annotation.getDateModified(), annotation.getLoadedVersion() });
            if (existing.contains(annotation)) {
                annotation.setDateModified(now);
            }
            annotation.setLoadedVersion(truncate(annotation.getDateModified() != null ? annotation.getDateModified() : annotation.getDateCreated()));
        }

        // 4. convert all annotations strictly (nothing is written if any part cannot be converted), then write all files
        Map<String, List<PersistentAnnotation>> byPi = new LinkedHashMap<>();
        Map<PersistentAnnotation, WebAnnotation> webAnnotations = new IdentityHashMap<>();
        try {
            for (PersistentAnnotation annotation : annotations) {
                webAnnotations.put(annotation, converter.getAsWebAnnotationStrict(annotation));
                byPi.computeIfAbsent(annotation.getTargetPI(), k -> new ArrayList<>()).add(annotation);
            }
        } catch (IOException e) {
            for (PersistentAnnotation annotation : annotations) {
                annotation.setDateModified(previous.get(annotation)[0]);
                annotation.setLoadedVersion(previous.get(annotation)[1]);
            }
            throw e;
        }
        // annotations of records that are not indexed are not saved: they could not be found in the index (e.g. when deleting a user)
        try {
            checkRecordsIndexed(annotations);
        } catch (AnnotationRecordNotIndexedException e) {
            for (PersistentAnnotation annotation : annotations) {
                annotation.setDateModified(previous.get(annotation)[0]);
                annotation.setLoadedVersion(previous.get(annotation)[1]);
            }
            throw e;
        }
        for (PersistentAnnotation annotation : annotations) {
            fileStore.write(annotation.getTargetPI(), annotation.getAnnotationId(),
                    converter.getMapper().writeValueAsString(webAnnotations.get(annotation)));
        }

        // 5. update the search index
        boolean indexUpToDate = true;
        for (Map.Entry<String, List<PersistentAnnotation>> entry : byPi.entrySet()) {
            String pi = entry.getKey();
            try {
                indexWriter.write(pi, entry.getValue().stream().map(webAnnotations::get).toList());
            } catch (PresentationException | IndexUnreachableException e) {
                logger.error("Annotations of {} saved, but could not be written to the index. Requesting reindexing: {}", pi, e.toString());
                entry.getValue().stream().map(PersistentAnnotation::getTargetPageOrder).distinct().forEach(page -> reindexTrigger.reindex(pi, page));
                indexUpToDate = false;
            }
            // 6. remove the text of annotations that are no longer published from SUPERUGCTERMS of the record doc (see method Javadoc)
            if (entry.getValue()
                    .stream()
                    .anyMatch(a -> storedAsPublished.contains(a) && !StoredAnnotationStatus.isPublished(webAnnotations.get(a).getStatus()))) {
                logger.debug("Published annotation of {} was unpublished, reindexing record to update SUPERUGCTERMS", pi);
                reindexTrigger.reindex(pi, null);
            }
        }
        return indexUpToDate;
    }

    /**
     * Checks that the records of all given annotations are indexed. If the index cannot be queried, the annotations are saved anyway: writing them
     * to the index will fail as well and request reindexing, which indexes them from the files.
     *
     * @throws AnnotationRecordNotIndexedException if a record is not indexed
     */
    private void checkRecordsIndexed(PersistentAnnotation... annotations) throws AnnotationRecordNotIndexedException {
        List<String> missing = new ArrayList<>();
        for (String pi : Arrays.stream(annotations).map(PersistentAnnotation::getTargetPI).distinct().toList()) {
            try {
                if (indexWriter.isRecordMissing(pi)) {
                    missing.add(pi);
                }
            } catch (PresentationException | IndexUnreachableException e) {
                logger.warn("Cannot check whether record {} is indexed, saving annotations anyway: {}", pi, e.toString());
            }
        }
        if (!missing.isEmpty()) {
            logger.error("Annotations not saved, the records are not indexed: {}", missing);
            throw new AnnotationRecordNotIndexedException("Records are not indexed: " + missing);
        }
    }

    /**
     * @return version stamp ({@code modified}, else {@code created}) of the stored annotation; null if it cannot be read
     */
    private LocalDateTime readVersion(String json, PersistentAnnotation annotation) {
        try {
            WebAnnotation stored = converter.getMapper().readValue(json, WebAnnotation.class);
            return stored.getModified() != null ? stored.getModified() : stored.getCreated();
        } catch (JsonProcessingException e) {
            logger.warn("Cannot read stored annotation {} of {}: {}", annotation.getAnnotationId(), annotation.getTargetPI(), e.toString());
            return null;
        }
    }

    private static LocalDateTime truncate(LocalDateTime date) {
        return date != null ? date.truncatedTo(ChronoUnit.SECONDS) : null;
    }
}
