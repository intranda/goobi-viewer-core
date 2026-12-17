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
package io.goobi.viewer.model.metadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import de.intranda.digiverso.normdataimporter.NormDataImporter;
import io.goobi.viewer.AbstractSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.metadata.MetadataReplaceRule.MetadataReplaceRuleType;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;

class MetadataToolsIT extends AbstractSolrEnabledTest {

    /**
     * @verifies apply char string and regex replace rules to transform the input value
     */
    @Test
    void applyReplaceRules_shouldApplyCharStringAndRegexReplaceRulesToTransformTheInputValue() throws Exception {
        List<MetadataReplaceRule> replaceRules = new ArrayList<>(3);
        replaceRules.add(new MetadataReplaceRule('<', "", MetadataReplaceRuleType.CHAR));
        replaceRules.add(new MetadataReplaceRule(">", "s", MetadataReplaceRuleType.STRING));
        replaceRules.add(new MetadataReplaceRule("[ ]*100[ ]*", "", MetadataReplaceRuleType.REGEX));
        Assertions.assertEquals("vase", MetadataTools.applyReplaceRules(" 100 v<a>e", replaceRules, null));
    }

    /**
     * @verifies apply conditional replace rule only when PI matches the condition
     */
    @Test
    void applyReplaceRules_shouldApplyConditionalReplaceRuleOnlyWhenPIMatchesTheCondition() throws Exception {
        List<MetadataReplaceRule> replaceRules = Collections.singletonList(
                new MetadataReplaceRule("remove me", "", SolrConstants.PI_TOPSTRUCT + ":PPN517154005", MetadataReplaceRuleType.STRING));
        Assertions.assertEquals(SolrConstants.PI_TOPSTRUCT + ":PPN517154005", replaceRules.get(0).getConditions());
        // Condition match
        Assertions.assertEquals(" please", MetadataTools.applyReplaceRules("remove me please", replaceRules, "PPN517154005"));
        // No condition match
        Assertions.assertEquals("remove me please", MetadataTools.applyReplaceRules("remove me please", replaceRules, "PPN123"));
        // Ignore conditions if no PI was given
        Assertions.assertEquals(" please", MetadataTools.applyReplaceRules("remove me please", replaceRules, null));
    }

    /**
     * @verifies map GND type codes and named types to the corresponding MetadataGroupType
     */
    @Test
    void findMetadataGroupType_shouldMapGNDTypeCodesAndNamedTypesToTheCorrespondingMetadataGroupType() throws Exception {
        Assertions.assertEquals(MetadataGroupType.CORPORATION.name(), MetadataTools.findMetadataGroupType("kiz"));
        Assertions.assertEquals(MetadataGroupType.PERSON.name(), MetadataTools.findMetadataGroupType("piz"));
        Assertions.assertEquals(MetadataGroupType.SUBJECT.name(), MetadataTools.findMetadataGroupType("saa"));
        Assertions.assertEquals(MetadataGroupType.CONFERENCE.name(), MetadataTools.findMetadataGroupType("viz"));
        Assertions.assertEquals(MetadataGroupType.RECORD.name(), MetadataTools.findMetadataGroupType("wiz"));
        
        Assertions.assertEquals(MetadataGroupType.LOCATION.name(), MetadataTools.findMetadataGroupType("Place"));
        Assertions.assertEquals(MetadataGroupType.PERSON.name(), MetadataTools.findMetadataGroupType("Person"));
    }

    /**
     * @see MetadataTools#convertLanguageToIso2(String)
     * @verifies return original value if language not found
     */
    @Test
    void convertLanguageToIso2_shouldReturnOriginalValueIfLanguageNotFound() throws Exception {
        Assertions.assertEquals("###", MetadataTools.convertLanguageToIso2("###"));
    }

