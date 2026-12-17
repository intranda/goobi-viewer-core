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
package io.goobi.viewer.solr.access;

import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CHANGES;
import static io.goobi.viewer.api.rest.v1.ApiUrls.RECORDS_CHANGES_PAGE;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_01;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1901_03_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ISSUE_1902_01_02;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import jakarta.ws.rs.core.Response;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.goobi.viewer.TestUtils;
import io.goobi.viewer.api.rest.v1.records.ChangeDiscoveryResource;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.crowdsourcing.campaigns.Campaign;
import io.goobi.viewer.model.search.Search;
import io.goobi.viewer.model.search.SearchHit;
import io.goobi.viewer.model.search.SearchHitsNotifier;
import io.goobi.viewer.model.sitemap.Sitemap;
import io.goobi.viewer.solr.characterization.AbstractCharacterizationRestTest;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

/**
 * Checks that index access without an HTTP request (background jobs, sitemap, campaigns) applies the anonymous access filter and that change
 * discovery lists only records the request may list.
 */
@ResourceLock("DataManager")
class RequestlessIndexAccessIT extends AbstractCharacterizationRestTest {

    private static final String ROOT_URL = "https://viewer.example.org/viewer/";
    private static final String CONFIG_RESULT_GROUPS_ENABLED = "search.resultGroups[@enabled]";
    private static final String NEWSPAPER_QUERY = "+DC:" + IndexTestRecords.COLLECTION + ".zeitung";

    private static final Pattern MANIFEST_ID = Pattern.compile("/records/([^/]+)/manifest/");

    private static boolean originalResultGroupsEnabled;

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        originalResultGroupsEnabled = DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled();
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY, ISSUE_1901_03_01, ISSUE_1901_03_02, ISSUE_1902_01_02));
    }

    @BeforeEach
    void startWithoutRequest() {
        AccessScenarios.reset();
    }

    @AfterEach
    void resetConfiguration() {
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, originalResultGroupsEnabled);
        AccessScenarios.reset();
    }

    /**
     * Returns the works of the collection that an agent without a request must not see.
     */
    private static Set<String> inaccessible() {
        Set<String> ret = IndexTestRecords.expectedWorks(AccessScenario.SUPERUSER);
        ret.removeAll(IndexTestRecords.ANONYMOUS_WORKS);
        return ret;
    }

    private static Set<String> intersection(Set<String> a, Set<String> b) {
        Set<String> ret = new HashSet<>(a);
        ret.retainAll(b);
        return ret;
    }

    /**
     * @see SearchHitsNotifier#getNewHits(Search)
     * @verifies not report inaccessible work
     */
    @Test
    void getNewHits_shouldNotReportInaccessibleWork() throws Exception {
        TestUtils.mockFacesContext();
        DataManager.getInstance().getConfiguration().overrideValue(CONFIG_RESULT_GROUPS_ENABLED, false);
        Search search = new Search();
        search.setQuery("+DC:" + IndexTestRecords.COLLECTION);
        search.setLastHitsCount(0);
        search.setPage(1);

        List<SearchHit> newHits = new SearchHitsNotifier().getNewHits(search);

        Set<String> pis = newHits.stream().map(hit -> hit.getBrowseElement().getPi()).collect(Collectors.toSet());
        assertTrue(pis.contains(OPEN), "New hits do not contain " + OPEN + ": " + pis);
        assertEquals(Set.of(), intersection(pis, inaccessible()), "Inaccessible works among the new hits");
    }

    /**
     * @see Sitemap#generate(String, String)
     * @verifies not contain inaccessible work
     */
    @Test
    void generate_shouldNotContainInaccessibleWork(@TempDir Path outputDir) throws Exception {
        List<File> files = new Sitemap().generate(ROOT_URL, outputDir.toString());

        StringBuilder content = new StringBuilder();
        for (File file : files) {
            content.append(read(file));
        }
        String sitemap = content.toString();
        assertTrue(sitemap.contains("/" + OPEN + "/"), "Sitemap does not contain " + OPEN);
        Set<String> listed = inaccessible().stream().filter(pi -> sitemap.contains("/" + pi + "/")).collect(Collectors.toSet());
        assertEquals(Set.of(), listed, "Inaccessible works in the sitemap");
    }

    /**
     * @see ChangeDiscoveryResource#getAllChanges(String, String)
     * @verifies not list inaccessible record
     */
    @Test
    void getAllChanges_shouldNotListInaccessibleRecord() {
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        JSONObject collection = getJson(urls.path(RECORDS_CHANGES).build());
        Set<String> pis = new HashSet<>();
        for (int page = 0; page <= lastPageNo(collection); page++) {
            JSONArray items = getJson(urls.path(RECORDS_CHANGES, RECORDS_CHANGES_PAGE).params(page).build()).getJSONArray("orderedItems");
            for (int i = 0; i < items.length(); i++) {
                Matcher matcher = MANIFEST_ID.matcher(items.getJSONObject(i).getJSONObject("object").getString("id"));
                if (matcher.find()) {
                    pis.add(matcher.group(1));
                }
            }
        }
        assertTrue(pis.contains(OPEN), "No activity for " + OPEN);
        assertEquals(Set.of(), intersection(pis, inaccessible()), "Activities for inaccessible records");
    }

    private JSONObject getJson(String url) {
        try (Response response = target(url).request().get()) {
            String entity = response.readEntity(String.class);
            assertEquals(200, response.getStatus(), entity);
            return new JSONObject(entity);
        }
    }

    /**
     * Returns the number of the page the given collection names as its last one.
     */
    private static int lastPageNo(JSONObject collection) {
        String lastId = collection.getJSONObject("last").getString("id");
        String path = lastId.substring(0, lastId.indexOf('?') < 0 ? lastId.length() : lastId.indexOf('?'));
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return Integer.parseInt(trimmed.substring(trimmed.lastIndexOf('/') + 1));
    }

    /**
     * @see Campaign#getNumRecords()
     * @verifies count only accessible records
     */
    @Test
    void getNumRecords_shouldCountOnlyAccessibleRecords() throws Exception {
        Set<String> accessibleIssues = IndexTestRecords.ANONYMOUS_WORKS
                .stream()
                .filter(pi -> pi.startsWith(IndexTestRecords.NEWSPAPER_GROUP + "_"))
                .collect(Collectors.toSet());
        assertEquals(Set.of(ISSUE_1901_03_01, IndexTestRecords.ISSUE_1901_03_04, IndexTestRecords.ISSUE_1901_04_01), accessibleIssues);
        Campaign campaign = new Campaign();
        campaign.setSolrQuery(NEWSPAPER_QUERY);

        long count = campaign.getNumRecords();

        assertTrue(count > 0, "Campaign counts no records");
        assertEquals(accessibleIssues.size(), count);
    }

    private static String read(File file) throws IOException {
        if (file.getName().endsWith(".gz")) {
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file.toPath()))) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return Files.readString(file.toPath(), StandardCharsets.UTF_8);
    }
}
