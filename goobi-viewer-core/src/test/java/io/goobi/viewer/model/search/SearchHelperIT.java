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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.apache.poi.xssf.streaming.SXSSFRow;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvParser;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.search.SearchQueryGroup.SearchQueryGroupOperator;
import io.goobi.viewer.model.search.SearchQueryItem.SearchItemOperator;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.model.termbrowsing.BrowseTerm;
import io.goobi.viewer.model.termbrowsing.BrowseTermComparator;
import io.goobi.viewer.model.termbrowsing.BrowsingMenuFieldConfig;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrSearchIndex;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;
import jakarta.servlet.http.HttpServletRequest;

class SearchHelperIT extends AbstractDatabaseAndSolrEnabledTest {

    private static final String DATE_RANGE = SolrConstants.CALENDAR_DAY + ":[19010301 TO 19010304]";
    private static final String DAY = SolrConstants.CALENDAR_DAY + ":19010301";

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseAndSolrEnabledTest.setUpClass();
    }

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
    }

    /**
     * @see SearchHelper#searchAutosuggestion(String)
     * @verifies return non empty suggestion list for a matching search prefix
     */
    @Test
    void searchAutosuggestion_shouldReturnNonEmptySuggestionListForAMatchingSearchPrefix() throws Exception {
        List<String> values = SearchHelper.searchAutosuggestion("klein", null);
        Assertions.assertFalse(values.isEmpty());
    }

    /**
     * @verifies return empty list when filtered by a non matching collection facet
     */
    @Test
    void searchAutosuggestion_shouldReturnEmptyListWhenFilteredByANonMatchingCollectionFacet() throws Exception {
        FacetItem item = new FacetItem(SolrConstants.FACET_DC + ":varia", true);
        List<String> values = SearchHelper.searchAutosuggestion("kartenundplaene", Collections.singletonList(item));
        Assertions.assertTrue(values.isEmpty());
    }

    /**
     * @verifies return empty list when filtered by a non matching title facet
     */
    @Test
    void searchAutosuggestion_shouldReturnEmptyListWhenFilteredByANonMatchingTitleFacet() throws Exception {
        FacetItem item = new FacetItem(SolrConstants.TITLE + ":something", false);
        List<String> values = SearchHelper.searchAutosuggestion("kartenundplaene", Collections.singletonList(item));
        Assertions.assertTrue(values.isEmpty());
    }

    /**
     * @see SearchHelper#findAllCollectionsFromField(String,String,boolean,boolean,boolean,boolean)
     * @verifies find all collections
     */
    @Test
    void findAllCollectionsFromField_shouldFindAllCollections() throws Exception {
        // First, make sure the collection blacklist always comes from the same config file;
        Map<String, CollectionResult> collections =
                SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, true, ".");
        Assertions.assertTrue(collections.size() > 40);
    }

    /**
     * @verifies group collections by DC field and aggregate their docstruct facet values
     */
    @Test
    void findAllCollectionsFromField_shouldGroupCollectionsByDCFieldAndAggregateTheirDocstructFacetValues() throws Exception {
        // First, make sure the collection blacklist always comes from the same config file;
        Map<String, CollectionResult> collections = findAllCollectionsFromFieldAsSuperuser();
        //        for (String collection : collections.keySet()) {
        //            System.out.println("collection " + collection + " with facets " + collections.get(collection).getFacetValues().stream().collect(Collectors.joining(", ")));
        //        }
        assertTrue(collections.get("dcmultimedia").getFacetValues().containsAll(Arrays.asList("video", "Audio")));
        assertTrue(collections.get("dcauthoritydata.provenance").getFacetValues().containsAll(Arrays.asList("monograph")));
        assertTrue(collections.get("dcauthoritydata")
                .getFacetValues()
                .containsAll(Arrays.asList("monograph", "map", "video")));
        assertTrue(collections.get("dcimage.many").getFacetValues().containsAll(Arrays.asList("volume")));

    }

    /**
     * @see SearchHelper#findAllCollectionsFromField(String,String,String,boolean,boolean,String)
     * @verifies omit blacklisted collections when grouping
     */
    @Test
    void findAllCollectionsFromField_shouldOmitBlacklistedCollectionsWhenGrouping() throws Exception {
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(Collections.singletonList("dcauthoritydata")).when(config).getCollectionBlacklist(SolrConstants.DC);
        DataManager.getInstance().injectConfiguration(config);

        Map<String, CollectionResult> collections = findAllCollectionsFromFieldAsSuperuser();
        Assertions.assertFalse(collections.containsKey("dcauthoritydata"));
        Assertions.assertFalse(collections.containsKey("dcauthoritydata.provenance"));
        assertTrue(collections.get("dcmultimedia").getFacetValues().containsAll(Arrays.asList("video", "Audio")));
        assertTrue(collections.get("dcimage.many").getFacetValues().containsAll(Arrays.asList("volume")));
    }

    /**
     * Groups the DC collections by docstruct as an unrestricted caller, so that the result does not depend on access conditions.
     */
    private static Map<String, CollectionResult> findAllCollectionsFromFieldAsSuperuser() throws Exception {
        AccessScenarios.bindFacesContext(AccessScenario.SUPERUSER);
        try {
            return SearchHelper.findAllCollectionsFromField(SolrConstants.DC, SolrConstants.DOCSTRCT, null, true, true, ".");
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchHelper#removeBlacklistedCollections(Map,List,String)
     * @verifies remove the blacklisted collection and its subcollections
     */
    @Test
    void removeBlacklistedCollections_shouldRemoveTheBlacklistedCollectionAndItsSubcollections() {
        Map<String, CollectionResult> collections = new HashMap<>();
        for (String name : Arrays.asList("a", "a.b", "a.b.c", "x")) {
            collections.put(name, new CollectionResult(name));
        }
        SearchHelper.removeBlacklistedCollections(collections, Collections.singletonList("a"), ".");
        assertEquals(Collections.singleton("x"), collections.keySet());
    }

    /**
     * @see SearchHelper#removeBlacklistedCollections(Map,List,String)
     * @verifies keep collections that only share a prefix
     */
    @Test
    void removeBlacklistedCollections_shouldKeepCollectionsThatOnlyShareAPrefix() {
        Map<String, CollectionResult> collections = new HashMap<>();
        for (String name : Arrays.asList("a", "ab", "ab.c")) {
            collections.put(name, new CollectionResult(name));
        }
        SearchHelper.removeBlacklistedCollections(collections, Collections.singletonList("a"), ".");
        assertEquals(new HashSet<>(Arrays.asList("ab", "ab.c")), collections.keySet());
    }

    /**
     * @see SearchHelper#findAllCollectionsFromField(String,String,String,boolean,boolean,String)
     * @verifies count records in multiple subcollections only once for parent
     */
    @Test
    void findAllCollectionsFromField_shouldCountRecordsInMultipleSubcollectionsOnlyOnceForParent() throws Exception {
        Map<String, CollectionResult> collections =
                SearchHelper.findAllCollectionsFromField(SolrConstants.DC, null, null, true, true, ".");
        String query = SearchHelper.buildCollectionQuery(SolrConstants.DC, null, true, true);
        String facetField = SearchHelper.facetifyField(SolrConstants.DC);

        int parentsChecked = 0;
        for (String name : collections.keySet()) {
            if (collections.keySet().stream().noneMatch(c -> c.startsWith(name + "."))) {
                continue;
            }
            long expected = IndexAccess.filtered()
                    .getHitCount(query + " +(" + facetField + ":\"" + name + "\" " + facetField + ":"
                            + ClientUtils.escapeQueryChars(name + ".") + "*)");
            assertEquals(expected, collections.get(name).getCount().longValue(), "Wrong count for collection " + name);
            parentsChecked++;
        }
        assertTrue(parentsChecked > 0);
        assertTrue(collections.containsKey("dcauthoritydata"));
    }

    /**
     * @verifies construct filter suffix with access conditions including moving wall query
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldConstructFilterSuffixWithAccessConditionsIncludingMovingWallQuery() throws Exception {
        String suffix =
                SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), null, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_LIST);
        Assertions.assertEquals(
                " +(ACCESSCONDITION:\"OPENACCESS\""
                        + " ACCESSCONDITION:\"license type 2 name\""
                        + " (+ACCESSCONDITION:\"restriction on access\" +" + SearchHelper.getMovingWallQuery() + ")"
                        + " (+ACCESSCONDITION:\"moving wall\" +" + SearchHelper.getMovingWallQuery() + "))",
                suffix);
    }

    /**
     * @verifies include access condition for license type when user has listing privilege
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldIncludeAccessConditionForLicenseTypeWhenUserHasListingPrivilege() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        String suffix =
                SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), user, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_LIST);
        // User has listing privilege for 'license type 1 name'
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"license type 1 name\""), suffix);
    }

    /**
     * @verifies return empty suffix for localhost and include access conditions for regular IP range with listing privilege
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldReturnEmptySuffixForLocalhostAndIncludeAccessConditionsForRegularIPRangeWithListingPrivilege()
            throws Exception {
        {
            // Localhost with full access enabled
            String suffix = SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), null, "127.0.0.1",
                    Optional.empty(), IPrivilegeHolder.PRIV_LIST);
            Assertions.assertEquals("", suffix);
        }
        {
            // Regular IP address (has listing privilege for 'restriction on access')
            String suffix = SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), null, "1.2.3.4",
                    Optional.empty(), IPrivilegeHolder.PRIV_LIST);
            Assertions.assertEquals(
                    " +(ACCESSCONDITION:\"OPENACCESS\""
                            + " ACCESSCONDITION:\"license type 2 name\""
                            + " (+ACCESSCONDITION:\"restriction on access\" +" + SearchHelper.getMovingWallQuery() + ")"
                            + " ACCESSCONDITION:\"restriction on access\""
                            + " (+ACCESSCONDITION:\"moving wall\" +" + SearchHelper.getMovingWallQuery() + "))",
                    suffix);
        }
    }

    /**
     * @verifies include OPENACCESS and moving wall query in suffix when no user or IP is given
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldIncludeOPENACCESSAndMovingWallQueryInSuffixWhenNoUserOrIPIsGiven() throws Exception {
        String suffix =
                SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), null, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_LIST);
        Assertions.assertEquals(
                " +(ACCESSCONDITION:\"OPENACCESS\""
                        + " ACCESSCONDITION:\"license type 2 name\""
                        + " (+ACCESSCONDITION:\"restriction on access\" +" + SearchHelper.getMovingWallQuery() + ")"
                        + " (+ACCESSCONDITION:\"moving wall\" +" + SearchHelper.getMovingWallQuery() + "))",
                suffix);
    }

    /**
     * @verifies add overridden license types from user privilege
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldAddOverriddenLicenseTypesFromUserPrivilege() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        String suffix =
                SearchHelper.getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), user, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_LIST);
        Assertions.assertTrue(suffix.contains("license type 1 name"));
        Assertions.assertTrue(suffix.contains("license type 4 name"));
    }

    /**
     * @verifies add overridden license types from license type privilege
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldAddOverriddenLicenseTypesFromLicenseTypePrivilege() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>(3);
        LicenseType lt = new LicenseType("lt1");
        Assertions.assertTrue(lt.getPrivileges().add(IPrivilegeHolder.PRIV_LIST));
        licenseTypes.add(lt);
        for (int i = 2; i <= 3; ++i) {
            LicenseType lt2 = new LicenseType("lt" + i);
            licenseTypes.add(lt2);
            lt.getOverriddenLicenseTypes().add(lt2);
        }

        String suffix = SearchHelper.getPersonalFilterQuerySuffix(licenseTypes, null, null, Optional.empty(), IPrivilegeHolder.PRIV_LIST);
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt1\""));
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt2\""));
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt3\""));
    }

    /**
     * @verifies add overridden license types from open access license
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldAddOverriddenLicenseTypesFromOpenAccessLicense() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>(3);
        LicenseType lt = new LicenseType("lt1");
        lt.setOpenAccess(true);
        Assertions.assertTrue(lt.isOpenAccess());
        licenseTypes.add(lt);
        for (int i = 2; i <= 3; ++i) {
            LicenseType lt2 = new LicenseType("lt" + i);
            licenseTypes.add(lt2);
            lt.getOverriddenLicenseTypes().add(lt2);
        }

        String suffix = SearchHelper.getPersonalFilterQuerySuffix(licenseTypes, null, null, Optional.empty(), IPrivilegeHolder.PRIV_LIST);
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt1\""));
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt2\""));
        Assertions.assertTrue(suffix.contains("ACCESSCONDITION:\"lt3\""));
    }

    /**
     * @verifies exclude license type from suffix for LIST privilege but include it for DOWNLOAD_METADATA privilege
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldExcludeLicenseTypeFromSuffixForLISTPrivilegeButIncludeItForDOWNLOAD_METADATAPrivilege() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        // User has metadata download privilege for 'license type 3 name', but not listing
        Assertions.assertFalse(SearchHelper
                .getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), user, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_LIST)
                .contains("ACCESSCONDITION:\"license type 3 name\""));
        Assertions.assertTrue(SearchHelper
                .getPersonalFilterQuerySuffix(DataManager.getInstance().getDao().getRecordLicenseTypes(), user, null, Optional.empty(),
                        IPrivilegeHolder.PRIV_DOWNLOAD_METADATA)
                .contains("ACCESSCONDITION:\"license type 3 name\""));
    }

    /**
     * @verifies limit to open access if licenseTypes empty
     */
    @Test
    void getPersonalFilterQuerySuffix_shouldLimitToOpenAccessIfLicenseTypesEmpty() throws Exception {
        User user = DataManager.getInstance().getDao().getUser(2);
        // User has metadata download privilege for 'license type 3 name', but not listing
        String suffix = SearchHelper.getPersonalFilterQuerySuffix(Collections.emptyList(), user, null, Optional.empty(), IPrivilegeHolder.PRIV_LIST);
        Assertions.assertEquals(" +(ACCESSCONDITION:\"OPENACCESS\")", suffix);
    }

    /**
     * @verifies make terms bold if found in text
     */
    @Test
    void truncateFulltext_shouldMakeTermsBoldIfFoundInText() {
        String original = StringConstants.LOREM_IPSUM;
        String[] terms = { "ipsum", "tempor", "labore" };
        List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 200, true, true, 0);
        Assertions.assertFalse(truncated.isEmpty());
        //        Assertions.assertTrue(truncated.get(0).contains("<span class=\"search-list--highlight\">ipsum</span>"));
        Assertions.assertTrue(truncated.get(0).contains("<mark class=\"search-list--highlight\">tempor</mark>"));
        //        Assertions.assertTrue(truncated.get(0).contains("<span class=\"search-list--highlight\">labore</span>"));
        // TODO The other two terms aren't highlighted when using random length phrase
    }

    /**
     * @see SearchHelper#truncateFulltext(List,String)
     * @verifies not add prefix and suffix to text
     */
    @Test
    void truncateFulltext_shouldNotAddPrefixAndSuffixToText() {
        String original = "text";
        List<String> truncated = SearchHelper.truncateFulltext(null, original, 200, true, true, 0);
        Assertions.assertFalse(truncated.isEmpty());
        Assertions.assertEquals("text", truncated.get(0));
    }

    /**
     * @see SearchHelper#truncateFulltext(List,String)
     * @verifies truncate string to 200 chars if no terms are given
     */
    @Test
    void truncateFulltext_shouldTruncateStringTo200CharsIfNoTermsAreGiven() {
        String original = StringConstants.LOREM_IPSUM;
        List<String> truncated = SearchHelper.truncateFulltext(null, original, 200, true, true, 0);
        Assertions.assertFalse(truncated.isEmpty());
        Assertions.assertEquals(original.substring(0, 200), truncated.get(0));
    }

    /**
     * @verifies truncate string to 200 chars if no term has been found
     */
    @Test
    void truncateFulltext_shouldTruncateStringTo200CharsIfNoTermHasBeenFound() {
        String original = StringConstants.LOREM_IPSUM;
        String[] terms = { "boogers" };
        {
            List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 200, true, true, 0);
            Assertions.assertFalse(truncated.isEmpty());
            Assertions.assertEquals(original.substring(0, 200), truncated.get(0));
        }
        {
            List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 200, true, false, 0);
            Assertions.assertTrue(truncated.isEmpty());
        }
    }

    /**
     * @see SearchHelper#truncateFulltext(List,String)
     * @verifies remove unclosed HTML tags
     */
    @Test
    void truncateFulltext_shouldRemoveUnclosedHTMLTags() {
        List<String> truncated = SearchHelper.truncateFulltext(null, "Hello <a href", 200, true, true, 0);
        Assertions.assertFalse(truncated.isEmpty());
        Assertions.assertEquals("Hello", truncated.get(0));
        truncated = SearchHelper.truncateFulltext(null, "Hello <a href ...> and then <b", 200, true, true, 0);
        Assertions.assertEquals("Hello and then", truncated.get(0));
    }

    /**
     * @verifies return separate highlighted fragments for each match occurrence in the fulltext
     */
    @Test
    void truncateFulltext_shouldReturnSeparateHighlightedFragmentsForEachMatchOccurrenceInTheFulltext() {
        String original = StringConstants.LOREM_IPSUM;
        String[] terms = { "in" };
        List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 50, false, true, 0);
        Assertions.assertEquals(7, truncated.size());
        for (String fragment : truncated) {
            Assertions.assertTrue(fragment.contains("<mark class=\"search-list--highlight\">in</mark>"));
        }
    }

    /**
     * @verifies replace line breaks with spaces
     */
    @Test
    void truncateFulltext_shouldReplaceLineBreaksWithSpaces() {
        String original = "one<br>two<br>three";
        String[] terms = { "two" };
        List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 50, false, true, 0);
        Assertions.assertEquals(1, truncated.size());
        for (String fragment : truncated) {
            Assertions.assertTrue(fragment.contains("<mark class=\"search-list--highlight\">two</mark>"));
        }
    }

    /**
     * @verifies highlight multi word terms while removing stopwords
     */
    @Test
    void truncateFulltext_shouldHighlightMultiWordTermsWhileRemovingStopwords() {
        String original = "funky beats";
        String[] terms = { "two beats one" };
        List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 50, false, true, 0);
        Assertions.assertEquals(1, truncated.size());
        for (String fragment : truncated) {
            Assertions.assertTrue(fragment.contains("<mark class=\"search-list--highlight\">beats</mark>"));
        }
    }

    /**
     * @verifies find fuzzy search terms correctly
     */
    @Test
    void truncateFulltext_shouldFindFuzzySearchTermsCorrectly() {
        String original = StringConstants.LOREM_IPSUM;
        String[] terms = { "dolor~1" };
        List<String> truncated = SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 50, false, true, 0);
        Assertions.assertEquals(4, truncated.size());
        Assertions.assertEquals(2, truncated.stream().filter(t -> t.contains("<mark class=\"search-list--highlight\">dolor</mark>")).count());
        Assertions.assertEquals(2, truncated.stream().filter(t -> t.contains("<mark class=\"search-list--highlight\">dolore</mark>")).count());
    }

    /**
     * @verifies not throw on search term with trailing backslash
     */
    @Test
    void truncateFulltext_shouldNotThrowOnSearchTermWithTrailingBackslash() {
        String original = "Der Friseur schnitt die Haare";
        // Search terms ending with backslash used to cause PatternSyntaxException
        // when compiled directly as regex patterns without quoting.
        String[] terms = { "friseur\\" };
        Assertions.assertDoesNotThrow(
                () -> SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(terms)), original, 200, true, true, 0));

        String[] termsNumber = { "71\\" };
        Assertions.assertDoesNotThrow(
                () -> SearchHelper.truncateFulltext(new HashSet<>(Arrays.asList(termsNumber)), original, 200, true, true, 0));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String)
     * @verifies extract all values from query except from NOT blocks
     */
    @Test
    void extractSearchTermsFromQuery_shouldExtractAllValuesFromQueryExceptFromNOTBlocks() {
        {
            // NOT with brackets
            Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery(
                    "(MD_X:value1 OR MD_X:value2 OR (SUPERDEFAULT:value3 AND :value4:)) AND SUPERFULLTEXT:\"hello-world\" AND SUPERUGCTERMS:\"comment\" AND NOT(MD_Y:value_not)",
                    null);
            Assertions.assertEquals(5, result.size());
            {
                Set<String> terms = result.get("MD_X");
                Assertions.assertNotNull(terms);
                Assertions.assertEquals(2, terms.size());
                Assertions.assertTrue(terms.contains("value1"));
                Assertions.assertTrue(terms.contains("value2"));
            }
            {
                Set<String> terms = result.get(SolrConstants.DEFAULT);
                Assertions.assertNotNull(terms);
                Assertions.assertEquals(2, terms.size());
                Assertions.assertTrue(terms.contains("value3"));
                Assertions.assertTrue(terms.contains(":value4:"));
            }
            {
                Set<String> terms = result.get(SolrConstants.FULLTEXT);
                Assertions.assertNotNull(terms);
                Assertions.assertEquals(1, terms.size());
                Assertions.assertTrue(terms.contains("\"hello-world\""));
            }
            {
                Set<String> terms = result.get(SolrConstants.UGCTERMS);
                Assertions.assertNotNull(terms);
                Assertions.assertEquals(1, terms.size());
                Assertions.assertTrue(terms.contains("\"comment\""));
            }
            Assertions.assertNull(result.get("MD_Y"));
        }
        {
            // NOT without brackets
            Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery(
                    "(MD_X:value1 OR MD_X:value2 OR (SUPERDEFAULT:value3 AND :value4:)) AND SUPERFULLTEXT:\"hello-world\" AND SUPERUGCTERMS:\"comment\" AND NOT MD_Y:value_not ",
                    null);
            Assertions.assertEquals(5, result.size());
            Assertions.assertNull(result.get("MD_Y"));
        }
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String)
     * @verifies extract separate term sets per field when query contains multiple phrase clauses
     */
    @Test
    void extractSearchTermsFromQuery_shouldExtractSeparateTermSetsPerFieldWhenQueryContainsMultiplePhraseClauses() {
        Map<String, Set<String>> result =
                SearchHelper.extractSearchTermsFromQuery("(MD_A:(\"value1 value 2\") OR MD_B:\"value1\" OR MD_C:\"value2\" OR MD_D:\"value2\")",
                        null);
        Assertions.assertEquals(5, result.size());
        {
            Set<String> terms = result.get("MD_A");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value1 value 2\""));
        }
        {
            Set<String> terms = result.get("MD_B");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value1\""));
        }
        {
            Set<String> terms = result.get("MD_C");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value2\""));
        }
        {
            Set<String> terms = result.get("MD_D");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value2\""));
        }
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String)
     * @verifies preserve escaped double quotes within extracted phrase terms
     */
    @Test
    void extractSearchTermsFromQuery_shouldPreserveEscapedDoubleQuotesWithinExtractedPhraseTerms() {
        Map<String, Set<String>> result =
                SearchHelper.extractSearchTermsFromQuery("(MD_A:(\"value1 \\\"value2\\\"\"))",
                        null);
        Assertions.assertEquals(2, result.size());
        Set<String> terms = result.get("MD_A");
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(1, terms.size());
        Assertions.assertTrue(terms.contains("\"value1 \\\"value2\\\"\""));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies extract a valid closed phrase when value contains escaped parentheses
     */
    @Test
    void extractSearchTermsFromQuery_shouldExtractAValidClosedPhraseWhenValueContainsEscapedParentheses() {
        // Phrase containing Solr-escaped parentheses: \( and \) must not leave a dangling backslash
        // before the closing quote, which would produce a broken Solr query (\")
        Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery(
                "MD_TITLE_UNTOKENIZED:\"Der\\ Elisabeth\\-Brunnen\\ unweit\\ Marburg\\ in\\ Hessen\\ \\(Kupferst.\\)\"",
                null);
        Set<String> terms = result.get("MD_TITLE");
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(1, terms.size());
        String term = terms.iterator().next();
        // The extracted term must be a properly closed phrase: must not end with \"
        Assertions.assertTrue(term.startsWith("\""), "Term must start with a quote");
        Assertions.assertTrue(term.endsWith("\""), "Term must end with a quote");
        Assertions.assertFalse(term.endsWith("\\\""), "Term must not end with an escaped quote (broken Solr syntax)");
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies skip discriminator value
     */
    @Test
    void extractSearchTermsFromQuery_shouldSkipDiscriminatorValue() {
        Map<String, Set<String>> result =
                SearchHelper.extractSearchTermsFromQuery("(MD_A:\"value1\" OR MD_B:\"value1\" OR MD_C:\"value2\" OR MD_D:\"value3\")", "value1");
        Assertions.assertEquals(3, result.size());
        {
            Set<String> terms = result.get("MD_C");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value2\""));
        }
        {
            Set<String> terms = result.get("MD_D");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("\"value3\""));
        }
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String)
     * @verifies throw IllegalArgumentException if query is null
     */
    @Test
    void extractSearchTermsFromQuery_shouldThrowIllegalArgumentExceptionIfQueryIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SearchHelper.extractSearchTermsFromQuery(null, null));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies add title terms field
     */
    @Test
    void extractSearchTermsFromQuery_shouldAddTitleTermsField() {
        Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery(
                "(MD_X:value1 OR MD_X:value2 OR (SUPERDEFAULT:value3 AND :value4:)) AND SUPERFULLTEXT:\"hello-world\""
                        + " AND SUPERUGCTERMS:\"comment\" AND NOT(MD_Y:value_not)",
                null);
        Set<String> terms = result.get(SearchHelper.TITLE_TERMS);
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(6, terms.size());
        Assertions.assertTrue(terms.contains("(value1)"));
        Assertions.assertTrue(terms.contains("(value2)"));
        Assertions.assertTrue(terms.contains("(value3)"));
        Assertions.assertTrue(terms.contains("(:value4:)"));
        Assertions.assertTrue(terms.contains("\"hello-world\""));
        Assertions.assertTrue(terms.contains("\"comment\""));

        result = SearchHelper.extractSearchTermsFromQuery(
                "(MD_X:(\"value1 value2\") OR (SUPERDEFAULT:(\"value3 :value4:\")) AND SUPERFULLTEXT:\"hello-world\""
                        + " AND SUPERUGCTERMS:\"comment\" AND NOT(MD_Y:value_not)",
                null);
        terms = result.get(SearchHelper.TITLE_TERMS);
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(4, terms.size());
        Assertions.assertTrue(terms.contains("\"value1 value2\""));
        Assertions.assertTrue(terms.contains("\"value3 :value4:\""));
        Assertions.assertTrue(terms.contains("\"hello-world\""));
        Assertions.assertTrue(terms.contains("\"comment\""));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies not remove truncation
     */
    @Test
    void extractSearchTermsFromQuery_shouldNotRemoveTruncation() {
        Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery("MD_A:*foo*", null);
        Assertions.assertEquals(2, result.size());
        {
            Set<String> terms = result.get("MD_A");
            Assertions.assertNotNull(terms);
            Assertions.assertEquals(1, terms.size());
            Assertions.assertTrue(terms.contains("*foo*"));
        }
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies remove proximity search tokens
     */
    @Test
    void extractSearchTermsFromQuery_shouldRemoveProximitySearchTokens() {
        Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery(
                "(MD_X:value1 OR MD_X:value2 OR (SUPERDEFAULT:value3 AND :value4:)) AND SUPERFULLTEXT:\"hello world\"~10"
                        + " AND SUPERUGCTERMS:\"comment\" AND NOT(MD_Y:value_not)",
                null);
        Set<String> terms = result.get(SolrConstants.FULLTEXT);
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(1, terms.size());
        Assertions.assertTrue(terms.contains("\"hello world\""));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies remove fuzzy search tokens
     */
    @Test
    void extractSearchTermsFromQuery_shouldRemoveFuzzySearchTokens() {
        Map<String, Set<String>> result = SearchHelper.extractSearchTermsFromQuery("(+(SUPERDEFAULT:((foo foo~1) (bar bar~1))))", null);
        Set<String> terms = result.get(SolrConstants.DEFAULT);
        Assertions.assertNotNull(terms);
        Assertions.assertEquals(2, terms.size());
        Assertions.assertTrue(terms.contains("foo"));
        Assertions.assertTrue(terms.contains("bar"));
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies remove range values
     */
    @Test
    void extractSearchTermsFromQuery_shouldRemoveRangeValues() {
        Map<String, Set<String>> result =
                SearchHelper.extractSearchTermsFromQuery("+(ISWORK:true ISANCHOR:true DOCTYPE:UGC) +MD_YEARPUBLISH:[2020 TO 2022]", null);
        {
            Set<String> terms = result.get("MD_YEARPUBLISH");
            Assertions.assertNull(terms);
        }
    }

    /**
     * @see SearchHelper#extractSearchTermsFromQuery(String,String)
     * @verifies remove operators from field names
     */
    @Test
    void extractSearchTermsFromQuery_shouldRemoveOperatorsFromFieldNames() {
        Map<String, Set<String>> result =
                SearchHelper.extractSearchTermsFromQuery(
                        " (+(SUPERDEFAULT:(berlin) SUPERFULLTEXT:(berlin) SUPERUGCTERMS:(berlin)) +(MD_AUTHOR:(karl)))",
                        null);
        Assertions.assertTrue(result.containsKey("MD_AUTHOR"));

    }

    /**
     * @see SearchHelper#generateCollectionBlacklistFilterSuffix()
     * @verifies return negated DC filter clauses for each blacklisted collection
     */
    @Test
    void generateCollectionBlacklistFilterSuffix_shouldReturnNegatedDCFilterClausesForEachBlacklistedCollection() {
        String suffix = SearchHelper.generateCollectionBlacklistFilterSuffix(SolrConstants.DC);
        Assertions.assertEquals(" -" + SolrConstants.DC + ":collection1 -" + SolrConstants.DC + ":collection2", suffix);
    }

    /**
     * @see SearchHelper#generateCollectionBlacklistFilterSuffix(String)
     * @verifies resolve facetified field to configured blacklist
     */
    @Test
    void generateCollectionBlacklistFilterSuffix_shouldResolveFacetifiedFieldToConfiguredBlacklist() {
        String suffix = SearchHelper.generateCollectionBlacklistFilterSuffix(SolrConstants.FACET_DC);
        Assertions.assertEquals(" -" + SolrConstants.DC + ":collection1 -" + SolrConstants.DC + ":collection2", suffix);
    }

    /**
     * @verifies return true for exact collection match and false for non matching collection
     */
    @Test
    void checkCollectionInBlacklist_shouldReturnTrueForExactCollectionMatchAndFalseForNonMatchingCollection() {
        {
            Set<String> blacklist = new HashSet<>(Collections.singletonList("a"));
            Assertions.assertTrue(SearchHelper.checkCollectionInBlacklist("a", blacklist, "."));
            Assertions.assertFalse(SearchHelper.checkCollectionInBlacklist("z", blacklist, "."));
        }
        {
            Set<String> blacklist = new HashSet<>(Collections.singletonList("a.b.c.d"));
            Assertions.assertTrue(SearchHelper.checkCollectionInBlacklist("a.b.c.d", blacklist, "."));
            Assertions.assertFalse(SearchHelper.checkCollectionInBlacklist("a.b.c.z", blacklist, "."));
        }
    }

    /**
     * @verifies return true when a parent collection in the blacklist matches the subcollection path
     */
    @Test
    void checkCollectionInBlacklist_shouldReturnTrueWhenAParentCollectionInTheBlacklistMatchesTheSubcollectionPath() {
        Set<String> blacklist = new HashSet<>(Collections.singletonList("a.b"));
        Assertions.assertTrue(SearchHelper.checkCollectionInBlacklist("a.b.c.d", blacklist, "."));
        Assertions.assertFalse(SearchHelper.checkCollectionInBlacklist("a.z", blacklist, "."));
    }

    /**
     * @verifies throw IllegalArgumentException if dc is null
     */
    @Test
    void checkCollectionInBlacklist_shouldThrowIllegalArgumentExceptionIfDcIsNull() {
        Set<String> blacklist = new HashSet<>(Collections.singletonList("a*"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> SearchHelper.checkCollectionInBlacklist(null, blacklist, "."));
    }

    /**
     * @see SearchHelper#checkCollectionInBlacklist(String,List)
     * @verifies throw IllegalArgumentException if blacklist is null
     */
    @Test
    void checkCollectionInBlacklist_shouldThrowIllegalArgumentExceptionIfBlacklistIsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SearchHelper.checkCollectionInBlacklist("a", null, "."));
    }

    /**
     * @verifies return field value filter suffix when discriminator value is set
     */
    @Test
    void getDiscriminatorFieldFilterSuffix_shouldReturnFieldValueFilterSuffixWhenDiscriminatorValueIsSet() throws Exception {
        NavigationHelper nh = new NavigationHelper();
        nh.setSubThemeDiscriminatorValue("val");
        Assertions.assertEquals(" +fie:val", SearchHelper.getDiscriminatorFieldFilterSuffix(nh, "fie"));
    }

    /**
     * @verifies return empty string if discriminator value is empty or hyphen
     */
    @Test
    void getDiscriminatorFieldFilterSuffix_shouldReturnEmptyStringIfDiscriminatorValueIsEmptyOrHyphen() throws Exception {
        NavigationHelper nh = new NavigationHelper();
        Assertions.assertEquals("", SearchHelper.getDiscriminatorFieldFilterSuffix(nh, "fie"));
        nh.setSubThemeDiscriminatorValue("-");
        Assertions.assertEquals("", SearchHelper.getDiscriminatorFieldFilterSuffix(nh, "fie"));
    }

    /**
     * @see SearchHelper#defacetifyField(String)
     * @verifies strip FACET_ prefix and map to original Solr field names including date fields
     */
    @Test
    void defacetifyField_shouldStripFACET_PrefixAndMapToOriginalSolrFieldNamesIncludingDateFields() {
        Assertions.assertEquals(SolrConstants.DC, SearchHelper.defacetifyField(SolrConstants.FACET_DC));
        Assertions.assertEquals(SolrConstants.DOCSTRCT, SearchHelper.defacetifyField("FACET_DOCSTRCT"));
        Assertions.assertEquals(SolrConstants.CALENDAR_YEAR, SearchHelper.defacetifyField("FACET_YEAR"));
        Assertions.assertEquals(SolrConstants.CALENDAR_MONTH, SearchHelper.defacetifyField("FACET_YEARMONTH"));
        Assertions.assertEquals(SolrConstants.CALENDAR_DAY, SearchHelper.defacetifyField("FACET_YEARMONTHDAY"));
        Assertions.assertEquals("MD_TITLE", SearchHelper.defacetifyField("FACET_TITLE"));
    }

    /**
     * @see SearchHelper#facetifyField(String)
     * @verifies add FACET_ prefix and strip UNTOKENIZED suffix while leaving MDNUM fields unchanged
     */
    @Test
    void facetifyField_shouldAddFACET_PrefixAndStripUNTOKENIZEDSuffixWhileLeavingMDNUMFieldsUnchanged() {
        Assertions.assertEquals(SolrConstants.FACET_DC, SearchHelper.facetifyField(SolrConstants.DC));
        Assertions.assertEquals("FACET_DOCSTRCT", SearchHelper.facetifyField(SolrConstants.DOCSTRCT));
        //        Assertions.assertEquals("FACET_SUPERDOCSTRCT", SearchHelper.facetifyField(SolrConstants.SUPERDOCSTRCT));
        Assertions.assertEquals("FACET_TITLE", SearchHelper.facetifyField("MD_TITLE_UNTOKENIZED"));
        Assertions.assertEquals("FACET_MD2_FOO", SearchHelper.facetifyField("MD2_FOO_UNTOKENIZED"));
        Assertions.assertEquals("MDNUM_NUMBER", SearchHelper.facetifyField("MDNUM_NUMBER"));
    }

    /**
     * @see SearchHelper#facetifyField(String)
     * @verifies leave bool fields unaltered
     */
    @Test
    void facetifyField_shouldLeaveBoolFieldsUnaltered() {
        Assertions.assertEquals("BOOL_FOO", SearchHelper.facetifyField("BOOL_FOO"));
    }

    /**
     * @see SearchHelper#facetifyField(String)
     * @verifies leave year month day fields unaltered
     */
    @Test
    void facetifyField_shouldLeaveYearMonthDayFieldsUnaltered() {
        Assertions.assertEquals(SolrConstants.CALENDAR_YEAR, SearchHelper.facetifyField(SolrConstants.CALENDAR_YEAR));
        Assertions.assertEquals(SolrConstants.CALENDAR_MONTH, SearchHelper.facetifyField(SolrConstants.CALENDAR_MONTH));
        Assertions.assertEquals(SolrConstants.CALENDAR_DAY, SearchHelper.facetifyField(SolrConstants.CALENDAR_DAY));
    }

    /**
     * @verifies convert each field in the list to its FACET_ prefixed equivalent
     */
    @Test
    void facetifyList_shouldConvertEachFieldInTheListToItsFACET_PrefixedEquivalent() {
        List<String> result = SearchHelper.facetifyList(Arrays.asList(new String[] { SolrConstants.DC, "MD_TITLE_UNTOKENIZED" }));
        Assertions.assertEquals(2, result.size());
        Assertions.assertEquals(SolrConstants.FACET_DC, result.get(0));
        Assertions.assertEquals("FACET_TITLE", result.get(1));
    }

    /**
     * @see SearchHelper#sortifyField(String)
     * @verifies convert field names to SORT_ or SORTNUM_ prefixed equivalents
     */
    @Test
    void sortifyField_shouldConvertFieldNamesToSORT_OrSORTNUM_PrefixedEquivalents() {
        Assertions.assertEquals("SORT_DC", SearchHelper.sortifyField(SolrConstants.DC));
        Assertions.assertEquals("SORT_DOCSTRCT", SearchHelper.sortifyField(SolrConstants.DOCSTRCT));
        Assertions.assertEquals("SORT_TITLE", SearchHelper.sortifyField("MD_TITLE_UNTOKENIZED"));
        Assertions.assertEquals("SORTNUM_YEAR", SearchHelper.sortifyField(SolrConstants.YEAR));
        Assertions.assertEquals("SORTNUM_FOO", SearchHelper.sortifyField("MDNUM_FOO"));
    }

    /**
     * @see SearchHelper#boostifyField(String)
     * @verifies convert MD field to BOOST field
     */
    @Test
    void boostifyField_shouldConvertMdFieldToBoostField() {
        Assertions.assertEquals("BOOST_TITLE", SearchHelper.boostifyField("MD_TITLE"));
        Assertions.assertEquals("BOOST_TITLE", SearchHelper.boostifyField("MD_TITLE_UNTOKENIZED"));
    }

    /**
     * @see SearchHelper#boostifyField(String)
     * @verifies leave non MD field unchanged
     */
    @Test
    void boostifyField_shouldLeaveNonMdFieldUnchanged() {
        Assertions.assertEquals(SolrConstants.FULLTEXT, SearchHelper.boostifyField(SolrConstants.FULLTEXT));
        Assertions.assertEquals("BOOST_TITLE", SearchHelper.boostifyField("BOOST_TITLE"));
    }

    /**
     * @verifies strip _UNTOKENIZED suffix from field name
     * @see SearchHelper#normalizeField(String)
     */
    @Test
    void normalizeField_shouldStrip_UNTOKENIZEDSuffixFromFieldName() {
        Assertions.assertEquals("MD_FOO", SearchHelper.normalizeField("MD_FOO_UNTOKENIZED"));
    }

    /**
     * @see SearchHelper#adaptField(String,String)
     * @verifies apply prefix correctly
     */
    @Test
    void adaptField_shouldApplyPrefixCorrectly() {
        Assertions.assertEquals("SORT_DC", SearchHelper.adaptField(SolrConstants.DC, "SORT_"));
        Assertions.assertEquals("SORT_FOO", SearchHelper.adaptField("MD_FOO", "SORT_"));
        Assertions.assertEquals("SORT_FOO", SearchHelper.adaptField("MD2_FOO", "SORT_"));
        Assertions.assertEquals("SORTNUM_FOO", SearchHelper.adaptField("MDNUM_FOO", "SORT_"));
        Assertions.assertEquals("SORT_FOO", SearchHelper.adaptField("NE_FOO", "SORT_"));
        Assertions.assertEquals("SORT_FOO", SearchHelper.adaptField("BOOL_FOO", "SORT_"));
    }

    /**
     * @see SearchHelper#adaptField(String,String)
     * @verifies not apply prefix to regular fields if empty
     */
    @Test
    void adaptField_shouldNotApplyPrefixToRegularFieldsIfEmpty() {
        Assertions.assertEquals("MD_FOO", SearchHelper.adaptField("MD_FOO", ""));
    }

    /**
     * @see SearchHelper#adaptField(String,String)
     * @verifies remove untokenized correctly
     */
    @Test
    void adaptField_shouldRemoveUntokenizedCorrectly() {
        Assertions.assertEquals("SORT_FOO", SearchHelper.adaptField("MD_FOO_UNTOKENIZED", "SORT_"));
    }

    /**
     * @see SearchHelper#adaptField(String,String)
     * @verifies not apply facet prefix to calendar fields
     */
    @Test
    void adaptField_shouldNotApplyFacetPrefixToCalendarFields() {
        Assertions.assertEquals(SolrConstants.CALENDAR_YEAR, SearchHelper.adaptField(SolrConstants.CALENDAR_YEAR, "FACET_"));
        Assertions.assertEquals(SolrConstants.CALENDAR_MONTH, SearchHelper.adaptField(SolrConstants.CALENDAR_MONTH, "FACET_"));
        Assertions.assertEquals(SolrConstants.CALENDAR_DAY, SearchHelper.adaptField(SolrConstants.CALENDAR_DAY, "FACET_"));
    }

    /**
     * @verifies add archive filter suffix
     * @see SearchHelper#getAllSuffixes
     */
    @Test
    void getAllSuffixes_shouldAddArchiveFilterSuffix() {
        String suffix = SearchHelper.getAllSuffixes(null, true, false, false, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertNotNull(suffix);
        assertTrue(suffix.contains(" -DOCTYPE:ARCHIVE"));
    }

    /**
     * @verifies add annotation status filter
     * @see SearchHelper#getAllSuffixes(HttpServletRequest, boolean, boolean, boolean, String)
     */
    @Test
    void getAllSuffixes_shouldAddAnnotationStatusFilter() {
        String filter = " -(DOCTYPE:ANNOTATION -ANNOTATION_STATUS:PUBLISHED)";
        Assertions.assertEquals(filter, SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX);

        // Without request and without any optional suffix
        String suffix = SearchHelper.getAllSuffixes(null, false, false, false, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertTrue(suffix.startsWith(filter), suffix);

        // The filter does not depend on the request or on any of the optional suffixes
        suffix = SearchHelper.getAllSuffixes(null, true, true, true, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertTrue(suffix.startsWith(filter), suffix);
    }

    /**
     * @verifies apply status filter inside join
     * @see SearchHelper#buildFinalQuery(String, boolean, HttpServletRequest, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldApplyStatusFilterInsideJoin() {
        String finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", false, null, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertTrue(finalQuery.startsWith(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)"
                + " -(DOCTYPE:ANNOTATION -ANNOTATION_STATUS:PUBLISHED)) (+*:* -*:*))"), finalQuery);
        Assertions.assertEquals(1, finalQuery.split("\\{!join", -1).length - 1, "filter must share the single join expression");

        // With boosting the join is embedded in _query_:"..." and the filter must stay inside
        finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", true, null, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertTrue(finalQuery.startsWith("+(_query_:\"" + SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)"
                + " -(DOCTYPE:ANNOTATION -ANNOTATION_STATUS:PUBLISHED)) (+*:* -*:*))"), finalQuery);
    }

    /**
     * @verifies add static suffix
     */
    @Test
    void getAllSuffixes_shouldAddStaticSuffix() {
        String suffix = SearchHelper.getAllSuffixes(null, false, true, false, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertNotNull(suffix);
        Assertions.assertTrue(suffix.contains(DataManager.getInstance().getConfiguration().getStaticQuerySuffix()));
    }

    /**
     * @verifies not add static suffix if not requested
     */
    @Test
    void getAllSuffixes_shouldNotAddStaticSuffixIfNotRequested() {
        String suffix = SearchHelper.getAllSuffixes(null, false, false, false, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertNotNull(suffix);
        Assertions.assertFalse(suffix.contains(DataManager.getInstance().getConfiguration().getStaticQuerySuffix()));
    }

    /**
     * @verifies add collection blacklist suffix
     * @see SearchHelper#getAllSuffixes()
     */
    @Test
    void getAllSuffixes_shouldAddCollectionBlacklistSuffix() {
        String suffix = SearchHelper.getAllSuffixes(null, false, false, true, IPrivilegeHolder.PRIV_LIST);
        Assertions.assertNotNull(suffix);
        Assertions.assertTrue(suffix.contains(" -" + SolrConstants.DC + ":collection1 -" + SolrConstants.DC + ":collection2"));
    }

    /**
     * @see SearchHelper#getScopeSuffixes(boolean, boolean, boolean)
     * @verifies add archive filter suffix
     */
    @Test
    void getScopeSuffixes_shouldAddArchiveFilterSuffix() {
        assertTrue(SearchHelper.getScopeSuffixes(true, false, false).contains(" -DOCTYPE:ARCHIVE"));
    }

    /**
     * @see SearchHelper#getScopeSuffixes(boolean, boolean, boolean)
     * @verifies add static suffix
     */
    @Test
    void getScopeSuffixes_shouldAddStaticSuffix() {
        assertTrue(SearchHelper.getScopeSuffixes(false, true, false).contains(DataManager.getInstance().getConfiguration().getStaticQuerySuffix()));
    }

    /**
     * @see SearchHelper#getScopeSuffixes(boolean, boolean, boolean)
     * @verifies add collection blacklist suffix
     */
    @Test
    void getScopeSuffixes_shouldAddCollectionBlacklistSuffix() {
        assertTrue(SearchHelper.getScopeSuffixes(false, false, true)
                .contains(" -" + SolrConstants.DC + ":collection1 -" + SolrConstants.DC + ":collection2"));
    }

    /**
     * @see SearchHelper#getScopeSuffixes(boolean, boolean, boolean)
     * @verifies not add access condition
     */
    @Test
    void getScopeSuffixes_shouldNotAddAccessCondition() {
        String suffix = SearchHelper.getScopeSuffixes(true, true, true);
        Assertions.assertFalse(suffix.contains(SolrConstants.ACCESSCONDITION), suffix);
        Assertions.assertEquals(suffix + SearchHelper.getFilterQuerySuffix(null, IPrivilegeHolder.PRIV_LIST),
                SearchHelper.getAllSuffixes(null, true, true, true, IPrivilegeHolder.PRIV_LIST));
    }

    /**
     * @see SearchHelper#getScopeSuffixes(boolean, boolean, boolean)
     * @verifies only hide unpublished annotations if nothing requested
     */
    @Test
    void getScopeSuffixes_shouldOnlyHideUnpublishedAnnotationsIfNothingRequested() {
        Assertions.assertEquals(SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX, SearchHelper.getScopeSuffixes(false, false, false));
    }

    /**
     * Regression test for the security fix preventing AccessCondition bypass on sessionless REST calls (e.g. POST /api/v1/index/query without a
     * JSESSIONID cookie). Before the fix getFilterQuerySuffix returned null in this case, which caused getAllSuffixes() to silently skip the
     * AccessCondition filter, leaking protected records.
     *
     * @see SearchHelper#getFilterQuerySuffix(HttpServletRequest, String)
     * @verifies compute personal filter suffix on the fly when no session is available
     */
    @Test
    void getFilterQuerySuffix_shouldComputePersonalFilterSuffixOnTheFlyWhenNoSessionIsAvailable() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(null);
        // Use a non-localhost IP to avoid the local-full-access shortcut in getPersonalFilterQuerySuffix.
        // The client IP is resolved via getRemoteAddr() (X-Forwarded-For is handled by RemoteIpValve, not app code).
        Mockito.when(request.getRemoteAddr()).thenReturn("8.8.8.8");

        String suffix = SearchHelper.getFilterQuerySuffix(request, IPrivilegeHolder.PRIV_LIST);

        Assertions.assertNotNull(suffix, "sessionless callers must not bypass the AccessCondition filter");
        assertTrue(suffix.contains(SolrConstants.ACCESSCONDITION),
                "expected ACCESSCONDITION filter in sessionless suffix but was: " + suffix);
        assertTrue(suffix.contains(SolrConstants.OPEN_ACCESS_VALUE),
                "expected OPENACCESS clause in sessionless suffix but was: " + suffix);
    }

    /**
     * Companion regression test verifying the bypass is closed at the higher-level entry point actually used by REST endpoints (getAllSuffixes), not
     * just the package-private helper.
     *
     * @see SearchHelper#getAllSuffixes(HttpServletRequest, boolean, boolean, boolean, String)
     * @verifies include AccessCondition filter in suffix when request has no session
     */
    @Test
    void getAllSuffixes_shouldIncludeAccessConditionFilterWhenRequestHasNoSession() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getSession(false)).thenReturn(null);
        // Non-localhost IP via getRemoteAddr() (X-Forwarded-For is handled by RemoteIpValve, not app code).
        Mockito.when(request.getRemoteAddr()).thenReturn("8.8.8.8");

        String suffix = SearchHelper.getAllSuffixes(request, false, false, false, IPrivilegeHolder.PRIV_LIST);

        Assertions.assertNotNull(suffix);
        assertTrue(suffix.contains(SolrConstants.ACCESSCONDITION),
                "expected ACCESSCONDITION filter in sessionless getAllSuffixes result but was: " + suffix);
        assertTrue(suffix.contains(SolrConstants.OPEN_ACCESS_VALUE),
                "expected OPENACCESS clause in sessionless getAllSuffixes result but was: " + suffix);
    }

    //    /**
    //     * @see SearchHelper#getAllSuffixes(HttpServletRequest,boolean,boolean,boolean,String)
    //     * @verifies add discriminator value suffix
    //     */
    //    @Test
    //    void getAllSuffixes_shouldAddDiscriminatorValueSuffix() {
    //        FacesContext facesContext = ContextMocker.mockFacesContext();
    //        ExternalContext externalContext = Mockito.mock(ExternalContext.class);
    //        Map<String, Object> sessionMap = new HashMap<>();
    //        Mockito.when(facesContext.getExternalContext())
    //                .thenReturn(externalContext);
    //        Mockito.when(externalContext.getSessionMap())
    //                .thenReturn(sessionMap);
    //
    //        try {
    //            NavigationHelper nh = new NavigationHelper();
    //            nh.setSubThemeDiscriminatorValue("dvalue");
    //            sessionMap.put("navigationHelper", nh);
    //
    //            String suffix = SearchHelper.getAllSuffixes(null, false, true);
    //            Assertions.assertNotNull(suffix);
    //            Assertions.assertTrue(suffix.contains(" AND " + DataManager.getInstance()
    //                    .getConfiguration()
    //                    .getSubthemeDiscriminatorField() + ":dvalue"));
    //        } finally {
    //            // Reset the mock because otherwise the discriminator value will persist for other tests
    //            Mockito.reset(externalContext);
    //        }
    //    }

    /**
     * @verifies combine search terms from multiple fields with OR into a single expand query string
     */
    @Test
    void generateExpandQuery_shouldCombineSearchTermsFromMultipleFieldsWithORIntoASingleExpandQueryString() {
        List<String> fields = Arrays.asList(new String[] { SolrConstants.DEFAULT, SolrConstants.FULLTEXT, SolrConstants.NORMDATATERMS,
                SolrConstants.UGCTERMS, SolrConstants.CMS_TEXT_ALL });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "one", "two" })));
        searchTerms.put(SolrConstants.FULLTEXT, new HashSet<>(Arrays.asList(new String[] { "two", "three" })));
        searchTerms.put(SolrConstants.NORMDATATERMS, new HashSet<>(Arrays.asList(new String[] { "four", "five" })));
        searchTerms.put(SolrConstants.UGCTERMS, new HashSet<>(Arrays.asList(new String[] { "six" })));
        searchTerms.put(SolrConstants.CMS_TEXT_ALL, new HashSet<>(Arrays.asList(new String[] { "seven" })));
        Assertions.assertEquals(
                " +(" + SolrConstants.DEFAULT + ":(one OR two) OR " + SolrConstants.FULLTEXT + ":(two OR three) OR " + SolrConstants.NORMDATATERMS
                        + ":(four OR five) OR " + SolrConstants.UGCTERMS + ":six OR " + SolrConstants.CMS_TEXT_ALL + ":seven)",
                SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    /**
     * @verifies return empty string if no fields match
     */
    @Test
    void generateExpandQuery_shouldReturnEmptyStringIfNoFieldsMatch() {
        List<String> fields = Arrays.asList(new String[] { SolrConstants.DEFAULT, SolrConstants.FULLTEXT, SolrConstants.NORMDATATERMS,
                SolrConstants.UGCTERMS, SolrConstants.CMS_TEXT_ALL });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put("MD_TITLE", new HashSet<>(Arrays.asList(new String[] { "one", "two" })));

        Assertions.assertEquals("", SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    /**
     * @verifies skip reserved fields
     */
    @Test
    void generateExpandQuery_shouldSkipReservedFields() {
        List<String> fields =
                Arrays.asList(new String[] { SolrConstants.DEFAULT, SolrConstants.FULLTEXT, SolrConstants.NORMDATATERMS, SolrConstants.UGCTERMS,
                        SolrConstants.CMS_TEXT_ALL, SolrConstants.PI_TOPSTRUCT, SolrConstants.PI_ANCHOR, SolrConstants.DC, SolrConstants.DOCSTRCT });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "one", "two" })));
        searchTerms.put(SolrConstants.FULLTEXT, new HashSet<>(Arrays.asList(new String[] { "two", "three" })));
        searchTerms.put(SolrConstants.NORMDATATERMS, new HashSet<>(Arrays.asList(new String[] { "four", "five" })));
        searchTerms.put(SolrConstants.UGCTERMS, new HashSet<>(Arrays.asList(new String[] { "six" })));
        searchTerms.put(SolrConstants.CMS_TEXT_ALL, new HashSet<>(Arrays.asList(new String[] { "seven" })));
        searchTerms.put(SolrConstants.PI_ANCHOR, new HashSet<>(Arrays.asList(new String[] { "eight" })));
        searchTerms.put(SolrConstants.PI_TOPSTRUCT, new HashSet<>(Arrays.asList(new String[] { "nine" })));
        Assertions.assertEquals(
                " +(" + SolrConstants.DEFAULT + ":(one OR two) OR " + SolrConstants.FULLTEXT + ":(two OR three) OR " + SolrConstants.NORMDATATERMS
                        + ":(four OR five) OR " + SolrConstants.UGCTERMS + ":six OR " + SolrConstants.CMS_TEXT_ALL + ":seven)",
                SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    /**
     * @verifies not escape asterisks
     */
    @Test
    void generateExpandQuery_shouldNotEscapeAsterisks() {
        List<String> fields = Arrays.asList(new String[] { SolrConstants.CALENDAR_DAY });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.CALENDAR_DAY, new HashSet<>(Arrays.asList(new String[] { "*", })));
        Assertions.assertEquals(" +(YEARMONTHDAY:*)", SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    /**
     * @verifies not escape truncation
     */
    @Test
    void generateExpandQuery_shouldNotEscapeTruncation() {
        List<String> fields = Arrays.asList(new String[] { SolrConstants.DEFAULT });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "foo*", })));
        Assertions.assertEquals(" +(DEFAULT:foo*)", SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    /**
     * @verifies escape reserved characters
     */
    @Test
    void generateExpandQuery_shouldEscapeReservedCharacters() {
        List<String> fields = Arrays.asList(new String[] { SolrConstants.DEFAULT });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "[one]", ":two:" })));
        Assertions.assertEquals(" +(DEFAULT:(\\[one\\] OR \\:two\\:))", SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    }

    //    /**
    //     * @see SearchHelper#generateExpandQuery(List,Map,boolean)
    //     * @verifies add quotation marks if phraseSearch is true
    //     */
    //    @Test
    //    void generateExpandQuery_shouldAddQuotationMarksIfPhraseSearchIsTrue() {
    //        List<String> fields = Arrays.asList(new String[] { SolrConstants.DEFAULT });
    //        Map<String, Set<String>> searchTerms = new HashMap<>();
    //        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "one two three" })));
    //        Assertions.assertEquals(" +(DEFAULT:\"one\\ two\\ three\")", SearchHelper.generateExpandQuery(fields, searchTerms, 0));
    //    }

    /**
     * @verifies append proximity search distance to phrase terms in FULLTEXT field
     */
    @Test
    void generateExpandQuery_shouldAppendProximitySearchDistanceToPhraseTermsInFULLTEXTField() {
        List<String> fields =
                Arrays.asList(new String[] { SolrConstants.DEFAULT, SolrConstants.FULLTEXT, SolrConstants.NORMDATATERMS, SolrConstants.UGCTERMS,
                        SolrConstants.CMS_TEXT_ALL, SolrConstants.PI_TOPSTRUCT, SolrConstants.PI_ANCHOR, SolrConstants.DC, SolrConstants.DOCSTRCT });
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>(Arrays.asList(new String[] { "one", "two" })));
        searchTerms.put(SolrConstants.FULLTEXT, new HashSet<>(Arrays.asList(new String[] { "\"two three\"" })));
        searchTerms.put(SolrConstants.NORMDATATERMS, new HashSet<>(Arrays.asList(new String[] { "four", "five" })));
        searchTerms.put(SolrConstants.UGCTERMS, new HashSet<>(Arrays.asList(new String[] { "six" })));
        searchTerms.put(SolrConstants.CMS_TEXT_ALL, new HashSet<>(Arrays.asList(new String[] { "seven" })));
        searchTerms.put(SolrConstants.PI_ANCHOR, new HashSet<>(Arrays.asList(new String[] { "eight" })));
        searchTerms.put(SolrConstants.PI_TOPSTRUCT, new HashSet<>(Arrays.asList(new String[] { "nine" })));
        Assertions.assertEquals(
                " +(" + SolrConstants.DEFAULT + ":(one OR two) OR " + SolrConstants.FULLTEXT + ":\"two three\"~10 OR " + SolrConstants.NORMDATATERMS
                        + ":(four OR five) OR " + SolrConstants.UGCTERMS + ":six OR " + SolrConstants.CMS_TEXT_ALL + ":seven)",
                SearchHelper.generateExpandQuery(fields, searchTerms, 10));

        searchTerms.clear();
        searchTerms.put(SolrConstants.FULLTEXT, new HashSet<>(Arrays.asList(new String[] { "\"two three\"" })));
        Assertions.assertEquals(
                " +(" + SolrConstants.FULLTEXT + ":\"two three\"~10)",
                SearchHelper.generateExpandQuery(fields, searchTerms, 10));
    }

    /**
     * @verifies generate a n d combined expand query from advanced search group items
     */
    @Test
    void generateAdvancedExpandQuery_shouldGenerateANDCombinedExpandQueryFromAdvancedSearchGroupItems() {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.setOperator(SearchQueryGroupOperator.AND);
        group.getQueryItems().get(0).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(0).setField("MD_FIELD");
        group.getQueryItems().get(0).setValue("val1");
        group.getQueryItems().get(1).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(1).setField(SolrConstants.TITLE);
        group.getQueryItems().get(1).setValue("foo bar");

        String result = SearchHelper.generateAdvancedExpandQuery(group, false);
        Assertions.assertEquals(" +(+(MD_FIELD:(val1)) +(MD_TITLE:(foo AND bar)))", result);
    }

    /**
     * @verifies append fuzzy operator to search terms when fuzzy mode enabled
     */
    @Test
    void generateAdvancedExpandQuery_shouldAppendFuzzyOperatorToSearchTermsWhenFuzzyModeEnabled() {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.getQueryItems().get(0).setField("MD_FIELD");
        group.getQueryItems().get(0).setValue("val2");
        group.getQueryItems().get(1).setOperator(SearchItemOperator.OR);
        group.getQueryItems().get(1).setField("MD_SHELFMARK");
        group.getQueryItems().get(1).setValue("bla blup");

        String result = SearchHelper.generateAdvancedExpandQuery(group, true);
        Assertions.assertEquals(" +(+(MD_FIELD:((val2 val2~1))) (MD_SHELFMARK:((bla) AND (blup blup~1))))", result);
    }

    /**
     * @verifies skip reserved fields
     */
    @Test
    void generateAdvancedExpandQuery_shouldSkipReservedFields() {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.getQueryItems().add(new SearchQueryItem());
        group.getQueryItems().add(new SearchQueryItem());
        group.getQueryItems().add(new SearchQueryItem());
        Assertions.assertEquals(6, group.getQueryItems().size());

        group.setOperator(SearchQueryGroupOperator.AND);
        group.getQueryItems().get(0).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(0).setField(SolrConstants.DOCSTRCT);
        group.getQueryItems().get(0).setValue("Monograph");
        group.getQueryItems().get(1).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(1).setField(SolrConstants.PI_TOPSTRUCT);
        group.getQueryItems().get(1).setValue("PPN123");
        group.getQueryItems().get(2).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(2).setField(SolrConstants.DC);
        group.getQueryItems().get(2).setValue("co1");
        group.getQueryItems().get(3).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(3).setField("MD_FIELD");
        group.getQueryItems().get(3).setValue("val");
        group.getQueryItems().get(4).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(4).setField(SolrConstants.BOOKMARKS);
        group.getQueryItems().get(4).setValue("bookmarklist");
        group.getQueryItems().get(5).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(5).setField(SolrConstants.PI_ANCHOR);
        group.getQueryItems().get(5).setValue("PPN000");

        String result = SearchHelper.generateAdvancedExpandQuery(group, false);
        Assertions.assertEquals(" +(+(MD_FIELD:(val)))", result);
    }

    /**
     * @verifies skip CALENDAR_DAY item so expand does not pick up unrelated pages of date matching parents
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup, boolean)
     */
    @Test
    void generateAdvancedExpandQuery_shouldSkipCalendarDayItem() {
        // Reproduces the searchInRecord scenario (ALL:abschied + YEARMONTHDAY:[range] within a newspaper):
        // the date filter is already applied by the parent-level main query, so CALENDAR_DAY must not
        // end up in the expand.q — otherwise its nested IDDOC->IDDOC_OWNER join would match every page
        // of every date-matching issue and add spurious sub-hits for pages that don't contain the term.
        SearchQueryGroup group = new SearchQueryGroup(
                DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.setOperator(SearchQueryGroupOperator.AND);
        group.getQueryItems().get(0).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(0).setField(SolrConstants.FULLTEXT);
        group.getQueryItems().get(0).setValue("abschied");
        group.getQueryItems().get(1).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(1).setField(SolrConstants.CALENDAR_DAY);
        group.getQueryItems().get(1).setValue("01.08.1878");
        group.getQueryItems().get(1).setValue2("08.09.1878");

        String result = SearchHelper.generateAdvancedExpandQuery(group, false);
        Assertions.assertFalse(result.contains(SolrConstants.CALENDAR_DAY),
                "CALENDAR_DAY must be skipped in expand.q but was: " + result);
        Assertions.assertFalse(result.contains("{!join from=IDDOC to=IDDOC_OWNER}"),
                "Nested IDDOC join must be skipped in expand.q but was: " + result);
        Assertions.assertTrue(result.contains("abschied"),
                "Text term must still be present in expand.q, was: " + result);
    }

    /**
     * @verifies switch to OR operator on fulltext items
     */
    @Test
    void generateAdvancedExpandQuery_shouldSwitchToOROperatorOnFulltextItems() {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.setOperator(SearchQueryGroupOperator.AND);
        group.getQueryItems().get(0).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(0).setField("MD_FIELD");
        group.getQueryItems().get(0).setValue("val1");
        group.getQueryItems().get(1).setOperator(SearchItemOperator.AND);
        group.getQueryItems().get(1).setField(SolrConstants.FULLTEXT);
        group.getQueryItems().get(1).setValue("foo bar");

        // Precise child hits are enabled in the test config, so explicitly test the variant without them
        String result = SearchHelper.generateAdvancedExpandQuery(group, false, false);
        Assertions.assertEquals(" +((MD_FIELD:(val1)) (FULLTEXT:(foo AND bar)))", result);
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies generate precise expand query for metadata and fulltext items
     */
    @Test
    void generateAdvancedExpandQuery_shouldGeneratePreciseExpandQueryForMetadataAndFulltextItems() {
        SearchQueryGroup group = createExpandQueryTestGroup("foo bar", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);

        String docstructQuery = "+DOCTYPE:DOCSTRCT +(MD_FIELD:(val1)) +(SUPERFULLTEXT:(foo AND bar) FULLTEXT:(foo AND bar))";
        Assertions.assertEquals(" +((" + docstructQuery + ") (+(FULLTEXT:(foo AND bar)) +_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}"
                + docstructQuery + " " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"))",
                SearchHelper.generateAdvancedExpandQuery(group, false, true));
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies escape phrase inside nested join query
     */
    @Test
    void generateAdvancedExpandQuery_shouldEscapePhraseInsideNestedJoinQuery() {
        SearchQueryGroup group =
                createExpandQueryTestGroup("\"fritz rotter\"", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);

        String result = SearchHelper.generateAdvancedExpandQuery(group, false, true);
        Assertions.assertTrue(
                result.startsWith(" +((+DOCTYPE:DOCSTRCT +(MD_FIELD:(val1)) +(SUPERFULLTEXT:\"fritz rotter\" FULLTEXT:\"fritz rotter\"))"), result);
        Assertions.assertTrue(result.endsWith("(+(FULLTEXT:\"fritz rotter\") +_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}"
                + "+DOCTYPE:DOCSTRCT +(MD_FIELD:(val1)) +(SUPERFULLTEXT:\\\"fritz rotter\\\" FULLTEXT:\\\"fritz rotter\\\") "
                + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"))"), result);
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies keep not operator in precise expand query
     */
    @Test
    void generateAdvancedExpandQuery_shouldKeepNotOperatorInPreciseExpandQuery() {
        SearchQueryGroup group = createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);
        group.getQueryItems().get(2).setField("MD_OTHER");
        group.getQueryItems().get(2).setValue("val2");
        group.getQueryItems().get(2).setOperator(SearchItemOperator.NOT);

        String docstructQuery = "+DOCTYPE:DOCSTRCT +(MD_FIELD:(val1)) +(SUPERFULLTEXT:(foo) FULLTEXT:(foo)) -(MD_OTHER:(val2))";
        Assertions.assertEquals(" +((" + docstructQuery + ") (+(FULLTEXT:(foo)) +_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}"
                + docstructQuery + " " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"))",
                SearchHelper.generateAdvancedExpandQuery(group, false, true));
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies fall back to or operator if precise child hits unavailable
     */
    @Test
    void generateAdvancedExpandQuery_shouldFallBackToOrOperatorIfPreciseChildHitsUnavailable() {
        SearchQueryGroup group = createExpandQueryTestGroup("foo bar", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);
        Assertions.assertEquals(" +((MD_FIELD:(val1)) (FULLTEXT:(foo AND bar)))", SearchHelper.generateAdvancedExpandQuery(group, false, false));
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies fall back to or operator if all fields item present
     */
    @Test
    void generateAdvancedExpandQuery_shouldFallBackToOrOperatorIfAllFieldsItemPresent() {
        SearchQueryGroup group = createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);
        group.getQueryItems().get(2).setField(SearchHelper.SEARCH_FILTER_ALL_FIELD);
        group.getQueryItems().get(2).setValue("bar");
        group.getQueryItems().get(2).setOperator(SearchItemOperator.AND);

        String result = SearchHelper.generateAdvancedExpandQuery(group, false, true);
        Assertions.assertFalse(result.contains(SolrConstants.IDDOC_OWNERS), result);
        Assertions.assertTrue(result.startsWith(" +((MD_FIELD:(val1)) (FULLTEXT:(foo))"), result);
    }

    /**
     * @see SearchHelper#generateAdvancedExpandQuery(SearchQueryGroup,boolean,boolean)
     * @verifies fall back to or operator if only fulltext items present
     */
    @Test
    void generateAdvancedExpandQuery_shouldFallBackToOrOperatorIfOnlyFulltextItemsPresent() {
        SearchQueryGroup group =
                createExpandQueryTestGroup("foo", SearchItemOperator.AND, SolrConstants.FULLTEXT, "bar", SearchItemOperator.AND);
        Assertions.assertEquals(" +((FULLTEXT:(bar)) (FULLTEXT:(foo)))", SearchHelper.generateAdvancedExpandQuery(group, false, true));
    }

    /**
     * @see SearchHelper#isPreciseExpandQueryApplicable(SearchQueryGroup)
     * @verifies return true for and metadata and and fulltext items
     */
    @Test
    void isPreciseExpandQueryApplicable_shouldReturnTrueForAndMetadataAndAndFulltextItems() {
        Assertions.assertTrue(SearchHelper.isPreciseExpandQueryApplicable(
                createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND)));
    }

    /**
     * @see SearchHelper#isPreciseExpandQueryApplicable(SearchQueryGroup)
     * @verifies return false if no metadata item
     */
    @Test
    void isPreciseExpandQueryApplicable_shouldReturnFalseIfNoMetadataItem() {
        // Metadata item only excludes values, so there is no positive structure element criterion
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(
                createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.NOT)));
        // Reserved fields don't count as metadata
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(
                createExpandQueryTestGroup("foo", SearchItemOperator.AND, SolrConstants.PI_TOPSTRUCT, "PPN123", SearchItemOperator.AND)));
    }

    /**
     * @see SearchHelper#isPreciseExpandQueryApplicable(SearchQueryGroup)
     * @verifies return false if fulltext item not and
     */
    @Test
    void isPreciseExpandQueryApplicable_shouldReturnFalseIfFulltextItemNotAnd() {
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(
                createExpandQueryTestGroup("foo", SearchItemOperator.OR, "MD_FIELD", "val1", SearchItemOperator.AND)));
    }

    /**
     * @see SearchHelper#isPreciseExpandQueryApplicable(SearchQueryGroup)
     * @verifies return false if all fields item present
     */
    @Test
    void isPreciseExpandQueryApplicable_shouldReturnFalseIfAllFieldsItemPresent() {
        SearchQueryGroup group = createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);
        group.getQueryItems().get(2).setField(SolrConstants.UGCTERMS);
        group.getQueryItems().get(2).setValue("bar");
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(group));

        group.getQueryItems().get(2).setField(SearchHelper.SEARCH_FILTER_ALL_FIELD);
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(group));
    }

    /**
     * @see SearchHelper#isPreciseExpandQueryApplicable(SearchQueryGroup)
     * @verifies ignore items without value
     */
    @Test
    void isPreciseExpandQueryApplicable_shouldIgnoreItemsWithoutValue() {
        // An empty all-fields item (e.g. from the default item list) must not prevent the precise expand query
        SearchQueryGroup group = createExpandQueryTestGroup("foo", SearchItemOperator.AND, "MD_FIELD", "val1", SearchItemOperator.AND);
        group.getQueryItems().get(2).setField(SearchHelper.SEARCH_FILTER_ALL_FIELD);
        group.getQueryItems().get(2).setValue("");
        Assertions.assertTrue(SearchHelper.isPreciseExpandQueryApplicable(group));

        // A metadata item without value doesn't count as a structure element criterion
        group.getQueryItems().get(0).setValue("");
        Assertions.assertFalse(SearchHelper.isPreciseExpandQueryApplicable(group));
    }

    /**
     * @see SearchHelper#escapeForNestedQuery(String)
     * @verifies escape backslashes and quotation marks
     */
    @Test
    void escapeForNestedQuery_shouldEscapeBackslashesAndQuotationMarks() {
        Assertions.assertEquals("+(MD_FIELD:\\\"a\\\\:b\\\")", SearchHelper.escapeForNestedQuery("+(MD_FIELD:\"a\\:b\")"));
    }

    /**
     * @see SearchHelper#escapeForNestedQuery(String)
     * @verifies return empty string if query null
     */
    @Test
    void escapeForNestedQuery_shouldReturnEmptyStringIfQueryNull() {
        Assertions.assertEquals("", SearchHelper.escapeForNestedQuery(null));
    }

    /**
     * Returns a precise expand query in the form it is generated and persisted, with the given structure element query in its owner join.
     */
    private static String persistedPreciseExpandQuery(String docstructQuery) {
        return " +((" + docstructQuery + ") (+(FULLTEXT:(foo)) +_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}"
                + SearchHelper.escapeForNestedQuery(docstructQuery) + " " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"))";
    }

    /**
     * @see SearchHelper#applyOwnerJoin(IndexAccess,String)
     * @verifies build owner join with access condition of index
     */
    @Test
    void applyOwnerJoin_shouldBuildOwnerJoinWithAccessConditionOfIndex() {
        IndexAccess index = IndexAccess.anonymous();
        String docstructQuery = "+DOCTYPE:DOCSTRCT +(MD_TITLE:\"a \\\"b\\\" c\")";
        String expected = " +((" + docstructQuery + ") (+(FULLTEXT:(foo)) +"
                + index.joinQuery("IDDOC", "IDDOC_OWNERS", docstructQuery + SearchHelper.getScopeSuffixes(false, true, true)) + "))";
        Assertions.assertFalse(index.joinCondition().isEmpty());
        Assertions.assertEquals(expected, SearchHelper.applyOwnerJoin(index, persistedPreciseExpandQuery(docstructQuery)));
    }

    /**
     * @see SearchHelper#applyOwnerJoin(IndexAccess,String)
     * @verifies keep scope suffixes inside owner join
     */
    @Test
    void applyOwnerJoin_shouldKeepScopeSuffixesInsideOwnerJoin() {
        String result = SearchHelper.applyOwnerJoin(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION),
                persistedPreciseExpandQuery("+DOCTYPE:DOCSTRCT +(MD_TITLE:a)"));
        Assertions.assertTrue(result.contains(SearchHelper.escapeForNestedQuery("+DOCTYPE:DOCSTRCT +(MD_TITLE:a)"
                + SearchHelper.getScopeSuffixes(false, true, true))), result);
        Assertions.assertFalse(result.contains(SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX), result);
    }

    /**
     * @see SearchHelper#applyOwnerJoin(IndexAccess,String)
     * @verifies return empty string if placeholder outside owner join
     */
    @Test
    void applyOwnerJoin_shouldReturnEmptyStringIfPlaceholderOutsideOwnerJoin() {
        IndexAccess index = IndexAccess.anonymous();
        Assertions.assertEquals("", SearchHelper.applyOwnerJoin(index, "+(FULLTEXT:foo) " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX));
        Assertions.assertEquals("", SearchHelper.applyOwnerJoin(index,
                SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + persistedPreciseExpandQuery("+DOCTYPE:DOCSTRCT +(MD_TITLE:a)")));
        Assertions.assertEquals("", SearchHelper.applyOwnerJoin(index,
                persistedPreciseExpandQuery("+DOCTYPE:DOCSTRCT +(MD_TITLE:a)") + " " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX));
    }

    /**
     * @see SearchHelper#applyOwnerJoin(IndexAccess,String)
     * @verifies return empty string if inner query has an unexpected escape sequence
     */
    @Test
    void applyOwnerJoin_shouldReturnEmptyStringIfInnerQueryHasAnUnexpectedEscapeSequence() {
        String expandQuery = " +((+DOCTYPE:DOCSTRCT) (+(FULLTEXT:(foo)) +_query_:\"{!join from=IDDOC to=IDDOC_OWNERS}"
                + "+DOCTYPE:DOCSTRCT +MD_TITLE:a\\:b " + SearchHelper.PLACEHOLDER_NESTED_FILTER_SUFFIX + "\"))";
        Assertions.assertEquals("", SearchHelper.applyOwnerJoin(IndexAccess.anonymous(), expandQuery));
    }

    /**
     * @see SearchHelper#applyOwnerJoin(IndexAccess,String)
     * @verifies return query unchanged if no placeholder
     */
    @Test
    void applyOwnerJoin_shouldReturnQueryUnchangedIfNoPlaceholder() {
        IndexAccess index = IndexAccess.anonymous();
        Assertions.assertEquals(" +(MD_FIELD:(val1))", SearchHelper.applyOwnerJoin(index, " +(MD_FIELD:(val1))"));
        Assertions.assertNull(SearchHelper.applyOwnerJoin(index, null));
    }

    /**
     * @see SearchHelper#prepareExpandQuery(IndexAccess,String)
     * @verifies return query unchanged if no placeholder
     */
    @Test
    void prepareExpandQuery_shouldReturnQueryUnchangedIfNoPlaceholder() {
        IndexAccess index = IndexAccess.anonymous();
        Assertions.assertEquals(" +((MD_FIELD:(val1)) (FULLTEXT:(foo)))",
                SearchHelper.prepareExpandQuery(index, " +((MD_FIELD:(val1)) (FULLTEXT:(foo)))"));
        Assertions.assertEquals("", SearchHelper.prepareExpandQuery(index, ""));
        Assertions.assertNull(SearchHelper.prepareExpandQuery(index, null));
    }

    /**
     * Creates an advanced search group with a metadata item (index 0), a full-text item (index 1) and an empty third item (index 2).
     *
     * @param fulltextValue value of the full-text item
     * @param fulltextOperator operator of the full-text item
     * @param otherField field of the first item
     * @param otherValue value of the first item
     * @param otherOperator operator of the first item
     * @return {@link SearchQueryGroup}
     */
    private static SearchQueryGroup createExpandQueryTestGroup(String fulltextValue, SearchItemOperator fulltextOperator, String otherField,
            String otherValue, SearchItemOperator otherOperator) {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en"), null);
        group.setOperator(SearchQueryGroupOperator.AND);
        group.getQueryItems().get(0).setField(otherField);
        group.getQueryItems().get(0).setValue(otherValue);
        group.getQueryItems().get(0).setOperator(otherOperator);
        group.getQueryItems().get(1).setField(SolrConstants.FULLTEXT);
        group.getQueryItems().get(1).setValue(fulltextValue);
        group.getQueryItems().get(1).setOperator(fulltextOperator);
        group.getQueryItems().get(2).setValue("");
        return group;
    }

    /**
     * @verifies put item sequences with same field into common parentheses
     */
    @Test
    void generateAdvancedExpandQuery_shouldPutItemSequencesWithSameFieldIntoCommonParentheses() {
        SearchQueryGroup group = new SearchQueryGroup(DataManager.getInstance()
                .getConfiguration()
                .getAdvancedSearchFields("person", false, BeanUtils.getLocale().getLanguage()), "person");
        Assertions.assertTrue(group.addNewQueryItem(group.getQueryItems().get(0).getField(), 0));
        group.getQueryItems().get(0).setValue("person1");
        group.getQueryItems().get(0).setDisplaySelectItems(false);
        group.getQueryItems().get(0).setOperator(SearchItemOperator.OR);
        group.getQueryItems().get(1).setValue("person2");
        group.getQueryItems().get(1).setDisplaySelectItems(false);
        group.getQueryItems().get(1).setOperator(SearchItemOperator.OR);

        Assertions.assertEquals(" +((MD_NAME:(person1)) (MD_NAME:(person2)))", SearchHelper.generateAdvancedExpandQuery(group, false));

        // Removing the value from one of the group items should trigger the finalization of the group query correctly
        group.getQueryItems().get(1).setValue("");
        Assertions.assertEquals(" +((MD_NAME:(person1)))", SearchHelper.generateAdvancedExpandQuery(group, false));

    }

    /**
     * @verifies create workbook with query header row and PI label columns for matching records
     */
    @Test
    void exportSearchAsExcel_shouldCreateWorkbookWithQueryHeaderRowAndPILabelColumnsForMatchingRecords() throws Exception {
        TestUtils.mockFacesContext();

        String query = "DOCSTRCT:monograph AND MD_YEARPUBLISH:18*";
        Map<String, String> expectedLabels = new HashMap<>();
        for (SolrDocument doc : IndexAccess.filtered().search(query, Arrays.asList(SolrConstants.PI, SolrConstants.LABEL))) {
            expectedLabels.put((String) doc.getFieldValue(SolrConstants.PI), (String) doc.getFieldValue(SolrConstants.LABEL));
        }
        Assertions.assertFalse(expectedLabels.isEmpty(), "test index must contain monographs published in the 19th century");

        try (SXSSFWorkbook wb = new SXSSFWorkbook(expectedLabels.size() + 10)) {
            SearchHelper.exportSearchAsExcel(wb, query, query, Collections.singletonList(new StringPair("SORT_YEARPUBLISH", "asc")), null,
                    null, new HashMap<String, Set<String>>(), Locale.ENGLISH, 0);
            Assertions.assertEquals(1, wb.getNumberOfSheets());
            SXSSFSheet sheet = wb.getSheetAt(0);
            // Query row, column header row and one row per record
            Assertions.assertEquals(expectedLabels.size() + 2, sheet.getPhysicalNumberOfRows());
            {
                SXSSFRow row = sheet.getRow(0);
                Assertions.assertEquals(2, row.getPhysicalNumberOfCells());
                Assertions.assertEquals("Query:", row.getCell(0).getRichStringCellValue().toString());
                Assertions.assertEquals(query, row.getCell(1).getRichStringCellValue().toString());
            }
            {
                SXSSFRow row = sheet.getRow(1);
                Assertions.assertEquals("Persistent identifier", row.getCell(0).getRichStringCellValue().toString());
                Assertions.assertEquals("Label", row.getCell(1).getRichStringCellValue().toString());
            }
            Map<String, String> actualLabels = new HashMap<>();
            for (int i = 2; i < sheet.getPhysicalNumberOfRows(); ++i) {
                SXSSFRow row = sheet.getRow(i);
                Assertions.assertEquals(2, row.getPhysicalNumberOfCells());
                actualLabels.put(row.getCell(0).getRichStringCellValue().toString(), row.getCell(1).getRichStringCellValue().toString());
            }
            Assertions.assertEquals(expectedLabels, actualLabels);
        }
    }

    /**
     * @verifies return correct hit for aggregated search
     */
    @Test
    void getBrowseElement_shouldReturnCorrectHitForAggregatedSearch() throws Exception {
        TestUtils.mockFacesContext();

        String rawQuery = SolrConstants.IDDOC + ":*";
        List<SearchHit> hits =
                SearchHelper.searchWithAggregation(SearchHelper.buildFinalQuery(rawQuery, true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT),
                        0, 10, null, null, null, null, null, null, null, Locale.ENGLISH, false, 0);
        Assertions.assertNotNull(hits);
        Assertions.assertEquals(10, hits.size());
        for (int i = 0; i < 10; ++i) {
            BrowseElement bi = SearchHelper.getBrowseElement(rawQuery, i, null, null, null, null, Locale.ENGLISH, 0);
            Assertions.assertEquals(hits.get(i).getBrowseElement().getIddoc(), bi.getIddoc());
        }
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String,Set)
     * @verifies apply highlighting for all terms
     */
    @Test
    void applyHighlightingToPhrase_shouldApplyHighlightingForAllTerms() {
        {
            String phrase = "FOO BAR Foo Bar foo bar";
            Set<String> terms = new HashSet<>();
            terms.add("foo");
            terms.add("bar");
            String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
            Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "FOO" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                    + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "BAR" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                    + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                    + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                    + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                    + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END, highlightedPhrase);
        }
        {
            String phrase = "Γ qu 4";
            Set<String> terms = new HashSet<>();
            terms.add("Γ qu 4");
            String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
            Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Γ qu 4" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END,
                    highlightedPhrase);
        }
        {
            String phrase = "Auszehrung (Tuberkulose)";
            Set<String> terms = new HashSet<>();
            terms.add("Auszehrung  Tuberkulose");
            String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
            Assertions.assertEquals(
                    SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Auszehrung (Tuberkulose" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + ")",
                    highlightedPhrase);
        }
        {
            String phrase = "Brauti, Margrete Gunnarsdotter";
            Set<String> terms = new HashSet<>();
            terms.add("\"Brauti, Margrete Gunnarsdotter\"");
            String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
            Assertions.assertEquals(
                    SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Brauti, Margrete Gunnarsdotter" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END,
                    highlightedPhrase);
        }
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String, Set<String>)
     * @verifies ignore diacritics for hightlighting
     */
    @Test
    void applyHighlightingToPhrase_shouldIgnoreDiacriticsForHightlighting() {
        String phrase = "Širvintos";
        Set<String> terms = new HashSet<>();
        terms.add("sirvintos");
        String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
        //        System.out.println(highlightedPhrase);
        Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + phrase + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END, highlightedPhrase);
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String, Set<String>)
     * @verifies highlight terms containing escaped special characters
     */
    @Test
    void applyHighlightingToPhrase_shouldHighlightTermsContainingEscapedSpecialCharacters() {
        String phrase = "David Ben-Gurion";
        String expected = "David " + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Ben-Gurion" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END;
        // Advanced search emits quoted phrases with Solr-escaped hyphens, e.g. "ben\-gurion"
        Assertions.assertEquals(expected, SearchHelper.applyHighlightingToPhrase(phrase, new HashSet<>(List.of("\"ben\\-gurion\""))));
        // Regular search emits the bare term; must keep working
        Assertions.assertEquals(expected, SearchHelper.applyHighlightingToPhrase(phrase, new HashSet<>(List.of("ben-gurion"))));
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String,Set)
     * @verifies skip single character terms
     */
    @Test
    void applyHighlightingToPhrase_shouldSkipSingleCharacterTerms() {
        String phrase = "FOO BAR Foo Bar foo bar";
        Set<String> terms = new HashSet<>();
        terms.add("o");
        String highlightedPhrase = SearchHelper.applyHighlightingToPhrase(phrase, terms);
        Assertions.assertEquals(phrase, highlightedPhrase);
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String,String)
     * @verifies apply highlighting to all occurrences of term
     */
    @Test
    void applyHighlightingToPhrase_shouldApplyHighlightingToAllOccurrencesOfTerm() {
        String phrase = "FOO BAR Foo Bar foo bar";
        String highlightedPhrase1 = SearchHelper.applyHighlightingToPhrase(phrase, "foo");
        Assertions.assertEquals(
                SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "FOO" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " BAR "
                        + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " Bar "
                        + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " bar",
                highlightedPhrase1);
        String highlightedPhrase2 = SearchHelper.applyHighlightingToPhrase(highlightedPhrase1, "bar");
        Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "FOO" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "BAR" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END, highlightedPhrase2);
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String,String)
     * @verifies ignore special characters
     */
    @Test
    void applyHighlightingToPhrase_shouldIgnoreSpecialCharacters() {
        String phrase = "FOO BAR Foo Bar foo bar";
        String highlightedPhrase1 = SearchHelper.applyHighlightingToPhrase(phrase, "foo-bar");
        Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "FOO BAR" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "Foo Bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END + " "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo bar" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END, highlightedPhrase1);
    }

    /**
     * @see SearchHelper#applyHighlightingToPhrase(String,String)
     * @verifies not add highlighting to hyperlink urls
     */
    @Test
    void applyHighlightingToPhrase_shouldNotAddHighlightingToHyperlinkUrls() {
        String phrase = "foo <a href=\"https://example.com/foo\">foo</a> foo";
        String highlightedPhrase1 = SearchHelper.applyHighlightingToPhrase(phrase, "foo");
        Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END
                + " <a href=\"https://example.com/foo\">foo</a> "
                + SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END, highlightedPhrase1);
    }

    /**
     * @see SearchHelper#applyHighlightingToTerm(String)
     * @verifies add span correctly
     */
    @Test
    void applyHighlightingToTerm_shouldAddSpanCorrectly() {
        Assertions.assertEquals(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END,
                SearchHelper.applyHighlightingToTerm("foo"));
    }

    /**
     * @see SearchHelper#replaceHighlightingPlaceholders(String)
     * @verifies replace placeholders with html tags
     */
    @Test
    void replaceHighlightingPlaceholders_shouldReplacePlaceholdersWithHtmlTags() {
        Assertions.assertEquals("<mark class=\"search-list--highlight\">foo</mark>", SearchHelper
                .replaceHighlightingPlaceholders(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END));
    }

    /**
     * @see SearchHelper#removeHighlightingPlaceholders(String)
     * @verifies replace placeholders with empty strings
     */
    @Test
    void removeHighlightingPlaceholders_shouldReplacePlaceholdersWithEmptyStrings() {
        Assertions.assertEquals("foo", SearchHelper
                .removeHighlightingPlaceholders(SearchHelper.PLACEHOLDER_HIGHLIGHTING_START + "foo" + SearchHelper.PLACEHOLDER_HIGHLIGHTING_END));
    }

    /**
     * @see SearchHelper#prepareQuery(String,String)
     * @verifies wrap non null query in parentheses
     */
    @Test
    void prepareQuery_shouldWrapNonNullQueryInParentheses() {
        Assertions.assertEquals("(FOO:bar)", SearchHelper.prepareQuery("FOO:bar", null));
    }

    /**
     * @see SearchHelper#prepareQuery(String,String)
     * @verifies return discriminator query when input query is null and fall back to default when both are empty
     */
    @Test
    void prepareQuery_shouldReturnDiscriminatorQueryWhenInputQueryIsNullAndFallBackToDefaultWhenBothAreEmpty() {
        Assertions.assertEquals("(ISWORK:true OR ISANCHOR:true) AND BLA:blup",
                SearchHelper.prepareQuery(null, "(ISWORK:true OR ISANCHOR:true) AND BLA:blup"));
        Assertions.assertEquals("+(ISWORK:true ISANCHOR:true)", SearchHelper.prepareQuery(null, ""));
    }

    /**
     * @see SearchHelper#parseSortString(String,NavigationHelper)
     * @verifies parse semicolon separated sort string into list of sort fields
     */
    @Test
    void parseSortString_shouldParseSemicolonSeparatedSortStringIntoListOfSortFields() {
        String sortString = "!SORT_1;SORT_2;SORT_3";
        Assertions.assertEquals(3, SearchHelper.parseSortString(sortString, null).size());
    }

    /**
     * @see SearchHelper#cleanUpSearchTerm(String)
     * @verifies strip parentheses from the search term
     */
    @Test
    void cleanUpSearchTerm_shouldStripParenthesesFromTheSearchTerm() {
        Assertions.assertEquals("a", SearchHelper.cleanUpSearchTerm("(a)"));
    }

    /**
     * @see SearchHelper#cleanUpSearchTerm(String)
     * @verifies remove trailing punctuation
     */
    @Test
    void cleanUpSearchTerm_shouldRemoveTrailingPunctuation() {
        Assertions.assertEquals("a", SearchHelper.cleanUpSearchTerm("a,:;"));
    }

    /**
     * @see SearchHelper#cleanUpSearchTerm(String)
     * @verifies preserve truncation
     */
    @Test
    void cleanUpSearchTerm_shouldPreserveTruncation() {
        Assertions.assertEquals("*a*", SearchHelper.cleanUpSearchTerm("*a*"));
    }

    /**
     * @see SearchHelper#cleanUpSearchTerm(String)
     * @verifies preserve negation
     */
    @Test
    void cleanUpSearchTerm_shouldPreserveNegation() {
        Assertions.assertEquals("-a", SearchHelper.cleanUpSearchTerm("-a"));
    }

    /**
     * @see SearchHelper#normalizeString(String)
     * @verifies preserve digits
     */
    @Test
    void normalizeString_shouldPreserveDigits() {
        Assertions.assertEquals("1 2 3", SearchHelper.normalizeString("1*2*3"));
    }

    /**
     * @see SearchHelper#normalizeString(String)
     * @verifies preserve latin chars
     */
    @Test
    void normalizeString_shouldPreserveLatinChars() {
        Assertions.assertEquals("f o obar", SearchHelper.normalizeString("F*O*Obar"));
    }

    /**
     * @see SearchHelper#normalizeString(String)
     * @verifies preserve hebrew chars
     */
    @Test
    void normalizeString_shouldPreserveHebrewChars() {
        Assertions.assertEquals("דעה", SearchHelper.normalizeString("דעה"));
    }

    /**
     * @see SearchHelper#normalizeString(String)
     * @verifies remove hyperlink html elements including terms
     */
    @Test
    void normalizeString_shouldRemoveHyperlinkHtmlElementsIncludingTerms() {
        Assertions.assertEquals("one                                           two                                           three",
                SearchHelper
                        .normalizeString("one <a href=\"https://example.com/foo\">foo</a> two <a href=\"https://example.com/bar\">bar</a> three"));
    }

    /**
     * @see SearchHelper#normalizeString(String)
     * @verifies preserve string length
     */
    @Test
    void normalizeString_shouldPreserveStringLength() {
        String orig =
                "Lutgen est née à Esch-sur-Alzette. Son père était fonctionnaire d’État et sa mère avait un atelier de couture.</p><br/><p>Lutgen a reçu une formation en arts plastiques à l’École Nationale Supérieure des Beaux-Arts à Paris de 1959 à 1961, puis à la Kunstakademie de Munich en 1962. En 1972, elle a repris ses études afin d’obtenir un diplôme en tant que professeur d’éducation artistique. Plus précisément, elle a fréquenté la Staatliche Kunstakademie de Düsseldorf de 1972 à 1976 et elle a suivi encore une formation supplémentaire à la Rheinische Friedrich-Wilhelm-Universität de Bonn de 1977 à 1979. Elle a enseigné l’éducation artistique à partir de 1979 au Lycée technique Nic-Biever à Dudelange et de 1982 à 1996 à l’Athénée de Luxembourg.</p><br/><p>En 1959, Lutgen a épousé <a href=\"http://example.com/viewer/resolver?id=8aa04e25-1d79-4463-8ef8-47f16bf212ad\" target=\"_blank\" rel=\"noopener\">Joseph Weydert</a>, artiste et professeur de langue allemande. Elle a donné naissance à une fille. Sa vie durant, elle a effectué régulièrement des voyages en Europe, notamment pour visiter les Biennales de Venise et la Documenta de Kassel.</p><br/><p>Lutgen a créé dans différents domaines artistiques : huile et acrylique sur toile, sur papier, technique mixte, collage, gravure (sérigraphie), dessin et installation. La représentation de la femme dans la société a été dès ses débuts le thème principal dans son œuvre. Depuis la fin des années soixante, le sujet a pris de plus en plus d’ampleur (p. ex. dans <em>Sans titre</em>, 1968), constituant la base de sa démarche créative jusqu’à aujourd’hui. En tant qu’artiste engagée, elle a également traité des événements socio-politiques (l’injustice sociale, le sort des réfugiés, la pollution, la destruction de l’environnement, le réchauffement climatique). Par ailleurs, elle a souvent intégré dans son travail des motifs de l’histoire de l’art, avec des références par exemple à Albrecht Dürer (1471-1528), Pablo Picasso (1881-1973), Henri Matisse (1869-1954), Frida Kahlo (1907-1954), Edouard Manet (1832-1883) ou René Magritte (1898-1967).</p><br/><p>Depuis le début de sa carrière, Lutgen a eu des expositions monographiques et collectives. En 1965, sa première exposition monographique nationale a eu lieu dans la <a href=\"http://example.com/viewer/resolver?id=f7aaa0b7-0d53-4585-ac96-2aba965f72ec\" target=\"_blank\" rel=\"noopener\">Galerie Ernest Horn</a>, suivie en 1967, par la <a href=\"http://example.com/viewer/resolver?id=07979bb7-bac9-4f9d-8289-baf2be4b7763\" target=\"_blank\" rel=\"noopener\">Galerie Interart </a>à Luxembourg-Ville. En 1968, sa première exposition personnelle à l’étranger a été organisée à la Galerie Gabriel à Mannheim. Il a fallu attendre ensuite l’année 2001 pour revoir une exposition monographique à la <a href=\"http://example.com/viewer/resolver?id=db6612d3-f474-4aee-a6db-a8d774299091\" target=\"_blank\" rel=\"noopener\">Galerie d’Art du Théâtre d’Esch-sur-Alzette</a>. Plusieurs expositions ont suivi dans la Galerie Toxic au Luxembourg, mais aussi à Paris dans la Galerie La Capitale. Le <a href=\"http://example.com/viewer/resolver?id=7aebda32-3537-45ac-9152-b021e0532f6c\" target=\"_blank\" rel=\"noopener\">Centre Culturel de Rencontre Abbaye de Neimünster</a> à Luxembourg-Ville lui a consacré une exposition en 2022. En ce qui concerne les expositions collectives, Lutgen a participé pour la première fois au <a href=\"http://example.com/viewer/resolver?id=e632d960-0088-42b8-a43d-9ce8af6e3349\" target=\"_blank\" rel=\"noopener\">Salon du Cercle Artistique du Luxembourg (CAL) </a>en 1962. En 1968, une exposition intitulée <em>Situation 1968 de l’Art Moderne au Luxembourg</em> a eu lieu à Esch-sur-Alzette. À l’étranger, l’artiste a été présente en 1969 à <em>la XII. </em><em>Kunstausstellung der Europäischen Vereinigung aus Eifel und Ardennen </em>(<em>12</em><em><sup>e</sup></em><em> Exposition de l‘Association Européenne des Artistes plasticiens de l'Eiffel et des Ardennes)</em> à Prüm. La même année s’est tenue une grande exposition internationale intitulée <em>Initiative 69. Première exposition non affirmative et coopérative d'art actuel </em>à Luxembourg-Ville. En 2008, l’exposition <em>Dissidences. Ronderëm 68</em> a eu lieu à la Kulturfabrik d’Esch-sur-Alzette. L’exposition <em>Summer of ‘69</em> en 2021 à la Villa Vauban a mis en relation deux artistes Berthe Lutgen et <a href=\"http://example.com/viewer/resolver?id=b2cd18a9-d279-47d9-8c35-27c9d8b6b48b\" target=\"_blank\" rel=\"noopener\">Misch Da Leiden</a>.</p><br/><p>En 1968, Lutgen a travaillé avec <a title=\"Carlo Dickes\" href=\"http://example.com/viewer/resolver?id=1b8f7643-2fbc-4b95-8c97-e176043c0b8a\" target=\"_blank\" rel=\"noopener\">Carlo Dickes</a>, <a href=\"http://example.com/viewer/resolver?id=66113f8e-3d5c-4529-b147-a0e7b38557ec\" target=\"_blank\" rel=\"noopener\">Roger Kieffe</a>r, <a href=\"http://example.com/viewer/resolver?id=a98cf86d-4730-49e8-b836-5d6aad7831a7\" target=\"_blank\" rel=\"noopener\">Marc-Henri Reckinger</a>, <a href=\"http://example.com/viewer/resolver?id=5f7cdae8-5ace-4539-9a3f-b82e5dd2dfc3\" target=\"_blank\" rel=\"noopener\">René Wiroth</a>, <a href=\"http://example.com/viewer/resolver?id=06f80e24-b56e-432f-b673-db6bb5733e4f\" target=\"_blank\" rel=\"noopener\">Pierre Ziesaire</a>, Misch Da Leiden, Joseph Weydert, <a href=\"http://example.com/viewer/resolver?id=c8080883-8b78-4817-8eb4-6cf1e05bdc1f\" target=\"_blank\" rel=\"noopener\">Robert Collignon</a>. Le groupe, nommé <a href=\"http://example.com/viewer/resolver?id=6d98f3d7-a8d4-43e5-8b2e-fd2d104ae74c\" target=\"_blank\" rel=\"noopener\">Arbeitsgruppe Kunst</a>, était à l’origine du premier « happening » luxembourgeois dans un cadre institutionnel.</p><br/><p>L’artiste est présente dans plusieurs collections publiques (<a href=\"http://example.com/viewer/resolver?id=4045c2c9-3147-4cba-9064-f7621e98e2c7\" target=\"_blank\" rel=\"noopener\">Musée national d’archéologie, d'histoire et d’art (MNAHA)</a>, <a href=\"http://example.com/viewer/resolver?id=91877f20-6087-4dee-96c4-6e21cee3d944\" target=\"_blank\" rel=\"noopener\">Les 2 Musées de la Ville de Luxembourg</a>, <a href=\"http://example.com/viewer/resolver?id=9232253c-2435-4226-a94c-6123a3059e22\" target=\"_blank\" rel=\"noopener\">Ministère de la Culture</a>) et privées au Luxembourg.</p><br/><p>Lutgen a réalisé à plusieurs reprises des actes engagées dans l’espace publique. En 1969, elle a participé à tracer la <em>Ligne brisée</em> dans le quartier du Grund de la Ville de Luxembourg. En 2012, elle a collé des affiches de son <em>Codex Aureus Epeternacesis Reloaded</em> sur les colonnes de la Ville de Luxembourg, à l'occasion d’une campagne lancée sur la réforme restrictive de la législation sur l'avortement. En 2020, elle a exposé <em>La Marche des Femmes</em> à la Place d'Armes, une œuvre constituée d’un portrait de groupe de 50 femmes, dénonçant les injustices et violences faites aux femmes du monde entier. L’événement a été réalisé dans le cadre de l’inauguration de la première édition de la « Grève des Femmes » au Luxembourg. En 2022, pendant une semaine, elle a effectué une action intitulée <em>Nevermore</em> sur les colonnes publicitaires de la capitale, pour attirer l’attention aux violences faites aux femmes.</p><br/><p>Comme mentionné ci-dessus, en 1968, Lutgen a été la cofondatrice de l'<em>Arbeitsgruppe Kunst</em>, collectif artistique actif jusqu’en 1970. En 1969, elle est devenue brièvement membre de la <em>Ligue communiste révolutionnaire (LCR)</em> et ensuite du <a href=\"http://example.com/viewer/resolver?id=1ccaf694-59d8-478a-812d-9decbc382502\" target=\"_blank\" rel=\"noopener\"><em>Groupe Initiative 69</em></a>. De 1970 à 1976, elle a été la cofondatrice du <a href=\"http://example.com/viewer/resolver?id=d1405224-333a-4a14-9f26-76d6e87231dd\" target=\"_blank\" rel=\"noopener\"><em>Groupe de recherche d'art politique (GRAP)</em></a> et en 1971 elle a fondé le <a href=\"http://example.com/viewer/resolver?id=03659291-b8af-4531-a883-37e5de477c86\" target=\"_blank\" rel=\"noopener\"><em>Mouvement de libération des femmes (MLF)</em></a>, association active jusqu’en 1992. </p><br/><p>En 1996, Lutgen a reçu du gouvernement luxembourgeois le titre honorifique pour sa carrière dans l’enseignement. En 2020, elle a été décorée de l’Ordre de Mérite du Grand-Duché de Luxembourg. Le premier <a href=\"http://example.com/viewer/resolver?id=7f835634-aad0-4f42-8dd1-c5064c780879\" target=\"_blank\" rel=\"noopener\">Lëtzebuerger Konschtpräis</a> lui a été attribué en 2022.</p><br/><p>La réception critique de son œuvre peut être suivie à partir de sa première exposition au Salon du CAL, où l’artiste s’est fait remarquer par l’originalité de son travail informel qui par contre, selon le critique Jean-Paul Raus, n’était pas apprécié par le public (10). En 1967, l’historien d’art Joseph Walentiny a constaté que le travail de l’artiste rassemble un art de la protestation, où Pop Art, Op Art, Dada, Surréalisme et Naturalisme cohabitent (4). En 1968, le même auteur a décrit Lutgen comme une jeune peintre, certes la plus téméraire de nos avant-gardistes, qui a désorienté le public avec ses œuvres plus matérialistes (Walentiny 4) avant de s’orienter vers un art plus conceptuel. En 1968, suite au happening présenté dans le cadre du Salon du CAL, l’artiste Joseph Weydert se félicite de voir finalement, après avoir battu en sa faveur, un art plus expérimental présenté au Luxembourg (Thill 170). Un article du <em>Tageblatt </em>de 2006 affirme que Lutgen se sert du vocabulaire existant pour représenter la femme, mais le décline différemment et d’une façon plus personnelle (\"Berthe Lutgen expose à Paris.\"). L’historienne de la photographie Françoise Poos a mis en avant en 2010 le rôle primordial joué par Lutgen";
        String norm = SearchHelper.normalizeString(orig);
        Assertions.assertEquals(orig.length(), norm.length());
    }

    /**
     * Verify that a search for 'DC:dctei' yields 65 results overall, and 4 results within 'FACET_VIEWERSUBTHEME:subtheme1' This also checks that the
     * queries built by {@link SearchHelper#buildFinalQuery(String, boolean, NavigationHelper)} are valid SOLR queries
     *
     * @throws IndexUnreachableException
     * @throws PresentationException
     * @verifies return collection with 71 elements
     */
    @Test
    void buildFinalQuery_shouldReturnCollectionWith71Elements() throws IndexUnreachableException, PresentationException {
        String query = "DC:dctei";

        String finalQuery = SearchHelper.buildFinalQuery(query, false, SearchAggregationType.NO_AGGREGATION);
        SolrDocumentList docs = DataManager.getInstance().getSearchIndex().search(finalQuery);
        Assertions.assertEquals(71, docs.size());

        finalQuery = SearchHelper.buildFinalQuery(query, false, SearchAggregationType.NO_AGGREGATION);
        docs = DataManager.getInstance().getSearchIndex().search(finalQuery);
        Assertions.assertEquals(71, docs.size());
    }

    /**
     * Checks whether counts for each term equal to the value from the last iteration.
     *
     * @verifies be thread safe when counting terms
     */
    @Test
    void getFilteredTerms_shouldBeThreadSafeWhenCountingTerms() throws Exception {
        int previousSize = -1;
        Map<String, Long> previousCounts = new HashMap<>();
        BrowsingMenuFieldConfig bmfc = new BrowsingMenuFieldConfig("MD_CREATOR_UNTOKENIZED", null, null);
        for (int i = 0; i < 10; ++i) {
            List<BrowseTerm> terms =
                    SearchHelper.getFilteredTerms(bmfc, null, null, 0, SolrSearchIndex.MAX_HITS, new BrowseTermComparator(Locale.ENGLISH), null);
            Assertions.assertFalse(terms.isEmpty());
            Assertions.assertTrue(previousSize == -1 || terms.size() == previousSize);
            previousSize = terms.size();
            for (BrowseTerm term : terms) {
                if (previousCounts.containsKey(term.getTerm())) {
                    Assertions.assertEquals(previousCounts.get(term.getTerm()), term.getHitCount(), "Token '" + term.getTerm() + "' - ");
                }
                previousCounts.put(term.getTerm(), term.getHitCount());
            }
        }
    }

    /**
     * @verifies contain facets for the main field
     */
    @Test
    void getFilteredTermsFromIndex_shouldContainFacetsForTheMainField() throws Exception {
        BrowsingMenuFieldConfig bmfc = new BrowsingMenuFieldConfig("MD_CREATOR_UNTOKENIZED", null, null);
        QueryResponse resp = SearchHelper.getFilteredTermsFromIndex(bmfc, "", null, null, 0, SolrSearchIndex.MAX_HITS, null);
        Assertions.assertNotNull(resp);
        Assertions.assertNotNull(resp.getFacetField(SearchHelper.facetifyField(bmfc.getField())));
    }

    /**
     * @verifies contain facets for the sort field
     */
    @Test
    void getFilteredTermsFromIndex_shouldContainFacetsForTheSortField() throws Exception {
        BrowsingMenuFieldConfig bmfc = new BrowsingMenuFieldConfig("MD_CREATORDISPLAY_UNTOKENIZED", "SORT_CREATOR", null);
        QueryResponse resp = SearchHelper.getFilteredTermsFromIndex(bmfc, "", null, null, 0, SolrSearchIndex.MAX_HITS, null);
        Assertions.assertNotNull(resp);
        Assertions.assertNotNull(resp.getFacetField(SearchHelper.facetifyField(bmfc.getSortField())));
    }

    /**
     * @see SearchHelper#getFilteredTermsFromIndex(BrowsingMenuFieldConfig,String,String,java.util.List,int,int,String)
     * @verifies not throw exception when startsWith contains special solr characters
     */
    @Test
    void getFilteredTermsFromIndex_shouldNotThrowExceptionWhenStartsWithContainsSpecialSolrCharacters() throws Exception {
        BrowsingMenuFieldConfig bmfc = new BrowsingMenuFieldConfig("MD_CREATOR_UNTOKENIZED", null, null);
        // Parenthesis is a special Solr character that caused SyntaxError before the fix
        QueryResponse resp = SearchHelper.getFilteredTermsFromIndex(bmfc, "(", null, null, 0, SolrSearchIndex.MAX_HITS, null);
        Assertions.assertNotNull(resp);
    }

    /**
     * @see SearchHelper#getQueryForAccessCondition(String,boolean)
     * @verifies build query with slash escaped access condition value when escaping is enabled
     */
    @Test
    void getQueryForAccessCondition_shouldBuildQueryWithSlashEscapedAccessConditionValueWhenEscapingIsEnabled() {
        Assertions.assertEquals(
                "+(ISWORK:true ISANCHOR:true DOCTYPE:(ANNOTATION METADATA ARCHIVE)) +" + SolrConstants.ACCESSCONDITION + ":\"foo"
                        + StringTools.SLASH_REPLACEMENT + "bar\"",
                SearchHelper.getQueryForAccessCondition("foo/bar", true));
    }

    /**
     * @see SearchHelper#getQueryForAccessCondition(String,boolean)
     * @verifies build query with unescaped slashes in access condition value when escaping is disabled
     */
    @Test
    void getQueryForAccessCondition_shouldBuildQueryWithUnescapedSlashesInAccessConditionValueWhenEscapingIsDisabled() {
        Assertions.assertEquals("+(ISWORK:true ISANCHOR:true DOCTYPE:(ANNOTATION METADATA ARCHIVE)) +" + SolrConstants.ACCESSCONDITION + ":\"foo/bar\"",
                SearchHelper.getQueryForAccessCondition("foo/bar", false));
    }

    /**
     * @verifies add join statement if aggregateHits true
     * @see SearchHelper#buildFinalQuery(String, boolean, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldAddJoinStatementIfAggregateHitsTrue() {
        String finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", false, null, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertEquals(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + ") (+*:* -*:*))" + anonymousCondition() + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + " -BOOL_HIDE:true -DC:collection1 -DC:collection2", finalQuery);
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess,String,boolean,SearchAggregationType)
     * @verifies replace line breaks and other space characters of the client query by plain spaces
     */
    @Test
    void buildFinalQuery_shouldReplaceLineBreaksAndOtherSpaceCharactersOfTheClientQueryByPlainSpaces() {
        String query = SearchHelper.buildFinalQuery(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION), "DC:a\tAND\r\nDC:b\u3000DC:\u00a0c",
                false, SearchAggregationType.NO_AGGREGATION);
        Assertions.assertTrue(query.contains("DC:a AND  DC:b DC: c"), query);
    }

    /**
     * @verifies not add join statement if aggregateHits false
     * @see SearchHelper#buildFinalQuery(String, boolean, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldNotAddJoinStatementIfAggregateHitsFalse() {
        String finalQuery = SearchHelper.buildFinalQuery("DEFAULT:*", false, null, SearchAggregationType.NO_AGGREGATION);
        Assertions.assertEquals("+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                finalQuery);
    }

    /**
     * @verifies remove existing join statement
     * @see SearchHelper#buildFinalQuery(String, boolean, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldRemoveExistingJoinStatement() {
        String finalQuery = SearchHelper.buildFinalQuery(SearchHelper.AGGREGATION_QUERY_PREFIX + "DEFAULT:*", false, null,
                SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertEquals(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + ") (+*:* -*:*))" + anonymousCondition() + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + " -BOOL_HIDE:true -DC:collection1 -DC:collection2", finalQuery);
    }

    /**
     * @verifies add embedded query template if boostTopLevelDocstructs true
     * @see SearchHelper#buildFinalQuery(String, boolean, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldAddEmbeddedQueryTemplateIfBoostTopLevelDocstructsTrue() {
        String finalQuery =
                SearchHelper.buildFinalQuery(SearchHelper.AGGREGATION_QUERY_PREFIX + "DEFAULT:(foo bar)", true, null,
                        SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertEquals("+("
                + SearchHelper.EMBEDDED_QUERY_TEMPLATE.replace("{0}", SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:(foo bar))"
                        + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + ") (+*:* -*:*))" + anonymousCondition().replace("\"", "\\\""))
                + ")" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                finalQuery);
    }

    /**
     * @verifies escape quotation marks in embedded query
     * @see SearchHelper#buildFinalQuery(String, boolean, SearchAggregationType)
     */
    @Test
    void buildFinalQuery_shouldEscapeQuotationMarksInEmbeddedQuery() {
        String finalQuery =
                SearchHelper.buildFinalQuery(SearchHelper.AGGREGATION_QUERY_PREFIX + "DEFAULT:(\"foo bar\")", true, null,
                        SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        Assertions.assertEquals("+("
                + SearchHelper.EMBEDDED_QUERY_TEMPLATE.replace("{0}", SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:(\\\"foo bar\\\"))"
                        + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + ") (+*:* -*:*))" + anonymousCondition().replace("\"", "\\\""))
                + ")" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                finalQuery);
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies put access condition of given index access inside join
     */
    @Test
    void buildFinalQuery_shouldPutAccessConditionOfGivenIndexAccessInsideJoin() {
        IndexAccess index = IndexAccess.anonymous();
        Assertions.assertEquals(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + ") (+*:* -*:*))" + index.joinCondition() + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                SearchHelper.buildFinalQuery(index, "DEFAULT:*", false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
        Assertions.assertEquals(SearchHelper.AGGREGATION_QUERY_PREFIX + "+(+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + ")"
                + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                SearchHelper.buildFinalQuery(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION), "DEFAULT:*", false,
                        SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies not add access condition without aggregation
     */
    @Test
    void buildFinalQuery_shouldNotAddAccessConditionWithoutAggregation() {
        Assertions.assertEquals("+(_query_:\"+(DEFAULT:*)\")" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                SearchHelper.buildFinalQuery(IndexAccess.anonymous(), "DEFAULT:*", true, SearchAggregationType.NO_AGGREGATION));
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies find no works for aggregated query whose terms analyse to nothing
     */
    @Test
    void buildFinalQuery_shouldFindNoWorksForAggregatedQueryWhoseTermsAnalyseToNothing() throws Exception {
        String collectionQuery = "+DC:" + IndexTestRecords.COLLECTION + " +ISWORK:true";
        for (IndexAccess index : List.of(IndexAccess.anonymous(), IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION))) {
            for (boolean boost : new boolean[] { true, false }) {
                String works = SearchHelper.buildFinalQuery(index, collectionQuery, boost, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
                assertTrue(index.getHitCount(works) > 0, works);
                String nothing = SearchHelper.buildFinalQuery(index, "DEFAULT:(@)", boost, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
                assertEquals(0, index.getHitCount(nothing), nothing);
            }
        }
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies remove join prefixes nested into each other without aggregation
     */
    @Test
    void buildFinalQuery_shouldRemoveJoinPrefixesNestedIntoEachOtherWithoutAggregation() {
        String nested = "{!join from=PI_TOPSTRUCT to=PI{!join from=PI_TOPSTRUCT to=PI}}DEFAULT:*";
        Assertions.assertEquals("+(DEFAULT:*)" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                SearchHelper.buildFinalQuery(IndexAccess.anonymous(), nested, false, SearchAggregationType.NO_AGGREGATION));
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies add date item joins with access condition
     */
    @Test
    void buildFinalQuery_shouldAddDateItemJoinsWithAccessCondition() {
        IndexAccess index = IndexAccess.anonymous();
        String join = index.joinQuery(SolrConstants.IDDOC, SolrConstants.IDDOC_OWNER, DATE_RANGE);
        Assertions.assertEquals(SearchHelper.AGGREGATION_QUERY_PREFIX + "+((+(+(" + DATE_RANGE + " " + join + "))" + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX
                + ") (+*:* -*:*))" + index.joinCondition() + SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX + " -BOOL_HIDE:true -DC:collection1 -DC:collection2",
                SearchHelper.buildFinalQuery(index, "+(" + DATE_RANGE + ")", false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
        // Legacy form is rewritten first, so the result is the same
        Assertions.assertEquals(SearchHelper.buildFinalQuery(index, "+(" + DATE_RANGE + ")", true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT),
                SearchHelper.buildFinalQuery(index, "+" + legacyDateItem(DATE_RANGE), true, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     * @see SearchHelper#addOwnerJoinsToDateItems(String, IndexAccess, boolean)
     * @verifies add join with access condition to date item
     */
    @Test
    void addOwnerJoinsToDateItems_shouldAddJoinWithAccessConditionToDateItem() {
        IndexAccess index = IndexAccess.anonymous();
        Assertions.assertFalse(index.accessFilterQuery().isEmpty());
        Assertions.assertEquals("+(FULLTEXT:x) +(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}+(" + DATE_RANGE + ")"
                + IndexAccess.escapeForNestedQuery(index.joinCondition()) + "\")",
                SearchHelper.addOwnerJoinsToDateItems("+(FULLTEXT:x) +(" + DATE_RANGE + ")", index, false));
    }

    /**
     * @see SearchHelper#addOwnerJoinsToDateItems(String, IndexAccess, boolean)
     * @verifies add join to single day date item
     */
    @Test
    void addOwnerJoinsToDateItems_shouldAddJoinToSingleDayDateItem() {
        Assertions.assertEquals("-(" + DAY + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}+(" + DAY + ")\")",
                SearchHelper.addOwnerJoinsToDateItems("-(" + DAY + ")", IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION),
                        false));
    }

    /**
     * @see SearchHelper#addOwnerJoinsToDateItems(String, IndexAccess, boolean)
     * @verifies escape join inside nested query string
     */
    @Test
    void addOwnerJoinsToDateItems_shouldEscapeJoinInsideNestedQueryString() {
        IndexAccess index = IndexAccess.anonymous();
        String join = index.joinQuery(SolrConstants.IDDOC, SolrConstants.IDDOC_OWNER, DATE_RANGE);
        Assertions.assertEquals("+(" + DATE_RANGE + " " + join.replace("\\", "\\\\").replace("\"", "\\\"") + ")",
                SearchHelper.addOwnerJoinsToDateItems("+(" + DATE_RANGE + ")", index, true));
    }

    /**
     * @see SearchHelper#addOwnerJoinsToDateItems(String, IndexAccess, boolean)
     * @verifies not expand date item twice
     */
    @Test
    void addOwnerJoinsToDateItems_shouldNotExpandDateItemTwice() {
        IndexAccess index = IndexAccess.anonymous();
        for (boolean embedded : new boolean[] { false, true }) {
            String once = SearchHelper.addOwnerJoinsToDateItems("+(" + DATE_RANGE + ")", index, embedded);
            Assertions.assertEquals(once, SearchHelper.addOwnerJoinsToDateItems(once, index, embedded));
        }
    }

    /**
     * @see SearchHelper#addOwnerJoinsToDateItems(String, IndexAccess, boolean)
     * @verifies leave other date conditions unchanged
     */
    @Test
    void addOwnerJoinsToDateItems_shouldLeaveOtherDateConditionsUnchanged() {
        IndexAccess index = IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION);
        for (String query : List.of(DAY, "(" + SolrConstants.CALENDAR_DAY + ":[1901 TO 1902])", "(" + DAY + "1)",
                "(MD_YEARPUBLISH:[19010301 TO 19010304])", "(" + DATE_RANGE + " OR x)")) {
            Assertions.assertEquals(query, SearchHelper.addOwnerJoinsToDateItems(query, index, false));
        }
    }

    /**
     * @see SearchHelper#buildFinalQuery(IndexAccess, String, boolean, SearchAggregationType)
     * @verifies leave date item text inside phrases without join
     */
    @Test
    void buildFinalQuery_shouldLeaveDateItemTextInsidePhrasesWithoutJoin() throws Exception {
        IndexAccess index = IndexAccess.anonymous();
        String rawQuery = "+(MD_TITLE:\"x (" + DAY + ") y\") +(" + DATE_RANGE + ")";
        for (boolean boost : new boolean[] { false, true }) {
            for (SearchAggregationType aggregationType : SearchAggregationType.values()) {
                String query = SearchHelper.buildFinalQuery(index, rawQuery, boost, aggregationType);
                Assertions.assertTrue(query.contains("\\(" + DAY + ")"), query);
                Assertions.assertEquals(1, StringUtils.countMatches(query, "{!join from=IDDOC to=IDDOC_OWNER}"), query);
                // Executes without a syntax error
                Assertions.assertNotNull(index.search(query, 1, null, null), query);
            }
        }
    }

    /**
     * @see SearchHelper#withDateItemsInPhrasesEscaped(String)
     * @verifies escape date item inside phrase
     */
    @Test
    void withDateItemsInPhrasesEscaped_shouldEscapeDateItemInsidePhrase() {
        Assertions.assertEquals("MD_TITLE:\"x \\(" + DAY + ") y\" +(" + DATE_RANGE + ")",
                SearchHelper.withDateItemsInPhrasesEscaped("MD_TITLE:\"x (" + DAY + ") y\" +(" + DATE_RANGE + ")"));
        Assertions.assertEquals("MD_TITLE:\"a \\\" \\(" + DAY + ")\"",
                SearchHelper.withDateItemsInPhrasesEscaped("MD_TITLE:\"a \\\" (" + DAY + ")\""));
    }

    /**
     * @see SearchHelper#withDateItemsInPhrasesEscaped(String)
     * @verifies leave date item outside phrase unchanged
     */
    @Test
    void withDateItemsInPhrasesEscaped_shouldLeaveDateItemOutsidePhraseUnchanged() {
        for (String query : List.of("+(" + DATE_RANGE + ")", "MD_TITLE:\"x\" +(" + DAY + ") MD_TITLE:\"y\"",
                "MD_TITLE:x\\\" +(" + DAY + ")")) {
            Assertions.assertEquals(query, SearchHelper.withDateItemsInPhrasesEscaped(query));
        }
    }

    /**
     * @see SearchHelper#withoutLegacyDateItemJoins(String)
     * @verifies rewrite legacy date range item
     */
    @Test
    void withoutLegacyDateItemJoins_shouldRewriteLegacyDateRangeItem() {
        String legacy = "((SUPERFULLTEXT:(hafenbericht) FULLTEXT:(hafenbericht)) +" + legacyDateItem(DATE_RANGE) + ")";
        String current = "((SUPERFULLTEXT:(hafenbericht) FULLTEXT:(hafenbericht)) +(" + DATE_RANGE + "))";
        Assertions.assertEquals(current, SearchHelper.withoutLegacyDateItemJoins(legacy));
        Assertions.assertEquals(current, QueryInput.requireNoLocalParams(SearchHelper.withoutLegacyDateItemJoins(legacy)));
    }

    /**
     * @see SearchHelper#withoutLegacyDateItemJoins(String)
     * @verifies rewrite legacy single day item
     */
    @Test
    void withoutLegacyDateItemJoins_shouldRewriteLegacySingleDayItem() {
        Assertions.assertEquals("-(" + DAY + ")", SearchHelper.withoutLegacyDateItemJoins("-" + legacyDateItem(DAY)));
    }

    /**
     * @see SearchHelper#withoutLegacyDateItemJoins(String)
     * @verifies rewrite legacy date item with open bound
     */
    @Test
    void withoutLegacyDateItemJoins_shouldRewriteLegacyDateItemWithOpenBound() {
        String openEnd = SolrConstants.CALENDAR_DAY + ":[19010301 TO *]";
        String openStart = SolrConstants.CALENDAR_DAY + ":[* TO 19010304]";
        Assertions.assertEquals("(" + openEnd + ")", SearchHelper.withoutLegacyDateItemJoins(legacyDateItem(openEnd)));
        Assertions.assertEquals("(" + openStart + ")", SearchHelper.withoutLegacyDateItemJoins(legacyDateItem(openStart)));
    }

    /**
     * @see SearchHelper#withoutLegacyDateItemJoins(String)
     * @verifies leave altered legacy forms unchanged
     */
    @Test
    void withoutLegacyDateItemJoins_shouldLeaveAlteredLegacyFormsUnchanged() {
        List<String> altered = List.of(
                // other join target
                "(" + DATE_RANGE + " _query_:\"{!join from=PI_TOPSTRUCT to=PI}" + DATE_RANGE + "\")",
                "(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER fromIndex=other}" + DATE_RANGE + "\")",
                // extra local parameters
                "(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER v=$q}" + DATE_RANGE + "\")",
                "(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + "\")",
                // non-digit and differing bounds
                legacyDateItem(SolrConstants.CALENDAR_DAY + ":[1901x301 TO 19010304]"),
                "(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + SolrConstants.CALENDAR_DAY + ":[19010301 TO 19991231]\")",
                // more inside the nested query
                "(" + DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + " OR PI:*\")",
                // without the item parentheses
                DATE_RANGE + " _query_:\"{!join from=IDDOC to=IDDOC_OWNER}" + DATE_RANGE + "\"");
        for (String query : altered) {
            String result = SearchHelper.withoutLegacyDateItemJoins(query);
            Assertions.assertTrue(result.contains("_query_"), query);
            Assertions.assertThrows(IllegalArgumentException.class, () -> QueryInput.requireNoLocalParams(result), query);
        }
    }

    /**
     * Returns the date item condition as {@code SearchQueryItem.generateQuery} wrote it before the join was added on execution.
     *
     * @param dateClause CALENDAR_DAY condition
     * @return date item condition with nested join
     */
    private static String legacyDateItem(String dateClause) {
        return "(" + dateClause + " _query_:\"{!join from=" + SolrConstants.IDDOC + " to=" + SolrConstants.IDDOC_OWNER + "}" + dateClause + "\")";
    }

    /**
     * @see SearchHelper#exportSearchAsCsv(IndexAccess, java.io.Writer, String, String, List, List, Map, Map, Locale, int)
     * @verifies write rows the given index access may list
     */
    @Test
    void exportSearchAsCsv_shouldWriteRowsTheGivenIndexAccessMayList() throws Exception {
        // The thread is anonymous, as on an export worker; the rows must follow the index access of the IP range request
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
        try {
            IndexAccess index = Mockito.spy(IndexAccess.filtered(AccessScenarios.request(AccessScenario.IP_RANGE)));
            String finalQuery = SearchHelper.buildFinalQuery(index, SearchHelper.prepareQuery("DC:" + IndexTestRecords.COLLECTION), true,
                    SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            StringWriter writer = new StringWriter();

            SearchHelper.exportSearchAsCsv(index, writer, finalQuery, "DC:" + IndexTestRecords.COLLECTION, List.of(), List.of(), null, null,
                    Locale.ENGLISH, 0);

            Assertions.assertTrue(writer.toString().contains(IndexTestRecords.IP_ONLY), writer.toString());
            Assertions.assertFalse(writer.toString().contains(IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER), writer.toString());
            Mockito.verify(index, Mockito.atLeastOnce())
                    .search(Mockito.eq(finalQuery), Mockito.anyInt(), Mockito.anyInt(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
                            Mockito.any());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchHelper#exportSearchAsCsv(IndexAccess, java.io.Writer, String, String, List, List, Map, Map, Locale, int, long)
     * @verifies write at most max rows
     */
    @Test
    void exportSearchAsCsv_shouldWriteAtMostMaxRows() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
        try {
            IndexAccess index = IndexAccess.filtered(AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL));
            String finalQuery = SearchHelper.buildFinalQuery(index, SearchHelper.prepareQuery("DC:" + IndexTestRecords.COLLECTION), true,
                    SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            Assertions.assertTrue(IndexTestRecords.ANONYMOUS_WORKS.size() > 2);
            StringWriter writer = new StringWriter();

            SearchHelper.exportSearchAsCsv(index, writer, finalQuery, "DC:" + IndexTestRecords.COLLECTION, List.of(), List.of(), null, null,
                    Locale.ENGLISH, 0, 2);

            List<List<String>> rows = new ArrayList<>();
            CsvMapper mapper = new CsvMapper();
            mapper.enable(CsvParser.Feature.WRAP_AS_ARRAY);
            try (MappingIterator<List<String>> it = mapper.readerFor(List.class).with(CsvSchema.emptySchema()).readValues(writer.toString())) {
                while (it.hasNext()) {
                    rows.add(it.next());
                }
            }
            // Header row and two result rows
            Assertions.assertEquals(3, rows.size(), writer.toString());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchHelper#exportSearchAsExcel(IndexAccess, SXSSFWorkbook, String, String, List, List, Map, Map, Locale, int, long)
     * @verifies write at most max rows
     */
    @Test
    void exportSearchAsExcel_shouldWriteAtMostMaxRows() throws Exception {
        AccessScenarios.applyConfiguration(AccessScenario.ANONYMOUS_EXTERNAL);
        AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100)) {
            IndexAccess index = IndexAccess.filtered(AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL));
            String finalQuery = SearchHelper.buildFinalQuery(index, SearchHelper.prepareQuery("DC:" + IndexTestRecords.COLLECTION), true,
                    SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            Assertions.assertTrue(IndexTestRecords.ANONYMOUS_WORKS.size() > 2);

            SearchHelper.exportSearchAsExcel(index, wb, finalQuery, "DC:" + IndexTestRecords.COLLECTION, List.of(), List.of(), null, null,
                    Locale.ENGLISH, 0, 2);

            // Query row, title row and two result rows
            Assertions.assertEquals(4, wb.getSheetAt(0).getPhysicalNumberOfRows());
        } finally {
            AccessScenarios.reset();
        }
    }

    /**
     * @see SearchHelper#getAggregationScopeFilterQueries(SearchAggregationType)
     * @verifies return scope suffixes for aggregated queries
     */
    @Test
    void getAggregationScopeFilterQueries_shouldReturnScopeSuffixesForAggregatedQueries() {
        Assertions.assertEquals(List.of(SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX.trim() + " -BOOL_HIDE:true -DC:collection1 -DC:collection2"),
                SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     * @see SearchHelper#getAggregationScopeFilterQueries(SearchAggregationType)
     * @verifies return empty list without aggregation
     */
    @Test
    void getAggregationScopeFilterQueries_shouldReturnEmptyListWithoutAggregation() {
        Assertions.assertTrue(SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.NO_AGGREGATION).isEmpty());
        Assertions.assertTrue(SearchHelper.getAggregationScopeFilterQueries(null).isEmpty());
    }

    /**
     * @verifies get wildcards
     * @see SearchHelper#getWildcardsTokens
     */
    @Test
    void getWildcardsTokens_shouldGetWildcards() {
        String prefix = "*term";
        String suffix = "term*";
        String both = "*term*";
        String neither = "term";
        {
            String[] wildcards = SearchHelper.getWildcardsTokens(prefix);
            assertEquals("*", wildcards[0]);
            assertEquals("term", wildcards[1]);
            assertEquals("", wildcards[2]);
        }
        {
            String[] wildcards = SearchHelper.getWildcardsTokens(suffix);
            assertEquals("", wildcards[0]);
            assertEquals("term", wildcards[1]);
            assertEquals("*", wildcards[2]);
        }
        {
            String[] wildcards = SearchHelper.getWildcardsTokens(both);
            assertEquals("*", wildcards[0]);
            assertEquals("term", wildcards[1]);
            assertEquals("*", wildcards[2]);
        }
        {
            String[] wildcards = SearchHelper.getWildcardsTokens(neither);
            assertEquals("", wildcards[0]);
            assertEquals("term", wildcards[1]);
            assertEquals("", wildcards[2]);
        }
    }

    /**
     * @see SearchHelper#addProximitySearchToken(String,int)
     * @verifies wrap terms in quotes with proximity operator and strip existing quotes
     */
    @Test
    void addProximitySearchToken_shouldWrapTermsInQuotesWithProximityOperatorAndStripExistingQuotes() {
        Assertions.assertEquals("\"foo bar\"~10", SearchHelper.addProximitySearchToken("foo bar", 10));
        Assertions.assertEquals("\"foo bar\"~10", SearchHelper.addProximitySearchToken("\"foo bar\"", 10));
    }

    /**
     * @see SearchHelper#removeProximitySearchToken(String)
     * @verifies strip the proximity distance suffix from a quoted phrase
     */
    @Test
    void removeProximitySearchToken_shouldStripTheProximityDistanceSuffixFromAQuotedPhrase() {
        Assertions.assertEquals("\"foo bar\"", SearchHelper.removeProximitySearchToken("\"foo bar\"~10"));
    }

    /**
     * @see SearchHelper#removeProximitySearchToken(String)
     * @verifies return unmodified term if no token found
     */
    @Test
    void removeProximitySearchToken_shouldReturnUnmodifiedTermIfNoTokenFound() {
        Assertions.assertEquals("\"foo bar\"", SearchHelper.removeProximitySearchToken("\"foo bar\""));
        Assertions.assertEquals("", SearchHelper.removeProximitySearchToken(""));
    }

    /**
     * @see SearchHelper#buildProximitySearchRegexPattern(String,int)
     * @verifies build regex correctly
     */
    @Test
    void buildProximitySearchRegexPattern_shouldBuildRegexCorrectly() {
        Assertions.assertEquals("\\b"
                + "(?:o(| )n(| )e\\W+(?:\\p{L}+\\W+){0,10}?t(| )w(| )o\\W+(?:\\p{L}+\\W+){0,10}?t(| )h(| )r(| )e(| )e"
                + "|"
                + "t(| )h(| )r(| )e(| )e\\W+(?:\\p{L}+\\W+){0,10}?t(| )w(| )o\\W+(?:\\p{L}+\\W+){0,10}?o(| )n(| )e)"
                + "\\b",
                SearchHelper.buildProximitySearchRegexPattern("one two three", 10));
    }

    /**
     * @see SearchHelper#extractProximitySearchDistanceFromQuery(String)
     * @verifies return 0 if query empty
     */
    @Test
    void extractProximitySearchDistanceFromQuery_shouldReturn0IfQueryEmpty() {
        Assertions.assertEquals(0, SearchHelper.extractProximitySearchDistanceFromQuery(null));
        Assertions.assertEquals(0, SearchHelper.extractProximitySearchDistanceFromQuery(""));
    }

    /**
     * @see SearchHelper#extractProximitySearchDistanceFromQuery(String)
     * @verifies return 0 if query does not contain token
     */
    @Test
    void extractProximitySearchDistanceFromQuery_shouldReturn0IfQueryDoesNotContainToken() {
        Assertions.assertEquals(0, SearchHelper.extractProximitySearchDistanceFromQuery("\"foo bar\""));
    }

    /**
     * @see SearchHelper#extractProximitySearchDistanceFromQuery(String)
     * @verifies return 0 if query not phrase search
     */
    @Test
    void extractProximitySearchDistanceFromQuery_shouldReturn0IfQueryNotPhraseSearch() {
        Assertions.assertEquals(0, SearchHelper.extractProximitySearchDistanceFromQuery("foo~10"));
    }

    /**
     * @see SearchHelper#extractProximitySearchDistanceFromQuery(String)
     * @verifies return the numeric distance value from a proximity search token
     */
    @Test
    void extractProximitySearchDistanceFromQuery_shouldReturnTheNumericDistanceValueFromAProximitySearchToken() {
        Assertions.assertEquals(10, SearchHelper.extractProximitySearchDistanceFromQuery("\"foobar\"~10"));
    }

    /**
     * @see SearchHelper#isPhrase(String)
     * @verifies return true for double quoted strings and false for unquoted strings
     */
    @Test
    void isPhrase_shouldReturnTrueForDoubleQuotedStringsAndFalseForUnquotedStrings() {
        Assertions.assertFalse(SearchHelper.isPhrase("foo bar"));
        Assertions.assertTrue(SearchHelper.isPhrase("\"foo bar\""));
        Assertions.assertTrue(SearchHelper.isPhrase("\"foo \"bar\"\""));
    }

    /**
     * @see SearchHelper#isPhrase(String)
     * @verifies return true for quoted phrase with proximity suffix and false for unquoted text with tilde
     */
    @Test
    void isPhrase_shouldReturnTrueForQuotedPhraseWithProximitySuffixAndFalseForUnquotedTextWithTilde() {
        Assertions.assertFalse(SearchHelper.isPhrase("foo bar~10"));
        Assertions.assertTrue(SearchHelper.isPhrase("\"foo bar\"~10"));
    }

    /**
     * @verifies return correct values via json response
     */
    @Test
    void getFacetValues_shouldReturnCorrectValuesViaJsonResponse() throws Exception {
        Map<String, String> params = Collections.singletonMap("json.facet", "{uniqueCount : \"unique(" + SolrConstants.PI + ")\"}");
        List<String> values = SearchHelper.getFacetValues(SolrConstants.PI + ":[* TO *]", "json:uniqueCount", null, 1, params);
        Assertions.assertNotNull(values);
        Assertions.assertEquals(1, values.size());
        int size = !values.isEmpty() ? Integer.valueOf(values.get(0)) : 0;
        Assertions.assertTrue(size > 0);
    }

    /**
     * @verifies return empty string if list null or empty
     */
    @Test
    void buildExpandQueryFromFacets_shouldReturnEmptyStringIfListNullOrEmpty() {
        Assertions.assertEquals("", SearchHelper.buildExpandQueryFromFacets(null, null));
        Assertions.assertEquals("", SearchHelper.buildExpandQueryFromFacets(Collections.emptyList(), null));
    }

    /**
     * @verifies combine facet clauses with d o c t y p e d o c s t r c t filter into expand query
     */
    @Test
    void buildExpandQueryFromFacets_shouldCombineFacetClausesWithDOCTYPEDOCSTRCTFilterIntoExpandQuery() {
        List<String> facets = new ArrayList<>(2);
        facets.add("FOO:bar");
        facets.add("(FACET_DC:\"foo.bar\" OR FACET_DC:foo.bar.*)");
        Assertions.assertEquals("+FOO:bar +(FACET_DC:\"foo.bar\" OR FACET_DC:foo.bar.*) +DOCTYPE:DOCSTRCT",
                SearchHelper.buildExpandQueryFromFacets(facets, Collections.emptyList()));
    }

    /**
     * @verifies only use queries that match allowed regex
     */
    @Test
    void buildExpandQueryFromFacets_shouldOnlyUseQueriesThatMatchAllowedRegex() {
        // Regular query
        List<String> facets = new ArrayList<>(2);
        facets.add("FOO:bar");
        facets.add("(FACET_DC:\"foo.bar\" OR FACET_DC:foo.bar.*)");
        Assertions.assertEquals("+FOO:bar +DOCTYPE:DOCSTRCT",
                SearchHelper.buildExpandQueryFromFacets(facets, Collections.singletonList("FOO:bar")));

        // Via regex
        String regex = "\\(FACET_DC:\"a.b[\\.\\w]*\" OR FACET_DC:a.b[\\.\\w]*\\.\\*\\)";

        facets = new ArrayList<>(2);
        facets.add("(FACET_DC:\"a.x\" OR FACET_DC:a.x.*)");
        facets.add("(FACET_DC:\"a.b\" OR FACET_DC:a.b.*)");
        Assertions.assertEquals("+(FACET_DC:\"a.b\" OR FACET_DC:a.b.*) +DOCTYPE:DOCSTRCT",
                SearchHelper.buildExpandQueryFromFacets(facets, Collections.singletonList(regex)));

        facets = new ArrayList<>(2);
        facets.add("(FACET_DC:\"a.x.c.d\" OR FACET_DC:a.x.c.d*)");
        facets.add("(FACET_DC:\"a.b.c.d\" OR FACET_DC:a.b.c.d.*)");
        Assertions.assertEquals("+(FACET_DC:\"a.b.c.d\" OR FACET_DC:a.b.c.d.*) +DOCTYPE:DOCSTRCT",
                SearchHelper.buildExpandQueryFromFacets(facets, Collections.singletonList(regex)));
    }

    /**
     * @verifies return empty string of no query allowed
     */
    @Test
    void buildExpandQueryFromFacets_shouldReturnEmptyStringOfNoQueryAllowed() {
        List<String> facets = new ArrayList<>(2);
        facets.add("FOO:bar");
        facets.add("(FACET_DC:\"foo.bar\" OR FACET_DC:foo.bar.*)");
        Assertions.assertTrue(SearchHelper.buildExpandQueryFromFacets(facets, Collections.singletonList("YARGLE:bargle")).isEmpty(),
                "+FOO:bar +DOCTYPE:DOCSTRCT");
    }

    /**
     * @see SearchHelper#unquoteValue(String)
     * @verifies return value if blank
     */
    @Test
    void unquoteValue_shouldReturnValueIfBlank() {
        assertEquals(" ", SearchHelper.unquoteValue(" ", false));
    }

    /**
     * @see SearchHelper#unquoteValue(String)
     * @verifies return value if not in quotes
     */
    @Test
    void unquoteValue_shouldReturnValueIfNotInQuotes() {
        assertEquals("foo bar", SearchHelper.unquoteValue("foo bar", false));
    }

    /**
     * @see SearchHelper#unquoteValue(String)
     * @verifies remove outer quotes and proximity suffix while preserving inner escaped quotes
     */
    @Test
    void unquoteValue_shouldRemoveOuterQuotesAndProximitySuffixWhilePreservingInnerEscapedQuotes() {
        assertEquals("foo bar", SearchHelper.unquoteValue("\"foo bar\"", false));
        assertEquals("foo bar", SearchHelper.unquoteValue("\"foo bar\"~10", false));
        assertEquals("foo \"bar\"", SearchHelper.unquoteValue("\"foo \"bar\"\"", false));
        assertEquals("foo \"bar bar\"", SearchHelper.unquoteValue("\"foo \"bar bar\"\"~20", false));
        assertEquals("value1 \\\"value2\\\"", SearchHelper.unquoteValue("\"value1 \\\"value2\\\"\"", true));
    }

    /**
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String,Locale)
     * @verifies parse phrase search query into group with a n d operator and correct field value pairs
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldParsePhraseSearchQueryIntoGroupWithANDOperatorAndCorrectFieldValuePairs() {
        SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery(
                "(+(SUPERDEFAULT:\"foo bar\" SUPERFULLTEXT:\"foo bar\" SUPERUGCTERMS:\"foo bar\" SUPERSEARCHTERMS_ARCHIVE:\"foo bar\""
                        + " DEFAULT:\"foo bar\" FULLTEXT:\"foo bar\" NORMDATATERMS:\"foo bar\" UGCTERMS:\"foo bar\" ANNOTATION_TEXT:\"foo bar\" SEARCHTERMS_ARCHIVE:\"foo bar\""
                        + " CMS_TEXT_ALL:\"foo bar\") +(SUPERFULLTEXT:\"bla blüp\" FULLTEXT:\"bla blüp\"))",
                null, null, "en");
        Assertions.assertNotNull(group);
        Assertions.assertEquals(SearchQueryGroupOperator.AND, group.getOperator());
        Assertions.assertEquals(3, group.getQueryItems().size());

        Assertions.assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), group.getQueryItems().get(0).getField());
        Assertions.assertEquals("foo bar", group.getQueryItems().get(0).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(0).getOperator());

        Assertions.assertEquals(SolrConstants.FULLTEXT, group.getQueryItems().get(1).getField());
        Assertions.assertEquals("bla blüp", group.getQueryItems().get(1).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(1).getOperator());
    }

    /**
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String,Locale)
     * @verifies parse regular search query and recognize NOT operator for negated subquery
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldParseRegularSearchQueryAndRecognizeNOTOperatorForNegatedSubquery() {
        SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery(
                "(+(SUPERDEFAULT:(foo bar) SUPERFULLTEXT:(foo bar) SUPERUGCTERMS:(foo bar) SUPERSEARCHTERMS_ARCHIVE:(foo bar) DEFAULT:(foo bar)"
                        + " FULLTEXT:(foo bar) NORMDATATERMS:(foo bar) UGCTERMS:(foo bar) ANNOTATION_TEXT:(foo bar) SEARCHTERMS_ARCHIVE:(foo bar) CMS_TEXT_ALL:(foo bar))"
                        + " -(SUPERFULLTEXT:(bla AND blüp) FULLTEXT:(bla AND blüp)))",
                null, null, "en");
        Assertions.assertNotNull(group);
        Assertions.assertEquals(SearchQueryGroupOperator.AND, group.getOperator());
        Assertions.assertEquals(3, group.getQueryItems().size());

        Assertions.assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), group.getQueryItems().get(0).getField());
        Assertions.assertEquals("foo bar", group.getQueryItems().get(0).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(0).getOperator());

        Assertions.assertEquals(SolrConstants.FULLTEXT, group.getQueryItems().get(1).getField());
        Assertions.assertEquals("bla blüp", group.getQueryItems().get(1).getValue());
        Assertions.assertEquals(SearchItemOperator.NOT, group.getQueryItems().get(1).getOperator());
    }

    /**
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String,String,Locale)
     * @verifies parse range query into item with value and value2 bounds
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldParseRangeQueryIntoItemWithValueAndValue2Bounds() {
        SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery("(MD_YEARPUBLISH:([1900 TO 2000]))", null, null, "en");
        Assertions.assertNotNull(group);
        Assertions.assertEquals(SearchQueryGroupOperator.AND, group.getOperator());
        Assertions.assertEquals(3, group.getQueryItems().size());

        Assertions.assertEquals("MD_YEARPUBLISH", group.getQueryItems().get(0).getField());
        Assertions.assertEquals("1900", group.getQueryItems().get(0).getValue());
        Assertions.assertEquals("2000", group.getQueryItems().get(0).getValue2());
        Assertions.assertEquals(SearchItemOperator.OR, group.getQueryItems().get(0).getOperator());
    }

    /**
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String,String,Locale)
     * @verifies parse facet string into query items with correct fields and AND operators
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldParseFacetStringIntoQueryItemsWithCorrectFieldsAndANDOperators() {
        SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery("", "DC:varia;;MD_CREATOR:bar;;", null, "en");
        Assertions.assertNotNull(group);
        Assertions.assertEquals(SearchQueryGroupOperator.AND, group.getOperator());
        Assertions.assertEquals(3, group.getQueryItems().size());

        Assertions.assertEquals(SolrConstants.DC, group.getQueryItems().get(0).getField());
        Assertions.assertEquals("varia", group.getQueryItems().get(0).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(0).getOperator());

        Assertions.assertEquals("MD_CREATOR", group.getQueryItems().get(1).getField());
        Assertions.assertEquals("bar", group.getQueryItems().get(1).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(1).getOperator());
    }

    /**
     * @see SearchHelper#parseSearchQueryGroupFromQuery(String,Locale)
     * @verifies parse mixed query with phrase regular range and facet items into six query items
     */
    @Test
    void parseSearchQueryGroupFromQuery_shouldParseMixedQueryWithPhraseRegularRangeAndFacetItemsIntoSixQueryItems() {
        SearchQueryGroup group = SearchHelper.parseSearchQueryGroupFromQuery(
                "(+(SUPERDEFAULT:\"foo bar\" SUPERFULLTEXT:\"foo bar\" SUPERUGCTERMS:\"foo bar\" SUPERSEARCHTERMS_ARCHIVE:\"foo bar\""
                        + " DEFAULT:\"foo bar\" FULLTEXT:\"foo bar\" NORMDATATERMS:\"foo bar\" UGCTERMS:\"foo bar\" ANNOTATION_TEXT:\"foo bar\" SEARCHTERMS_ARCHIVE:\"foo bar\""
                        + " CMS_TEXT_ALL:\"foo bar\") (SUPERFULLTEXT:(bla AND blüp) FULLTEXT:(bla AND blüp)) +(DOCSTRCT_TOP:\"monograph\")"
                        + " -(MD_YEARPUBLISH:([1900 TO 2000])))",
                "DC:varia;;MD_CREATOR:bar;;", null, "en");
        Assertions.assertNotNull(group);
        Assertions.assertEquals(6, group.getQueryItems().size());

        Assertions.assertEquals(SearchHelper.SEARCH_FILTER_ALL.getField(), group.getQueryItems().get(0).getField());
        Assertions.assertEquals("foo bar", group.getQueryItems().get(0).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(0).getOperator());

        Assertions.assertEquals(SolrConstants.FULLTEXT, group.getQueryItems().get(1).getField());
        Assertions.assertEquals("bla blüp", group.getQueryItems().get(1).getValue());
        Assertions.assertEquals(SearchItemOperator.OR, group.getQueryItems().get(1).getOperator());

        Assertions.assertEquals(SolrConstants.DOCSTRCT_TOP, group.getQueryItems().get(2).getField());
        Assertions.assertEquals("monograph", group.getQueryItems().get(2).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(2).getOperator());

        Assertions.assertEquals("MD_YEARPUBLISH", group.getQueryItems().get(3).getField());
        Assertions.assertEquals("1900", group.getQueryItems().get(3).getValue());
        Assertions.assertEquals("2000", group.getQueryItems().get(3).getValue2());
        Assertions.assertEquals(SearchItemOperator.NOT, group.getQueryItems().get(3).getOperator());

        Assertions.assertEquals(SolrConstants.DC, group.getQueryItems().get(4).getField());
        Assertions.assertEquals("varia", group.getQueryItems().get(4).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(4).getOperator());

        Assertions.assertEquals("MD_CREATOR", group.getQueryItems().get(5).getField());
        Assertions.assertEquals("bar", group.getQueryItems().get(5).getValue());
        Assertions.assertEquals(SearchItemOperator.AND, group.getQueryItems().get(5).getOperator());
    }

    /**
     * @see SearchHelper#prepareQuery(String)
     * @verifies wrap field value query in plus paren notation
     */
    @Test
    void prepareQuery_shouldWrapFieldValueQueryInPlusParenNotation() {
        assertEquals("+(foo:bar)", SearchHelper.prepareQuery("foo:bar"));
    }

    /**
     * @see SearchHelper#prepareQuery(String)
     * @verifies wrap query correctly
     */
    @Test
    void prepareQuery_shouldWrapQueryCorrectly() {
        // Single-arg prepareQuery wraps non-empty query in "+(...)" notation
        assertEquals("+(ISWORK:true)", SearchHelper.prepareQuery("ISWORK:true"));
        assertEquals("+(foo AND bar)", SearchHelper.prepareQuery("foo AND bar"));
    }

    /**
     * @see SearchHelper#prepareQuery(String)
     * @verifies wrap field:value query in +() notation
     */
    @Test
    void prepareQuery_shouldWrapFieldValueQueryInPlusParenNotation2() {
        // Verify that a field:value style query is wrapped in +() notation by the single-arg overload
        assertEquals("+(MD_TITLE:test)", SearchHelper.prepareQuery("MD_TITLE:test"));
        assertEquals("+(DC:collection1)", SearchHelper.prepareQuery("DC:collection1"));
    }

    /**
     * @see SearchHelper#prepareQuery(String)
     * @verifies wrap non-null query in parentheses
     */
    @Test
    void prepareQuery_shouldWrapNonNullQueryInParentheses2() {
        // Single-arg overload wraps non-null queries in "+(...)" which includes parentheses
        String result = SearchHelper.prepareQuery("some query");
        assertTrue(result.startsWith("+("));
        assertTrue(result.endsWith(")"));
        assertEquals("+(some query)", result);
    }

    /**
     * @see SearchHelper#prepareQuery(String,String)
     * @verifies prepare non-empty queries correctly
     */
    @Test
    void prepareQuery_shouldPrepareNonEmptyQueriesCorrectly() {
        // Two-arg overload wraps non-empty queries in plain parentheses (no + prefix)
        assertEquals("(FOO:bar)", SearchHelper.prepareQuery("FOO:bar", null));
        assertEquals("(ISWORK:true)", SearchHelper.prepareQuery("ISWORK:true", "fallback:query"));
        assertEquals("(complex AND query)", SearchHelper.prepareQuery("complex AND query", ""));
    }

    /**
     * @see SearchHelper#prepareQuery(String,String)
     * @verifies prepare empty queries correctly
     */
    @Test
    void prepareQuery_shouldPrepareEmptyQueriesCorrectly() {
        // Two-arg overload falls back to docstructWhitelistFilterQuery when query is empty
        assertEquals("DOCSTRCT:monograph", SearchHelper.prepareQuery(null, "DOCSTRCT:monograph"));
        assertEquals("DOCSTRCT:monograph", SearchHelper.prepareQuery("", "DOCSTRCT:monograph"));
        // When both query and whitelist filter are empty, falls back to ALL_RECORDS_QUERY
        assertEquals(SearchHelper.ALL_RECORDS_QUERY, SearchHelper.prepareQuery(null, ""));
        assertEquals(SearchHelper.ALL_RECORDS_QUERY, SearchHelper.prepareQuery("", null));
    }

    /**
     * @see SearchHelper#filterChildDocs(SolrDocumentList, String, java.util.Map, SearchHitFactory)
     * @verifies keep DOCSTRCT child docs when search terms are empty
     */
    @Test
    void filterChildDocs_shouldKeepDOCSTRCTChildDocsWhenSearchTermsAreEmpty() {
        // Regression scenario: calendar TocView date-range search. Each matching Issue is a
        // DOCSTRCT child with no text search term to match against — the filter must pass them
        // through so the user actually sees the date-matched issues as sub-hits.
        SolrDocumentList docs = new SolrDocumentList();
        org.apache.solr.common.SolrDocument issue1 = new org.apache.solr.common.SolrDocument();
        issue1.setField(SolrConstants.IDDOC, "10001");
        issue1.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        issue1.setField(SolrConstants.DOCSTRCT, "Issue");
        docs.add(issue1);
        org.apache.solr.common.SolrDocument issue2 = new org.apache.solr.common.SolrDocument();
        issue2.setField(SolrConstants.IDDOC, "10002");
        issue2.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        issue2.setField(SolrConstants.DOCSTRCT, "Issue");
        docs.add(issue2);

        SearchHitFactory factory = new SearchHitFactory(Collections.emptyMap(), null, null, 0, null, Locale.GERMAN);

        SolrDocumentList result = SearchHelper.filterChildDocs(docs, "42", new HashMap<>(), factory);
        Assertions.assertEquals(2, result.size());
    }

    /**
     * @see SearchHelper#filterChildDocs(SolrDocumentList, String, java.util.Map, SearchHitFactory)
     * @verifies keep DOCSTRCT child docs when search terms are null
     */
    @Test
    void filterChildDocs_shouldKeepDOCSTRCTChildDocsWhenSearchTermsAreNull() {
        SolrDocumentList docs = new SolrDocumentList();
        org.apache.solr.common.SolrDocument issue = new org.apache.solr.common.SolrDocument();
        issue.setField(SolrConstants.IDDOC, "10001");
        issue.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        issue.setField(SolrConstants.DOCSTRCT, "Issue");
        docs.add(issue);

        SearchHitFactory factory = new SearchHitFactory(null, null, null, 0, null, Locale.GERMAN);

        SolrDocumentList result = SearchHelper.filterChildDocs(docs, "42", null, factory);
        Assertions.assertEquals(1, result.size());
    }

    /**
     * @see SearchHelper#filterChildDocs(SolrDocumentList, String, java.util.Map, SearchHitFactory)
     * @verifies require search term match when search terms are present
     */
    @Test
    void filterChildDocs_shouldRequireSearchTermMatchWhenSearchTermsArePresent() {
        // Text-search path stays as-is: a DOCSTRCT without any metadata matching the search term
        // must NOT be added directly to the result list — the ownerDocs round-trip takes over.
        SolrDocumentList docs = new SolrDocumentList();
        org.apache.solr.common.SolrDocument issue = new org.apache.solr.common.SolrDocument();
        issue.setField(SolrConstants.IDDOC, "10001");
        issue.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        issue.setField(SolrConstants.DOCSTRCT, "Issue");
        // No MD_* fields → containsSearchTerms() returns false
        docs.add(issue);

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, Collections.singleton("vaduz"));
        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);

        SolrDocumentList result = SearchHelper.filterChildDocs(docs, "42", searchTerms, factory);
        Assertions.assertEquals(0, result.size());
    }

    /**
     * @see SearchHelper#filterChildDocs(SolrDocumentList, String, java.util.Map, SearchHitFactory)
     * @verifies keep DOCSTRCT child docs when search terms only contain structural fields
     */
    @Test
    void filterChildDocs_shouldKeepDOCSTRCTChildDocsWhenSearchTermsOnlyContainStructuralFields() {
        // Real-world scenario: extractSearchTermsFromQuery always adds PI_ANCHOR / TITLE_TERMS
        // to searchTerms, even for a pure date-range query. Without the text-term check the
        // filter would still drop all issues. With it, they must pass through.
        SolrDocumentList docs = new SolrDocumentList();
        org.apache.solr.common.SolrDocument issue = new org.apache.solr.common.SolrDocument();
        issue.setField(SolrConstants.IDDOC, "10001");
        issue.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        issue.setField(SolrConstants.DOCSTRCT, "Issue");
        docs.add(issue);

        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.PI_ANCHOR, Collections.singleton("000476564"));
        searchTerms.put("TITLE_TERMS", Collections.singleton("(000476564)"));
        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);

        SolrDocumentList result = SearchHelper.filterChildDocs(docs, "42", searchTerms, factory);
        Assertions.assertEquals(1, result.size());
    }

    /**
     * @see SearchHelper#filterChildDocs(SolrDocumentList, String, java.util.Map, SearchHitFactory)
     * @verifies keep DOCSTRCT child doc when phrase search term contains Solr-escaped whitespace
     */
    @Test
    void filterChildDocs_shouldKeepDOCSTRCTChildDocWhenPhraseSearchTermContainsSolrescapedWhitespace() {
        // Term browsing links carry the term in Solr-escaped form, e.g. MD_CREATOR_UNTOKENIZED:"Berner,\ Felix\ von"
        SolrDocumentList docs = new SolrDocumentList();
        SolrDocument article = new SolrDocument();
        article.setField(SolrConstants.IDDOC, "10001");
        article.setField(SolrConstants.DOCTYPE, "DOCSTRCT");
        article.setField(SolrConstants.DOCSTRCT, "article");
        article.setField("MD_CREATOR", "Berner, Felix von");
        docs.add(article);

        Map<String, Set<String>> searchTerms =
                SearchHelper.extractSearchTermsFromQuery("MD_CREATOR_UNTOKENIZED:\"Berner,\\ Felix\\ von\"", null);
        SearchHitFactory factory = new SearchHitFactory(searchTerms, null, null, 0, null, Locale.GERMAN);

        SolrDocumentList result = SearchHelper.filterChildDocs(docs, "42", searchTerms, factory);
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals("10001", result.get(0).getFieldValue(SolrConstants.IDDOC));
    }

    /**
     * @see SearchHelper#hasTextSearchTerm(java.util.Map)
     * @verifies return false for null map
     */
    @Test
    void hasTextSearchTerm_shouldReturnFalseForNullMap() {
        Assertions.assertFalse(SearchHelper.hasTextSearchTerm(null));
    }

    /**
     * @see SearchHelper#hasTextSearchTerm(java.util.Map)
     * @verifies return false when only structural fields are present
     */
    @Test
    void hasTextSearchTerm_shouldReturnFalseWhenOnlyStructuralFieldsArePresent() {
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.PI_ANCHOR, Collections.singleton("000476564"));
        searchTerms.put(SolrConstants.PI_TOPSTRUCT, Collections.singleton("000476564_2021"));
        searchTerms.put("TITLE_TERMS", Collections.singleton("(x)"));
        Assertions.assertFalse(SearchHelper.hasTextSearchTerm(searchTerms));
    }

    /**
     * @see SearchHelper#hasTextSearchTerm(java.util.Map)
     * @verifies return true when DEFAULT field has values
     */
    @Test
    void hasTextSearchTerm_shouldReturnTrueWhenDEFAULTFieldHasValues() {
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, Collections.singleton("vaduz"));
        Assertions.assertTrue(SearchHelper.hasTextSearchTerm(searchTerms));
    }

    /**
     * @see SearchHelper#hasTextSearchTerm(java.util.Map)
     * @verifies return true when an MD_ field has values
     */
    @Test
    void hasTextSearchTerm_shouldReturnTrueWhenAnMDFieldHasValues() {
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put("MD_TITLE", Collections.singleton("something"));
        Assertions.assertTrue(SearchHelper.hasTextSearchTerm(searchTerms));
    }

    /**
     * @see SearchHelper#hasTextSearchTerm(java.util.Map)
     * @verifies return false when text field has only empty value set
     */
    @Test
    void hasTextSearchTerm_shouldReturnFalseWhenTextFieldHasOnlyEmptyValueSet() {
        Map<String, Set<String>> searchTerms = new HashMap<>();
        searchTerms.put(SolrConstants.DEFAULT, new HashSet<>());
        Assertions.assertFalse(SearchHelper.hasTextSearchTerm(searchTerms));
    }

    /**
     * @see SearchHelper#facetifyList(List)
     * @verifies return modifiable list if source list is null
     */
    @Test
    void facetifyList_shouldReturnModifiableListIfSourceListIsNull() {
        List<String> result = SearchHelper.facetifyList(null);
        Assertions.assertTrue(result.isEmpty());
        result.add("FACET_TEST");
        Assertions.assertEquals(1, result.size());
    }

    /**
     * @see SearchHelper#getGroupMemberCount(String,String)
     * @verifies return correct count
     */
    @Test
    void getGroupMemberCount_shouldReturnCorrectCount() throws Exception {
        long expected = DataManager.getInstance().getSearchIndex().getHitCount("+GROUPID_CONVOLUTE:287831965_F75a +ISWORK:true");
        Assertions.assertTrue(expected > 0, "test index group must have members");
        Assertions.assertEquals(expected, SearchHelper.getGroupMemberCount("GROUPID_CONVOLUTE", "287831965_F75a"));
        Assertions.assertEquals(0, SearchHelper.getGroupMemberCount("GROUPID_CONVOLUTE", "no_such_group"));
    }

    /**
     * @see SearchHelper#getGroupMemberCount(String,String)
     * @verifies return zero if group id field invalid
     */
    @Test
    void getGroupMemberCount_shouldReturnZeroIfGroupIdFieldInvalid() throws Exception {
        Assertions.assertEquals(0, SearchHelper.getGroupMemberCount(null, "287831965_F75a"));
        Assertions.assertEquals(0, SearchHelper.getGroupMemberCount("PI", "287831965_F75a"));
        Assertions.assertEquals(0, SearchHelper.getGroupMemberCount("GROUPID_CONVOLUTE:* OR PI", "287831965_F75a"));
        Assertions.assertEquals(0, SearchHelper.getGroupMemberCount("GROUPID_CONVOLUTE", " "));
    }

    /**
     * @see SearchHelper#generateQueryParams(String)
     * @verifies build boost query from configured fields and factor
     */
    @Test
    void generateQueryParams_shouldBuildBoostQueryFromConfiguredFieldsAndFactor() {
        // config_viewer.test.xml: boosting enabled, factor 15.5, MD_TITLE^10, MD_AUTHOR^2
        Map<String, String> params = SearchHelper.generateQueryParams("foo bar");
        Assertions.assertEquals("edismax", params.get("defType"));
        Assertions.assertEquals("* _query_", params.get("uf"));
        // ClientUtils.escapeQueryChars escapes whitespace in the term query, as in the original implementation.
        // Configured MD_ fields are mapped to their norm-free BOOST_ twins via boostifyField.
        // MD_AUTHOR carries a condition="ISANCHOR:true" in config_viewer.test.xml; MD_TITLE uses the default PI:* condition.
        Assertions.assertEquals("(+PI:* +BOOST_TITLE:(foo\\ bar))^155.0 (+ISANCHOR:true +BOOST_AUTHOR:(foo\\ bar))^31.0", params.get("bq"));
    }

    /**
     * @see SearchHelper#generateQueryParams(String)
     * @verifies not add boost query for empty term query
     */
    @Test
    void generateQueryParams_shouldNotAddBoostQueryForEmptyTermQuery() {
        Map<String, String> params = SearchHelper.generateQueryParams("");
        Assertions.assertEquals("edismax", params.get("defType"));
        Assertions.assertFalse(params.containsKey("bq"));
    }

    /**
     * @see SearchHelper#applyEmptySearchSortFallback(List, List, boolean, String)
     * @verifies return unchanged when text search term present
     */
    @Test
    void applyEmptySearchSortFallback_shouldReturnUnchangedWhenTextSearchTermPresent() {
        List<StringPair> sortFields = new ArrayList<>(List.of(new StringPair(SolrConstants.SORT_RELEVANCE, "asc")));
        List<StringPair> result = SearchHelper.applyEmptySearchSortFallback(sortFields, sortFields, true, "!SORT_DATEUPDATED");
        Assertions.assertSame(sortFields, result);
    }

    /**
     * @see SearchHelper#applyEmptySearchSortFallback(List, List, boolean, String)
     * @verifies return unchanged when empty search sort not configured
     */
    @Test
    void applyEmptySearchSortFallback_shouldReturnUnchangedWhenEmptySearchSortNotConfigured() {
        List<StringPair> sortFields = new ArrayList<>(List.of(new StringPair(SolrConstants.SORT_RELEVANCE, "asc")));
        List<StringPair> result = SearchHelper.applyEmptySearchSortFallback(sortFields, sortFields, false, "");
        Assertions.assertSame(sortFields, result);
    }

    /**
     * @see SearchHelper#applyEmptySearchSortFallback(List, List, boolean, String)
     * @verifies return unchanged when user chose explicit sort
     */
    @Test
    void applyEmptySearchSortFallback_shouldReturnUnchangedWhenUserChoseExplicitSort() {
        List<StringPair> sortFields = new ArrayList<>(List.of(new StringPair("SORT_TITLE", "asc")));
        List<StringPair> result = SearchHelper.applyEmptySearchSortFallback(sortFields, sortFields, false, "!SORT_DATEUPDATED");
        Assertions.assertSame(sortFields, result);
    }

    /**
     * @see SearchHelper#applyEmptySearchSortFallback(List, List, boolean, String)
     * @verifies replace relevance with fallback sort when no text terms and no explicit sort
     */
    @Test
    void applyEmptySearchSortFallback_shouldReplaceRelevanceWithFallbackSortWhenNoTextTermsAndNoExplicitSort() {
        // static field prepended by getAllSortFields, then the RELEVANCE no-op
        List<StringPair> all = new ArrayList<>(List.of(new StringPair("BOOL_PRIORITIZE", "desc"),
                new StringPair(SolrConstants.SORT_RELEVANCE, "asc")));
        List<StringPair> userSortFields = List.of(new StringPair(SolrConstants.SORT_RELEVANCE, "asc"));
        List<StringPair> result = SearchHelper.applyEmptySearchSortFallback(all, userSortFields, false, "!SORT_DATEUPDATED");
        Assertions.assertEquals(2, result.size());
        // static field preserved, RELEVANCE replaced by the descending fallback
        Assertions.assertEquals("BOOL_PRIORITIZE", result.get(0).getOne());
        Assertions.assertEquals("SORT_DATEUPDATED", result.get(1).getOne());
        Assertions.assertEquals("desc", result.get(1).getTwo());
    }

    private static SearchQueryItem andItem(String field, String value) {
        SearchQueryItem item = new SearchQueryItem();
        item.setField(field);
        item.setValue(value);
        item.setOperator(SearchQueryItem.SearchItemOperator.AND);
        return item;
    }

    /**
     * @see SearchHelper#buildGroupCooccurrenceBoostQuery(IndexAccess, List, float)
     * @verifies build join boost query for multiple metadata group fields
     */
    @Test
    void buildGroupCooccurrenceBoostQuery_shouldBuildJoinBoostQueryForMultipleMetadataGroupFields() {
        List<SearchQueryItem> items = List.of(andItem("MD_STREET", "Hauptstrasse"), andItem("MD_CITY", "Bern"));
        String result =
                SearchHelper.buildGroupCooccurrenceBoostQuery(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION), items, 100f);
        Assertions.assertTrue(result.startsWith("_query_:\"{!join from=PI_TOPSTRUCT to=PI}+(+DOCTYPE:METADATA"), result);
        Assertions.assertTrue(result.contains("MD_STREET:"), result);
        Assertions.assertTrue(result.contains("MD_CITY:"), result);
        Assertions.assertTrue(result.endsWith(")\"^100.0"), result);
    }

    /**
     * @see SearchHelper#buildGroupCooccurrenceBoostQuery(IndexAccess, List, float)
     * @verifies put access condition inside the join
     */
    @Test
    void buildGroupCooccurrenceBoostQuery_shouldPutAccessConditionInsideTheJoin() {
        List<SearchQueryItem> items = List.of(andItem("MD_STREET", "Hauptstrasse"), andItem("MD_CITY", "Bern"));
        IndexAccess index = IndexAccess.anonymous();
        String result = SearchHelper.buildGroupCooccurrenceBoostQuery(index, items, 100f);
        Assertions.assertFalse(index.accessFilterQuery().isEmpty());
        Assertions.assertTrue(result.endsWith(IndexAccess.escapeForNestedQuery(index.joinCondition()) + "\"^100.0"), result);
        // The index accepts the boost query in the form the search sends it
        Map<String, String> params = Map.of("defType", "edismax", "bq", result);
        Assertions.assertDoesNotThrow(() -> index.search("+ISWORK:true", 0, 1, null, null, null, null, null, params));
    }

    /**
     * @see SearchHelper#buildGroupCooccurrenceBoostQuery(IndexAccess, List, float)
     * @verifies return empty string for fewer than two metadata fields
     */
    @Test
    void buildGroupCooccurrenceBoostQuery_shouldReturnEmptyStringForFewerThanTwoMetadataFields() {
        List<SearchQueryItem> items = List.of(andItem("MD_STREET", "Hauptstrasse"));
        Assertions.assertEquals("", SearchHelper.buildGroupCooccurrenceBoostQuery(IndexAccess.anonymous(), items, 100f));
    }

    /**
     * @see SearchHelper#encodeSortStringForUrl(String)
     * @verifies encode semicolons
     */
    @Test
    void encodeSortStringForUrl_shouldEncodeSemicolons() {
        Assertions.assertEquals("SORT_TITLE%3BSORT_CREATOR", SearchHelper.encodeSortStringForUrl("SORT_TITLE;SORT_CREATOR"));
        Assertions.assertEquals("FACET_DC%3B", SearchHelper.encodeSortStringForUrl("FACET_DC;"));
    }

    /**
     * @see SearchHelper#encodeSortStringForUrl(String)
     * @verifies leave values without semicolons unchanged
     */
    @Test
    void encodeSortStringForUrl_shouldLeaveValuesWithoutSemicolonsUnchanged() {
        Assertions.assertEquals("!SORT_TITLE", SearchHelper.encodeSortStringForUrl("!SORT_TITLE"));
        Assertions.assertEquals("-", SearchHelper.encodeSortStringForUrl("-"));
        Assertions.assertEquals("SORT_TITLE%3BSORT_CREATOR", SearchHelper.encodeSortStringForUrl("SORT_TITLE%3BSORT_CREATOR"));
        Assertions.assertNull(SearchHelper.encodeSortStringForUrl(null));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies accept field names
     */
    @Test
    void isValidSortString_shouldAcceptFieldNames() {
        Assertions.assertTrue(SearchHelper.isValidSortString("SORT_TITLE"));
        Assertions.assertTrue(SearchHelper.isValidSortString("DATECREATED"));
        Assertions.assertTrue(SearchHelper.isValidSortString("MD_YEARPUBLISH_UNTOKENIZED"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies accept descending prefix
     */
    @Test
    void isValidSortString_shouldAcceptDescendingPrefix() {
        Assertions.assertTrue(SearchHelper.isValidSortString("!SORT_TITLE"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies accept multiple fields
     */
    @Test
    void isValidSortString_shouldAcceptMultipleFields() {
        Assertions.assertTrue(SearchHelper.isValidSortString("SORT_CREATOR;!SORT_TITLE"));
        // Grouping field without further sort fields (CMSRecordListContent)
        Assertions.assertTrue(SearchHelper.isValidSortString("FACET_DC;"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies accept relevance and random seed
     */
    @Test
    void isValidSortString_shouldAcceptRelevanceAndRandomSeed() {
        Assertions.assertTrue(SearchHelper.isValidSortString(SolrConstants.SORT_RELEVANCE));
        Assertions.assertTrue(SearchHelper.isValidSortString(SolrConstants.SORT_RANDOM));
        Assertions.assertTrue(SearchHelper.isValidSortString("random_482913"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies reject function sorts
     */
    @Test
    void isValidSortString_shouldRejectFunctionSorts() {
        Assertions.assertFalse(SearchHelper.isValidSortString("strdist(\"-alert(document.domain)-\",PI_TOPSTRUCT,edit)"));
        Assertions.assertFalse(SearchHelper.isValidSortString("if(exists(query({!lucene v='*:*'})),A,B)"));
        Assertions.assertFalse(SearchHelper.isValidSortString("docfreq(FULLTEXT,'x')"));
        Assertions.assertFalse(SearchHelper.isValidSortString("SORT_TITLE asc"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies reject quotes and markup
     */
    @Test
    void isValidSortString_shouldRejectQuotesAndMarkup() {
        Assertions.assertFalse(SearchHelper.isValidSortString("SORT_\"TITLE"));
        Assertions.assertFalse(SearchHelper.isValidSortString("SORT_TITLE'"));
        Assertions.assertFalse(SearchHelper.isValidSortString("<script>"));
        Assertions.assertFalse(SearchHelper.isValidSortString("SORT_TITLE;</script>"));
        Assertions.assertFalse(SearchHelper.isValidSortString("!!SORT_TITLE"));
    }

    /**
     * @see SearchHelper#isValidSortString(String)
     * @verifies reject empty fields
     */
    @Test
    void isValidSortString_shouldRejectEmptyFields() {
        Assertions.assertFalse(SearchHelper.isValidSortString(null));
        Assertions.assertFalse(SearchHelper.isValidSortString(""));
        Assertions.assertFalse(SearchHelper.isValidSortString("!"));
        Assertions.assertFalse(SearchHelper.isValidSortString("SORT_A;;SORT_B"));
        Assertions.assertFalse(SearchHelper.isValidSortString(";SORT_A"));
    }

    /**
     * Returns the access condition that a join built without a request carries.
     */
    private static String anonymousCondition() {
        return IndexAccess.anonymous().joinCondition();
    }
}