    /**
     * @see MetadataTools#getGroupedMetadata(String, String, List)
     * @verifies return grouped metadata docs correctly
     */
    @Test
    void getGroupedMetadata_shouldReturnGroupedMetadataDocsCorrectly() throws Exception {
        // Query grouped metadata docs for PI_KLEIUNIV using its IDDOC as owner
        SolrDocumentList docs = MetadataTools.getGroupedMetadata(iddocKleiuniv, null, null);
        Assertions.assertNotNull(docs);
        // The query should return only docs with DOCTYPE=METADATA and IDDOC_OWNER matching the owner IDDOC
        for (org.apache.solr.common.SolrDocument doc : docs) {
            Assertions.assertEquals("METADATA", doc.getFieldValue(SolrConstants.DOCTYPE));
            Assertions.assertEquals(iddocKleiuniv, String.valueOf(doc.getFieldValue(SolrConstants.IDDOC_OWNER)));
        }
    }

    /**
     * @see MetadataTools#getShapeMetadataByOwner(java.util.Collection)
     * @verifies map shape docs to their owners
     */
    @Test
    void getShapeMetadataByOwner_shouldMapShapeDocsToTheirOwners() throws Exception {
        SolrDocumentList anyShape = DataManager.getInstance()
                .getSearchIndex()
                .search("+" + SolrConstants.DOCTYPE + ":METADATA +" + SolrConstants.METADATATYPE + ':' + MetadataGroupType.SHAPE.name(), 1, null,
                        List.of(SolrConstants.IDDOC_OWNER));
        Assertions.assertFalse(anyShape.isEmpty(), "test index must contain at least one SHAPE document");
        String owner = String.valueOf(anyShape.get(0).getFirstValue(SolrConstants.IDDOC_OWNER));

        Map<String, List<SolrDocument>> result = MetadataTools.getShapeMetadataByOwner(List.of(owner, iddocKleiuniv));

        Assertions.assertFalse(result.get(owner).isEmpty());
        Assertions.assertEquals(MetadataTools.getGroupedMetadata(owner, " +" + SolrConstants.METADATATYPE + ':' + MetadataGroupType.SHAPE.name(), null)
                .size(), result.get(owner).size());
        for (SolrDocument doc : result.get(owner)) {
            Assertions.assertEquals(owner, String.valueOf(doc.getFirstValue(SolrConstants.IDDOC_OWNER)));
        }
    }

    /**
     * @see MetadataTools#getShapeMetadataByOwner(java.util.Collection)
     * @verifies map owners without shapes to empty list
     */
    @Test
    void getShapeMetadataByOwner_shouldMapOwnersWithoutShapesToEmptyList() throws Exception {
        Map<String, List<SolrDocument>> result = MetadataTools.getShapeMetadataByOwner(List.of("0"));
        Assertions.assertEquals(1, result.size());
        Assertions.assertTrue(result.get("0").isEmpty());
    }

    /**
     * @see MetadataTools#getShapeMetadataByOwner(java.util.Collection)
     * @verifies return empty map for empty input
     */
    @Test
    void getShapeMetadataByOwner_shouldReturnEmptyMapForEmptyInput() throws Exception {
        Assertions.assertTrue(MetadataTools.getShapeMetadataByOwner(List.of()).isEmpty());
    }

    /**
     * @see MetadataTools#getShapeMetadataByOwner(java.util.Collection)
     * @verifies split large owner lists into several queries
     */
    @Test
    void getShapeMetadataByOwner_shouldSplitLargeOwnerListsIntoSeveralQueries() throws Exception {
        SolrDocumentList anyShape = DataManager.getInstance()
                .getSearchIndex()
                .search("+" + SolrConstants.DOCTYPE + ":METADATA +" + SolrConstants.METADATATYPE + ':' + MetadataGroupType.SHAPE.name(), 1, null,
                        List.of(SolrConstants.IDDOC_OWNER));
        Assertions.assertFalse(anyShape.isEmpty(), "test index must contain at least one SHAPE document");
        String owner = String.valueOf(anyShape.get(0).getFirstValue(SolrConstants.IDDOC_OWNER));
        List<String> owners = new ArrayList<>();
        for (int i = 0; i < 2 * MetadataTools.SHAPE_OWNER_CHUNK_SIZE; i++) {
            owners.add("0" + i);
        }
        owners.add(owner);
        SolrSearchIndex spy = Mockito.spy(DataManager.getInstance().getSearchIndex());
        DataManager.getInstance().injectSearchIndex(spy);

        Map<String, List<SolrDocument>> result = MetadataTools.getShapeMetadataByOwner(owners);

        Mockito.verify(spy, Mockito.times(3))
                .search(Mockito.contains(SolrConstants.IDDOC_OWNER + ":("), Mockito.anyInt(), Mockito.any(), Mockito.any(), Mockito.any());
        Assertions.assertEquals(owners.size(), result.size());
        Assertions.assertFalse(result.get(owner).isEmpty());
    }

