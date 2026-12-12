package io.goobi.viewer.model.viewer.record.relatedgroups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Random;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.imaging.ThumbnailHandler;
import io.goobi.viewer.managedbeans.ImageDeliveryBean;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.model.viewer.ViewManager;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;

class RecommendationsResolverTest {

    /** Sentinel scope suffix returned by the mocked {@link SearchHelper#getScopeSuffixes(boolean, boolean, boolean)}. */
    private static final String SCOPE_SUFFIX = " -BOOL_HIDE:true";

    private IndexAccess searchIndex;
    private Configuration config;
    private DataManager dataManager;
    private ImageDeliveryBean imageDelivery;
    private ViewManager viewManager;
    private StructElement topStruct;
    private MockedStatic<SearchHelper> searchHelperStatic;
    private MockedStatic<IndexAccess> indexAccessStatic;

    @BeforeEach
    void setUp() throws Exception {
        searchIndex = mock(IndexAccess.class);
        config = mock(Configuration.class);
        dataManager = mock(DataManager.class);
        when(dataManager.getConfiguration()).thenReturn(config);

        when(config.getSidebarWidgetRecommendationsMaxResults()).thenReturn(4);
        when(config.getSidebarWidgetRecommendationsIdentifierFields()).thenReturn(List.of("IdentifierRelatedWork"));
        when(config.getSidebarWidgetRecommendationsFallbackFields()).thenReturn(List.of("MD_TOPIC"));

        ThumbnailHandler thumbs = mock(ThumbnailHandler.class);
        when(thumbs.getThumbnailUrl(any(SolrDocument.class))).thenReturn("http://example/thumb.jpg");
        imageDelivery = mock(ImageDeliveryBean.class);
        when(imageDelivery.getThumbs()).thenReturn(thumbs);

        topStruct = mock(StructElement.class);
        when(topStruct.getPi()).thenReturn("PI_CURRENT");
        viewManager = mock(ViewManager.class);
        when(viewManager.getTopStructElement()).thenReturn(topStruct);

        // The resolver appends the scope suffixes to every Solr query it builds and runs it through the filtered index access
        searchHelperStatic = mockStatic(SearchHelper.class);
        searchHelperStatic.when(() -> SearchHelper.getScopeSuffixes(false, true, true)).thenReturn(SCOPE_SUFFIX);
        indexAccessStatic = mockStatic(IndexAccess.class);
        indexAccessStatic.when(IndexAccess::filtered).thenReturn(searchIndex);
    }

    @AfterEach
    void tearDown() {
        if (searchHelperStatic != null) {
            searchHelperStatic.close();
        }
        if (indexAccessStatic != null) {
            indexAccessStatic.close();
        }
    }

    private static SolrDocument doc(String pi, String title) {
        SolrDocument d = new SolrDocument();
        d.setField(SolrConstants.PI, pi);
        d.setField(SolrConstants.TITLE, title);
        return d;
    }

    private static SolrDocument doc(String pi, String title, String docStruct, String docType, boolean anchor, String filename) {
        SolrDocument d = doc(pi, title);
        if (docStruct != null) {
            d.setField(SolrConstants.DOCSTRCT, docStruct);
        }
        if (docType != null) {
            d.setField(SolrConstants.DOCTYPE, docType);
        }
        if (anchor) {
            d.setField(SolrConstants.ISANCHOR, Boolean.TRUE);
        }
        if (filename != null) {
            d.setField(SolrConstants.FILENAME, filename);
        }
        return d;
    }

    private static SolrDocumentList docList(SolrDocument... docs) {
        SolrDocumentList list = new SolrDocumentList();
        for (SolrDocument d : docs) {
            list.add(d);
        }
        return list;
    }

