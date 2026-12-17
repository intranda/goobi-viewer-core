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
package io.goobi.viewer.model.archives;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;

/**
 * A drawer of a card catalog: an EAD structure node whose children are the individual cards.
 * Register ranges are computed lazily and cached on the drawer. Card pages are read from Solr
 * on demand so large drawers do not have to be materialized in memory.
 */
public class CardCatalogDrawer {

    private final String id;
    private final String iddoc;
    private final String label;
    private final int entryCount;

    private final AtomicReference<RegisterCache> registerCache = new AtomicReference<>();

    /** Guards register computation so concurrent requests for the same drawer compute it only once. */
    private final Object registerLock = new Object();

    /**
     * Computes the register ranges of a drawer.
     */
    @FunctionalInterface
    interface RegisterLoader {
        List<CardCatalogRegisterRange> load() throws PresentationException, IndexUnreachableException;
    }

    private static final class RegisterCache {

        private final int chunkSize;
        private final List<CardCatalogRegisterRange> ranges;

        private RegisterCache(int chunkSize, List<CardCatalogRegisterRange> ranges) {
            this.chunkSize = chunkSize;
            this.ranges = ranges;
        }
    }

    /**
     * @param id EAD node ID of the drawer node
     * @param iddoc Solr IDDOC of the drawer node, used to query its children
     * @param label display label of the drawer (letter group)
     * @param entryCount number of cards in this drawer
     */
    public CardCatalogDrawer(String id, String iddoc, String label, int entryCount) {
        this.id = id;
        this.iddoc = iddoc;
        this.label = label;
        this.entryCount = entryCount;
    }

    public String getId() {
        return id;
    }

    public String getIddoc() {
        return iddoc;
    }

    public String getLabel() {
        return label;
    }

    public int getEntryCount() {
        return entryCount;
    }

    public List<CardCatalogRegisterRange> getRegisterRanges(int chunkSize) {
        RegisterCache cache = registerCache.get();
        return cache != null && cache.chunkSize == chunkSize ? cache.ranges : null;
    }

    /**
     * Returns the cached register ranges for the given chunk size, computing them with the given loader if not cached yet.
     *
     * @param chunkSize number of cards per register range
     * @param loader computes the ranges on a cache miss
     * @return register ranges for the given chunk size
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @should load ranges only once for the same chunk size
     * @should reload ranges for a different chunk size
     */
    List<CardCatalogRegisterRange> getOrLoadRegisterRanges(int chunkSize, RegisterLoader loader)
            throws PresentationException, IndexUnreachableException {
        List<CardCatalogRegisterRange> ranges = getRegisterRanges(chunkSize);
        if (ranges != null) {
            return ranges;
        }
        synchronized (registerLock) {
            ranges = getRegisterRanges(chunkSize);
            if (ranges == null) {
                ranges = loader.load();
                setRegisterRanges(chunkSize, ranges);
            }
            return ranges;
        }
    }

    void setRegisterRanges(int chunkSize, List<CardCatalogRegisterRange> registerRanges) {
        this.registerCache.set(new RegisterCache(chunkSize, registerRanges));
    }
}
