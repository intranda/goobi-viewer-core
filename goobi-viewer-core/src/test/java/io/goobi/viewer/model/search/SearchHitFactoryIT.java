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
package io.goobi.viewer.model.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataWrapper;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.StructElementStub;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class SearchHitFactoryIT extends AbstractSolrEnabledTest {

    /**
     * @verifies find with umlaut
     */
    @Test
    void createSearchHit_shouldFindWithUmlaut() throws PresentationException, IndexUnreachableException, DAOException {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, Long.toString(1l));
        doc.setField("MD_FOO", "Norden");
        doc.setField("MD_BAR", "Nørre");
        Map<String, Set<String>> searchTerms = Collections.singletonMap(SolrConstants.DEFAULT, Collections.singleton("Nörde~1"));
        SearchHit hit = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN).createSearchHit(doc, null, null, null);
        assertEquals(1, hit.getFoundMetadata().size());
    }

    /**
     * @verifies find umlaute
     */
    @Test
    void createSearchHit_shouldFindUmlaute() throws PresentationException, IndexUnreachableException, DAOException {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, Long.toString(1l));
        doc.setField("MD_FOO", "Nörden");
        doc.setField("MD_BAR", "Nørre");
        Map<String, Set<String>> searchTerms = Collections.singletonMap(SolrConstants.DEFAULT, Collections.singleton("Norde~1"));
        SearchHit hit = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN).createSearchHit(doc, null, null, null);
        assertEquals(1, hit.getFoundMetadata().size());
    }

    /**
     * @verifies add metadata fields that match search terms
     */
    /**
     * @see SearchHitFactory#createSearchHit(SolrDocument, SolrDocument, String, HitType)
     * @verifies produce the same citation as a separate factory per hit
     */
    @Test
    void createSearchHit_shouldProduceTheSameCitationAsASeparateFactoryPerHit() throws Exception {
        SolrDocumentList docs = DataManager.getInstance().getSearchIndex().search("+" + SolrConstants.ISWORK + ":true", 5, null, null);
        Assertions.assertTrue(docs.size() > 1);
        SearchHitFactory sharedFactory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH);
        for (SolrDocument doc : docs) {
            String shared = sharedFactory.createSearchHit(new SolrDocument(new HashMap<>(doc)), null, null, null).getBrowseElement().getCitationStringPlain();
            String separate = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).createSearchHit(new SolrDocument(new HashMap<>(doc)), null, null, null)
                    .getBrowseElement()
                    .getCitationStringPlain();
            assertEquals(separate, shared);
        }
    }

    /**
     * @see SearchHitFactory#preloadShapeMetadata(java.util.Collection)
     * @verifies avoid per hit shape queries
     */
    @Test
    void preloadShapeMetadata_shouldAvoidPerHitShapeQueries() throws Exception {
        SolrDocumentList docs = DataManager.getInstance().getSearchIndex().search("+" + SolrConstants.ISWORK + ":true", 5, null, null);
        Assertions.assertFalse(docs.isEmpty());
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).preloadShapeMetadata(docs);
        Mockito.clearInvocations(spy);
        for (SolrDocument doc : docs) {
            factory.createSearchHit(doc, null, null, null);
        }

        // Parent documents of volume hits are not preloaded, so only the hits' own IDDOCs are checked
        for (SolrDocument doc : docs) {
            Mockito.verify(spy, Mockito.never())
                    .search(Mockito.contains(SolrConstants.IDDOC_OWNER + ":\"" + doc.getFieldValue(SolrConstants.IDDOC) + "\""), Mockito.anyInt(),
                            Mockito.any(), Mockito.any(), Mockito.any());
        }
    }

    /**
     * @see SearchHitFactory#preloadShapeMetadata(java.util.Collection)
     * @verifies fall back to per hit shape queries if preloading fails
     */
    @Test
    void preloadShapeMetadata_shouldFallBackToPerHitShapeQueriesIfPreloadingFails() throws Exception {
        SolrDocumentList docs = DataManager.getInstance().getSearchIndex().search("+" + SolrConstants.ISWORK + ":true", 3, null, null);
        Assertions.assertFalse(docs.isEmpty());
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        Mockito.doThrow(new PresentationException("too many clauses"))
                .when(spy)
                .search(Mockito.contains(SolrConstants.IDDOC_OWNER + ":("), Mockito.anyInt(), Mockito.any(), Mockito.any(), Mockito.any());
        DataManager.getInstance().injectSearchIndex(spy);

        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).preloadShapeMetadata(docs);
        for (SolrDocument doc : docs) {
            Assertions.assertNotNull(factory.createSearchHit(doc, null, null, null));
        }

        for (SolrDocument doc : docs) {
            Mockito.verify(spy, Mockito.atLeastOnce())
                    .search(Mockito.contains(SolrConstants.IDDOC_OWNER + ":\"" + doc.getFieldValue(SolrConstants.IDDOC) + "\""), Mockito.anyInt(),
                            Mockito.any(), Mockito.any(), Mockito.any());
        }
    }

    /**
     * @see SearchHitFactory#preloadAnchorDocs(java.util.Collection)
     * @verifies avoid per hit anchor queries
     */
    @Test
    void preloadAnchorDocs_shouldAvoidPerHitAnchorQueries() throws Exception {
        SolrDocumentList docs = DataManager.getInstance()
                .getSearchIndex()
                .search("+" + SolrConstants.ISWORK + ":true +" + SolrConstants.PI_PARENT + ":*", 5, null, null);
        Assertions.assertFalse(docs.isEmpty(), "test index must contain volumes");
        // Reference: anchor stubs as built with one anchor query per hit
        List<String> expectedStubs = new ArrayList<>();
        SearchHitFactory perHitFactory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH);
        for (SolrDocument doc : docs) {
            expectedStubs.add(describeStubs(perHitFactory.createSearchHit(new SolrDocument(new HashMap<>(doc)), null, null, null)));
        }
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).preloadAnchorDocs(docs);
        Mockito.clearInvocations(spy);
        List<String> stubs = new ArrayList<>();
        for (SolrDocument doc : docs) {
            stubs.add(describeStubs(factory.createSearchHit(doc, null, null, null)));
        }

        Assertions.assertEquals(expectedStubs, stubs);
        for (SolrDocument doc : docs) {
            Mockito.verify(spy, Mockito.never())
                    .getFirstDoc(Mockito.contains(SolrConstants.PI + ":\"" + doc.getFieldValue(SolrConstants.PI_PARENT) + "\""), Mockito.any(),
                            Mockito.any(), Mockito.any());
        }
    }

    /**
     * @see SearchHitFactory#preloadAnchorDocs(java.util.Collection)
     * @verifies fall back to per hit anchor queries if preloading fails
     */
    @Test
    void preloadAnchorDocs_shouldFallBackToPerHitAnchorQueriesIfPreloadingFails() throws Exception {
        SolrDocumentList docs = DataManager.getInstance()
                .getSearchIndex()
                .search("+" + SolrConstants.ISWORK + ":true +" + SolrConstants.PI_PARENT + ":*", 3, null, null);
        Assertions.assertFalse(docs.isEmpty(), "test index must contain volumes");
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        Mockito.doThrow(new PresentationException("too many clauses"))
                .when(spy)
                .search(Mockito.startsWith(SolrConstants.PI + ":("), Mockito.anyInt(), Mockito.any(), Mockito.any(), Mockito.any());
        DataManager.getInstance().injectSearchIndex(spy);

        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).preloadAnchorDocs(docs);
        for (SolrDocument doc : docs) {
            SearchHit hit = factory.createSearchHit(doc, null, null, null);
            Assertions.assertFalse(hit.getBrowseElement().getStructElements().isEmpty(), "anchor stub expected");
        }

        for (SolrDocument doc : docs) {
            Mockito.verify(spy, Mockito.atLeastOnce())
                    .getFirstDoc(Mockito.contains(SolrConstants.PI + ":\"" + doc.getFieldValue(SolrConstants.PI_PARENT) + "\""), Mockito.any(),
                            Mockito.any(), Mockito.any());
        }
    }

    /**
     * @see SearchHitFactory#loadDocsByPi(java.util.Collection)
     * @verifies map documents to their PI
     */
    @Test
    void loadDocsByPi_shouldMapDocumentsToTheirPI() throws Exception {
        Map<String, SolrDocument> result = SearchHitFactory.loadDocsByPi(List.of(PI_KLEIUNIV, "notfound\"pi"));
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(PI_KLEIUNIV, result.get(PI_KLEIUNIV).getFieldValue(SolrConstants.PI));
        // All fields are returned, as with the single anchor lookup
        Assertions.assertEquals(DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":\"" + PI_KLEIUNIV + "\"", null).size(),
                result.get(PI_KLEIUNIV).size());
    }

    /**
     * @see SearchHitFactory#loadDocsByPi(java.util.Collection)
     * @verifies return empty map for empty input
     */
    @Test
    void loadDocsByPi_shouldReturnEmptyMapForEmptyInput() throws Exception {
        Assertions.assertTrue(SearchHitFactory.loadDocsByPi(List.of()).isEmpty());
    }

    /**
     * @see SearchHitFactory#loadDocsByPi(java.util.Collection)
     * @verifies omit records the request may not list
     */
    @Test
    void loadDocsByPi_shouldOmitRecordsTheRequestMayNotList() throws Exception {
        // Without a request the anonymous access condition applies
        Map<String, SolrDocument> result =
                SearchHitFactory.loadDocsByPi(List.of(IndexTestRecords.OPEN, IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER));
        Assertions.assertEquals(Set.of(IndexTestRecords.OPEN), result.keySet());
    }

    /**
     * @see SearchHitFactory#getIndexAccess()
     * @verifies return filtered index access if none is set
     */
    @Test
    void getIndexAccess_shouldReturnFilteredIndexAccessIfNoneIsSet() {
        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH);
        Assertions.assertEquals(IndexAccess.filtered().accessFilterQuery(), factory.getIndexAccess().accessFilterQuery());
    }

    /**
     * @see SearchHitFactory#setIndexAccess(IndexAccess)
     * @verifies use given index access for anchor lookups
     */
    @Test
    void setIndexAccess_shouldUseGivenIndexAccessForAnchorLookups() throws Exception {
        SolrDocument volume = new SolrDocument();
        volume.setField(SolrConstants.PI_PARENT, PI_KLEIUNIV);
        IndexAccess index = Mockito.mock(IndexAccess.class);
        Mockito.when(index.search(Mockito.anyString(), Mockito.anyInt(), Mockito.any(), Mockito.any())).thenReturn(new SolrDocumentList());

        new SearchHitFactory(null, null, null, 0, null, Locale.ENGLISH).setIndexAccess(index).preloadAnchorDocs(List.of(volume));

        Mockito.verify(index).search(Mockito.contains(PI_KLEIUNIV), Mockito.eq(IndexAccess.MAX_HITS), Mockito.isNull(), Mockito.isNull());
    }

    /**
     * @see SearchHitFactory#loadDocsByPi(IndexAccess, java.util.Collection)
     * @verifies query through given index access
     */
    @Test
    void loadDocsByPi_shouldQueryThroughGivenIndexAccess() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.PI, PI_KLEIUNIV);
        SolrDocumentList docs = new SolrDocumentList();
        docs.add(doc);
        IndexAccess index = Mockito.mock(IndexAccess.class);
        Mockito.when(index.search(Mockito.anyString(), Mockito.anyInt(), Mockito.any(), Mockito.any())).thenReturn(docs);

        Map<String, SolrDocument> result = SearchHitFactory.loadDocsByPi(index, List.of(PI_KLEIUNIV));

        Assertions.assertSame(doc, result.get(PI_KLEIUNIV));
        Mockito.verify(index).search(Mockito.contains(PI_KLEIUNIV), Mockito.eq(IndexAccess.MAX_HITS), Mockito.isNull(), Mockito.isNull());
    }

    private static String describeStubs(SearchHit hit) {
        StringBuilder sb = new StringBuilder();
        for (StructElementStub stub : hit.getBrowseElement().getStructElements()) {
            sb.append(stub.getPi()).append('|').append(stub.getLuceneId()).append('|').append(stub.getLabel()).append(';');
        }
        return sb.toString();
    }

    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldAddMetadataFieldsThatMatchSearchTerms() {
        BrowseElement be = new BrowseElement(null, 1, "label", null, Locale.ENGLISH, null, null);

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_TITLE", Collections.singletonList("FROM FOO TO BAR"));
        se.getMetadataFields().put("MD_YEARPUBLISH", Collections.singletonList("ca. 1984"));
        Assertions.assertEquals(2, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));
        searchTerms.put("MD_YEARPUBLISH", new HashSet<>(Arrays.asList(new String[] { "1984" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());

        Assertions.assertEquals(2, result.size());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertNotNull(be.getMetadataList("MD_TITLE"));
        List<Metadata> mdList1 = be.getMetadataList("MD_TITLE");
        Assertions.assertFalse(mdList1.get(0).getValues().isEmpty());
        Assertions.assertEquals("FROM <mark class=\"search-list--highlight\">FOO</mark> TO <mark class=\"search-list--highlight\">BAR</mark>",
                mdList1.get(0).getValues().get(0).getDisplayParamValue(0));
        Assertions.assertNotNull(be.getMetadataList("MD_YEARPUBLISH"));

        List<Metadata> mdList2 = be.getMetadataList("MD_YEARPUBLISH");
        Assertions.assertFalse(mdList2.get(0).getValues().isEmpty());
        Assertions.assertEquals("ca. <mark class=\"search-list--highlight\">1984</mark>", mdList2.get(0).getValues().get(0).getDisplayParamValue(0));
    }

    /**
     * @verifies not add duplicates from default terms
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldNotAddDuplicatesFromDefaultTerms() {
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));
        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);

        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_TITLE", Collections.singletonList("FROM FOO TO BAR")); // same value as the main label
        Assertions.assertEquals(1, se.getMetadataFields().size());

        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());

        Assertions.assertTrue(result.isEmpty());
        Assertions.assertTrue(be.getMetadataList("MD_TITLE").isEmpty());

    }

    /**
     * @verifies not add duplicates from explicit terms
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldNotAddDuplicatesFromExplicitTerms() {
        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_TITLE", Collections.singletonList("FROM FOO TO BAR")); // same value as the main label
        Assertions.assertEquals(1, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put("MD_TITLE", new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertEquals(1, be.getMetadataList("MD_TITLE").size());
    }

    /**
     * @verifies not add the same field twice from default and explicit terms
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldNotAddTheSameFieldTwiceFromDefaultAndExplicitTerms() {
        BrowseElement be = new BrowseElement(null, 1, "label", null, Locale.ENGLISH, null, null);

        StructElement se = new StructElement();
        // Value matches "foo" and "bar" so the DEFAULT branch and the explicit MD_ABSTRACT branch produce
        // different highlighted strings, which would slip past the value-based duplicate guard
        se.getMetadataFields().put("MD_ABSTRACT", Collections.singletonList("foo bar baz"));
        Assertions.assertEquals(1, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));
        searchTerms.put("MD_ABSTRACT", new HashSet<>(Arrays.asList(new String[] { "foo" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(1, be.getMetadataList("MD_ABSTRACT").size());
    }

    /**
     * @verifies not add ignored fields
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldNotAddIgnoredFields() {
        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_IGNOREME", Collections.singletonList("foo ignores bar"));
        Assertions.assertEquals(1, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        factory.getAdditionalMetadataIgnoreFields().add("MD_IGNOREME");
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertEquals(0, be.getMetadataList("MD_IGNOREME").size());
    }

    /**
     * @verifies translate configured field values correctly
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldTranslateConfiguredFieldValuesCorrectly() {
        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put(SolrConstants.DC, Collections.singletonList("admin"));
        Assertions.assertEquals(1, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo", "bar" })));
        searchTerms.put(SolrConstants.DC, new HashSet<>(Arrays.asList(new String[] { "admin" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        factory.getAdditionalMetadataTranslateFields().add(SolrConstants.DC);
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertEquals(1, be.getMetadataList(SolrConstants.DC).size());
    }

    /**
     * @verifies write one line fields into a single string
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldWriteOneLineFieldsIntoASingleString() {
        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_COUNT_EN", Arrays.asList(new String[] { "one", "two", "three" }));
        se.getMetadataFields().put("MD_COUNT_JP", Arrays.asList(new String[] { "ichi", "ni", "san" }));
        Assertions.assertEquals(2, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "ichi", "ni" })));
        searchTerms.put("MD_COUNT_EN", new HashSet<>(Arrays.asList(new String[] { "one", "three" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        factory.getAdditionalMetadataOneLineFields().addAll(Arrays.asList("MD_COUNT_EN", "MD_COUNT_JP"));
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        // Via explicit term field
        Assertions.assertEquals(1, be.getMetadataList("MD_COUNT_EN").size());
        Assertions.assertEquals(
                "<mark class=\"search-list--highlight\">one</mark>, <mark class=\"search-list--highlight\">three</mark>",
                be.getMetadataList("MD_COUNT_EN").get(0).getValues().get(0).getDisplayParamValue(0));

        // Via DEFAULT
        Assertions.assertEquals(1, be.getMetadataList("MD_COUNT_JP").size());
        Assertions.assertEquals("<mark class=\"search-list--highlight\">ichi</mark>, <mark class=\"search-list--highlight\">ni</mark>",
                be.getMetadataList("MD_COUNT_JP").get(0).getValues().get(0).getDisplayParamValue(0));
    }

    /**
     * @verifies truncate snippet fields correctly
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldTruncateSnippetFieldsCorrectly() {
        int maxLength = 50;
        DataManager.getInstance().getConfiguration().overrideValue("search.fulltextFragmentLength", maxLength);

        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_DESCRIPTION", Collections.singletonList(StringConstants.LOREM_IPSUM));
        se.getMetadataFields().put("MD_SOMETEXT", Collections.singletonList(StringConstants.LOREM_IPSUM.replace("labore", "foo")));
        Assertions.assertEquals(2, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, Collections.singleton("labore"));
        searchTerms.put("MD_SOMETEXT", Collections.singleton("ipsum"));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        factory.getAdditionalMetadataSnippetFields().addAll(Arrays.asList("MD_DESCRIPTION", "MD_SOMETEXT"));
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        // Via DEFAULT
        Assertions.assertEquals(1, be.getMetadataList("MD_DESCRIPTION").size());
        Assertions.assertTrue(be.getMetadataList("MD_DESCRIPTION").get(0).getValues().get(0).getDisplayParamValue(0).length() <= maxLength + 56);
        // Truncated snippet is randomized, so cannot test the exact value
        Assertions.assertTrue(be.getMetadataList("MD_DESCRIPTION")
                .get(0)
                .getValues()
                .get(0)
                .getDisplayParamValue(0)
                .contains("ut <mark class=\"search-list--highlight\">labore</mark> et"));

        // Via explicit term field
        Assertions.assertEquals(1, be.getMetadataList("MD_SOMETEXT").size());
        Assertions.assertTrue(be.getMetadataList("MD_SOMETEXT").get(0).getValues().get(0).getDisplayParamValue(0).length() <= maxLength + 56);
        // Truncated snippet is randomized, so cannot test the exact value
        Assertions.assertTrue(be.getMetadataList("MD_SOMETEXT")
                .get(0)
                .getValues()
                .get(0)
                .getDisplayParamValue(0)
                .contains("<mark class=\"search-list--highlight\">ipsum</mark> dolor"));
    }

    /**
     * @verifies not add highlighting to nohighlight fields
     */
    @Test
    void findAdditionalMetadataFieldsContainingSearchTerms_shouldNotAddHighlightingToNohighlightFields() {
        BrowseElement be = new BrowseElement(null, 1, "FROM FOO TO BAR", null, Locale.ENGLISH, null, null);
        be.getMetadataList().add(new Metadata("", "MD_TITLE", "", "FROM FOO TO BAR"));

        StructElement se = new StructElement();
        se.getMetadataFields().put("MD_IDENTIFIER", Collections.singletonList("id10T"));
        Assertions.assertEquals(1, se.getMetadataFields().size());

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "id10T", })));
        searchTerms.put("MD_IDENTIFIER", new HashSet<>(Arrays.asList(new String[] { "id10T" })));

        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);
        factory.getAdditionalMetadataNoHighlightFields().add("MD_IDENTIFIER");
        List<MetadataWrapper> result =
                factory.findAdditionalMetadataFieldsContainingSearchTerms(se.getMetadataFields(), searchTerms, be.getMetadataFieldNames(),
                        String.valueOf(se.getLuceneId()), be.getLabel());
        if (!result.isEmpty()) {
            for (MetadataWrapper mw : result) {
                be.getMetadataList().add(mw.getMetadata());
            }
        }

        Assertions.assertEquals(1, be.getMetadataList("MD_IDENTIFIER").size());
        Assertions.assertEquals("id10T", be.getMetadataList("MD_IDENTIFIER").get(0).getValues().get(0).getDisplayParamValue(0));
    }
}