    /**
     * @see MetadataTools#generateRIS(String, Map, Long)
     * @verifies ignore stored NUMVOLUMES field
     */
    @Test
    void generateRIS_shouldIgnoreStoredNUMVOLUMESField() throws Exception {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put(SolrConstants.TITLE, Collections.singletonList("Some title"));
        fields.put(SolrConstants.NUMVOLUMES, Collections.singletonList("99"));

        String ris = MetadataTools.generateRIS("periodical", fields, null);
        Assertions.assertNotNull(ris);
        Assertions.assertTrue(ris.contains("TI  - Some title\r\n"));
        Assertions.assertFalse(ris.contains("NV  - "));
    }

    /**
     * @see MetadataTools#generateRIS(String, Map, Long)
     * @verifies add NV entry for given volume count
     */
    @Test
    void generateRIS_shouldAddNVEntryForGivenVolumeCount() throws Exception {
        Map<String, List<String>> fields = new HashMap<>();
        fields.put(SolrConstants.NUMVOLUMES, Collections.singletonList("99"));

        String ris = MetadataTools.generateRIS("periodical", fields, 5L);
        Assertions.assertNotNull(ris);
        Assertions.assertTrue(ris.endsWith("NV  - 5\r\nER  - \r\n"));
        Assertions.assertFalse(ris.contains("NV  - 99"));
    }

