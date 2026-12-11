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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.NavigationHelper;
import io.goobi.viewer.model.metadata.MetadataParameter.MetadataParameterType;
import io.goobi.viewer.model.metadata.MetadataReplaceRule.MetadataReplaceRuleType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.viewer.StructElement;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.MetadataGroupType;

class MetadataTest extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @see Metadata#filterMetadata(List,Locale)
     * @verifies return languagespecific version of a field
     */
    @Test
    void filterMetadata_shouldReturnLanguagespecificVersionOfAField() {
        List<Metadata> metadataList = new ArrayList<>();
        metadataList.add(new Metadata("", "MD_TITLE_LANG_DE", "", "föö"));
        metadataList.add(new Metadata("", "MD_TITLE_LANG_EN", "", "foo"));
        metadataList.add(new Metadata("", "MD_TITLE", "", "bar"));
        List<Metadata> filteredList = Metadata.filterMetadata(metadataList, "en", null);
        assertEquals(1, filteredList.size());
        assertEquals("MD_TITLE_LANG_EN", filteredList.get(0).getLabel());
    }

    /**
     * @see Metadata#filterMetadata(List,Locale)
     * @verifies return generic version if no language specific version is found
     */
    @Test
    void filterMetadata_shouldReturnGenericVersionIfNoLanguageSpecificVersionIsFound() {
        List<Metadata> metadataList = new ArrayList<>();
        metadataList.add(new Metadata("", "MD_TITLE_LANG_DE", "", "foo"));
        metadataList.add(new Metadata("", "MD_TITLE", "", "bar"));
        List<Metadata> filteredList = Metadata.filterMetadata(metadataList, "en", null);
        assertEquals(1, filteredList.size());
        assertEquals("MD_TITLE", filteredList.get(0).getLabel());
    }

    /**
     * @see Metadata#filterMetadata(List,String)
     * @verifies preserve metadata field order
     */
    @Test
    void filterMetadata_shouldPreserveMetadataFieldOrder() {
        List<Metadata> metadataList = new ArrayList<>();
        metadataList.add(new Metadata("", "MD_TITLE_LANG_EN", "", "foo"));
        metadataList.add(new Metadata("", "MD_TITLE_LANG_DE", "", "foo"));
        metadataList.add(new Metadata("", SolrConstants.PI, "", "PPN123"));
        metadataList.add(new Metadata("", "MD_DESCRIPTION_LANG_EN", "", "foo"));
        List<Metadata> filteredList = Metadata.filterMetadata(metadataList, "en", null);
        assertEquals(3, filteredList.size());
        assertEquals("MD_TITLE_LANG_EN", filteredList.get(0).getLabel());
        assertEquals(SolrConstants.PI, filteredList.get(1).getLabel());
        assertEquals("MD_DESCRIPTION_LANG_EN", filteredList.get(2).getLabel());
    }

    /**
     * @see Metadata#filterMetadata(List,String,String)
     * @verifies return only metadata entries matching the given field name and language
     */
    @Test
    void filterMetadata_shouldReturnOnlyMetadataEntriesMatchingTheGivenFieldNameAndLanguage() {
        List<Metadata> metadataList = new ArrayList<>();
        metadataList.add(new Metadata("", "MD_TITLE_LANG_EN", "", "foo"));
        metadataList.add(new Metadata("", "MD_TITLE_LANG_DE", "", "foo"));
        metadataList.add(new Metadata("", SolrConstants.PI, "", "PPN123"));
        metadataList.add(new Metadata("", "MD_DESCRIPTION_LANG_EN", "", "foo"));
        List<Metadata> filteredList = Metadata.filterMetadata(metadataList, "en", "MD_DESCRIPTION");
        assertEquals(1, filteredList.size());
        assertEquals("MD_DESCRIPTION_LANG_EN", filteredList.get(0).getLabel());
    }

    /**
     * @see Metadata#buildHierarchicalValue(String,Locale,NavigationHelper)
     * @verifies build value correctly
     */
    @Test
    void buildHierarchicalValue_shouldBuildValueCorrectly() {
        {
            String value = Metadata.buildHierarchicalValue("DC", "a.b", null, "http://localhost:8080/");
            assertEquals(
                    "<a href=\"http://localhost:8080/browse/-/1/-/DC:a/\">a</a> <span class=\"hierarchy-separator\" aria-hidden=\"true\"></span>"
                            + " <a href=\"http://localhost:8080/browse/-/1/-/DC:a.b/\">a.b</a>",
                    value);
        }
        {
            // No root URL
            String value = Metadata.buildHierarchicalValue("DC", "a.b.c.d", null, null);
            assertEquals(
                    "a <span class=\"hierarchy-separator\" aria-hidden=\"true\"></span> a.b <span class=\"hierarchy-separator\" aria-hidden=\"true\"></span>"
                            + " a.b.c <span class=\"hierarchy-separator\" aria-hidden=\"true\"></span> a.b.c.d",
                    value);
        }
    }

    /**
     * @see Metadata#buildHierarchicalValue(String,String,Locale,String)
     * @verifies add configured collection sort field
     */
    @Test
    void buildHierarchicalValue_shouldAddConfiguredCollectionSortField() {
        String value = Metadata.buildHierarchicalValue("DC", "collection1", null, "http://localhost:8080/");
        assertEquals("<a href=\"http://localhost:8080/browse/-/1/SORT_TITLE/DC:collection1/\">collection1</a>", value);
    }

    /**
     * @verifies return true if all paramValues are empty
     * @see Metadata#isBlank()
     */
    @Test
    void isBlank_shouldReturnTrueIfAllParamValuesAreEmpty() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        assertEquals(1, metadata.getValues().size());
        Assertions.assertTrue(metadata.isBlank(null));
    }

    /**
     * @verifies return false if at least one paramValue is not empty
     * @see Metadata#isBlank()
     */
    @Test
    void isBlank_shouldReturnFalseIfAtLeastOneParamValueIsNotEmpty() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "val");
        assertEquals(1, metadata.getValues().size());
        Assertions.assertFalse(metadata.isBlank(null));
    }

    /**
     * @verifies resolve numvolumes param to the live volume count for an anchor
     * @see Metadata#populate(StructElement, String, java.util.List, Locale)
     */
    @Test
    void populate_shouldResolveNumvolumesParamLiveForAnchor() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":306653648", null);
        Assertions.assertNotNull(doc);
        StructElement anchor = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        Assertions.assertTrue(anchor.isAnchor());

        long expected = SearchHelper.getVolumeCount("306653648");
        Assertions.assertTrue(expected > 0, "test index anchor must have volumes");

        Metadata metadata = new Metadata("numYears", "",
                Collections.singletonList(new MetadataParameter().setType(MetadataParameterType.NUMVOLUMES)));
        metadata.populate(anchor, String.valueOf(anchor.getLuceneId()), null, Locale.ENGLISH);

        Assertions.assertFalse(metadata.isBlank(null));
        assertEquals(String.valueOf(expected), metadata.getValues().get(0).getComboValueShort(0));
    }

    /**
     * @see Metadata#populate(StructElement, StructElement, String, List, Map, int, Locale)
     * @verifies use anchorfield values from anchor struct element
     */
    @Test
    void populate_shouldUseAnchorfieldValuesFromAnchorStructElement() throws Exception {
        SolrDocument anchorDoc = new SolrDocument();
        anchorDoc.setField(SolrConstants.IDDOC, "anchor-iddoc");
        anchorDoc.setField(SolrConstants.ISANCHOR, true);
        anchorDoc.setField("MD_TITLE", "Anchor title");
        StructElement anchorSe = new StructElement("anchor-iddoc", anchorDoc);
        Assertions.assertTrue(anchorSe.isAnchor());

        SolrDocument volumeDoc = new SolrDocument();
        volumeDoc.setField(SolrConstants.IDDOC, "volume-iddoc");
        volumeDoc.setField(SolrConstants.ISWORK, true);
        StructElement se = new StructElement("volume-iddoc", volumeDoc);

        Metadata metadata = new Metadata("MD_ANCHORTITLE", "",
                Collections.singletonList(new MetadataParameter().setType(MetadataParameterType.ANCHORFIELD).setKey("MD_TITLE")));
        Assertions.assertTrue(metadata.populate(se, anchorSe, "volume-iddoc", null, null, 0, Locale.ENGLISH));
        assertEquals("Anchor title", metadata.getValues().get(0).getComboValueShort(0));
    }

    /**
     * @see Metadata#populate(StructElement, StructElement, String, List, Map, int, Locale)
     * @verifies not fail if anchor struct element has no topstruct
     */
    @Test
    void populate_shouldNotFailIfAnchorStructElementHasNoTopstruct() throws Exception {
        // Neither anchor nor work and without IDDOC_TOPSTRUCT, like an element whose Solr doc could not be loaded
        SolrDocument anchorDoc = new SolrDocument();
        anchorDoc.setField(SolrConstants.IDDOC, "anchor-iddoc");
        anchorDoc.setField("MD_TITLE", "Anchor title");
        StructElement anchorSe = new StructElement("anchor-iddoc", anchorDoc);
        Assertions.assertNull(anchorSe.getTopStruct());

        SolrDocument volumeDoc = new SolrDocument();
        volumeDoc.setField(SolrConstants.IDDOC, "volume-iddoc");
        volumeDoc.setField(SolrConstants.ISWORK, true);
        StructElement se = new StructElement("volume-iddoc", volumeDoc);

        Metadata metadata = new Metadata("MD_ANCHORTITLE", "",
                Collections.singletonList(new MetadataParameter().setType(MetadataParameterType.ANCHORFIELD).setKey("MD_TITLE")));
        Assertions.assertTrue(metadata.populate(se, anchorSe, "volume-iddoc", null, null, 0, Locale.ENGLISH));
        assertEquals("Anchor title", metadata.getValues().get(0).getComboValueShort(0));
    }

    /**
     * @verifies resolve numvolumes param to the live member count for a group
     * @see Metadata#populate(StructElement, String, java.util.List, Locale)
     */
    @Test
    void populate_shouldResolveNumvolumesParamLiveForGroup() throws Exception {
        SolrDocument doc = DataManager.getInstance().getSearchIndex().getFirstDoc(SolrConstants.PI + ":287831965_F75a", null);
        Assertions.assertNotNull(doc);
        StructElement group = new StructElement((String) doc.getFieldValue(SolrConstants.IDDOC), doc);
        Assertions.assertTrue(group.isGroup());

        long expected = SearchHelper.getGroupMemberCount(group.getGroupIdField(), "287831965_F75a");
        Assertions.assertTrue(expected > 0, "test index group must have members");

        Metadata metadata = new Metadata("MD_PODCASTFOLGEN", "",
                Collections.singletonList(new MetadataParameter().setType(MetadataParameterType.NUMVOLUMES)));
        metadata.populate(group, String.valueOf(group.getLuceneId()), null, Locale.ENGLISH);

        Assertions.assertFalse(metadata.isBlank(null));
        assertEquals(String.valueOf(expected), metadata.getValues().get(0).getComboValueShort(0));
    }

    /**
     * @verifies return true if all values have different ownerIddoc
     */
    @Test
    void isBlank_shouldReturnTrueIfAllValuesHaveDifferentOwnerIddoc() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] values = new String[] { "val1", "val2" };
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(values), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        Assertions.assertTrue(metadata.isBlank("789"));
    }

    /**
     * @verifies return false if at least one value has same ownerIddoc
     */
    @Test
    void isBlank_shouldReturnFalseIfAtLeastOneValueHasSameOwnerIddoc() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] values = new String[] { "val1", "val2" };
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(values), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        Assertions.assertFalse(metadata.isBlank("456"));
    }

    /**
     * No-arg isBlank() delegates to isBlank(null), returning all values regardless of ownerIddoc.
     * Even when at least one value has a matching ownerIddoc, the method returns true
     * if all param values are blank.
     *
     * @see Metadata#isBlank()
     * @verifies return true if at least one value has same ownerIddoc
     */
    @Test
    void isBlankNoArg_shouldReturnTrueIfAtLeastOneValueHasSameOwnerIddoc() {
        // Set up metadata with two blank-valued entries that have different ownerIddocs
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] blankValues = new String[] { "", "" };
        metadata.setParamValue(0, 0, Arrays.asList(blankValues), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(blankValues), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        // No-arg isBlank() returns all values; all param values are blank, so result is true
        Assertions.assertTrue(metadata.isBlank());
    }

    /**
     * When filtering by ownerIddoc, if the matching value has blank param values, isBlank returns true.
     *
     * @see Metadata#isBlank(String)
     * @verifies return true if at least one value has same ownerIddoc
     */
    @Test
    void isBlankWithOwnerIddoc_shouldReturnTrueIfAtLeastOneValueHasSameOwnerIddoc() {
        // Set up metadata with one non-blank entry (ownerIddoc "123") and one blank entry (ownerIddoc "456")
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] nonBlankValues = new String[] { "val1", "val2" };
        String[] blankValues = new String[] { "", "" };
        metadata.setParamValue(0, 0, Arrays.asList(nonBlankValues), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(blankValues), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        // Filter by ownerIddoc "456" which has blank param values, so isBlank returns true
        Assertions.assertTrue(metadata.isBlank("456"));
    }

    /**
     * @throws IndexUnreachableException
     * @verifies populate group correctly
     */
    @Test
    void populateGroup_shouldPopulateGroupCorrectly() throws IndexUnreachableException, PresentationException {
        Metadata metadata = new Metadata("", "MD_CREATOR", "{1}{3}", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_VALUE"));
        metadata.getParams().get(0).setReplaceRules(Collections.singletonList(new MetadataReplaceRule(",", ";", MetadataReplaceRuleType.STRING)));
        metadata.getParams()
                .add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_LIFEPERIOD").setPrefix(" (").setSuffix(")"));

        StructElement se = new StructElement();
        Assertions.assertTrue(metadata.populateGroup(se, getTopDocstructIddoc("808996762"), null, null, 0, Locale.ENGLISH));
        assertEquals("Gloselius; Melchior", metadata.getValues().get(0).getComboValueShort(0));
        assertEquals(" (1552-1630)", metadata.getValues().get(0).getComboValueShort(1));
    }

    /**
     * @throws IndexUnreachableException
     * @verifies apply default value if none found
     */
    @Test
    void populateGroup_shouldApplyDefaultValueIfNoneFound() throws IndexUnreachableException, PresentationException {
        Metadata metadata = new Metadata("", "MD_PLACEPUBLISH", "{1}{3}", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_VALUE"));
        metadata.getParams()
                .add(new MetadataParameter().setType(MetadataParameterType.FIELD)
                        .setKey("NORM_LOCATION")
                        .setPrefix(" (")
                        .setSuffix(")")
                        .setDefaultValue("???"));

        StructElement se = new StructElement();
        // The places of publication of 1045513032 have no NORM_LOCATION
        Assertions.assertTrue(metadata.populateGroup(se, getTopDocstructIddoc("1045513032"), null, null, 0, Locale.ENGLISH));
        assertEquals("Berlin", metadata.getValues().get(0).getComboValueShort(0));
        assertEquals(" (???)", metadata.getValues().get(0).getComboValueShort(1));
        assertEquals("Kiel", metadata.getValues().get(1).getComboValueShort(0));
        assertEquals(" (???)", metadata.getValues().get(1).getComboValueShort(1));
    }

    /**
     * @verifies store multiple values for a single param index preserving order
     */
    @Test
    void setParamValue_shouldStoreMultipleValuesForASingleParamIndexPreservingOrder() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        String[] values = new String[] { "val1", "val2" };
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setPrefix("pre_").setSuffix("_suf"));
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, null, null);
        assertEquals(1, metadata.getValues().size());
        assertEquals(1, metadata.getValues().get(0).getParamValues().size());
        assertEquals(2, metadata.getValues().get(0).getParamValues().get(0).size());
        assertEquals("val1", metadata.getValues().get(0).getParamValues().get(0).get(0));
        assertEquals("val2", metadata.getValues().get(0).getParamValues().get(0).get(1));
    }

    /**
     * @verifies set groupTypeForUrl on the metadata value when group type is provided
     */
    @Test
    void setParamValue_shouldSetGroupTypeForUrlOnTheMetadataValueWhenGroupTypeIsProvided() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        String[] values = new String[] { "val1", "val2" };
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setPrefix("pre_").setSuffix("_suf"));
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, MetadataGroupType.CORPORATION.name(), null);
        assertEquals(1, metadata.getValues().size());
        assertEquals(MetadataGroupType.CORPORATION.name(), metadata.getValues().get(0).getGroupTypeForUrl());
    }

    /**
     * @verifies return all values if ownerIddoc null
     */
    @Test
    void getValuesForOwner_shouldReturnAllValuesIfOwnerIddocNull() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] values = new String[] { "val1", "val2" };
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(values), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        assertEquals(2, metadata.getValuesForOwner(null).size());
    }

    /**
     * @verifies return only values for the given ownerIddoc
     */
    @Test
    void getValuesForOwner_shouldReturnOnlyValuesForTheGivenOwnerIddoc() {
        Metadata metadata = new Metadata("", "MD_FIELD", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD));
        String[] values = new String[] { "val1", "val2" };
        metadata.setParamValue(0, 0, Arrays.asList(values), "", null, null, null, null);
        metadata.setParamValue(1, 0, Arrays.asList(values), "", null, null, null, null);
        assertEquals(2, metadata.getValues().size());
        metadata.getValues().get(0).setOwnerIddoc("123");
        metadata.getValues().get(1).setOwnerIddoc("456");

        List<MetadataValue> mdValues = metadata.getValuesForOwner("456");
        assertEquals(1, mdValues.size());
        assertEquals("456", mdValues.get(0).getOwnerIddoc());
    }

    /**
     * @see Metadata#getMasterValue()
     * @verifies return placeholders for every parameter for group metadata if masterValue empty
     */
    @Test
    void getMasterValue_shouldReturnPlaceholdersForEveryParameterForGroupMetadataIfMasterValueEmpty() {
        List<MetadataParameter> params = new ArrayList<>(3);
        params.add(new MetadataParameter());
        params.add(new MetadataParameter());
        params.add(new MetadataParameter());
        params.add(new MetadataParameter());
        params.add(new MetadataParameter());
        assertEquals("{1}{3}{5}{7}{9}", new Metadata("foo", null, params).setGroup(true).getMasterValue());
    }

    /**
     * @see Metadata#getMasterValue()
     * @verifies return single placeholder for non group metadata if masterValue empty
     */
    @Test
    void getMasterValue_shouldReturnSinglePlaceholderForNonGroupMetadataIfMasterValueEmpty() {
        assertEquals("{0}", new Metadata().getMasterValue());

    }

    /**
     * @verifies format full ISO date
     */
    @Test
    void setParamValue_dateField_shouldFormatFullIsoDate() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("2024-04-15"), "", null, null, null, null);
        assertEquals("15.04.2024", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies format ISO date time
     */
    @Test
    void setParamValue_dateField_shouldFormatIsoDateTime() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("2024-04-15T10:30:00"), "", null, null, null, null);
        assertEquals("15.04.2024", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies format ISO year month
     */
    @Test
    void setParamValue_dateField_shouldFormatIsoYearMonth() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("1876-04"), "", null, null, null, null);
        assertEquals("04.1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies format year only
     */
    @Test
    void setParamValue_dateField_shouldFormatYearOnly() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("1876"), "", null, null, null, null);
        assertEquals("1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies keep raw value if unparseable
     */
    @Test
    void setParamValue_dateField_shouldKeepRawValueIfUnparseable() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("foobar"), "", null, null, null, null);
        assertEquals("foobar", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies parse non ISO full date with input pattern
     */
    @Test
    void setParamValue_dateField_shouldParseNonIsoFullDateWithInputPattern() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setInputPattern("dd-MM-yyyy")
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("15-04-1876"), "", null, null, null, null);
        assertEquals("15.04.1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies parse us format full date with input pattern
     */
    @Test
    void setParamValue_dateField_shouldParseUsFormatFullDateWithInputPattern() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setInputPattern("MM/dd/yyyy")
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("04/15/1876"), "", null, null, null, null);
        assertEquals("15.04.1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies parse non ISO year month with input pattern
     */
    @Test
    void setParamValue_dateField_shouldParseNonIsoYearMonthWithInputPattern() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setInputPattern("MM-yyyy")
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("04-1876"), "", null, null, null, null);
        assertEquals("04.1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies parse year only with input pattern
     */
    @Test
    void setParamValue_dateField_shouldParseYearOnlyWithInputPattern() {
        Metadata metadata = new Metadata("", "MD_DATE", "", "");
        metadata.getParams().add(new MetadataParameter()
                .setType(MetadataParameterType.DATEFIELD)
                .setInputPattern("yyyy")
                .setOutputPattern("dd.MM.yyyy"));
        metadata.setParamValue(0, 0, Collections.singletonList("1876"), "", null, null, null, null);
        assertEquals("1876", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * Verifies that populate uses the default value of a MetadataParameter
     * when the StructElement has no value for the requested field.
     *
     * @see Metadata#populate(StructElement, StructElement, String, List, Map, int, Locale)
     * @verifies use default value of no value found
     */
    @Test
    void populate_shouldUseDefaultValueOfNoValueFound() throws Exception {
        StructElement se = new StructElement();
        se.setPi("PPN_TEST");
        // StructElement has no metadata fields, so the lookup for "MD_NONEXISTENT" will return null

        Metadata metadata = new Metadata("MD_NONEXISTENT", "{0}", Collections.singletonList(
                new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_NONEXISTENT").setDefaultValue("fallback_value")));

        boolean result = metadata.populate(se, null, "1", null, null, 0, null);
        // The default value path sets found=true, so populate should return true
        Assertions.assertTrue(result);
        // The default value should have been applied to the first MetadataValue
        Assertions.assertFalse(metadata.getValues().isEmpty());
        Assertions.assertEquals("fallback_value", metadata.getValues().get(0).getParamValues().get(0).get(0));
    }

    /**
     * @verifies store pi and logid from struct element
     */
    @Test
    void populate_shouldStorePiAndLogidFromStructElement() throws Exception {
        StructElement se = new StructElement();
        se.setPi("TEST_PI_123");
        se.setLogid("LOG_0001");

        Metadata metadata = new Metadata("", "MD_TITLE", "", "");
        metadata.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_TITLE"));
        metadata.populate(se, null, "42", null, null, 0, null);

        assertEquals("TEST_PI_123", metadata.getOwnerPi());
        assertEquals("LOG_0001", metadata.getOwnerLogid());
    }

    /**
     * @see Metadata#hashCode()
     * @verifies return same hash code for equal instances with different keys
     */
    @Test
    void hashCode_shouldReturnSameHashCodeForEqualInstancesWithDifferentKeys() {
        Metadata one = new Metadata("MD_TITLE", "MD_TITLE", "{0}", Collections.emptyList());
        Metadata other = new Metadata("MD_TITLE", "MD_TITLE_LANG_DE", "{0}", Collections.emptyList());

        assertEquals(one, other);
        assertEquals(one.hashCode(), other.hashCode());
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies return file name unchanged
     */
    @Test
    void normalizeIconName_shouldReturnFileNameUnchanged() {
        Assertions.assertEquals("info-circle", Metadata.normalizeIconName("info-circle"));
        Assertions.assertEquals("number-1-small", Metadata.normalizeIconName(" number-1-small "));
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies convert react style name to kebab case
     */
    @Test
    void normalizeIconName_shouldConvertReactStyleNameToKebabCase() {
        Assertions.assertEquals("info-circle", Metadata.normalizeIconName("IconInfoCircle"));
        Assertions.assertEquals("arrow-big-down-lines", Metadata.normalizeIconName("IconArrowBigDownLines"));
        Assertions.assertEquals("a-b", Metadata.normalizeIconName("IconAB"));
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies strip filled suffix from react style name
     */
    @Test
    void normalizeIconName_shouldStripFilledSuffixFromReactStyleName() {
        Assertions.assertEquals("info-circle", Metadata.normalizeIconName("IconInfoCircleFilled"));
        Assertions.assertTrue(Metadata.isFilledIconName("IconInfoCircleFilled"));
        Assertions.assertFalse(Metadata.isFilledIconName("IconInfoCircle"));
        Assertions.assertFalse(Metadata.isFilledIconName("info-circle"));
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies separate digits from letters
     */
    @Test
    void normalizeIconName_shouldSeparateDigitsFromLetters() {
        Assertions.assertEquals("number-1-small", Metadata.normalizeIconName("IconNumber1Small"));
        Assertions.assertEquals("square-number-10", Metadata.normalizeIconName("IconSquareNumber10"));
        Assertions.assertEquals("h-1", Metadata.normalizeIconName("IconH1"));
        Assertions.assertEquals("a-b-2", Metadata.normalizeIconName("IconAB2"));
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies return null if name blank
     */
    @Test
    void normalizeIconName_shouldReturnNullIfNameBlank() {
        Assertions.assertNull(Metadata.normalizeIconName(null));
        Assertions.assertNull(Metadata.normalizeIconName(" "));
    }

    /**
     * @see Metadata#normalizeIconName(String)
     * @verifies return null if name contains illegal characters
     */
    @Test
    void normalizeIconName_shouldReturnNullIfNameContainsIllegalCharacters() {
        Assertions.assertNull(Metadata.normalizeIconName("../info-circle"));
        Assertions.assertNull(Metadata.normalizeIconName("info circle"));
        Assertions.assertNull(Metadata.normalizeIconName("Info-Circle"));
    }

    /**
     * @see Metadata#setIcon(String)
     * @verifies set file name style icon as is
     */
    @Test
    void setIcon_shouldSetFileNameStyleIconAsIs() {
        Metadata md = new Metadata().setIcon("info-circle");
        Assertions.assertTrue(md.isHasIcon());
        Assertions.assertEquals("info-circle", md.getIcon());
        Assertions.assertFalse(md.isIconFilled());
        Assertions.assertTrue(md.setIconFilled(true).isIconFilled());
    }

    /**
     * @see Metadata#setIcon(String)
     * @verifies convert react style icon name and select filled variant
     */
    @Test
    void setIcon_shouldConvertReactStyleIconNameAndSelectFilledVariant() {
        // Order of setters must not matter
        Metadata md = new Metadata().setIcon("IconInfoCircleFilled").setIconFilled(false);
        Assertions.assertEquals("info-circle", md.getIcon());
        Assertions.assertTrue(md.isIconFilled());

        // Copy constructor keeps icon and variant
        Metadata copy = new Metadata(md);
        Assertions.assertEquals("info-circle", copy.getIcon());
        Assertions.assertTrue(copy.isIconFilled());
    }

    /**
     * @see Metadata#setIcon(String)
     * @verifies reset icon if name blank or invalid
     */
    @Test
    void setIcon_shouldResetIconIfNameBlankOrInvalid() {
        Metadata md = new Metadata().setIcon("IconInfoCircleFilled");
        md.setIcon("");
        Assertions.assertFalse(md.isHasIcon());
        Assertions.assertFalse(md.isIconFilled());
        md.setIcon("../evil");
        Assertions.assertFalse(md.isHasIcon());
    }

    /**
     * @see Metadata#isShowInIconLine()
     * @verifies return true if icon configured and single string
     */
    @Test
    void isShowInIconLine_shouldReturnTrueIfIconConfiguredAndSingleString() {
        Assertions.assertTrue(new Metadata().setIcon("info-circle").setSingleString(true).isShowInIconLine());
    }

    /**
     * @see Metadata#isShowInIconLine()
     * @verifies return false if no icon configured
     */
    @Test
    void isShowInIconLine_shouldReturnFalseIfNoIconConfigured() {
        Assertions.assertFalse(new Metadata().setSingleString(true).isShowInIconLine());
    }

    /**
     * @see Metadata#isShowInIconLine()
     * @verifies return false if not single string
     */
    @Test
    void isShowInIconLine_shouldReturnFalseIfNotSingleString() {
        Assertions.assertFalse(new Metadata().setIcon("info-circle").setSingleString(false).isShowInIconLine());
    }

    /**
     * @see Metadata#filterIconLineMetadata(List)
     * @verifies return only non blank icon line metadata
     */
    @Test
    void filterIconLineMetadata_shouldReturnOnlyNonBlankIconLineMetadata() {
        Metadata iconMd = createIconTestMetadata("info-circle", true, "920");
        Metadata blankIconMd = createIconTestMetadata("info-circle", true, null);
        Metadata plainMd = createIconTestMetadata(null, true, "foo");
        Metadata tableMd = createIconTestMetadata("info-circle", false, "bar");

        List<Metadata> result = Metadata.filterIconLineMetadata(Arrays.asList(iconMd, blankIconMd, plainMd, tableMd));
        assertEquals(1, result.size());
        Assertions.assertSame(iconMd, result.get(0));
    }

    /**
     * @see Metadata#filterIconLineMetadata(List)
     * @verifies return empty list if metadata list null
     */
    @Test
    void filterIconLineMetadata_shouldReturnEmptyListIfMetadataListNull() {
        Assertions.assertTrue(Metadata.filterIconLineMetadata(null).isEmpty());
    }

    /**
     * @param icon icon name or null
     * @param singleString single string flag
     * @param value parameter value or null for a blank metadata
     * @return {@link Metadata} with one FIELD parameter
     */
    /**
     * @see Metadata#hasParam(String)
     * @verifies return true if param with given key exists
     */
    @Test
    void hasParam_shouldReturnTrueIfParamWithGivenKeyExists() {
        Metadata md = new Metadata();
        md.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_FOO"));
        Assertions.assertTrue(md.hasParam("MD_FOO"));
    }

    /**
     * @see Metadata#hasParam(String)
     * @verifies return false and not fail if params without key exist
     */
    @Test
    void hasParam_shouldReturnFalseAndNotFailIfParamsWithoutKeyExist() {
        Metadata md = new Metadata();
        md.getParams().add(new MetadataParameter().setType(MetadataParameterType.NUMVOLUMES));
        Assertions.assertFalse(md.hasParam(SolrConstants.URN));
    }

    private static Metadata createIconTestMetadata(String icon, boolean singleString, String value) {
        Metadata md = new Metadata().setIcon(icon).setSingleString(singleString);
        md.getParams().add(new MetadataParameter().setType(MetadataParameterType.FIELD).setKey("MD_FOO"));
        if (value != null) {
            md.setParamValue(0, 0, Collections.singletonList(value), "MD_FOO", null, null, null, null);
        }
        return md;
    }

    /**
     * Returns the IDDOC of the top-level docstruct of the given record; IDDOCs change with every indexing run.
     *
     * @param pi Record identifier
     * @return IDDOC of the record's top-level docstruct
     */
    private static String getTopDocstructIddoc(String pi) throws IndexUnreachableException, PresentationException {
        SolrDocument doc = DataManager.getInstance()
                .getSearchIndex()
                .getFirstDoc(SolrConstants.PI + ":" + pi, Collections.singletonList(SolrConstants.IDDOC));
        Assertions.assertNotNull(doc, "test index must contain record " + pi);
        return (String) doc.getFieldValue(SolrConstants.IDDOC);
    }
}