    @Test
    void resolve_shouldReturnEmptyListIfViewManagerNull() throws Exception {
        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(null);
            assertTrue(result.isEmpty());
        }
    }

    @Test
    void resolve_shouldQueryTargetFieldWhenIdentifierPresent() throws Exception {
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC13373468"));
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(docList(doc("PI_A", "Work A"), doc("PI_B", "Work B")));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);

            assertEquals(2, result.size());
            assertEquals("PI_A", result.get(0).getPi());

            ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
            org.mockito.Mockito.verify(searchIndex).search(queryCaptor.capture(), anyInt(), any(), anyList());
            String query = queryCaptor.getValue();
            assertTrue(query.contains("PI:(AC13373468)"), query);
            assertTrue(query.contains("-PI:PI_CURRENT"), query);
            // Only the filtered index access returns the mocked index, which adds the access condition
            assertTrue(query.endsWith(SCOPE_SUFFIX), query);
        }
    }

    @Test
    void resolve_shouldUseFallbackFieldsWhenNoIdentifier() throws Exception {
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of());
        when(topStruct.getMetadataValues("MD_TOPIC")).thenReturn(List.of("Arbeitsmarkt"));
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(docList(doc("PI_C", "Work C")));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);

            assertEquals(1, result.size());
            ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
            org.mockito.Mockito.verify(searchIndex).search(queryCaptor.capture(), anyInt(), any(), anyList());
            assertTrue(queryCaptor.getValue().contains("MD_TOPIC:\"Arbeitsmarkt\""), queryCaptor.getValue());
            // Only the filtered index access returns the mocked index, which adds the access condition
            assertTrue(queryCaptor.getValue().endsWith(SCOPE_SUFFIX), queryCaptor.getValue());
        }
    }

    @Test
    void resolve_shouldPopulatePageTypeFieldsForCards() throws Exception {
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC1"));
        // A group record (no own images) and a plain work with an image page
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(docList(
                doc("PI_GROUP", "Series", "PeriodicalVolume", SolrConstants.DocType.GROUP.name(), false, null),
                doc("PI_WORK", "Volume", "Monograph", SolrConstants.DocType.DOCSTRCT.name(), false, "0001.tif")));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);

            assertEquals(2, result.size());
            GroupMemberDetail group = result.get(0);
            assertEquals("PeriodicalVolume", group.getDocStructType());
            assertTrue(group.isAnchorOrGroup(), "group record must be flagged anchorOrGroup");
            assertTrue(!group.isHasImages(), "group record without FILENAME must report no images");

            GroupMemberDetail work = result.get(1);
            assertTrue(!work.isAnchorOrGroup(), "plain work must not be flagged anchorOrGroup");
            assertTrue(work.isHasImages(), "work with FILENAME must report images");
        }
    }

    @Test
    void resolve_shouldFlagAudioVideoRecordAsHavingContent() throws Exception {
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC1"));
        // Top-level record docs carry no FILENAME, only the MIMETYPE copied from the representative page
        SolrDocument audio = doc("PI_AUDIO", "Recording", "Audio", SolrConstants.DocType.DOCSTRCT.name(), false, null);
        audio.setField(SolrConstants.MIMETYPE, "audio/mpeg");
        SolrDocument video = doc("PI_VIDEO", "Film", "Video", SolrConstants.DocType.DOCSTRCT.name(), false, null);
        video.setField(SolrConstants.MIMETYPE, "video/mp4");
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(docList(audio, video));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);

            assertEquals(2, result.size());
            assertTrue(result.get(0).isHasImages(), "audio record must be linked to the object view");
            assertTrue(result.get(1).isHasImages(), "video record must be linked to the object view");
        }
    }

    @Test
    void resolve_shouldFlagAnchorRecordAsAnchorOrGroup() throws Exception {
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC1"));
        when(searchIndex.search(anyString(), anyInt(), any(), anyList())).thenReturn(docList(
                doc("PI_ANCHOR", "Anchor", "MultiVolumeWork", SolrConstants.DocType.DOCSTRCT.name(), true, null)));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);

            assertEquals(1, result.size());
            assertTrue(result.get(0).isAnchorOrGroup(), "anchor record must be flagged anchorOrGroup");
        }
    }

    @Test
    void resolve_shouldCapAtMaxResults() throws Exception {
        when(config.getSidebarWidgetRecommendationsMaxResults()).thenReturn(2);
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC1"));
        when(searchIndex.search(anyString(), anyInt(), any(), anyList()))
                .thenReturn(docList(doc("PI_A", "A"), doc("PI_B", "B"), doc("PI_C", "C")));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);
            assertEquals(2, result.size());
        }
    }

    @Test
    void resolve_shouldFillFromCollectionWhenEnabled() throws Exception {
        when(config.getSidebarWidgetRecommendationsMaxResults()).thenReturn(4);
        when(topStruct.getMetadataValues("IdentifierRelatedWork")).thenReturn(List.of("AC1"));
        when(topStruct.getMetadataValues(SolrConstants.DC)).thenReturn(List.of("collectionX"));
        when(searchIndex.search(anyString(), anyInt(), any(), anyList()))
                .thenReturn(docList(doc("PI_A", "A")))
                .thenReturn(docList(doc("PI_X", "X"), doc("PI_Y", "Y"), doc("PI_Z", "Z")));

        try (MockedStatic<DataManager> dmStatic = mockStatic(DataManager.class)) {
            dmStatic.when(DataManager::getInstance).thenReturn(dataManager);
            List<GroupMemberDetail> result = new RecommendationsResolver(imageDelivery, new Random(1L)).resolve(viewManager);
            assertEquals(4, result.size());
            assertEquals("PI_A", result.get(0).getPi());

            // Every query (incl. the collection-fill query) runs through the filtered index access and carries the scope suffixes
            ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
            org.mockito.Mockito.verify(searchIndex, org.mockito.Mockito.atLeastOnce())
                    .search(queryCaptor.capture(), anyInt(), any(), anyList());
            for (String query : queryCaptor.getAllValues()) {
                assertTrue(query.endsWith(SCOPE_SUFFIX), query);
            }
            assertTrue(queryCaptor.getAllValues().stream().anyMatch(q -> q.contains(SolrConstants.DC + ":")),
                    "Expected a collection-fill query on " + SolrConstants.DC);
        }
    }
}