    /**
     * @see MetadataTools#generateRIS(StructElement)
     * @verifies use live volume count for anchors
     */
    @Test
    void generateRIS_shouldUseLiveVolumeCountForAnchors() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":306653648", null);
        Assertions.assertNotNull(doc);
        StructElement anchor = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        Assertions.assertTrue(anchor.isAnchor());

        long liveCount = DataManager.getInstance()
                .getSearchIndex()
                .getHitCount(SolrConstants.PI_PARENT + ":\"306653648\" AND " + SolrConstants.ISWORK + ":true");
        Assertions.assertTrue(liveCount > 0, "test index anchor must have at least one volume");

        String ris = MetadataTools.generateRIS(anchor);
        Assertions.assertNotNull(ris);
        Assertions.assertTrue(ris.contains("NV  - " + liveCount + "\r\n"));
    }

    private static final List<String> AUTHORITY_HOSTS = List.of("d-nb.info", "viaf.org", "sws.geonames.org");

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies accept allowed gnd viaf and geonames urls
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldAcceptAllowedGndViafAndGeonamesUrls() {
        for (String url : new String[] { "https://d-nb.info/gnd/118540238", "http://d-nb.info/gnd/118540238", "https://viaf.org/viaf/24602065",
                "https://viaf.org/viaf/sourceID/DNB|118540238", "https://viaf.org/processed/LC%7Cn%20%2079018895", "https://sws.geonames.org/2960316",
                "https://d-nb.info:443/gnd/1", "http://d-nb.info:80/gnd/1" }) {
            Assertions.assertTrue(MetadataTools.isAuthorityDataUrlAllowed(url, AUTHORITY_HOSTS), url);
        }
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies accept url with query string
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldAcceptUrlWithQueryString() {
        // viewerJS.normdata.js appends "?template=_DEFAULT" to the id parameter
        Assertions.assertTrue(MetadataTools.isAuthorityDataUrlAllowed("https://viaf.org/viaf/123?template=_DEFAULT", AUTHORITY_HOSTS));
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies accept host case insensitively
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldAcceptHostCaseInsensitively() {
        Assertions.assertTrue(MetadataTools.isAuthorityDataUrlAllowed("HTTPS://D-NB.Info/gnd/1", AUTHORITY_HOSTS));
        Assertions.assertTrue(MetadataTools.isAuthorityDataUrlAllowed("https://d-nb.info/gnd/1", List.of(" D-NB.INFO ")));
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject internal hosts
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectInternalHosts() {
        // Internal hosts such as the default unauthenticated Solr would allow index writes and collection deletion
        for (String url : new String[] { "http://localhost:8983/solr/current/stream?expr=update(current,tuple(id=x))", "http://localhost/",
                "http://127.0.0.1:8983/solr", "http://[::1]/", "http://10.0.0.1/", "http://169.254.169.254/latest/meta-data/" }) {
            Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed(url, AUTHORITY_HOSTS), url);
        }
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject user info
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectUserInfo() {
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("https://d-nb.info@127.0.0.1/", AUTHORITY_HOSTS));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("https://user:pw@d-nb.info/gnd/1", AUTHORITY_HOSTS));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("http://d-nb.info\\@127.0.0.1/", AUTHORITY_HOSTS));
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject host suffix and prefix variants
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectHostSuffixAndPrefixVariants() {
        for (String url : new String[] { "https://d-nb.info.attacker.example/", "https://evil-d-nb.info/", "https://d-nb.info./gnd/1",
                "https://sub.d-nb.info/gnd/1", "http://127.0.0.1\\.d-nb.info/" }) {
            Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed(url, AUTHORITY_HOSTS), url);
        }
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject non default port
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectNonDefaultPort() {
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("https://d-nb.info:8983/gnd/1", AUTHORITY_HOSTS));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("http://d-nb.info:443/gnd/1", AUTHORITY_HOSTS));
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject non http schemes
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectNonHttpSchemes() {
        for (String url : new String[] { "file:///etc/passwd", "ftp://d-nb.info/gnd/1", "jar:https://d-nb.info/x!/y", "d-nb.info/gnd/1",
                "//d-nb.info/gnd/1" }) {
            Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed(url, AUTHORITY_HOSTS), url);
        }
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject allowed host in path or query
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectAllowedHostInPathOrQuery() {
        // The normdata importer picks its GeoNames/KulturNav branch by substring; the host check must not
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("http://127.0.0.1/sws.geonames.org/", AUTHORITY_HOSTS));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("http://127.0.0.1/?d-nb.info", AUTHORITY_HOSTS));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("http://127.0.0.1/#https://d-nb.info/", AUTHORITY_HOSTS));
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject unparseable urls
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectUnparseableUrls() {
        for (String url : new String[] { "http://127.0.0.1_x:8983/solr", "https://d-nb.info/%zz", "", " ", null }) {
            Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed(url, AUTHORITY_HOSTS), String.valueOf(url));
        }
    }

    /**
     * @see MetadataTools#getAuthorityDataUrlHostForLogging(String)
     * @verifies return host and port
     */
    @Test
    void getAuthorityDataUrlHostForLogging_shouldReturnHostAndPort() {
        Assertions.assertEquals("d-nb.info", MetadataTools.getAuthorityDataUrlHostForLogging("https://D-NB.info/gnd/118540238"));
        Assertions.assertEquals("viaf.org", MetadataTools.getAuthorityDataUrlHostForLogging("https://viaf.org/processed/WKP|Q32518229"));
        Assertions.assertEquals("localhost:8983",
                MetadataTools.getAuthorityDataUrlHostForLogging("http://localhost:8983/solr/current/stream?expr=search(x)"));
    }

    /**
     * @see MetadataTools#getAuthorityDataUrlHostForLogging(String)
     * @verifies return no host placeholder for unparseable urls
     */
    @Test
    void getAuthorityDataUrlHostForLogging_shouldReturnNoHostPlaceholderForUnparseableUrls() {
        for (String url : new String[] { "http://127.0.0.1_x:8983/solr", "https://d-nb.info/%zz", "file:///etc/hostname", "", null }) {
            Assertions.assertEquals(MetadataTools.NO_HOST_FOR_LOGGING, MetadataTools.getAuthorityDataUrlHostForLogging(url), String.valueOf(url));
        }
    }

    /**
     * @see MetadataTools#getAuthorityDataUrlHostForLogging(String)
     * @verifies not return control characters
     */
    @Test
    void getAuthorityDataUrlHostForLogging_shouldNotReturnControlCharacters() {
        for (String url : new String[] { "http://evil.example\r\nFAKE LOG LINE/", "http://evil.example%0d%0aFAKE/", "http://a\u0000b/" }) {
            String result = MetadataTools.getAuthorityDataUrlHostForLogging(url);
            Assertions.assertTrue(result.chars().noneMatch(c -> c < 0x20 || c == 0x7F), url + " -> " + result);
            Assertions.assertFalse(result.contains("FAKE"), result);
        }
    }

    /**
     * @see MetadataTools#isAuthorityDataUrlAllowed(String, java.util.Collection)
     * @verifies reject everything if no hosts allowed
     */
    @Test
    void isAuthorityDataUrlAllowed_shouldRejectEverythingIfNoHostsAllowed() {
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("https://d-nb.info/gnd/1", Collections.emptyList()));
        Assertions.assertFalse(MetadataTools.isAuthorityDataUrlAllowed("https://d-nb.info/gnd/1", null));
    }

    /**
     * @see MetadataTools#getAuthorityDataRecord(String)
     * @verifies return null and not fetch if url not allowed
     */
    @Test
    void getAuthorityDataRecord_shouldReturnNullAndNotFetchIfUrlNotAllowed() {
        try (MockedStatic<NormDataImporter> importer = Mockito.mockStatic(NormDataImporter.class)) {
            Assertions.assertNull(MetadataTools.getAuthorityDataRecord("http://localhost:8983/solr/current/stream?expr=x"));
            Assertions.assertNull(MetadataTools.getAuthorityDataRecord("https://viaf.org/viaf/1")); // not in the test config
            importer.verifyNoInteractions();
        }
    }

    /**
     * @see MetadataTools#generateDublinCoreMetaTags(StructElement, Locale)
     * @verifies escape all attribute values
     */
    @Test
    void generateDublinCoreMetaTags_shouldEscapeAllAttributeValues() {
        StructElement se = Mockito.spy(new StructElement());
        se.setMetadataFields(new HashMap<>(
                Map.of("MD_TITLE", List.of("Über \"Zitate\" <und> & mehr"), "MD_PUBLISHER", List.of("A & B"))));

        String result = MetadataTools.generateDublinCoreMetaTags(se, Locale.GERMAN);
        Assertions.assertTrue(result.contains("content=\"&Uuml;ber &quot;Zitate&quot; &lt;und&gt; &amp; mehr\""));
        Assertions.assertTrue(result.contains("content=\"A &amp; B\""));
        Assertions.assertFalse(result.contains("<und>"));
        Assertions.assertFalse(result.contains("&amp;amp;"));
    }

    /**
     * @see MetadataTools#generateHighwirePressMetaTags(StructElement, StructElement, List, Locale)
     * @verifies escape all attribute values
     */
    @Test
    void generateHighwirePressMetaTags_shouldEscapeAllAttributeValues() throws Exception {
        StructElement se = Mockito.spy(new StructElement());
        se.setMetadataFields(new HashMap<>(
                Map.of("MD_TITLE", List.of("Über \"Zitate\" <und> & mehr"), "MD_INFORMATION", List.of("Beispielzusammenfassung"), "MD_PI_DOI",
                        List.of("10.1234/a<b>&c"))));
        Mockito.doReturn("https://example.org/viewer/metadata/PPN1/1/?a=1&b=2").when(se).getMetadataUrl();

        String result = MetadataTools.generateHighwirePressMetaTags(se, null, List.of(), Locale.GERMAN);
        Assertions.assertTrue(result.contains("content=\"https://example.org/viewer/metadata/PPN1/1/?a=1&amp;b=2\""));
        Assertions.assertTrue(result.contains("content=\"&Uuml;ber &quot;Zitate&quot; &lt;und&gt; &amp; mehr\""));
        Assertions.assertTrue(result.contains("<meta name=\"citation_doi\" content=\"10.1234/a&lt;b&gt;&amp;c\" />"), result);
        Assertions.assertFalse(result.contains("&amp;amp;"));
    }
}
