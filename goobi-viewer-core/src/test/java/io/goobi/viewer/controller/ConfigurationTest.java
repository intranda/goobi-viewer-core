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
package io.goobi.viewer.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.configuration2.HierarchicalConfiguration;
import org.apache.commons.configuration2.tree.ImmutableNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import de.unigoettingen.sub.commons.contentlib.imagelib.ImageFileFormat;
import de.unigoettingen.sub.commons.contentlib.imagelib.ImageType;
import de.unigoettingen.sub.commons.contentlib.servlet.model.ContentServerConfiguration;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.TestUtils;
import io.goobi.viewer.controller.config.filter.IFilterConfiguration;
import io.goobi.viewer.controller.json.JsonMetadataConfiguration;
import io.goobi.viewer.controller.model.ViewAttributes;
import io.goobi.viewer.controller.model.alto.AltoHtmlBuilder.AnnotationStyle;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.model.citation.CitationLink;
import io.goobi.viewer.model.citation.CitationLink.CitationLinkLevel;
import io.goobi.viewer.model.citation.CitationLink.CitationLinkType;
import io.goobi.viewer.model.export.ExportFieldConfiguration;
import io.goobi.viewer.model.export.ExportFormat;
import io.goobi.viewer.model.export.bagit.ArchiveContentType;
import io.goobi.viewer.model.export.bagit.CollectionArchiveConfig;
import io.goobi.viewer.model.job.download.DownloadOption;
import io.goobi.viewer.model.maps.GeoMapMarker;
import io.goobi.viewer.model.maps.GeomapItemFilter;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataListElement;
import io.goobi.viewer.model.metadata.MetadataListSeparator;
import io.goobi.viewer.model.metadata.MetadataParameter;
import io.goobi.viewer.model.metadata.MetadataParameter.MetadataParameterType;
import io.goobi.viewer.model.metadata.MetadataReplaceRule.MetadataReplaceRuleType;
import io.goobi.viewer.model.metadata.MetadataView;
import io.goobi.viewer.model.metadata.MetadataView.MetadataViewLocation;
import io.goobi.viewer.model.misc.EmailRecipient;
import io.goobi.viewer.model.search.AdvancedSearchFieldConfiguration;
import io.goobi.viewer.model.search.QuickFilterField;
import io.goobi.viewer.model.search.SearchFilter;
import io.goobi.viewer.model.search.SearchResultGroup;
import io.goobi.viewer.model.search.SearchBoostFieldConfiguration;
import io.goobi.viewer.model.search.SearchSortingOption;
import io.goobi.viewer.model.security.CopyrightIndicatorLicense;
import io.goobi.viewer.model.security.CopyrightIndicatorStatus;
import io.goobi.viewer.model.security.SecurityQuestion;
import io.goobi.viewer.model.security.authentication.HttpAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.IAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.OpenIdProvider;
import io.goobi.viewer.model.translations.admin.TranslationGroup;
import io.goobi.viewer.model.translations.admin.TranslationGroup.TranslationGroupType;
import io.goobi.viewer.model.translations.admin.TranslationGroupItem;
import io.goobi.viewer.model.viewer.PageType;
import io.goobi.viewer.model.viewer.StringPair;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.faces.model.SelectItem;

class ConfigurationTest extends AbstractTest {

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(ConfigurationTest.class);

    /**
     * @see Configuration#getConfigLocalPath()
     * @verifies return environment variable value if available
     */
    @Test
    void getConfigLocalPath_shouldReturnEnvironmentVariableValueIfAvailable() {
        try {
            System.setProperty("configFolder", "/opt/digiverso/viewer/config_other/");
            assertTrue(DataManager.getInstance().getConfiguration().getConfigLocalPath().endsWith("/opt/digiverso/viewer/config_other/"));
        } finally {
            System.clearProperty("configFolder");
        }
    }

    /**
     * @see Configuration#getConfigLocalPath()
     * @verifies add trailing slash
     */
    @Test
    void getConfigLocalPath_shouldAddTrailingSlash() {
        assertEquals("src/test/resources/", DataManager.getInstance().getConfiguration().getConfigLocalPath());
    }

    /**
     * @see Configuration#getBreadcrumbsClipping()
     * @verifies return correct value
     */
    @Test
    void getBreadcrumbsClipping_shouldReturnCorrectValue() {
        Assertions.assertEquals(24, DataManager.getInstance().getConfiguration().getBreadcrumbsClipping());
    }

    /**
     * @see Configuration#getBrowsingMenuFields()
     * @verifies return all configured elements
     */
    @Test
    void getBrowsingMenuFields_shouldReturnAllConfiguredElements() {
        assertEquals(6, DataManager.getInstance().getConfiguration().getBrowsingMenuFields().size());
    }

    /**
     * @see Configuration#getBrowsingMenuHitsPerPage()
     * @verifies return correct value
     */
    @Test
    void getBrowsingMenuHitsPerPage_shouldReturnCorrectValue() {
        assertEquals(19, DataManager.getInstance().getConfiguration().getBrowsingMenuHitsPerPage());
    }

    /**
     * @see Configuration#getBrowsingMenuIndexSizeThreshold()
     * @verifies return correct value
     */
    @Test
    void getBrowsingMenuIndexSizeThreshold_shouldReturnCorrectValue() {
        assertEquals(50000, DataManager.getInstance().getConfiguration().getBrowsingMenuIndexSizeThreshold());
    }

    /**
     * @see Configuration#getBrowsingMenuSortingIgnoreLeadingChars()
     * @verifies return correct value
     */
    @Test
    void getBrowsingMenuSortingIgnoreLeadingChars_shouldReturnCorrectValue() {
        assertEquals(".[]", DataManager.getInstance().getConfiguration().getBrowsingMenuSortingIgnoreLeadingChars());
    }

    /**
     * @see Configuration#getCollectionBlacklist()
     * @verifies return all configured elements
     */
    @Test
    void getCollectionBlacklist_shouldReturnAllConfiguredElements() {
        List<String> ret = DataManager.getInstance().getConfiguration().getCollectionBlacklist(SolrConstants.DC);
        assertNotNull(ret);
        assertEquals(2, ret.size());
    }

    /**
     * @see Configuration#getCollectionDefaultSortFields(String)
     * @verifies return all fields
     */
    @Test
    void getCollectionDefaultSortFields_shouldReturnAllFields() {
        Map<String, String> sortFields = DataManager.getInstance().getConfiguration().getCollectionDefaultSortFields(SolrConstants.DC);
        assertEquals(2, sortFields.size());
        assertEquals("SORT_CREATOR", sortFields.get("collection1*"));
        assertEquals("SORT_TITLE", sortFields.get("collection1"));
    }

    /**
     * @see Configuration#getCollectionDisplayNumberOfVolumesLevel()
     * @verifies return correct value
     */
    @Test
    void getCollectionDisplayNumberOfVolumesLevel_shouldReturnCorrectValue() {
        assertEquals(16, DataManager.getInstance().getConfiguration().getCollectionDisplayNumberOfVolumesLevel(SolrConstants.DC));
    }

    /**
     * @see Configuration#getCollectionSorting()
     * @verifies return all configured elements
     */
    @Test
    void getCollectionSorting_shouldReturnAllConfiguredElements() {
        assertEquals(3, DataManager.getInstance().getConfiguration().getCollectionSorting(SolrConstants.DC).size());
    }

    /**
     * @see Configuration#getDownloadUrl()
     * @verifies return correct value
     */
    @Test
    void getDownloadUrl_shouldReturnCorrectValue() {
        assertEquals("https://viewer.goobi.io/download/", DataManager.getInstance().getConfiguration().getDownloadUrl());
    }

    /**
     * @see Configuration#getDataRepositoriesHome()
     * @verifies return correct value
     */
    @Test
    void getDataRepositoriesHome_shouldReturnCorrectValue() {
        assertEquals("src/test/resources/data/viewer/data/", DataManager.getInstance().getConfiguration().getDataRepositoriesHome());
    }

    /**
     * @see Configuration#getDcUrl()
     * @verifies return correct value
     */
    @Test
    void getDcUrl_shouldReturnCorrectValue() {
        assertEquals("dc_value", DataManager.getInstance().getConfiguration().getDcUrl());
    }

    /**
     * @see Configuration#getDisplayBreadcrumbs()
     * @verifies return correct value
     */
    @Test
    void getDisplayBreadcrumbs_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().getDisplayBreadcrumbs());
    }

    /**
     * @see Configuration#getDisplayMetadataPageLinkBlock()
     * @verifies return correct value
     */
    @Test
    void getDisplayMetadataPageLinkBlock_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().getDisplayMetadataPageLinkBlock());
    }

    /**
     * @see Configuration#getDisplayStructType()
     * @verifies return correct value
     */
    @Test
    void getDisplayStructType_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().getDisplayStructType());
    }

    /**
     * @see Configuration#getEseUrl()
     * @verifies return correct value
     */
    @Test
    void getEseUrl_shouldReturnCorrectValue() {
        assertEquals("ese_value", DataManager.getInstance().getConfiguration().getEseUrl());
    }

    /**
     * @see Configuration#getFeedbackEmailRecipients()
     * @verifies return correct values
     */
    @Test
    void getFeedbackEmailRecipients_shouldReturnCorrectValues() {
        List<EmailRecipient> result = DataManager.getInstance().getConfiguration().getFeedbackEmailRecipients();
        assertEquals(2, result.size());
        {
            EmailRecipient recipient = result.get(0);
            assertEquals("Everyone", recipient.getLabel());
            assertEquals("everyone@example.com", recipient.getEmailAddress());
            assertEquals("genId_1", recipient.getId());
            assertTrue(recipient.isDefaultRecipient());
        }
        {
            EmailRecipient recipient = result.get(1);
            assertEquals("someone@example.com", recipient.getLabel()); // No label defined, using address
            assertEquals("someone@example.com", recipient.getEmailAddress());
            assertEquals("someid", recipient.getId());
            assertFalse(recipient.isDefaultRecipient());
        }
    }

    /**
     * @see Configuration#getSearchHitsPerPageDefaultValue()
     * @verifies return correct value
     */
    @Test
    void getSearchHitsPerPageDefaultValue_shouldReturnCorrectValue() {
        assertEquals(15, DataManager.getInstance().getConfiguration().getSearchHitsPerPageDefaultValue());
    }

    /**
     * @see Configuration#getSearchHitsPerPageValues()
     * @verifies return all values
     */
    @Test
    void getSearchHitsPerPageValues_shouldReturnAllValues() {
        assertEquals(4, DataManager.getInstance().getConfiguration().getSearchHitsPerPageValues().size());
    }

    /**
     * @see Configuration#isDisplaySearchHitNumbers()
     * @verifies return correct value
     */
    @Test
    void isDisplaySearchHitNumbers_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isDisplaySearchHitNumbers());
    }

    /**
     * @see Configuration#getFulltextFragmentLength()
     * @verifies return correct value
     */
    @Test
    void getFulltextFragmentLength_shouldReturnCorrectValue() {
        assertEquals(50, DataManager.getInstance().getConfiguration().getFulltextFragmentLength());
    }

    /**
     * @see Configuration#getAltoLayoutPrintedLabel()
     * @verifies return configured value
     */
    @Test
    void getAltoLayoutPrintedLabel_shouldReturnConfiguredValue() {
        assertEquals("gr_printed_test", DataManager.getInstance().getConfiguration().getAltoLayoutPrintedLabel());
    }

    /**
     * @see Configuration#getAltoLayoutWordTags()
     * @verifies return configured word tags
     */
    @Test
    void getAltoLayoutWordTags_shouldReturnConfiguredWordTags() {
        Configuration config = DataManager.getInstance().getConfiguration();
        assertEquals("test-underline", config.getAltoLayoutWordTags().get("gr_unterstrichen"));
        assertEquals("test-strike", config.getAltoLayoutWordTags().get("gr_durchgestrichen"));
    }

    /**
     * @see Configuration#getAltoLayoutWordTagTypes()
     * @verifies return configured word tag types
     */
    @Test
    void getAltoLayoutWordTagTypes_shouldReturnConfiguredWordTagTypes() {
        Configuration config = DataManager.getInstance().getConfiguration();
        assertEquals("underline", config.getAltoLayoutWordTagTypes().get("gr_unterstrichen"));
        assertEquals("strikethrough", config.getAltoLayoutWordTagTypes().get("gr_durchgestrichen"));
        // a type-only entry (no styleClass) feeds the immersive view but not the classic word markup
        assertEquals("mark", config.getAltoLayoutWordTagTypes().get("test_angestrichen"));
        assertNull(config.getAltoLayoutWordTags().get("test_angestrichen"));
    }

    /**
     * @see Configuration#getAltoLayoutTagOrder()
     * @verifies return labels in document order
     */
    @Test
    void getAltoLayoutTagOrder_shouldReturnLabelsInDocumentOrder() {
        // the annotation tag sits between the word tags in config_viewer.test.xml, so element type must not group
        assertEquals(List.of("gr_unterstrichen", "gr_jacob_grimm", "gr_wilhelm_grimm_test", "gr_durchgestrichen", "test_angestrichen",
                "gr_jacob_oder_wilhelm_grimm"),
                DataManager.getInstance().getConfiguration().getAltoLayoutTagOrder());
    }

    /**
     * @see Configuration#getAltoLayoutAnnotationTags()
     * @verifies return configured annotation tags
     */
    @Test
    void getAltoLayoutAnnotationTags_shouldReturnConfiguredAnnotationTags() {
        AnnotationStyle jacob = DataManager.getInstance().getConfiguration().getAltoLayoutAnnotationTags().get("gr_jacob_grimm");
        assertNotNull(jacob);
        assertEquals("test-jacob", jacob.styleClass());
        assertEquals("Jacob (test)", jacob.name());
    }

    /**
     * @see Configuration#getAltoLayoutAnnotationTags()
     * @verifies default the name to the label
     */
    @Test
    void getAltoLayoutAnnotationTags_shouldDefaultTheNameToTheLabel() {
        AnnotationStyle wilhelm = DataManager.getInstance().getConfiguration().getAltoLayoutAnnotationTags().get("gr_wilhelm_grimm_test");
        assertNotNull(wilhelm);
        assertEquals("test-wilhelm", wilhelm.styleClass());
        assertEquals("gr_wilhelm_grimm_test", wilhelm.name());
    }

    /**
     * @see Configuration#getAltoLayoutAnnotationTags()
     * @verifies accept an annotation tag without style class
     */
    @Test
    void getAltoLayoutAnnotationTags_shouldAcceptAnAnnotationTagWithoutStyleClass() {
        AnnotationStyle unstyled = DataManager.getInstance().getConfiguration().getAltoLayoutAnnotationTags().get("gr_jacob_oder_wilhelm_grimm");
        assertNotNull(unstyled);
        assertNull(unstyled.styleClass());
        assertEquals("ADDRESS", unstyled.name());
    }

    /**
     * @see Configuration#getAltoLayoutTagGroupStyles()
     * @verifies return configured group styles
     */
    @Test
    void getAltoLayoutTagGroupStyles_shouldReturnConfiguredGroupStyles() {
        Map<String, AnnotationStyle> styles = DataManager.getInstance().getConfiguration().getAltoLayoutTagGroupStyles();
        assertEquals(1, styles.size());
        assertEquals("test-marks", styles.get("test_marks").styleClass());
        // without @name the key doubles as message key
        assertEquals("test_marks", styles.get("test_marks").name());
    }

    /**
     * @see Configuration#getAltoLayoutTagGroups()
     * @verifies return configured groups
     */
    @Test
    void getAltoLayoutTagGroups_shouldReturnConfiguredGroups() {
        Map<String, String> groups = DataManager.getInstance().getConfiguration().getAltoLayoutTagGroups();
        assertEquals("test_marks", groups.get("gr_unterstrichen"));
        assertEquals("test_marks", groups.get("gr_durchgestrichen"));
        assertNull(groups.get("test_angestrichen"));
        assertNull(groups.get("gr_jacob_grimm"));
    }

    /**
     * @see Configuration#getHotfolder()
     * @verifies return correct value
     */
    @Test
    void getHotfolder_shouldReturnCorrectValue() {
        assertEquals("target/hotfolder", DataManager.getInstance().getConfiguration().getHotfolder());
    }

    /**
     * @see Configuration#getIndexedLidoFolder()
     * @verifies return correct value
     */
    @Test
    void getIndexedLidoFolder_shouldReturnCorrectValue() {
        assertEquals("indexed_lido", DataManager.getInstance().getConfiguration().getIndexedLidoFolder());
    }

    /**
     * @see Configuration#getIndexedEadFolder()
     * @verifies return correct value
     */
    @Test
    void getIndexedEadFolder_shouldReturnCorrectValue() {
        assertEquals("indexed_ead", DataManager.getInstance().getConfiguration().getIndexedEadFolder());
    }

    /**
     * @see Configuration#getIndexedMetsFolder()
     * @verifies return correct value
     */
    @Test
    void getIndexedMetsFolder_shouldReturnCorrectValue() {
        assertEquals("indexed_mets", DataManager.getInstance().getConfiguration().getIndexedMetsFolder());
    }

    /**
     * @see Configuration#getIndexedDenkxwebFolder()
     * @verifies return correct value
     */
    @Test
    void getIndexedDenkxwebFolder_shouldReturnCorrectValue() {
        assertEquals("indexed_denkxweb", DataManager.getInstance().getConfiguration().getIndexedDenkxwebFolder());
    }

    /**
     * @see Configuration#getIndexedDublinCoreFolder()
     * @verifies return correct value
     */
    @Test
    void getIndexedDublinCoreFolder_shouldReturnCorrectValue() {
        assertEquals("indexed_dublincore", DataManager.getInstance().getConfiguration().getIndexedDublinCoreFolder());
    }

    /**
     * @see Configuration#getMetadataViews()
     * @verifies return all configured values
     */
    @Test
    void getMetadataViews_shouldReturnAllConfiguredValues() {
        List<MetadataView> result = DataManager.getInstance().getConfiguration().getMetadataViews();
        assertEquals(2, result.size());

        assertEquals(MetadataViewLocation.SIDEBAR, result.get(0).getLocation()); // default value

        MetadataView view = result.get(1);
        assertEquals(1, view.getIndex());
        assertEquals("label__metadata_other", view.getLabel());
        assertEquals("_other", view.getUrl());
        assertEquals("foo:bar", view.getCondition());
        assertEquals(MetadataViewLocation.OBJECTVIEW, view.getLocation());
    }

    /**
     * @see Configuration#getMainMetadataForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getMainMetadataForTemplate_shouldReturnCorrectTemplateConfiguration() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getMainMetadataForTemplate(0, "Chapter").size());
    }

    /**
     * @see Configuration#getMainMetadataForTemplate(String)
     * @verifies return default template configuration if template not found
     */
    @Test
    void getMainMetadataForTemplate_shouldReturnDefaultTemplateConfigurationIfTemplateNotFound() {
        assertEquals(6, DataManager.getInstance().getConfiguration().getMainMetadataForTemplate(0, "nonexisting").size());
    }

    /**
     * @see Configuration#getMainMetadataForTemplate(String)
     * @verifies return default template if template is null
     */
    @Test
    void getMainMetadataForTemplate_shouldReturnDefaultTemplateIfTemplateIsNull() {
        assertEquals(6, DataManager.getInstance().getConfiguration().getMainMetadataForTemplate(0, null).size());
    }

    /**
     * @verifies return default template configuration
     * @see Configuration#getArchiveMetadata()
     */
    @Test
    void getArchiveMetadata_shouldReturnDefaultTemplateConfiguration() {
        assertEquals(9, DataManager.getInstance().getConfiguration().getArchiveMetadata().size());
    }

    /**
     * @see Configuration#getTocLabelConfiguration(String)
     * @verifies return correct template configuration
     */
    @Test
    void getTocLabelConfiguration_shouldReturnCorrectTemplateConfiguration() {
        List<Metadata> metadataList = DataManager.getInstance().getConfiguration().getTocLabelConfiguration("PeriodicalVolume");
        assertNotNull(metadataList);
        assertEquals(1, metadataList.size());
        Metadata metadata = metadataList.get(0);
        assertEquals("", metadata.getLabel());
        assertEquals("{CURRENTNO}{MD_TITLE}", metadata.getMasterValue());
        List<MetadataParameter> params = metadata.getParams();
        assertEquals(2, params.size());
        assertEquals("CURRENTNO", params.get(0).getKey());
        assertEquals("Number ", params.get(0).getPrefix());
        assertEquals("MD_TITLE", params.get(1).getKey());
        assertEquals("LABEL", params.get(1).getAltKey());
        assertEquals(": ", params.get(1).getPrefix());
    }

    /**
     * @see Configuration#getTocLabelConfiguration(String)
     * @verifies return default template configuration if template not found
     */
    @Test
    void getTocLabelConfiguration_shouldReturnDefaultTemplateConfigurationIfTemplateNotFound() {
        List<Metadata> metadataList = DataManager.getInstance().getConfiguration().getTocLabelConfiguration("notfound");
        assertNotNull(metadataList);
        assertEquals(1, metadataList.size());
        Metadata metadata = metadataList.get(0);
        assertEquals("", metadata.getLabel());
        assertEquals("{LABEL}{MD_CREATOR}", metadata.getMasterValue());
        List<MetadataParameter> params = metadata.getParams();
        assertEquals(2, params.size());
        assertEquals("LABEL", params.get(0).getKey());
        assertEquals("MD_CREATOR", params.get(1).getKey());
        assertEquals(" / ", params.get(1).getPrefix());
    }

    /**
     * @see Configuration#getMarcUrl()
     * @verifies return correct value
     */
    @Test
    void getMarcUrl_shouldReturnCorrectValue() {
        assertEquals("marc_value", DataManager.getInstance().getConfiguration().getMarcUrl());
    }

    /**
     * @see Configuration#getMediaFolder()
     * @verifies return correct value
     */
    @Test
    void getMediaFolder_shouldReturnCorrectValue() {
        assertEquals("media", DataManager.getInstance().getConfiguration().getMediaFolder());
    }

    /**
     * @see Configuration#getPdfFolder()
     * @verifies return correct value
     */
    @Test
    void getPdfFolder_shouldReturnCorrectValue() {
        assertEquals("PDF", DataManager.getInstance().getConfiguration().getPdfFolder());
    }

    /**
     * @see Configuration#getDownloadFilenamePattern()
     * @verifies return correct value
     */
    @Test
    void getDownloadFilenamePattern_shouldReturnCorrectValue() {
        assertEquals("prefix_{PI}_{LOGID}.pdf", DataManager.getInstance().getConfiguration().getDownloadFilenamePattern());
    }

    /**
     * @verifies return correct value
     * @see Configuration#getVocabulariesFolder()
     */
    @Test
    void getVocabulariesFolder_shouldReturnCorrectValue() {
        assertEquals("vocabularies", DataManager.getInstance().getConfiguration().getVocabulariesFolder());
    }

    /**
     * @see Configuration#getSourceFileUrl()
     * @verifies return correct value
     */
    @Test
    void getSourceFileUrl_shouldReturnCorrectValue() {
        assertEquals("sourcefile_value", DataManager.getInstance().getConfiguration().getSourceFileUrl());
    }

    /**
     * @see Configuration#isUserRegistrationEnabled()
     * @verifies return correct value
     */
    @Test
    void isUserRegistrationEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isUserRegistrationEnabled());
    }

    /**
     * @see Configuration#isSessionCookieSecure()
     * @verifies return correct value
     */
    @Test
    void isSessionCookieSecure_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isSessionCookieSecure());
    }

    /**
     * @see Configuration#getSecurityQuestions()
     * @verifies return all configured elements
     */
    @Test
    void getSecurityQuestions_shouldReturnAllConfiguredElements() {
        List<SecurityQuestion> result = DataManager.getInstance().getConfiguration().getSecurityQuestions();
        assertNotNull(result);
        assertEquals(2, result.size());
        {
            SecurityQuestion q = result.get(0);
            assertEquals("user__security_question__1", q.getQuestionKey());
            assertEquals(3, q.getCorrectAnswers().size());
            assertTrue(q.getCorrectAnswers().contains("foo"));
            assertTrue(q.getCorrectAnswers().contains("f00"));
            assertTrue(q.getCorrectAnswers().contains("phoo"));
        }
    }

    /**
     * @see Configuration#isShowOpenIdConnect()
     * @verifies return correct value
     */
    @Test
    void isShowOpenIdConnect_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isShowOpenIdConnect());
    }

    /**
     * @see Configuration#getAuthenticationProviders()
     * @verifies return all six configured providers with their type specific attributes populated
     */
    @Test
    void getAuthenticationProviders_shouldReturnAllSixConfiguredProvidersWithTheirTypeSpecificAttributesPopulated() {
        List<IAuthenticationProvider> providers = DataManager.getInstance().getConfiguration().getAuthenticationProviders();
        assertEquals(6, providers.size());

        // OpenID Connect
        assertEquals("Custom OIDC", providers.get(2).getName());
        assertEquals("openid", providers.get(2).getType().toLowerCase());
        assertEquals("https://example.com/oauth/auth", ((OpenIdProvider) providers.get(2)).getUrl());
        assertEquals("https://example.com/oauth/token", ((OpenIdProvider) providers.get(2)).getTokenEndpoint());
        assertEquals("https://example.com/viewer/oauth", ((OpenIdProvider) providers.get(2)).getRedirectionEndpoint());
        assertEquals("email", ((OpenIdProvider) providers.get(2)).getScope());
        assertEquals("my_id", ((OpenIdProvider) providers.get(2)).getClientId());
        assertEquals("my_secret", ((OpenIdProvider) providers.get(2)).getClientSecret());
        assertEquals("custom.png", ((OpenIdProvider) providers.get(2)).getImage());
        assertEquals("Custom OIDC", ((OpenIdProvider) providers.get(2)).getLabel());
        assertEquals("https://examplethirdparty.com/viewer/api", ((OpenIdProvider) providers.get(2)).getThirdPartyLoginUrl());
        assertEquals("exampleApiKey", ((OpenIdProvider) providers.get(2)).getThirdPartyLoginApiKey());
        assertEquals("tPscope", ((OpenIdProvider) providers.get(2)).getThirdPartyLoginScope());
        assertEquals("tPparam", ((OpenIdProvider) providers.get(2)).getThirdPartyLoginReqParamDef());
        assertEquals("tPclaim", ((OpenIdProvider) providers.get(2)).getThirdPartyLoginClaim());

        // vuFind
        assertEquals("VuFind", providers.get(3).getName());
        assertEquals("userpassword", providers.get(3).getType().toLowerCase());
        assertEquals(7000l, ((HttpAuthenticationProvider) providers.get(3)).getTimeoutMillis());
        assertEquals("VuFind-label", ((HttpAuthenticationProvider) providers.get(3)).getLabel());

        // bibliotheca
        assertEquals("Bibliotheca", providers.get(4).getName());
        assertEquals("userpassword", providers.get(4).getType().toLowerCase());

        //local
        assertEquals("Goobi viewer", providers.get(5).getName());
        assertEquals("local", providers.get(5).getType().toLowerCase());
    }

    /**
     * @see Configuration#getAuthenticationProviders()
     * @verifies populate addUserToGroups list from provider configuration
     */
    @Test
    void getAuthenticationProviders_shouldPopulateAddUserToGroupsListFromProviderConfiguration() {
        List<IAuthenticationProvider> providers = DataManager.getInstance().getConfiguration().getAuthenticationProviders();
        assertEquals(6, providers.size());
        List<String> groups = providers.get(3).getAddUserToGroups();
        assertEquals(2, groups.size());
    }

    /**
     * @see Configuration#getOrigContentFolder()
     * @verifies return correct value
     */
    @Test
    void getOrigContentFolder_shouldReturnCorrectValue() {
        assertEquals("source", DataManager.getInstance().getConfiguration().getOrigContentFolder());
    }

    /**
     * @see Configuration#getPageLoaderThreshold()
     * @verifies return correct value
     */
    @Test
    void getPageLoaderThreshold_shouldReturnCorrectValue() {
        assertEquals(1000, DataManager.getInstance().getConfiguration().getPageLoaderThreshold());
    }

    /**
     * @verifies return correct value
     * @see Configuration#getDataRepositoryCacheTTL()
     */
    @Test
    void getDataRepositoryCacheTTL_shouldReturnCorrectValue() {
        assertEquals(10, DataManager.getInstance().getConfiguration().getDataRepositoryCacheTTL());
    }

    /**
     * @see Configuration#getDatabaseConnectionAttempts()
     * @verifies return correct value
     */
    @Test
    void getDatabaseConnectionAttempts_shouldReturnCorrectValue() {
        assertEquals(3, DataManager.getInstance().getConfiguration().getDatabaseConnectionAttempts());
    }

    /**
     * @see Configuration#getPageType(PageType)
     * @verifies return the correct value for the given type
     */
    @Test
    void getPageType_shouldReturnTheCorrectValueForTheGivenType() {
        assertEquals("viewImage_value", DataManager.getInstance().getConfiguration().getPageType(PageType.viewImage));
    }

    /**
     * @see Configuration#getRssCopyrightText()
     * @verifies return correct value
     */
    @Test
    void getRssCopyrightText_shouldReturnCorrectValue() {
        assertEquals("copyright_value", DataManager.getInstance().getConfiguration().getRssCopyrightText());
    }

    /**
     * @see Configuration#getRssDescription()
     * @verifies return correct value
     */
    @Test
    void getRssDescription_shouldReturnCorrectValue() {
        assertEquals("description_value", DataManager.getInstance().getConfiguration().getRssDescription());
    }

    /**
     * @see Configuration#getRssFeedItems()
     * @verifies return correct value
     */
    @Test
    void getRssFeedItems_shouldReturnCorrectValue() {
        assertEquals(25, DataManager.getInstance().getConfiguration().getRssFeedItems());
    }

    /**
     * @see Configuration#getRssTitle()
     * @verifies return correct value
     */
    @Test
    void getRssTitle_shouldReturnCorrectValue() {
        assertEquals("title_value", DataManager.getInstance().getConfiguration().getRssTitle());
    }

    /**
     * @see Configuration#getMetadataListTypes(String)
     * @verifies return all metadataList types if prefix empty
     */
    @Test
    void getMetadataListTypes_shouldReturnAllMetadataListTypesIfPrefixEmpty() {
        List<String> result = DataManager.getInstance().getConfiguration().getMetadataListTypes(null);
        assertEquals(9, result.size());
    }

    /**
     * @see Configuration#getMetadataListTypes(String)
     * @verifies return only types matching the given prefix
     */
    @Test
    void getMetadataListTypes_shouldReturnOnlyTypesMatchingTheGivenPrefix() {
        List<String> result = DataManager.getInstance().getConfiguration().getMetadataListTypes("cms_");
        assertEquals(1, result.size());
        assertEquals("cms_fooBar", result.get(0));
    }

    /**
     * @see Configuration#getMetadataConfigurationForTemplate(String,String,boolean,boolean)
     * @verifies throw IllegalArgumentException if type null
     */
    @Test
    void getMetadataConfigurationForTemplate_shouldThrowIllegalArgumentExceptionIfTypeNull() {
        Configuration config = DataManager.getInstance().getConfiguration();
        Exception e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> config.getMetadataConfigurationForTemplate(null, Configuration.VALUE_DEFAULT, false, false));
        assertEquals("type may not be null", e.getMessage());
    }

    /**
     * @see Configuration#getMetadataConfigurationForTemplate(String,String,boolean,boolean)
     * @verifies return empty list if list type not found
     */
    @Test
    void getMetadataConfigurationForTemplate_shouldReturnEmptyListIfListTypeNotFound() {
        List<Metadata> result = DataManager.getInstance()
                .getConfiguration()
                .getMetadataConfigurationForTemplate("sometype", Configuration.VALUE_DEFAULT, false, false);
        assertTrue(result.isEmpty());
        result.add(new Metadata()); // Make sure list is mutable
    }

    /**
     * @see Configuration#getMetadataTemplates(String)
     * @verifies return empty list if list type not found
     */
    @Test
    void getMetadataTemplates_shouldReturnEmptyListIfListTypeNotFound() {
        Map<String, List<Metadata>> result = DataManager.getInstance()
                .getConfiguration()
                .getMetadataTemplates(null);
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    /**
     * @see Configuration#getMetadataTemplates(String)
     * @verifies return correct config
     */
    @Test
    void getMetadataTemplates_shouldReturnCorrectConfig() {
        Map<String, List<Metadata>> result = DataManager.getInstance()
                .getConfiguration()
                .getMetadataTemplates("searchHit");
        assertNotNull(result);
        assertFalse(result.isEmpty());
    }

    /**
     * @see Configuration#getSearchHitMetadataForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getSearchHitMetadataForTemplate_shouldReturnCorrectTemplateConfiguration() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate("Chapter").size());
    }

    /**
     * @see Configuration#getSearchHitMetadataForTemplate(String)
     * @verifies use the numYears label and live numvolumes param for newspapers
     */
    @Test
    void getSearchHitMetadataForTemplate_shouldUseNumYearsLabelForNewspaper() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate("Newspaper").size());
        assertEquals("numYears",
                DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate("Newspaper").get(0).getLabel());
        assertEquals(MetadataParameterType.NUMVOLUMES, DataManager.getInstance()
                .getConfiguration()
                .getSearchHitMetadataForTemplate("Newspaper")
                .get(0)
                .getParams()
                .get(0)
                .getType());
    }

    /**
     * @see Configuration#getSearchHitMetadataForTemplate(String)
     * @verifies return default template configuration if requested not found
     */
    @Test
    void getSearchHitMetadataForTemplate_shouldReturnDefaultTemplateConfigurationIfRequestedNotFound() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate("nonexisting").size());
    }

    /**
     * @see Configuration#getSearchHitMetadataForTemplate(String)
     * @verifies return default template if template is null
     */
    @Test
    void getSearchHitMetadataForTemplate_shouldReturnDefaultTemplateIfTemplateIsNull() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getSearchHitMetadataForTemplate(null).size());
    }

    /**
     * @see Configuration#getPageMetadataForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getPageMetadataForTemplate_shouldReturnCorrectTemplateConfiguration() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getPageMetadataForTemplate("Chapter").size());
    }

    /**
     * @see Configuration#getPageMetadataForTemplate(String)
     * @verifies return default template configuration if requested not found
     */
    @Test
    void getPageMetadataForTemplate_shouldReturnDefaultTemplateConfigurationIfRequestedNotFound() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getPageMetadataForTemplate("nonexisting").size());
    }

    /**
     * @see Configuration#getPageMetadataForTemplate(String)
     * @verifies return default template if template is null
     */
    @Test
    void getPageMetadataForTemplate_shouldReturnDefaultTemplateIfTemplateIsNull() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getPageMetadataForTemplate(null).size());
    }

    /**
     * @see Configuration#getHighlightMetadataForTemplate(String)
     * @verifies return default template configuration if requested not found
     */
    @Test
    void getHighlightMetadataForTemplate_shouldReturnDefaultTemplateConfigurationIfRequestedNotFound() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getHighlightMetadataForTemplate("notfound").size());
    }

    /**
     * @see Configuration#getSearchHitMetadataValueLength()
     * @verifies return correct value
     */
    @Test
    void getSearchHitMetadataValueLength_shouldReturnCorrectValue() {
        assertEquals(18, DataManager.getInstance().getConfiguration().getSearchHitMetadataValueLength());
    }

    /**
     * @see Configuration#getSearchHitMetadataValueNumber()
     * @verifies return correct value
     */
    @Test
    void getSearchHitMetadataValueNumber_shouldReturnCorrectValue() {
        assertEquals(17, DataManager.getInstance().getConfiguration().getSearchHitMetadataValueNumber());
    }

    /**
     * @see Configuration#getSidebarTocInitialCollapseLevel()
     * @verifies return correct value
     */
    @Test
    void getSidebarTocInitialCollapseLevel_shouldReturnCorrectValue() {
        assertEquals(22, DataManager.getInstance().getConfiguration().getSidebarTocInitialCollapseLevel());
    }

    /**
     * @see Configuration#getSidebarTocLengthBeforeCut()
     * @verifies return correct value
     */
    @Test
    void getSidebarTocLengthBeforeCut_shouldReturnCorrectValue() {
        assertEquals(21, DataManager.getInstance().getConfiguration().getSidebarTocLengthBeforeCut());
    }

    /**
     * @see Configuration#getSidebarTocPageNumbersVisible()
     * @verifies return correct value
     */
    @Test
    void getSidebarTocPageNumbersVisible_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().getSidebarTocPageNumbersVisible());
    }

    /**
     * @see Configuration#isSidebarTocTreeView()
     * @verifies return correct value
     */
    @Test
    void isSidebarTocTreeView_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarTocTreeView());
    }

    /**
     * @see Configuration#isTocTreeView(String)
     * @verifies return true for allowed docstructs
     */
    @Test
    void isTocTreeView_shouldReturnTrueForAllowedDocstructs() {
        assertTrue(DataManager.getInstance().getConfiguration().isTocTreeView("Monograph"));
        assertTrue(DataManager.getInstance().getConfiguration().isTocTreeView("Manuscript"));
        assertTrue(DataManager.getInstance().getConfiguration().isTocTreeView("MusicSupplies"));
    }

    /**
     * @see Configuration#isTocTreeView(String)
     * @verifies return false for other docstructs
     */
    @Test
    void isTocTreeView_shouldReturnFalseForOtherDocstructs() {
        assertFalse(DataManager.getInstance().getConfiguration().isTocTreeView("Volume"));
    }

    /**
     * @see Configuration#getSmtpPassword()
     * @verifies return correct value
     */
    @Test
    void getSmtpPassword_shouldReturnCorrectValue() {
        assertEquals("smtpPassword_value", DataManager.getInstance().getConfiguration().getSmtpPassword());
    }

    /**
     * @see Configuration#getSmtpSecurity()
     * @verifies return correct value
     */
    @Test
    void getSmtpSecurity_shouldReturnCorrectValue() {
        assertEquals("smtpSecurity_value", DataManager.getInstance().getConfiguration().getSmtpSecurity());
    }

    /**
     * @see Configuration#getSmtpPort()
     * @verifies return correct value
     */
    @Test
    void getSmtpPort_shouldReturnCorrectValue() {
        assertEquals(25, DataManager.getInstance().getConfiguration().getSmtpPort());
    }

    /**
     * @see Configuration#getSmtpSenderAddress()
     * @verifies return correct value
     */
    @Test
    void getSmtpSenderAddress_shouldReturnCorrectValue() {
        assertEquals("smtpSenderAddress_value", DataManager.getInstance().getConfiguration().getSmtpSenderAddress());
    }

    /**
     * @see Configuration#getSmtpSenderName()
     * @verifies return correct value
     */
    @Test
    void getSmtpSenderName_shouldReturnCorrectValue() {
        assertEquals("smtpSenderName_value", DataManager.getInstance().getConfiguration().getSmtpSenderName());
    }

    /**
     * @see Configuration#getSmtpServer()
     * @verifies return correct value
     */
    @Test
    void getSmtpServer_shouldReturnCorrectValue() {
        assertEquals("smtpServer_value", DataManager.getInstance().getConfiguration().getSmtpServer());
    }

    /**
     * @see Configuration#getSmtpUser()
     * @verifies return correct value
     */
    @Test
    void getSmtpUser_shouldReturnCorrectValue() {
        assertEquals("smtpUser_value", DataManager.getInstance().getConfiguration().getSmtpUser());
    }

    /**
     * @see Configuration#getSolrUrl()
     * @verifies return correct value
     */
    @Test
    void getSolrUrl_shouldReturnCorrectValue() {
        assertEquals("https://viewer-testing-index.goobi.io/solr/current", DataManager.getInstance().getConfiguration().getSolrUrl());
    }

    /**
     * @see Configuration#getViewerBaseUrl()
     * @verifies return configured value with trailing slash
     */
    @Test
    void getViewerBaseUrl_shouldReturnConfiguredValueWithTrailingSlash() {
        // urls.base is configured without a trailing slash; the getter must append one
        assertEquals("https://viewer.goobi.io/viewer/", DataManager.getInstance().getConfiguration().getViewerBaseUrl());
    }

    /**
     * @see Configuration#getCollectionSplittingChar(String)
     * @verifies return correct value
     */
    @Test
    void getCollectionSplittingChar_shouldReturnCorrectValue() {
        assertEquals(".", DataManager.getInstance().getConfiguration().getCollectionSplittingChar(SolrConstants.DC));
        assertEquals("/", DataManager.getInstance().getConfiguration().getCollectionSplittingChar("MD_KNOWLEDGEFIELD"));
        assertEquals(".", DataManager.getInstance().getConfiguration().getCollectionSplittingChar(SolrConstants.DOCTYPE));
    }

    /**
     * @see Configuration#getPageSelectionFormat()
     * @verifies return correct value
     */
    @Test
    void getPageSelectionFormat_shouldReturnCorrectValue() {
        assertEquals("{order} {msg.of} {numpages}", DataManager.getInstance().getConfiguration().getPageSelectionFormat());
    }

    /**
     * @throws IOException
     * @see Configuration#loadStopwords(String)
     * @verifies load all stopwords
     */
    @Test
    void loadStopwords_shouldLoadAllStopwords() throws IOException {
        Set<String> stopwords = Configuration.loadStopwords("src/test/resources/stopwords.txt");
        assertNotNull(stopwords);
        assertEquals(5, stopwords.size());
    }

    /**
     * @throws IOException
     * @see Configuration#loadStopwords(String)
     * @verifies remove parts starting with pipe
     */
    @Test
    void loadStopwords_shouldRemovePartsStartingWithPipe() throws IOException {
        Set<String> stopwords = Configuration.loadStopwords("src/test/resources/stopwords.txt");
        assertNotNull(stopwords);
        assertTrue(stopwords.contains("one"));
    }

    /**
     * @see Configuration#loadStopwords(String)
     * @verifies not add empty stopwords
     */
    @Test
    void loadStopwords_shouldNotAddEmptyStopwords() throws IOException {
        Set<String> stopwords = Configuration.loadStopwords("src/test/resources/stopwords.txt");
        assertNotNull(stopwords);
        assertFalse(stopwords.contains(""));
    }

    /**
     * @see Configuration#loadStopwords(String)
     * @verifies throw IllegalArgumentException if stopwordsFilePath empty
     */
    @Test
    void loadStopwords_shouldThrowIllegalArgumentExceptionIfStopwordsFilePathEmpty() {
        Exception e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> Configuration.loadStopwords(null));
        assertEquals("stopwordsFilePath may not be null or empty", e.getMessage());
    }

    /**
     * @see Configuration#loadStopwords(String)
     * @verifies throw FileNotFoundException if file does not exist
     */
    @Test
    void loadStopwords_shouldThrowFileNotFoundExceptionIfFileDoesNotExist() {
        Assertions.assertThrows(FileNotFoundException.class, () -> Configuration.loadStopwords("src/test/resources/startwords.txt"));
    }

    /**
     * @see Configuration#getStopwords()
     * @verifies return all stopwords
     */
    @Test
    void getStopwords_shouldReturnAllStopwords() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getStopwords().size());
    }

    /**
     * @see Configuration#getStopwordsFilePath()
     * @verifies return correct value
     */
    @Test
    void getStopwordsFilePath_shouldReturnCorrectValue() {
        assertEquals("src/test/resources/stopwords.txt", DataManager.getInstance().getConfiguration().getStopwordsFilePath());
    }

    /**
     * @see Configuration#getSubthemeMainTheme()
     * @verifies return correct value
     */
    @Test
    void getSubthemeMainTheme_shouldReturnCorrectValue() {
        assertEquals("mainTheme_value", DataManager.getInstance().getConfiguration().getSubthemeMainTheme());
    }

    /**
     * @see Configuration#getSubthemeDiscriminatorField()
     * @verifies return correct value
     */
    @Test
    void getSubthemeDiscriminatorField_shouldReturnCorrectValue() {
        assertEquals("MD2_VIEWERSUBTHEME", DataManager.getInstance().getConfiguration().getSubthemeDiscriminatorField());
    }

    //    /**
    //     * @see ConfigurationHelper#getSubthemeMap()
    //     * @verifies return all configured elements
    //     */
    //    @Test
    //    void getSubthemeMap_shouldReturnAllConfiguredElements() {
    //        assertEquals(2, DataManager.getInstance().getConfiguration().getSubthemeMap().size());
    //    }

    /**
     * @see Configuration#getTagCloudSampleSize(String)
     * @verifies return correct value for existing fields
     */
    @Test
    void getTagCloudSampleSize_shouldReturnCorrectValueForExistingFields() {
        assertEquals(20, DataManager.getInstance().getConfiguration().getTagCloudSampleSize("MD_TITLE"));
    }

    /**
     * @see Configuration#getTagCloudSampleSize(String)
     * @verifies return INT_MAX for other fields
     */
    @Test
    void getTagCloudSampleSize_shouldReturnINT_MAXForOtherFields() {
        assertEquals(Integer.MAX_VALUE, DataManager.getInstance().getConfiguration().getTagCloudSampleSize("NONEXISTING_FIELD"));
    }

    /**
     * @see Configuration#getTheme()
     * @verifies return correct value
     */
    @Test
    void getTheme_shouldReturnCorrectValue() {
        assertEquals("mainTheme_value", DataManager.getInstance().getConfiguration().getTheme());
    }

    /**
     * @see Configuration#getName()
     * @verifies return correct value
     */
    @Test
    void getName_shouldReturnCorrectValue() {
        assertEquals("Goobi viewer TEST", DataManager.getInstance().getConfiguration().getName());
    }

    /**
     * @see Configuration#getDescription()
     * @verifies return correct value
     */
    @Test
    void getDescription_shouldReturnCorrectValue() {
        assertEquals("Goobi viewer TEST desc", DataManager.getInstance().getConfiguration().getDescription());
    }

    /**
     * @see Configuration#getThumbnailsHeight()
     * @verifies return correct value
     */
    @Test
    void getThumbnailsHeight_shouldReturnCorrectValue() {
        assertEquals(11, DataManager.getInstance().getConfiguration().getThumbnailsHeight());
    }

    /**
     * @see Configuration#getThumbnailsWidth()
     * @verifies return correct value
     */
    @Test
    void getThumbnailsWidth_shouldReturnCorrectValue() {
        assertEquals(10, DataManager.getInstance().getConfiguration().getThumbnailsWidth());
    }

    /**
     * @verifies return correct value
     * @see Configuration#getThumbnailImageAccessMaxWidth()
     */
    @Test
    void getThumbnailImageAccessMaxWidth_shouldReturnCorrectValue() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getThumbnailImageAccessMaxWidth());
    }

    /**
     * @see Configuration#getUnzoomedImageAccessMaxWidth()
     * @verifies return correct value
     */
    @Test
    void getUnzoomedImageAccessMaxWidth_shouldReturnCorrectValue() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getUnzoomedImageAccessMaxWidth());
    }

    /**
     * @see Configuration#getViewerHome()
     * @verifies return correct value
     */
    @Test
    void getViewerHome_shouldReturnCorrectValue() {
        assertEquals("src/test/resources/data/viewer/", DataManager.getInstance().getConfiguration().getViewerHome());
    }

    /**
     * @see Configuration#getViewerThumbnailsPerPage()
     * @verifies return correct value
     */
    @Test
    void getViewerThumbnailsPerPage_shouldReturnCorrectValue() {
        assertEquals(9, DataManager.getInstance().getConfiguration().getViewerThumbnailsPerPage());
    }

    /**
     * @see Configuration#getWatermarkIdField()
     * @verifies return correct value
     */
    @Test
    void getWatermarkIdField_shouldReturnCorrectValue() {
        assertEquals(Collections.singletonList("watermarkIdField_value"), DataManager.getInstance().getConfiguration().getWatermarkIdField());
    }

    /**
     * @see Configuration#isWatermarkTextConfigurationEnabled()
     * @verifies return correct value
     */
    @Test
    void isWatermarkTextConfigurationEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isWatermarkTextConfigurationEnabled());
    }

    /**
     * @see Configuration#getWatermarkTextConfiguration()
     * @verifies return all configured elements in the correct order
     */
    @Test
    void getWatermarkTextConfiguration_shouldReturnAllConfiguredElementsInTheCorrectOrder() {
        assertEquals(3, DataManager.getInstance().getConfiguration().getWatermarkTextConfiguration().size());
    }

    /**
     * @see Configuration#isBookmarksEnabled()
     * @verifies return correct value
     */
    @Test
    void isBookmarksEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isBookmarksEnabled());
    }

    /**
     * @see Configuration#isBrowsingMenuEnabled()
     * @verifies return correct value
     */
    @Test
    void isBrowsingMenuEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isBrowsingMenuEnabled());
    }

    /**
     * @see Configuration#isDisplaySearchResultNavigation()
     * @verifies return correct value
     */
    @Test
    void isDisplaySearchResultNavigation_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplaySearchResultNavigation());
    }

    /**
     * @see Configuration#isDisplayStatistics()
     * @verifies return correct value
     */
    @Test
    void isDisplayStatistics_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayStatistics());
    }

    /**
     * @see Configuration#isDisplayTagCloudNavigation()
     * @verifies return correct value
     */
    @Test
    void isDisplayTagCloudNavigation_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayTagCloudNavigation());
    }

    /**
     * @see Configuration#isDisplayTagCloudStartpage()
     * @verifies return correct value
     */
    @Test
    void isDisplayTagCloudStartpage_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayTagCloudStartpage());
    }

    /**
     * @see Configuration#isDisplayUserNavigation()
     * @verifies return correct value
     */
    @Test
    void isDisplayUserNavigation_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayUserNavigation());
    }

    /**
     * @see Configuration#isMetadataPdfEnabled()
     * @verifies return correct value
     */
    @Test
    void isMetadataPdfEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isMetadataPdfEnabled());
    }

    /**
     * @verifies return configured value
     * @see Configuration#getAdditionalFilesDisplayFilters()
     */
    @Test
    void getAdditionalFilesDisplayFilters_shouldReturnConfiguredValue() {
        List<IFilterConfiguration> filters = DataManager.getInstance().getConfiguration().getAdditionalFilesDisplayFilters();
        assertEquals(2, filters.size());
        assertEquals("(wug_.*|AK_.*)", filters.get(0).getMatchRegex());
        assertEquals(1, filters.get(1).getFilterConditions().size());
    }

    /**
     * @see Configuration#isGeneratePdfInMessageQueue()
     * @verifies return correct value
     */
    @Test
    void isGeneratePdfInMessageQueue_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isGeneratePdfInMessageQueue());
    }

    /**
     * @see Configuration#isPdfApiDisabled()
     * @verifies return correct value
     */
    @Test
    void isPdfApiDisabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isPdfApiDisabled());
    }

    /**
     * @see Configuration#isTitlePdfEnabled()
     * @verifies return correct value
     */
    @Test
    void isTitlePdfEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isTitlePdfEnabled());
    }

    /**
     * @see Configuration#isTocPdfEnabled()
     * @verifies return correct value
     */
    @Test
    void isTocPdfEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isTocPdfEnabled());
    }

    /**
     * @see Configuration#isPagePdfEnabled()
     * @verifies return correct value
     */
    @Test
    void isPagePdfEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isPagePdfEnabled());
    }

    /**
     * @see Configuration#isDocHierarchyPdfEnabled()
     * @verifies return correct value
     */
    @Test
    void isDocHierarchyPdfEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isDocHierarchyPdfEnabled());
    }

    /**
     * @see Configuration#isTitleEpubEnabled()
     * @verifies return correct value
     */
    @Test
    void isTitleEpubEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isTitleEpubEnabled());
    }

    /**
     * @see Configuration#isTocEpubEnabled()
     * @verifies return correct value
     */
    @Test
    void isTocEpubEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isTocEpubEnabled());
    }

    /**
     * @see Configuration#isMetadataEpubEnabled()
     * @verifies return correct value
     */
    @Test
    void isMetadataEpubEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isMetadataEpubEnabled());
    }

    /**
     * @see Configuration#getDownloadFolder(String)
     * @verifies return correct value for pdf
     */
    @Test
    void getDownloadFolder_shouldReturnCorrectValueForPdf() {
        assertEquals("/opt/digiverso/viewer/download_test_pdf", DataManager.getInstance().getConfiguration().getDownloadFolder("pdf"));
    }

    /**
     * @see Configuration#getDownloadFolder(String)
     * @verifies return correct value for epub
     */
    @Test
    void getDownloadFolder_shouldReturnCorrectValueForEpub() {
        assertEquals("/opt/digiverso/viewer/download_test_epub", DataManager.getInstance().getConfiguration().getDownloadFolder("epub"));
    }

    /**
     * @see Configuration#getDownloadFolder(String)
     * @verifies return empty string if type unknown
     */
    @Test
    void getDownloadFolder_shouldReturnEmptyStringIfTypeUnknown() {
        assertEquals("", DataManager.getInstance().getConfiguration().getDownloadFolder("xxx"));
    }

    /**
     * @see Configuration#isCachingEnabled()
     * @verifies return correct value
     */
    @Test
    void isCachingEnabled_shouldReturnCorrectValue() {
        Assertions.assertTrue(DataManager.getInstance().getConfiguration().isCachingEnabled());
    }

    /**
     * @see Configuration#getStaticResourceCacheMaxAge()
     * @verifies return correct value
     */
    @Test
    void getStaticResourceCacheMaxAge_shouldReturnCorrectValue() {
        Assertions.assertEquals(12345, DataManager.getInstance().getConfiguration().getStaticResourceCacheMaxAge());
    }

    /**
     * @see Configuration#getDynamicCachePolicy()
     * @verifies return correct value
     */
    @Test
    void getDynamicCachePolicy_shouldReturnCorrectValue() {
        Assertions.assertEquals("no-store", DataManager.getInstance().getConfiguration().getDynamicCachePolicy());
    }

    /**
     * @see Configuration#getApiImageCacheMaxAge()
     * @verifies return correct value
     */
    @Test
    void getApiImageCacheMaxAge_shouldReturnCorrectValue() {
        Assertions.assertEquals(77, DataManager.getInstance().getConfiguration().getApiImageCacheMaxAge());
    }

    /**
     * @see Configuration#isCachingEnabled()
     * @verifies return the configured value when the attribute is set
     */
    @Test
    void isCachingEnabled_shouldReturnTheConfiguredValueWhenTheAttributeIsSet() {
        Configuration config = new Configuration(new File("src/test/resources/config_viewer_no_local_access.test.xml").getAbsolutePath());
        Assertions.assertFalse(config.isCachingEnabled());
    }

    /**
     * @see Configuration#getStaticResourceCacheMaxAge()
     * @verifies return default value when the caching block has no entry
     */
    @Test
    void getStaticResourceCacheMaxAge_shouldReturnDefaultValueWhenTheCachingBlockHasNoEntry() {
        Configuration config = new Configuration(new File("src/test/resources/config_viewer_no_local_access.test.xml").getAbsolutePath());
        Assertions.assertEquals(300, config.getStaticResourceCacheMaxAge());
    }

    /**
     * @see Configuration#getDynamicCachePolicy()
     * @verifies return default value when the caching block has no entry
     */
    @Test
    void getDynamicCachePolicy_shouldReturnDefaultValueWhenTheCachingBlockHasNoEntry() {
        Configuration config = new Configuration(new File("src/test/resources/config_viewer_no_local_access.test.xml").getAbsolutePath());
        Assertions.assertEquals("no-cache", config.getDynamicCachePolicy());
    }

    /**
     * @see Configuration#getApiImageCacheMaxAge()
     * @verifies return default value when the caching block has no entry
     */
    @Test
    void getApiImageCacheMaxAge_shouldReturnDefaultValueWhenTheCachingBlockHasNoEntry() {
        Configuration config = new Configuration(new File("src/test/resources/config_viewer_no_local_access.test.xml").getAbsolutePath());
        Assertions.assertEquals(300, config.getApiImageCacheMaxAge());
    }

    /**
     * @see Configuration#isCachingEnabled()
     * @verifies ignore the removed preventProxyCaching key
     */
    @Test
    void isCachingEnabled_shouldIgnoreTheRemovedPreventProxyCachingKey() {
        Configuration config =
                new Configuration(new File("src/test/resources/localConfig/config_viewer_broken.test.xml").getAbsolutePath());
        Assertions.assertTrue(config.isCachingEnabled());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetFulltextLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetFulltextLinkVisible_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarViewsWidgetFulltextLinkVisible());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetMetadataViewLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetMetadataViewLinkVisible_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarViewsWidgetMetadataViewLinkVisible());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetObjectViewLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetObjectViewLinkVisible_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarViewsWidgetObjectViewLinkVisible());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetThumbsViewLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetThumbsViewLinkVisible_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarViewsWidgetThumbsViewLinkVisible());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetOpacLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetOpacLinkVisible_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSidebarViewsWidgetOpacLinkVisible());
    }

    /**
     * @see Configuration#isSidebarViewsWidgetTocViewLinkVisible()
     * @verifies return correct value
     */
    @Test
    void isSidebarViewsWidgetTocViewLinkVisible_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarViewsWidgetTocViewLinkVisible());
    }

    /**
     * @see Configuration#isSidebarTocWidgetVisibleInFullscreen()
     * @verifies return correct value
     */
    @Test
    void isSidebarTocWidgetVisibleInFullscreen_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSidebarTocWidgetVisibleInFullscreen());
    }

    /**
     * @see Configuration#isSortingEnabled()
     * @verifies return correct value
     */
    @Test
    void isSortingEnabled_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isSortingEnabled());
    }

    /**
     * @see Configuration#getEmptySearchSortField()
     * @verifies return correct value
     */
    @Test
    void getEmptySearchSortField_shouldReturnCorrectValue() {
        assertEquals("!SORT_DATEUPDATED", DataManager.getInstance().getConfiguration().getEmptySearchSortField());
    }

    /**
     * @see Configuration#isSearchBoostingEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchBoostingEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isSearchBoostingEnabled());
    }

    /**
     * @see Configuration#getSearchBoostFactor()
     * @verifies return correct value
     */
    @Test
    void getSearchBoostFactor_shouldReturnCorrectValue() {
        assertEquals(15.5f, DataManager.getInstance().getConfiguration().getSearchBoostFactor(), 0.0001f);
    }

    /**
     * @see Configuration#isSearchGroupCooccurrenceBoostEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchGroupCooccurrenceBoostEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isSearchGroupCooccurrenceBoostEnabled());
    }

    /**
     * @see Configuration#getSearchGroupCooccurrenceBoostWeight()
     * @verifies return correct value
     */
    @Test
    void getSearchGroupCooccurrenceBoostWeight_shouldReturnCorrectValue() {
        assertEquals(100.0f, DataManager.getInstance().getConfiguration().getSearchGroupCooccurrenceBoostWeight(), 0.0001f);
    }

    /**
     * @see Configuration#getSearchBoostFields()
     * @verifies return all configured elements
     */
    @Test
    void getSearchBoostFields_shouldReturnAllConfiguredElements() {
        List<SearchBoostFieldConfiguration> result = DataManager.getInstance().getConfiguration().getSearchBoostFields();
        assertEquals(2, result.size());
        assertEquals("MD_TITLE", result.get(0).getField());
        assertEquals(10f, result.get(0).getWeight(), 0.0001f);
        assertEquals("PI:*", result.get(0).getCondition());
        assertEquals("MD_AUTHOR", result.get(1).getField());
        assertEquals(2f, result.get(1).getWeight(), 0.0001f);
        assertEquals("ISANCHOR:true", result.get(1).getCondition());
    }

    /**
     * @see Configuration#overrideBoostFields(List)
     * @verifies override boost fields including condition
     */
    @Test
    void overrideBoostFields_shouldOverrideBoostFieldsIncludingCondition() {
        Configuration config = DataManager.getInstance().getConfiguration();
        config.overrideBoostFields(List.of(
                new SearchBoostFieldConfiguration("MD_TITLE", 5f, SearchBoostFieldConfiguration.DEFAULT_CONDITION),
                new SearchBoostFieldConfiguration("MD_TITLE", 3f, "DOCTYPE:GROUP")));
        List<SearchBoostFieldConfiguration> result = config.getSearchBoostFields();
        assertEquals(2, result.size());
        assertEquals("MD_TITLE", result.get(0).getField());
        assertEquals(5f, result.get(0).getWeight(), 0.0001f);
        assertEquals("PI:*", result.get(0).getCondition());
        assertEquals("MD_TITLE", result.get(1).getField());
        assertEquals(3f, result.get(1).getWeight(), 0.0001f);
        assertEquals("DOCTYPE:GROUP", result.get(1).getCondition());
    }

    /**
     * @see Configuration#getDefaultSortField()
     * @verifies return correct value
     */
    @Test
    void getDefaultSortField_shouldReturnCorrectValue() {
        assertEquals("SORT_TITLE_LANG_DE", DataManager.getInstance().getConfiguration().getDefaultSortField(null));
    }

    /**
     * @see Configuration#getDefaultSortField(String)
     * @verifies return correct language value
     */
    @Test
    void getDefaultSortField_shouldReturnCorrectLanguageValue() {
        assertEquals("SORT_TITLE_LANG_EN", DataManager.getInstance().getConfiguration().getDefaultSortField("en"));
    }

    /**
     * @see Configuration#getSearchSortingOptions()
     * @verifies place default sorting field on top
     */
    @Test
    void getSearchSortingOptions_shouldPlaceDefaultSortingFieldOnTop() {
        List<SearchSortingOption> result = DataManager.getInstance().getConfiguration().getSearchSortingOptions(null);
        assertEquals(TestUtils.NUM_ALL_SEARCH_SORTING_OPTIONS, result.size());
        assertEquals("SORT_TITLE_LANG_DE", result.get(0).getField());
    }

    /**
     * @see Configuration#getSearchSortingOptions()
     * @verifies include ascending and descending entries for the same field
     */
    @Test
    void getSearchSortingOptions_shouldIncludeAscendingAndDescendingEntriesForTheSameField() {
        List<SearchSortingOption> result = DataManager.getInstance().getConfiguration().getSearchSortingOptions(null);
        assertEquals(TestUtils.NUM_ALL_SEARCH_SORTING_OPTIONS, result.size());
        assertEquals(SolrConstants.DATECREATED, result.get(8).getField());
        assertEquals(SolrConstants.DATECREATED, result.get(9).getField());
    }

    /**
     * @see Configuration#getSearchSortingOptions()
     * @verifies ignore secondary fields from default config
     */
    @Test
    void getSearchSortingOptions_shouldIgnoreSecondaryFieldsFromDefaultConfig() {
        List<SearchSortingOption> result = DataManager.getInstance().getConfiguration().getSearchSortingOptions(null);
        assertEquals(TestUtils.NUM_ALL_SEARCH_SORTING_OPTIONS, result.size());
        assertEquals("SORT_YEARPUBLISH", result.get(10).getField());
        assertEquals("SORT_YEARPUBLISH", result.get(11).getField());
    }

    /**
     * @see Configuration#getSearchSortingOptions(String)
     * @verifies ignore fields with mismatched language
     */
    @Test
    void getSearchSortingOptions_shouldIgnoreFieldsWithMismatchedLanguage() {
        List<SearchSortingOption> result = DataManager.getInstance().getConfiguration().getSearchSortingOptions("en");
        assertEquals(TestUtils.NUM_ALL_SEARCH_SORTING_OPTIONS - 2, result.size());
        assertEquals("SORT_YEARPUBLISH", result.get(8).getField());
        assertEquals("SORT_YEARPUBLISH", result.get(9).getField());
    }

    /**
     * @see Configuration#getUrnResolverFields()
     * @verifies return all configured elements
     */
    @Test
    void getUrnResolverFields_shouldReturnAllConfiguredElements() {
        assertEquals(3, DataManager.getInstance().getConfiguration().getUrnResolverFields().size());
    }

    /**
     * @see Configuration#isUrnDoRedirect()
     * @verifies return correct value
     */
    @Test
    void isUrnDoRedirect_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isUrnDoRedirect());
    }

    /**
     * @see Configuration#useTiles()
     * @verifies return correct value
     */
    @Test
    void useTiles_shouldReturnCorrectValue() throws Exception {
        assertEquals(true, DataManager.getInstance().getConfiguration().useTiles());
    }

    /**
     * @see Configuration#useTilesFullscreen()
     * @verifies return correct value
     */
    @Test
    void useTilesFullscreen_shouldReturnCorrectValue() throws Exception {
        assertEquals(true, DataManager.getInstance().getConfiguration().useTilesFullscreen());
    }

    /**
     * @see Configuration#getPageType(PageType)
     * @verifies return null for non configured type
     */
    @Test
    void getPageType_shouldReturnNullForNonConfiguredType() {
        assertNull(DataManager.getInstance().getConfiguration().getPageType(PageType.term));
    }

    /**
     * @see Configuration#getPageType(PageType)
     * @verifies return null if type is null
     */
    @Test
    void getPageType_shouldReturnNullIfTypeIsNull() {
        assertNull(DataManager.getInstance().getConfiguration().getPageType(null));
    }

    /**
     * @see Configuration#getPageTypeExitView(PageType)
     * @verifies return null if type is null
     */
    @Test
    void getPageTypeExitView_shouldReturnNullIfTypeIsNull() {
        assertNull(DataManager.getInstance().getConfiguration().getPageTypeExitView(null));
    }

    /**
     * @see Configuration#getSidebarMetadataForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getSidebarMetadataForTemplate_shouldReturnCorrectTemplateConfiguration() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getSidebarMetadataForTemplate("Map").size());
    }

    /**
     * @see Configuration#getSortFields()
     * @verifies return return all configured elements
     */
    @Test
    void getSortFields_shouldReturnReturnAllConfiguredElements() {
        List<String> fields = DataManager.getInstance().getConfiguration().getSortFields();
        assertEquals(7, fields.size());
        assertEquals("!" + SolrConstants.DATECREATED, fields.get(5));
        assertEquals("SORT_YEARPUBLISH;SORT_TITLE", fields.get(6));
    }

    /**
     * @see Configuration#getStaticSortFields()
     * @verifies return return all configured elements
     */
    @Test
    void getStaticSortFields_shouldReturnReturnAllConfiguredElements() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getStaticSortFields().size());
    }

    /**
     * @see Configuration#getViewerMaxImageHeight()
     * @verifies return correct value
     */
    @Test
    void getViewerMaxImageHeight_shouldReturnCorrectValue() {
        assertEquals(7, DataManager.getInstance().getConfiguration().getViewerMaxImageHeight());
    }

    /**
     * @see Configuration#getViewerMaxImageScale()
     * @verifies return correct value
     */
    @Test
    void getViewerMaxImageScale_shouldReturnCorrectValue() {
        assertEquals(8, DataManager.getInstance().getConfiguration().getViewerMaxImageScale());
    }

    /**
     * @see Configuration#getViewerMaxImageWidth()
     * @verifies return correct value
     */
    @Test
    void getViewerMaxImageWidth_shouldReturnCorrectValue() {
        assertEquals(6, DataManager.getInstance().getConfiguration().getViewerMaxImageWidth());
    }

    /**
     * @see Configuration#getSidebarMetadataForTemplate(String)
     * @verifies return empty list if template not found
     */
    @Test
    void getSidebarMetadataForTemplate_shouldReturnEmptyListIfTemplateNotFound() {
        assertEquals(0, DataManager.getInstance().getConfiguration().getSidebarMetadataForTemplate("nonexistant").size());
    }

    /**
     * @see Configuration#getSidebarMetadataForTemplate(String)
     * @verifies return empty list if template is null
     */
    @Test
    void getSidebarMetadataForTemplate_shouldReturnEmptyListIfTemplateIsNull() {
        assertEquals(0, DataManager.getInstance().getConfiguration().getSidebarMetadataForTemplate(null).size());
    }

    /**
     * @see Configuration#getNormdataFieldsForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getNormdataFieldsForTemplate_shouldReturnCorrectTemplateConfiguration() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getNormdataFieldsForTemplate("CORPORATION").size());
    }

    /**
     * @see Configuration#getAdvancedSearchFields()
     * @verifies return all values
     */
    @Test
    void getAdvancedSearchFields_shouldReturnAllValues() {
        List<AdvancedSearchFieldConfiguration> result =
                DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, Locale.ENGLISH.getLanguage());
        assertEquals(10, result.size());
        assertTrue(result.get(0).isHierarchical());
        assertTrue(result.get(0).isVisible());
        assertTrue(result.get(1).isUntokenizeForPhraseSearch());
        assertTrue(result.get(5).isRange());
        assertEquals("#SEPARATOR1#", result.get(7).getField());
        assertEquals("-----", result.get(7).getLabel());
        assertTrue(result.get(7).isDisabled());
        assertEquals(20, result.get(9).getDisplaySelectItemsThreshold());
        assertEquals(AdvancedSearchFieldConfiguration.SELECT_TYPE_BADGES, result.get(9).getSelectType());
        assertEquals("monograph", result.get(9).getPreselectValue());
    }

    /**
     * @see Configuration#getAdvancedSearchFields(String,boolean,String)
     * @verifies return skip fields that dont match given language
     */
    @Test
    void getAdvancedSearchFields_shouldReturnSkipFieldsThatDontMatchGivenLanguage() {
        List<AdvancedSearchFieldConfiguration> result =
                DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "en");
        assertEquals(10, result.size());

        assertEquals("MD_FOO_LANG_EN", result.get(8).getField());
        assertEquals("MD_FOO_LANG_DE",
                DataManager.getInstance().getConfiguration().getAdvancedSearchFields(null, true, "de").get(8).getField());
    }

    /**
     * @see Configuration#isAdvancedSearchFieldHierarchical(String)
     * @verifies return correct value
     */
    @Test
    void isAdvancedSearchFieldHierarchical_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldHierarchical(SolrConstants.DC, null, true));
    }

    /**
     * @see Configuration#isAdvancedSearchFieldRange(String)
     * @verifies return correct value
     */
    @Test
    void isAdvancedSearchFieldRange_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldRange(SolrConstants.DC, null, true));
        assertTrue(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldRange("MD_YEARPUBLISH", null, true));
    }

    /**
     * @see Configuration#isAdvancedSearchFieldAllowMultipleItems(String)
     * @verifies return correct value
     */
    @Test
    void isAdvancedSearchFieldAllowMultipleItems_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldAllowMultipleItems(SolrConstants.DC, null, false));
        assertTrue(DataManager.getInstance()
                .getConfiguration()
                .isAdvancedSearchFieldAllowMultipleItems("MD_NAME", "person", false));
    }

    /**
     * @see Configuration#isAdvancedSearchFieldUntokenizeForPhraseSearch(String)
     * @verifies return correct value
     */
    @Test
    void isAdvancedSearchFieldUntokenizeForPhraseSearch_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldUntokenizeForPhraseSearch(SolrConstants.DC, null, true));
        assertTrue(DataManager.getInstance().getConfiguration().isAdvancedSearchFieldUntokenizeForPhraseSearch("MD_TITLE", null, true));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldSeparatorLabel(String)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldSeparatorLabel_shouldReturnCorrectValue() {
        assertEquals("-----", DataManager.getInstance().getConfiguration().getAdvancedSearchFieldSeparatorLabel("#SEPARATOR1#", null, true));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldDisplaySelectItemsThreshold(String,String,boolean)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldDisplaySelectItemsThreshold_shouldReturnCorrectValue() {
        assertEquals(20,
                DataManager.getInstance()
                        .getConfiguration()
                        .getAdvancedSearchFieldDisplaySelectItemsThreshold(SolrConstants.DOCSTRCT, StringConstants.DEFAULT_NAME, false));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldSelectType(String,String,boolean)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldSelectType_shouldReturnCorrectValue() {
        assertEquals(AdvancedSearchFieldConfiguration.SELECT_TYPE_BADGES,
                DataManager.getInstance()
                        .getConfiguration()
                        .getAdvancedSearchFieldSelectType(SolrConstants.DOCSTRCT, StringConstants.DEFAULT_NAME, false));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldReplaceRegex(String,String,boolean)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldReplaceRegex_shouldReturnCorrectValue() {
        assertEquals(" ",
                DataManager.getInstance()
                        .getConfiguration()
                        .getAdvancedSearchFieldReplaceRegex("MD_SHELFMARK", StringConstants.DEFAULT_NAME, false));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldReplaceWith(String,String,boolean)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldReplaceWith_shouldReturnCorrectValue() {
        assertEquals("_",
                DataManager.getInstance()
                        .getConfiguration()
                        .getAdvancedSearchFieldReplaceWith("MD_SHELFMARK", StringConstants.DEFAULT_NAME, false));
    }

    /**
     * @see Configuration#getAdvancedSearchFieldDefaultOperator(String,String,boolean)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchFieldDefaultOperator_shouldReturnCorrectValue() {
        assertEquals("AND", DataManager.getInstance().getConfiguration().getAdvancedSearchFieldDefaultOperator("MD_NAME", "person", false));
    }

    /**
     * @see Configuration#getAdvancedSearchTemplateFirstLineDefaultOperator(String)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchTemplateFirstLineDefaultOperator_shouldReturnCorrectValue() {
        assertEquals("OR", DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateFirstLineDefaultOperator("_DEFAULT"));
    }

    /**
     * @see Configuration#getSidebarTocCollapseLengthThreshold()
     * @verifies return correct value
     */
    @Test
    void getSidebarTocCollapseLengthThreshold_shouldReturnCorrectValue() {
        assertEquals(141, DataManager.getInstance().getConfiguration().getSidebarTocCollapseLengthThreshold());
    }

    /**
     * @see Configuration#getSidebarTocLowestLevelToCollapseForLength()
     * @verifies return correct value
     */
    @Test
    void getSidebarTocLowestLevelToCollapseForLength_shouldReturnCorrectValue() {
        assertEquals(333, DataManager.getInstance().getConfiguration().getSidebarTocLowestLevelToCollapseForLength());
    }

    /**
     * @see Configuration#getDisplayTitleBreadcrumbs()
     * @verifies return correct value
     */
    @Test
    void getDisplayTitleBreadcrumbs_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().getDisplayTitleBreadcrumbs());
    }

    /**
     * @see Configuration#getIncludeAnchorInTitleBreadcrumbs()
     * @verifies return correct value
     */
    @Test
    void getIncludeAnchorInTitleBreadcrumbs_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().getIncludeAnchorInTitleBreadcrumbs());
    }

    /**
     * @see Configuration#getTitleBreadcrumbsMaxTitleLength()
     * @verifies return correct value
     */
    @Test
    void getTitleBreadcrumbsMaxTitleLength_shouldReturnCorrectValue() {
        assertEquals(20, DataManager.getInstance().getConfiguration().getTitleBreadcrumbsMaxTitleLength());
    }

    /**
     * @see Configuration#isDisplaySearchRssLinks()
     * @verifies return correct value
     */
    @Test
    void isDisplaySearchRssLinks_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplaySearchRssLinks());
    }

    /**
     * @see Configuration#getSidebarWidgetsForView(String)
     * @verifies return correct values
     */
    @Test
    void getSidebarWidgetsForView_shouldReturnCorrectValues() {
        List<String> result = DataManager.getInstance().getConfiguration().getSidebarWidgetsForView("object");
        assertEquals(5, result.size());
        assertEquals("views", result.get(0));
        assertEquals("copyright", result.get(1));
        assertEquals("search-in-current-item", result.get(2));
        assertEquals("related-groups", result.get(3));
        assertEquals("recommendations", result.get(4));
    }

    /**
     * @see Configuration#getSidebarWidgetsForView(String)
     * @verifies fall back to view name prefix if no exact match found
     */
    @Test
    void getSidebarWidgetsForView_shouldFallBackToViewNamePrefixIfNoExactMatchFound() {
        // "metadata_codicological" has no explicit sidebar config, should fall back to "metadata"
        List<String> result = DataManager.getInstance().getConfiguration().getSidebarWidgetsForView("metadata_codicological");
        assertEquals(2, result.size());
        assertEquals("views", result.get(0));
        assertEquals("copyright", result.get(1));
    }

    /**
     * @see Configuration#isSidebarWidgetForViewCollapsible(String,String)
     * @verifies return correct value
     */
    @Test
    void isSidebarWidgetForViewCollapsible_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewCollapsible("object", "copyright"));
    }

    /**
     * @see Configuration#isSidebarWidgetForViewCollapsedByDefault(String,String)
     * @verifies return correct value
     */
    @Test
    void isSidebarWidgetForViewCollapsedByDefault_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewCollapsedByDefault("object", "copyright"));
    }

    /**
     * @see Configuration#isSidebarWidgetForViewEnabled(String,String)
     * @verifies return correct value
     */
    @Test
    void isSidebarWidgetForViewEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewEnabled("object", "recommendations"));
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewEnabled("object", "related-groups"));
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewEnabled("object", "nonexistent"));
    }

    /**
     * @see Configuration#isSidebarWidgetForViewExpanded(String,String)
     * @verifies return correct value
     */
    @Test
    void isSidebarWidgetForViewExpanded_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewExpanded("object", "related-groups"));
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewExpanded("object", "recommendations"));
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarWidgetForViewExpanded("object", "nonexistent"));
    }

    /**
     * @see Configuration#getSidebarWidgetRelatedGroupsMaxResults()
     * @verifies return correct value
     */
    @Test
    void getSidebarWidgetRelatedGroupsMaxResults_shouldReturnCorrectValue() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getSidebarWidgetRelatedGroupsMaxResults());
    }

    /**
     * @see Configuration#getSidebarWidgetRelatedGroupsSortField()
     * @verifies return correct value
     */
    @Test
    void getSidebarWidgetRelatedGroupsSortField_shouldReturnCorrectValue() {
        assertEquals("MD_YEARPUBLISH", DataManager.getInstance().getConfiguration().getSidebarWidgetRelatedGroupsSortField());
    }

    /**
     * @see Configuration#getSidebarWidgetRelatedGroupsSortOrder()
     * @verifies return correct value
     */
    @Test
    void getSidebarWidgetRelatedGroupsSortOrder_shouldReturnCorrectValue() {
        assertEquals("asc", DataManager.getInstance().getConfiguration().getSidebarWidgetRelatedGroupsSortOrder());
    }

    @Test
    void getSidebarWidgetRecommendationsMaxResults_shouldReturnCorrectValue() {
        assertEquals(6, DataManager.getInstance().getConfiguration().getSidebarWidgetRecommendationsMaxResults());
    }

    @Test
    void getSidebarWidgetRecommendationsIdentifierFields_shouldReturnCorrectValue() {
        assertEquals(List.of("MD_RELATEDWORK"), DataManager.getInstance().getConfiguration().getSidebarWidgetRecommendationsIdentifierFields());
    }

    @Test
    void getSidebarWidgetRecommendationsFallbackFields_shouldReturnCorrectValue() {
        assertEquals(List.of("MD_TOPIC", "DC"), DataManager.getInstance().getConfiguration().getSidebarWidgetRecommendationsFallbackFields());
    }

    /**
     * @see Configuration#getAllFacetFields()
     * @verifies return correct order
     */
    @Test
    void getAllFacetFields_shouldReturnCorrectOrder() {
        List<String> result = DataManager.getInstance().getConfiguration().getAllFacetFields();
        assertEquals(8, result.size());
        assertEquals("DC", result.get(0));
        assertEquals("YEAR", result.get(1));
        assertEquals("MD_CREATOR", result.get(2));
        assertEquals("MD_PLACEPUBLISH", result.get(3));
        assertEquals("WKT_COORDS", result.get(4));
        assertEquals("MD_PERSON", result.get(5));
        assertEquals("BOOL_HASIMAGES", result.get(6));
        assertEquals("DC_DYNAMIC", result.get(7));
    }

    /**
     * @see Configuration#getFacetFieldsForTemplate(String)
     * @verifies return fields of named template
     */
    @Test
    void getFacetFieldsForTemplate_shouldReturnNamedTemplateFields() {
        List<String> result = DataManager.getInstance().getConfiguration().getFacetFieldsForTemplate("quickfilters");
        assertEquals(3, result.size());
        assertEquals("YEAR", result.get(0));
        assertEquals("MD_CREATOR", result.get(1));
        assertEquals("MD_PLACEPUBLISH", result.get(2));
    }

    /**
     * @see Configuration#getFacetFieldsForTemplate(String)
     * @verifies fall back to default template if name not found
     */
    @Test
    void getFacetFieldsForTemplate_shouldFallBackToDefaultTemplate() {
        List<String> result = DataManager.getInstance().getConfiguration().getFacetFieldsForTemplate("doesNotExist");
        assertEquals(8, result.size());
        assertEquals("DC", result.get(0));
    }

    /**
     * @see Configuration#getQuickFilterTemplateName()
     * @see Configuration#getQuickFilterTemplateName()
     */
    @Test
    void getQuickFilterTemplateName_shouldReturnConfiguredName() {
        assertEquals("quickfilters", DataManager.getInstance().getConfiguration().getQuickFilterTemplateName());
    }

    /**
     * @see Configuration#getQuickFilterFields()
     * @verifies map facet types to quick filter types
     */
    @Test
    void getQuickFilterFields_shouldMapFacetTypesToQuickFilterTypes() {
        List<QuickFilterField> result = DataManager.getInstance().getConfiguration().getQuickFilterFields();
        assertEquals(3, result.size());
        assertEquals("YEAR", result.get(0).getSolrField());
        assertEquals(QuickFilterField.Type.DATE_RANGE, result.get(0).getType());
        assertEquals("MD_CREATOR", result.get(1).getSolrField());
        assertEquals(QuickFilterField.Type.FACET_DROPDOWN, result.get(1).getType());
        assertEquals(QuickFilterField.Type.FACET_DROPDOWN, result.get(2).getType());
    }

    /**
     * @see Configuration#getBooleanFacetFields()
     * @verifies return all values
     */
    @Test
    void getBooleanFacetFields_shouldReturnAllValues() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getBooleanFacetFields().size());
    }

    /**
     * @see Configuration#getHierarchicalFacetFields()
     * @verifies return all values
     */
    @Test
    void getHierarchicalFacetFields_shouldReturnAllValues() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getHierarchicalFacetFields().size());
    }

    /**
     * @see Configuration#getRangeFacetFields()
     * @verifies return all values
     */
    @Test
    void getRangeFacetFields_shouldReturnAllValues() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getRangeFacetFields().size());
    }

    /**
     * @see Configuration#getQueryFacetFields()
     * @see Configuration#isQueryFacetField(String)
     * @verifies return configured query facet fields
     */
    @Test
    void getQueryFacetFields_shouldReturnConfiguredQueryFacetFields() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getQueryFacetFields().size());
        assertEquals("DC_DYNAMIC", DataManager.getInstance().getConfiguration().getQueryFacetFields().get(0));
        assertTrue(DataManager.getInstance().getConfiguration().isQueryFacetField("DC_DYNAMIC"));
        assertFalse(DataManager.getInstance().getConfiguration().isQueryFacetField("DC"));
    }

    /**
     * @see Configuration#getRangeFacetFieldMinValue()
     * @verifies return correct value
     */
    @Test
    void getRangeFacetFieldMinValue_shouldReturnCorrectValue() {
        assertEquals(-1000, DataManager.getInstance().getConfiguration().getRangeFacetFieldMinValue(SolrConstants.YEAR));
    }

    /**
     * @see Configuration#getRangeFacetFieldMinValue()
     * @verifies return INT_MIN if no value configured
     */
    @Test
    void getRangeFacetFieldMinValue_shouldReturnINT_MINIfNoValueConfigured() {
        assertEquals(Integer.MIN_VALUE, DataManager.getInstance().getConfiguration().getRangeFacetFieldMinValue("MD_NOSUCHFIELD"));
    }

    /**
     * @see Configuration#getRangeFacetFieldMaxValue()
     * @verifies return correct value
     */
    @Test
    void getRangeFacetFieldMaxValue_shouldReturnCorrectValue() {
        assertEquals(2050, DataManager.getInstance().getConfiguration().getRangeFacetFieldMaxValue(SolrConstants.YEAR));
    }

    /**
     * @see Configuration#getRangeFacetFieldMaxValue()
     * @verifies return INT_MAX if no value configured
     */
    @Test
    void getRangeFacetFieldMaxValue_shouldReturnINT_MAXIfNoValueConfigured() {
        assertEquals(Integer.MAX_VALUE, DataManager.getInstance().getConfiguration().getRangeFacetFieldMaxValue("MD_NOSUCHFIELD"));
    }

    /**
     * @see Configuration#getInitialFacetElementNumber(String)
     * @verifies return correct value
     */
    @Test
    void getInitialFacetElementNumber_shouldReturnCorrectValue() {
        assertEquals(4, DataManager.getInstance().getConfiguration().getInitialFacetElementNumber(SolrConstants.DC));
        assertEquals(16, DataManager.getInstance().getConfiguration().getInitialFacetElementNumber("MD_PLACEPUBLISH"));
        assertEquals(23, DataManager.getInstance().getConfiguration().getInitialFacetElementNumber(null));
    }

    /**
     * @see Configuration#getInitialFacetElementNumber(String)
     * @verifies return default value if field not found
     */
    @Test
    void getInitialFacetElementNumber_shouldReturnDefaultValueIfFieldNotFound() {
        assertEquals(-1, DataManager.getInstance().getConfiguration().getInitialFacetElementNumber("YEAR"));
    }

    /**
     * @see Configuration#getFacetFieldDescriptionKey(String)
     * @verifies return correct value
     */
    @Test
    void getFacetFieldDescriptionKey_shouldReturnCorrectValue() {
        assertEquals("facet_description_dc", DataManager.getInstance().getConfiguration().getFacetFieldDescriptionKey(SolrConstants.DC));
        assertNull(DataManager.getInstance().getConfiguration().getFacetFieldDescriptionKey("MD_PLACEPUBLISH"));
        assertNull(DataManager.getInstance().getConfiguration().getFacetFieldDescriptionKey(null));
    }

    /**
     * @see Configuration#getFacetFieldStyle(String)
     * @verifies return correct value
     */
    @Test
    void getFacetFieldStyle_shouldReturnCorrectValue() {
        assertEquals("graph", DataManager.getInstance().getConfiguration().getFacetFieldStyle(SolrConstants.YEAR));
    }

    /**
     * @see Configuration#getFacetsStyle()
     * @verifies return correct value
     */
    @Test
    void getFacetsStyle_shouldReturnCorrectValue() {
        assertEquals("combined", DataManager.getInstance().getConfiguration().getFacetsStyle());
    }

    /**
     * @see Configuration#getFacetsStyle()
     * @verifies return widgets if value empty
     */
    @Test
    void getFacetsStyle_shouldReturnWidgetsIfValueEmpty() {
        DataManager.getInstance().getConfiguration().overrideValue("search.facets[@style]", "");
        assertEquals("widgets", DataManager.getInstance().getConfiguration().getFacetsStyle());
    }

    /**
     * @see Configuration#getFacetsStyle()
     * @verifies return widgets if value invalid
     */
    @Test
    void getFacetsStyle_shouldReturnWidgetsIfValueInvalid() {
        DataManager.getInstance().getConfiguration().overrideValue("search.facets[@style]", "fancy");
        assertEquals("widgets", DataManager.getInstance().getConfiguration().getFacetsStyle());
    }

    /**
     * @see Configuration#getPriorityValuesForFacetField(String)
     * @verifies return return all configured elements for regular fields
     */
    @Test
    void getPriorityValuesForFacetField_shouldReturnReturnAllConfiguredElementsForRegularFields() {
        List<String> result = DataManager.getInstance().getConfiguration().getPriorityValuesForFacetField("MD_PLACEPUBLISH");
        assertNotNull(result);
        assertEquals(3, result.size());
        assertEquals("val1", result.get(0));
        assertEquals("val2", result.get(1));
        assertEquals("val3", result.get(2));
    }

    /**
     * @see Configuration#getPriorityValuesForFacetField(String)
     * @verifies return return all configured elements for hierarchical fields
     */
    @Test
    void getPriorityValuesForFacetField_shouldReturnReturnAllConfiguredElementsForHierarchicalFields() {
        List<String> result = DataManager.getInstance().getConfiguration().getPriorityValuesForFacetField("DC");
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals("collection2", result.get(0));
        assertEquals("collection1", result.get(1));
    }

    /**
     * @see Configuration#getLabelFieldForFacetField(String)
     * @verifies return correct value
     */
    @Test
    void getLabelFieldForFacetField_shouldReturnCorrectValue() {
        assertEquals("MD_FIELDLABEL", DataManager.getInstance().getConfiguration().getLabelFieldForFacetField(SolrConstants.YEAR));
        assertEquals("MD_FIRSTNAME", DataManager.getInstance().getConfiguration().getLabelFieldForFacetField("MD_CREATOR"));
    }

    /**
     * @see Configuration#getLabelFieldForFacetField(String)
     * @verifies return null if no value found
     */
    @Test
    void getLabelFieldForFacetField_shouldReturnNullIfNoValueFound() {
        assertNull(DataManager.getInstance().getConfiguration().getLabelFieldForFacetField("MD_PLACEPUBLISH"));
    }

    /**
     * @see Configuration#isTranslateFacetFieldLabels(String)
     * @verifies return correct value
     */
    @Test
    void isTranslateFacetFieldLabels_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isTranslateFacetFieldLabels("YEAR"));
        assertFalse(DataManager.getInstance().getConfiguration().isTranslateFacetFieldLabels("MD_CREATOR"));
        assertTrue(DataManager.getInstance().getConfiguration().isTranslateFacetFieldLabels("MD_PLACEPUBLISH"));
    }

    /**
     * @see Configuration#getGroupToLengthForFacetField(String)
     * @verifies return correct value
     */
    @Test
    void getGroupToLengthForFacetField_shouldReturnCorrectValue() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getGroupToLengthForFacetField("MD_PERSON"));
    }

    /**
     * @see Configuration#isAlwaysApplyFacetFieldToUnfilteredHits(String)
     * @verifies return correct value
     */
    @Test
    void isAlwaysApplyFacetFieldToUnfilteredHits_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isAlwaysApplyFacetFieldToUnfilteredHits("MD_PERSON"));
    }

    /**
     * @see Configuration#isFacetFieldSkipInWidget(String)
     * @verifies return correct value
     */
    @Test
    void isFacetFieldSkipInWidget_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isFacetFieldSkipInWidget("MD_PERSON"));
    }

    /**
     * @see Configuration#isFacetFieldDisplayValueFilter(String)
     * @verifies return correct value
     */
    @Test
    void isFacetFieldDisplayValueFilter_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isFacetFieldDisplayValueFilter("MD_PLACEPUBLISH"));
        assertTrue(DataManager.getInstance().getConfiguration().isFacetFieldDisplayValueFilter("MD_CREATOR"));
    }

    /**
     * @see Configuration#getGeoFacetFieldPredicate()
     * @verifies return correct value
     */
    @Test
    void getGeoFacetFieldPredicate_shouldReturnCorrectValue() {
        assertEquals("ISWITHIN", DataManager.getInstance().getConfiguration().getGeoFacetFieldPredicate("WKT_COORDS"));
    }

    /**
     * @see Configuration#isShowSearchHitsInGeoFacetMap()
     * @verifies return correct value
     */
    @Test
    void isShowSearchHitsInGeoFacetMap_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isShowSearchHitsInGeoFacetMap("WKT_COORDS"));
    }

    /**
     * @verifies return configured sort order for field
     * @see Configuration#getSortOrder(String)
     */
    @Test
    void getSortOrder_shouldReturnConfiguredSortOrderForField() {
        assertEquals("numerical", DataManager.getInstance().getConfiguration().getSortOrder("YEAR"));
        assertEquals("default", DataManager.getInstance().getConfiguration().getSortOrder("MD_PLACEPUBLISH"));
        assertEquals("alphabetical", DataManager.getInstance().getConfiguration().getSortOrder("MD_CREATOR"));
    }

    /**
     * @see Configuration#isAdvancedSearchEnabled()
     * @verifies return correct value
     */
    @Test
    void isAdvancedSearchEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAdvancedSearchEnabled());
    }

    /**
     * @see Configuration#getAdvancedSearchTemplateNames()
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchTemplateNames_shouldReturnCorrectValue() {
        List<String> result = DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateNames();
        assertNotNull(result);
        assertEquals(2, result.size());
    }

    /**
     * @see Configuration#getAdvancedSearchTemplateQuery(String)
     * @verifies return correct value
     */
    @Test
    void getAdvancedSearchTemplateQuery_shouldReturnCorrectValue() {
        assertEquals("DOCSTRCT:person", DataManager.getInstance().getConfiguration().getAdvancedSearchTemplateQuery("person"));
    }

    /**
     * @see Configuration#isCalendarSearchEnabled()
     * @verifies return correct value
     */
    @Test
    void isCalendarSearchEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isCalendarSearchEnabled());
    }

    /**
     * @see Configuration#isTimelineSearchEnabled()
     * @verifies return correct value
     */
    @Test
    void isTimelineSearchEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isTimelineSearchEnabled());
    }

    /**
     * @see Configuration#getStaticQuerySuffix()
     * @verifies return correct value
     */
    @Test
    void getStaticQuerySuffix_shouldReturnCorrectValue() {
        assertEquals("-BOOL_HIDE:true", DataManager.getInstance().getConfiguration().getStaticQuerySuffix());
    }

    /**
     * @see Configuration#getPreviousVersionIdentifierField()
     * @verifies return correct value
     */
    @Test
    void getPreviousVersionIdentifierField_shouldReturnCorrectValue() {
        assertEquals("MD_PREVIOUS_VERSION", DataManager.getInstance().getConfiguration().getPreviousVersionIdentifierField());
    }

    /**
     * @see Configuration#getNextVersionIdentifierField()
     * @verifies return correct value
     */
    @Test
    void getNextVersionIdentifierField_shouldReturnCorrectValue() {
        assertEquals("MD_NEXT_VERSION", DataManager.getInstance().getConfiguration().getNextVersionIdentifierField());
    }

    /**
     * @see Configuration#getVersionLabelField()
     * @verifies return correct value
     */
    @Test
    void getVersionLabelField_shouldReturnCorrectValue() {
        assertEquals("MD_VERSIONLABEL", DataManager.getInstance().getConfiguration().getVersionLabelField());
    }

    /**
     * @see Configuration#getCmsTextFolder()
     * @verifies return correct value
     */
    @Test
    void getCmsTextFolder_shouldReturnCorrectValue() {
        assertEquals("cms", DataManager.getInstance().getConfiguration().getCmsTextFolder());
    }

    /**
     * @see Configuration#getAltoFolder()
     * @verifies return correct value
     */
    @Test
    void getAltoFolder_shouldReturnCorrectValue() {
        assertEquals("alto", DataManager.getInstance().getConfiguration().getAltoFolder());
    }

    /**
     * @see Configuration#allowExternalAltoUrlResolution()
     * @verifies return correct value
     */
    @Test
    void allowExternalAltoUrlResolution_shouldReturnCorrectValue() {
        // allowExternalSource not set in test config -> default true
        assertTrue(DataManager.getInstance().getConfiguration().allowExternalAltoUrlResolution());
    }

    /**
     * @see Configuration#getAltoCrowdsourcingFolder()
     * @verifies return correct value
     */
    @Test
    void getAltoCrowdsourcingFolder_shouldReturnCorrectValue() {
        assertEquals("alto_crowd", DataManager.getInstance().getConfiguration().getAltoCrowdsourcingFolder());
    }

    /**
     * @see Configuration#getFulltextFolder()
     * @verifies return correct value
     */
    @Test
    void getFulltextFolder_shouldReturnCorrectValue() {
        assertEquals("fulltext", DataManager.getInstance().getConfiguration().getFulltextFolder());
    }

    /**
     * @see Configuration#allowExternalFulltextUrlResolution()
     * @verifies return correct value
     */
    @Test
    void allowExternalFulltextUrlResolution_shouldReturnCorrectValue() {
        // allowExternalSource not set in test config -> default true
        assertTrue(DataManager.getInstance().getConfiguration().allowExternalFulltextUrlResolution());
    }

    /**
     * @see Configuration#getFulltextCrowdsourcingFolder()
     * @verifies return correct value
     */
    @Test
    void getFulltextCrowdsourcingFolder_shouldReturnCorrectValue() {
        assertEquals("fulltext_crowd", DataManager.getInstance().getConfiguration().getFulltextCrowdsourcingFolder());
    }

    /**
     * @see Configuration#getAbbyyFolder()
     * @verifies return correct value
     */
    @Test
    void getAbbyyFolder_shouldReturnCorrectValue() {
        assertEquals("abbyy", DataManager.getInstance().getConfiguration().getAbbyyFolder());
    }

    /**
     * @see Configuration#getTeiFolder()
     * @verifies return correct value
     */
    @Test
    void getTeiFolder_shouldReturnCorrectValue() {
        assertEquals("tei", DataManager.getInstance().getConfiguration().getTeiFolder());
    }

    /**
     * @see Configuration#getCmdiFolder()
     * @verifies return correct value
     */
    @Test
    void getCmdiFolder_shouldReturnCorrectValue() {
        assertEquals("cmdi", DataManager.getInstance().getConfiguration().getCmdiFolder());
    }

    /**
     * @see Configuration#getTranscriptFolder()
     * @verifies return correct value
     */
    @Test
    void getTranscriptFolder_shouldReturnCorrectValue() {
        assertEquals("transcript", DataManager.getInstance().getConfiguration().getTranscriptFolder());
    }

    /**
     * @see Configuration#getAnnotationFolder()
     * @verifies return correct value
     */
    @Test
    void getAnnotationFolder_shouldReturnCorrectValue() {
        assertEquals("annotations", DataManager.getInstance().getConfiguration().getAnnotationFolder());
    }

    /**
     * @see Configuration#getEndYearForTimeline()
     * @verifies return correct value
     */
    @Test
    void getEndYearForTimeline_shouldReturnCorrectValue() {
        assertEquals("1865", DataManager.getInstance().getConfiguration().getEndYearForTimeline());
    }

    /**
     * @see Configuration#getStartYearForTimeline()
     * @verifies return correct value
     */
    @Test
    void getStartYearForTimeline_shouldReturnCorrectValue() {
        assertEquals("1861", DataManager.getInstance().getConfiguration().getStartYearForTimeline());
    }

    /**
     * @see Configuration#getTimelineHits()
     * @verifies return correct value
     */
    @Test
    void getTimelineHits_shouldReturnCorrectValue() {
        assertEquals("120", DataManager.getInstance().getConfiguration().getTimelineHits());
    }

    /**
     * @see Configuration#isDisplayTimeMatrix()
     * @verifies return correct value
     */
    @Test
    void isDisplayTimeMatrix_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isDisplayTimeMatrix());
    }

    /**
     * @see Configuration#getPiwikBaseURL()
     * @verifies return correct value
     */
    @Test
    void getPiwikBaseURL_shouldReturnCorrectValue() {
        assertEquals("baseURL_value", DataManager.getInstance().getConfiguration().getPiwikBaseURL());
    }

    /**
     * @see Configuration#getPiwikSiteID()
     * @verifies return correct value
     */
    @Test
    void getPiwikSiteID_shouldReturnCorrectValue() {
        assertEquals("siteID_value", DataManager.getInstance().getConfiguration().getPiwikSiteID());
    }

    /**
     * @see Configuration#isPiwikTrackingEnabled()
     * @verifies return correct value
     */
    @Test
    void isPiwikTrackingEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isPiwikTrackingEnabled());
    }

    /**
     * @see Configuration#getSearchFilters()
     * @verifies return all configured elements
     */
    @Test
    void getSearchFilters_shouldReturnAllConfiguredElements() {
        List<SearchFilter> result = DataManager.getInstance().getConfiguration().getSearchFilters();
        assertEquals(7, result.size());
        assertEquals("filter_ALL", result.get(0).getLabel());
        assertEquals("ALL", result.get(0).getField());
        assertTrue(result.get(0).isDefaultFilter());
    }

    /**
     * @see Configuration#getAnchorThumbnailMode()
     * @verifies return correct value
     */
    @Test
    void getAnchorThumbnailMode_shouldReturnCorrectValue() {
        assertEquals("FIRSTVOLUME", DataManager.getInstance().getConfiguration().getAnchorThumbnailMode());
    }

    /**
     * @see Configuration#isDisplayCollectionBrowsing()
     * @verifies return correct value
     */
    @Test
    void isDisplayCollectionBrowsing_shouldReturnCorrectValue() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayCollectionBrowsing());
    }

    /**
     * @see Configuration#isDisplayTitlePURL()
     * @verifies return false by default
     */
    @Test
    void isDisplayTitlePURL_shouldReturnFalseByDefault() {
        assertEquals(false, DataManager.getInstance().getConfiguration().isDisplayTitlePURL());
    }

    /**
     * @see Configuration#getWebApiFields()
     * @verifies return all configured elements
     */
    @Test
    void getWebApiFields_shouldReturnAllConfiguredElements() {
        JsonMetadataConfiguration config = DataManager.getInstance().getConfiguration().getWebApiFields("test");
        assertNotNull(config);
        assertEquals("test", config.getTemplate());
        assertEquals("DOCSTRCT_TOP:monograph", config.getQuery());
        List<Map<String, String>> fields = config.getFields();
        assertNotNull(fields);
        assertEquals(2, fields.size());
        assertEquals("json1", fields.get(0).get("jsonField"));
        assertEquals("lucene1", fields.get(0).get("solrField"));
        assertEquals("true", fields.get(0).get("multivalue"));
        assertEquals(null, fields.get(1).get("multivalue"));
    }

    /**
     * @see Configuration#getDbPersistenceUnit()
     * @verifies return correct value
     */
    @Test
    void getDbPersistenceUnit_shouldReturnCorrectValue() {
        assertEquals("intranda_viewer_test", DataManager.getInstance().getConfiguration().getDbPersistenceUnit());
    }

    /**
     * @see Configuration#getCmsMediaFolder()
     * @verifies return correct value
     */
    @Test
    void getCmsMediaFolder_shouldReturnCorrectValue() {
        assertEquals("cmsMediaFolder_value", DataManager.getInstance().getConfiguration().getCmsMediaFolder());
    }

    /**
     * @verifies return configured value
     * @see Configuration#getCmsMediaDisplayWidth()
     */
    @Test
    void getCmsMediaDisplayWidth_shouldReturnConfiguredValue() {
        assertEquals(600, DataManager.getInstance().getConfiguration().getCmsMediaDisplayWidth());
    }

    /**
     * @verifies return configured value
     * @see Configuration#getCmsMediaDisplayHeight()
     */
    @Test
    void getCmsMediaDisplayHeight_shouldReturnConfiguredValue() {
        assertEquals(800, DataManager.getInstance().getConfiguration().getCmsMediaDisplayHeight());
    }

    /**
     * @see Configuration#isSearchSavingEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchSavingEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isSearchSavingEnabled());
    }

    /**
     * @verifies return configured scale values
     * @see Configuration#getImageViewZoomScales()
     */
    @Test
    void getImageViewZoomScales_shouldReturnConfiguredScaleValues() throws ViewerConfigurationException {
        List<String> scales = DataManager.getInstance().getConfiguration().getImageViewZoomScales();
        assertEquals("600", scales.get(0));
        assertEquals("1000", scales.get(1));
        assertEquals("1500", scales.get(2));
        assertEquals("3000", scales.get(3));
    }

    /**
     * @verifies return fullscreen scales for fullscreen page type
     * @see Configuration#getImageViewZoomScales()
     */
    @Test
    void getImageViewZoomScales_shouldReturnFullscreenScalesForFullscreenPageType() throws ViewerConfigurationException {
        List<String> scales = DataManager.getInstance().getConfiguration().getImageViewZoomScales(new ViewAttributes(PageType.viewFullscreen));
        assertEquals("1000", scales.get(0));
        assertEquals("2000", scales.get(1));
        assertEquals("3000", scales.get(2));
    }

    /**
     * @verifies return configured tile sizes and scale factors
     * @see Configuration#getTileSizes()
     */
    @Test
    void getTileSizes_shouldReturnConfiguredTileSizesAndScaleFactors() throws ViewerConfigurationException {
        Map<Integer, List<Integer>> tiles = DataManager.getInstance().getConfiguration().getTileSizes();
        assertEquals(512, tiles.keySet().iterator().next(), 0);
        assertEquals(3, tiles.get(512).size());
        assertEquals(1, tiles.get(512).get(0), 0);
        assertEquals(2, tiles.get(512).get(1), 0);
        assertEquals(3, tiles.get(512).get(2), 0);
    }

    /**
     * @verifies return fullscreen tile sizes for fullscreen page type
     * @see Configuration#getTileSizes()
     */
    @Test
    void getTileSizes_shouldReturnFullscreenTileSizesForFullscreenPageType() throws ViewerConfigurationException {
        Map<Integer, List<Integer>> tiles =
                DataManager.getInstance().getConfiguration().getTileSizes(new ViewAttributes(PageType.viewFullscreen));
        assertEquals(1024, tiles.keySet().iterator().next(), 0);
        assertEquals(3, tiles.get(1024).size());
        assertEquals(2, tiles.get(1024).get(0), 0);
        assertEquals(4, tiles.get(1024).get(1), 0);
        assertEquals(8, tiles.get(1024).get(2), 0);
    }

    /**
     * @verifies return configured value
     * @see Configuration#getFooterHeight()
     */
    @Test
    void getFooterHeight_shouldReturnConfiguredValue() throws ViewerConfigurationException {
        assertEquals(50, DataManager.getInstance().getConfiguration().getFooterHeight());
    }

    /**
     * @verifies return zero for edit content page type
     * @see Configuration#getFooterHeight()
     */
    @Test
    void getFooterHeight_shouldReturnZeroForEditContentPageType() throws ViewerConfigurationException {
        assertEquals(0, DataManager.getInstance().getConfiguration().getFooterHeight(new ViewAttributes(PageType.editContent)));
    }

    /**
     * @see Configuration#getUrnResolverUrl()
     * @verifies return correct value
     */
    @Test
    void getUrnResolverUrl_shouldReturnCorrectValue() {
        assertEquals("urnResolver_value", DataManager.getInstance().getConfiguration().getUrnResolverUrl());
    }

    /**
     * @see Configuration#getTocVolumeSortFieldsForTemplate(String)
     * @verifies return correct template configuration
     */
    @Test
    void getTocVolumeSortFieldsForTemplate_shouldReturnCorrectTemplateConfiguration() {
        List<StringPair> fields = DataManager.getInstance().getConfiguration().getTocVolumeSortFieldsForTemplate("CustomDocstruct");
        assertEquals(2, fields.size());
        assertEquals("CURRENTNOSORT", fields.get(0).getOne());
        assertEquals("desc", fields.get(0).getTwo());
        assertEquals("SORT_TITLE", fields.get(1).getOne());
        assertEquals("asc", fields.get(1).getTwo());
    }

    /**
     * @see Configuration#getTocVolumeSortFieldsForTemplate(String)
     * @verifies return default template configuration if template not found
     */
    @Test
    void getTocVolumeSortFieldsForTemplate_shouldReturnDefaultTemplateConfigurationIfTemplateNotFound() {
        List<StringPair> fields = DataManager.getInstance().getConfiguration().getTocVolumeSortFieldsForTemplate("notfound");
        assertEquals(1, fields.size());
        assertEquals("CURRENTNOSORT", fields.get(0).getOne());
        assertEquals("asc", fields.get(0).getTwo());
    }

    /**
     * @see Configuration#getTocVolumeSortFieldsForTemplate(String)
     * @verifies return default template configuration if template is null
     */
    @Test
    void getTocVolumeSortFieldsForTemplate_shouldReturnDefaultTemplateConfigurationIfTemplateIsNull() {
        List<StringPair> fields = DataManager.getInstance().getConfiguration().getTocVolumeSortFieldsForTemplate(null);
        assertEquals(1, fields.size());
        assertEquals("CURRENTNOSORT", fields.get(0).getOne());
        assertEquals("asc", fields.get(0).getTwo());
    }

    /**
     * @see Configuration#getTocVolumeGroupFieldForTemplate(String)
     * @verifies return correct value
     */
    @Test
    void getTocVolumeGroupFieldForTemplate_shouldReturnCorrectValue() {
        assertEquals("GROUP", DataManager.getInstance().getConfiguration().getTocVolumeGroupFieldForTemplate("CustomDocstruct"));
    }

    /**
     * @see Configuration#getRecordGroupIdentifierFields()
     * @verifies return all configured values
     */
    @Test
    void getRecordGroupIdentifierFields_shouldReturnAllConfiguredValues() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getRecordGroupIdentifierFields().size());
    }

    /**
     * @see Configuration#getAncestorIdentifierFields()
     * @verifies return all configured values
     */
    @Test
    void getAncestorIdentifierFields_shouldReturnAllConfiguredValues() {
        List<String> list = DataManager.getInstance().getConfiguration().getAncestorIdentifierFields();
        assertNotNull(list);
        assertEquals(3, list.size());
        assertEquals(SolrConstants.PI_PARENT, list.get(0));
        assertEquals("MD_OTHERANCESTOR", list.get(1));
    }

    /**
     * @see Configuration#isTocListSiblingRecords()
     * @verifies return correctValue
     */
    @Test
    void isTocListSiblingRecords_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isTocListSiblingRecords());
    }

    /**
     * @verifies return empty string if field config not found
     * @see Configuration#getAncestorIdentifierFieldFilterQuery(String)
     */
    @Test
    void getAncestorIdentifierFieldFilterQuery_shouldReturnEmptyStringIfFieldConfigNotFound() {
        assertEquals("", DataManager.getInstance().getConfiguration().getAncestorIdentifierFieldFilterQuery("MD_NOSUCHFIELD")); // field not defined
        assertEquals("", DataManager.getInstance().getConfiguration().getAncestorIdentifierFieldFilterQuery("MD_OTHERANCESTOR")); // field defined but not query
    }

    /**
     * @verifies return correctValue
     * @see Configuration#getAncestorIdentifierFieldFilterQuery(String)
     */
    @Test
    void getAncestorIdentifierFieldFilterQuery_shouldReturnCorrectValue() {
        assertEquals("-DOCSTRCT:year", DataManager.getInstance().getConfiguration().getAncestorIdentifierFieldFilterQuery(SolrConstants.PI_PARENT));
    }

    /**
     * @see Configuration#getTocAnchorGroupElementsPerPage()
     * @verifies return correct value
     */
    @Test
    void getTocAnchorGroupElementsPerPage_shouldReturnCorrectValue() {
        assertEquals(10, DataManager.getInstance().getConfiguration().getTocAnchorGroupElementsPerPage());
    }

    /**
     * @see Configuration#getCollectionDisplayDepthForSearch(String)
     * @verifies return correct value
     */
    @Test
    void getCollectionDisplayDepthForSearch_shouldReturnCorrectValue() {
        assertEquals(5, DataManager.getInstance().getConfiguration().getCollectionDisplayDepthForSearch(SolrConstants.DC));
    }

    /**
     * @see Configuration#getCollectionDisplayDepthForSearch(String)
     * @verifies return minus 1 if no collection config was found
     */
    @Test
    void getCollectionDisplayDepthForSearch_shouldReturnMinus1IfNoCollectionConfigWasFound() {
        assertEquals(-1, DataManager.getInstance().getConfiguration().getCollectionDisplayDepthForSearch("MD_NOSUCHFIELD"));
    }

    /**
     * @see Configuration#getCollectionHierarchyField()
     * @verifies return first field where hierarchy enabled
     */
    @Test
    void getCollectionHierarchyField_shouldReturnFirstFieldWhereHierarchyEnabled() {
        assertEquals("MD_KNOWLEDGEFIELD", DataManager.getInstance().getConfiguration().getCollectionHierarchyField());
    }

    /**
     * @see Configuration#isAddCollectionHierarchyToBreadcrumbs(String)
     * @verifies return correct value
     */
    @Test
    void isAddCollectionHierarchyToBreadcrumbs_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAddCollectionHierarchyToBreadcrumbs("DC"));
        assertTrue(DataManager.getInstance().getConfiguration().isAddCollectionHierarchyToBreadcrumbs("MD_KNOWLEDGEFIELD"));
    }

    /**
     * @see Configuration#isAddCollectionHierarchyToBreadcrumbs(String)
     * @verifies return false if no collection config was found
     */
    @Test
    void isAddCollectionHierarchyToBreadcrumbs_shouldReturnFalseIfNoCollectionConfigWasFound() {
        assertFalse(DataManager.getInstance().getConfiguration().isAddCollectionHierarchyToBreadcrumbs("MD_NOSUCHFIELD"));
    }

    /**
     * @verifies return fallback paths when config file is broken
     */
    @Test
    void getConfigLocalPath_shouldReturnFallbackPathsWhenConfigFileIsBroken() {
        DataManager.getInstance()
                .injectConfiguration(new Configuration(new File("src/test/resources/localConfig/config_viewer_broken.test.xml").getAbsolutePath()));
        assertEquals("src/test/resources/localConfig/", DataManager.getInstance().getConfiguration().getConfigLocalPath());
        assertEquals("src/test/resources/data/viewer/broken", DataManager.getInstance().getConfiguration().getViewerHome());
        assertEquals("src/test/resources/data/viewer/data/broken", DataManager.getInstance().getConfiguration().getDataRepositoriesHome());

    }

    /**
     * @see Configuration#getTranskribusDefaultCollection()
     * @verifies return correct value
     */
    @Test
    void getTranskribusDefaultCollection_shouldReturnCorrectValue() {
        assertEquals("intranda_viewer", DataManager.getInstance().getConfiguration().getTranskribusDefaultCollection());
    }

    /**
     * @see Configuration#getTranskribusAllowedDocumentTypes()
     * @verifies return all configured elements
     */
    @Test
    void getTranskribusAllowedDocumentTypes_shouldReturnAllConfiguredElements() {
        assertEquals(2, DataManager.getInstance().getConfiguration().getTranskribusAllowedDocumentTypes().size());
    }

    /**
     * @see Configuration#getTranskribusRestApiUrl()
     * @verifies return correct value
     */
    @Test
    void getTranskribusRestApiUrl_shouldReturnCorrectValue() {
        assertEquals("https://transkribus.eu/TrpServerTesting/rest/", DataManager.getInstance().getConfiguration().getTranskribusRestApiUrl());
    }

    /**
     * @see Configuration#isTranskribusEnabled()
     * @verifies return correct value
     */
    @Test
    void isTranskribusEnabled_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isTranskribusEnabled());
    }

    /**
     * @see Configuration#getRecordTargetPageType(String)
     * @verifies return correct value
     */
    @Test
    void getRecordTargetPageType_shouldReturnCorrectValue() {
        assertEquals("toc", DataManager.getInstance().getConfiguration().getRecordTargetPageType("Catalogue"));
    }

    /**
     * @see Configuration#getRecordTargetPageType(String)
     * @verifies return null if docstruct not found
     */
    @Test
    void getRecordTargetPageType_shouldReturnNullIfDocstructNotFound() {
        assertNull(DataManager.getInstance().getConfiguration().getRecordTargetPageType("notfound"));
    }

    /**
     * @see Configuration#getUseImmersiveViewForFullscreenCondition()
     * @verifies return correct value
     */
    @Test
    void getUseImmersiveViewForFullscreenCondition_shouldReturnCorrectValue() {
        assertEquals("alto", DataManager.getInstance().getConfiguration().getUseImmersiveViewForFullscreenCondition());
    }

    /**
     * @see Configuration#getUseImmersiveViewForFullscreenCondition()
     * @verifies return off if not configured
     */
    @Test
    void getUseImmersiveViewForFullscreenCondition_shouldReturnOffIfNotConfigured() {
        Configuration config = new Configuration(new File("src/test/resources/config_viewer_no_local_access.test.xml").getAbsolutePath());
        assertEquals("off", config.getUseImmersiveViewForFullscreenCondition());
    }

    /**
     * @see Configuration#getFulltextPercentageWarningThreshold()
     * @verifies return correct value
     */
    @Test
    void getFulltextPercentageWarningThreshold_shouldReturnCorrectValue() {
        assertEquals(99, DataManager.getInstance().getConfiguration().getFulltextPercentageWarningThreshold());
    }

    /**
     * @see Configuration#getFallbackDefaultLanguage()
     * @verifies return correct value
     */
    @Test
    void getFallbackDefaultLanguage_shouldReturnCorrectValue() {
        assertEquals("de", DataManager.getInstance().getConfiguration().getFallbackDefaultLanguage());
    }

    /**
     * @see Configuration#getSearchExcelExportFields()
     * @verifies return all values
     */
    @Test
    void getSearchExcelExportFields_shouldReturnAllValues() {
        List<ExportFieldConfiguration> result = DataManager.getInstance().getConfiguration().getSearchExcelExportFields();
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals(SolrConstants.PI, result.get(0).getField());
        assertEquals(SolrConstants.LABEL, result.get(1).getField());
    }

    /**
     * @see Configuration#isSearchExcelExportEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchExcelExportEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSearchExcelExportEnabled());
    }

    /**
     * @see Configuration#getSearchCsvExportFields()
     * @verifies return all values
     */
    @Test
    void getSearchCsvExportFields_shouldReturnAllValues() {
        List<ExportFieldConfiguration> result = DataManager.getInstance().getConfiguration().getSearchCsvExportFields();
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals(SolrConstants.PI, result.get(0).getField());
        assertEquals(SolrConstants.LABEL, result.get(1).getField());
    }

    /**
     * @see Configuration#isSearchCsvExportEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchCsvExportEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSearchCsvExportEnabled());
    }

    /**
     * @see Configuration#getSearchExportFormats()
     * @verifies return all configured formats
     */
    @Test
    void getSearchExportFormats_shouldReturnAllConfiguredFormats() {
        List<ExportFormat> formats = DataManager.getInstance().getConfiguration().getSearchExportFormats();
        assertNotNull(formats);
        assertEquals(3, formats.size());
        assertEquals("excel", formats.get(0).getName());
        assertEquals("csv", formats.get(1).getName());
        assertEquals("ris", formats.get(2).getName());
    }

    /**
     * @see Configuration#getSearchExportFormats()
     * @verifies read field columns for java based formats
     */
    @Test
    void getSearchExportFormats_shouldReadFieldColumnsForJavaBasedFormats() {
        List<ExportFormat> formats = DataManager.getInstance().getConfiguration().getSearchExportFormats();
        ExportFormat excel = formats.stream().filter(f -> "excel".equals(f.getName())).findFirst().orElseThrow();
        assertFalse(excel.isXsltBased());
        assertEquals(2, excel.getFields().size());
        assertEquals(SolrConstants.PI, excel.getFields().get(0).getField());

        ExportFormat ris = formats.stream().filter(f -> "ris".equals(f.getName())).findFirst().orElseThrow();
        assertTrue(ris.isXsltBased());
        assertTrue(ris.getFields().isEmpty());
        assertEquals("solr2ris.xsl", ris.getXslt());
    }

    /**
     * @see Configuration#getSearchExportTimeout()
     * @verifies return correct value
     */
    @Test
    void getSearchExportTimeout_shouldReturnCorrectValue() {
        assertEquals(180, DataManager.getInstance().getConfiguration().getSearchExportTimeout());
    }

    /**
     * @see Configuration#isCollectionArchivesEnabled()
     * @verifies return correct value
     */
    @Test
    void isCollectionArchivesEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isCollectionArchivesEnabled());
    }

    /**
     * @see Configuration#getCollectionArchivesFolder()
     * @verifies return correct value
     */
    @Test
    void getCollectionArchivesFolder_shouldReturnCorrectValue() {
        assertEquals("archives_test", DataManager.getInstance().getConfiguration().getCollectionArchivesFolder());
    }

    /**
     * @see Configuration#isCollectionArchivesIncludeSubcollections()
     * @verifies return correct value
     */
    @Test
    void isCollectionArchivesIncludeSubcollections_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isCollectionArchivesIncludeSubcollections());
    }

    /**
     * @see Configuration#getCollectionArchiveConfig(String, String)
     * @verifies return default configuration when no override exists
     */
    @Test
    void getCollectionArchiveConfig_shouldReturnDefaultConfigurationWhenNoOverrideExists() {
        CollectionArchiveConfig config = DataManager.getInstance().getConfiguration().getCollectionArchiveConfig("DC", null);
        assertEquals(Set.of(ArchiveContentType.METADATA_SOURCE, ArchiveContentType.IMAGES), config.getEnabledTypes());

        // A collection without its own override block resolves to the pure default
        CollectionArchiveConfig unknown = DataManager.getInstance().getConfiguration().getCollectionArchiveConfig("DC", "unknown");
        assertEquals(Set.of(ArchiveContentType.METADATA_SOURCE, ArchiveContentType.IMAGES), unknown.getEnabledTypes());
    }

    /**
     * @see Configuration#getCollectionArchiveConfig(String, String)
     * @verifies merge override onto default
     */
    @Test
    void getCollectionArchiveConfig_shouldMergeOverrideOntoDefault() {
        // "bla" adds ALTO fulltexts and explicitly disables images; metadata is inherited from the default
        CollectionArchiveConfig config = DataManager.getInstance().getConfiguration().getCollectionArchiveConfig("DC", "bla");
        assertEquals(Set.of(ArchiveContentType.METADATA_SOURCE, ArchiveContentType.FULLTEXT_ALTO), config.getEnabledTypes());
        assertFalse(config.isEnabled(ArchiveContentType.IMAGES));
    }

    /**
     * @see Configuration#isDisplayAdditionalMetadataEnabled()
     * @verifies return correct value
     */
    @Test
    void isDisplayAdditionalMetadataEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplayAdditionalMetadataEnabled());
    }

    /**
     * @see Configuration#getDisplayAdditionalMetadataIgnoreFields()
     * @verifies return correct values
     */
    @Test
    void getDisplayAdditionalMetadataIgnoreFields_shouldReturnCorrectValues() {
        List<String> results = DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataIgnoreFields();
        assertNotNull(results);
        assertEquals(3, results.size());
        assertEquals(SolrConstants.ISANCHOR, results.get(0));
        assertEquals(SolrConstants.ISWORK, results.get(1));
        assertEquals(SolrConstants.PI_TOPSTRUCT, results.get(2));
    }

    /**
     * @see Configuration#getDisplayAdditionalMetadataTranslateFields()
     * @verifies return correct values
     */
    @Test
    void getDisplayAdditionalMetadataTranslateFields_shouldReturnCorrectValues() {
        List<String> results = DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataTranslateFields();
        assertNotNull(results);
        assertEquals(3, results.size());
        assertEquals(SolrConstants.DC, results.get(0));
        assertEquals(SolrConstants.DOCSTRCT, results.get(1));
        assertEquals("MD_LANGUAGE", results.get(2));
    }

    /**
     * @see Configuration#getDisplayAdditionalMetadataOnelineFields()
     * @verifies return correct values
     */
    @Test
    void getDisplayAdditionalMetadataOnelineFields_shouldReturnCorrectValues() {
        List<String> results = DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataOnelineFields();
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals("MD_ACCESSLOCATIONS", results.get(0));
    }

    /**
     * @see Configuration#getDisplayAdditionalMetadataSnippetFields()
     * @verifies return correct values
     */
    @Test
    void getDisplayAdditionalMetadataSnippetFields_shouldReturnCorrectValues() {
        List<String> results = DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataSnippetFields();
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals("MD_DESCRIPTION", results.get(0));
    }

    /**
     * @see Configuration#getDisplayAdditionalMetadataNoHighlightFields()
     * @verifies return correct values
     */
    @Test
    void getDisplayAdditionalMetadataNoHighlightFields_shouldReturnCorrectValues() {
        List<String> results = DataManager.getInstance().getConfiguration().getDisplayAdditionalMetadataNoHighlightFields();
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals("MD_REFID", results.get(0));
    }

    /**
     * @see Configuration#isDoublePageNavigationEnabled(ViewAttributes)
     * @verifies return correct value
     */
    @Test
    void isDoublePageNavigationEnabled_shouldReturnCorrectValue() throws ViewerConfigurationException {
        assertTrue(DataManager.getInstance().getConfiguration().isDoublePageNavigationEnabled(new ViewAttributes(null)));
    }

    /**
     * @see Configuration#isSequencePageNavigationEnabled(ViewAttributes)
     * @verifies return correct value
     */
    @Test
    void isSequencePageNavigationEnabled_shouldReturnCorrectValue() throws ViewerConfigurationException {
        assertFalse(DataManager.getInstance().getConfiguration().isSequencePageNavigationEnabled(new ViewAttributes(null)));
    }

    /**
     * @see Configuration#isSitelinksEnabled()
     * @verifies return correct value
     */
    @Test
    void isSitelinksEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isSitelinksEnabled());
    }

    /**
     * @see Configuration#getSitelinksFilterQuery()
     * @verifies return correct value
     */
    @Test
    void getSitelinksFilterQuery_shouldReturnCorrectValue() {
        assertEquals("ISWORK:true", DataManager.getInstance().getConfiguration().getSitelinksFilterQuery());
    }

    /**
     * @see Configuration#getSitelinksField()
     * @verifies return correct value
     */
    @Test
    void getSitelinksField_shouldReturnCorrectValue() {
        assertEquals(SolrConstants.CALENDAR_YEAR, DataManager.getInstance().getConfiguration().getSitelinksField());
    }

    /**
     * @verifies return all configured collection fields
     * @see Configuration#getConfiguredCollections()
     */
    @Test
    void getConfiguredCollections_shouldReturnAllConfiguredCollectionFields() {
        List<String> fields = DataManager.getInstance().getConfiguration().getConfiguredCollections();
        assertEquals(3, fields.size());
        assertTrue(fields.contains("DC"));
        assertTrue(fields.contains("MD_KNOWLEDGEFIELD"));
        assertTrue(fields.contains("MD_HIERARCHICALFIELD"));
    }

    /**
     * @see Configuration#isFullAccessForLocalhost()
     * @verifies return correct value
     */
    @Test
    void isFullAccessForLocalhost_shouldReturnCorrectValue() {
        assertEquals(true, DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
    }

    /**
     * @see Configuration#getDocstrctWhitelistFilterSuffix()
     * @verifies return correct value
     */
    @Test
    void getDocstrctWhitelistFilterSuffix_shouldReturnCorrectValue() {
        assertEquals("ISWORK:true OR ISANCHOR:true", DataManager.getInstance().getConfiguration().getDocstrctWhitelistFilterQuery());
    }

    /**
     * @see Configuration#getIIIFMetadataLabel(String)
     * @verifies return correct values
     */
    @Test
    void getIIIFMetadataLabel_shouldReturnCorrectValues() {
        assertEquals("", DataManager.getInstance().getConfiguration().getIIIFMetadataLabel("MD_*"));
        assertEquals("label_year", DataManager.getInstance().getConfiguration().getIIIFMetadataLabel("YEAR"));
        assertEquals("label_provenienz", DataManager.getInstance().getConfiguration().getIIIFMetadataLabel("Provenienz/MD_EVENT_DETAILS"));
        assertEquals("", DataManager.getInstance().getConfiguration().getIIIFMetadataLabel("/YEAR"));
    }

    /**
     * @see Configuration#getTwitterUserName()
     * @verifies return correct value
     */
    @Test
    void getTwitterUserName_shouldReturnCorrectValue() {
        assertEquals("@goobi", DataManager.getInstance().getConfiguration().getTwitterUserName());
    }

    /**
     * @see Configuration#getMetadataFromSubnodeConfig(HierarchicalConfiguration,boolean)
     * @verifies load replace rules correctly
     */
    @Test
    void getMetadataFromSubnodeConfig_shouldLoadReplaceRulesCorrectly() {
        List<Metadata> metadataList = DataManager.getInstance().getConfiguration().getMainMetadataForTemplate(0, Configuration.VALUE_DEFAULT);
        assertEquals(6, metadataList.size());
        Metadata mdTitle = metadataList.get(2);
        assertEquals("MD_TITLE", mdTitle.getLabel());
        assertEquals(1, mdTitle.getParams().size());
        assertEquals("foo", mdTitle.getParams().get(0).getReplaceRules().get(0).getKey());
        assertEquals("bar", mdTitle.getParams().get(0).getReplaceRules().get(0).getReplacement());
        assertEquals(MetadataReplaceRuleType.STRING, mdTitle.getParams().get(0).getReplaceRules().get(0).getType());
    }

    /**
     * @see Configuration#getDocstrctWhitelistFilterQuery()
     * @verifies return correct value
     */
    @Test
    void getDocstrctWhitelistFilterQuery_shouldReturnCorrectValue() {
        assertEquals("ISWORK:true OR ISANCHOR:true", DataManager.getInstance().getConfiguration().getDocstrctWhitelistFilterQuery());
    }

    /**
     * @see Configuration#getReCaptchaSiteKey()
     * @verifies return correct value
     */
    @Test
    void getReCaptchaSiteKey_shouldReturnCorrectValue() {
        assertEquals("6LetEyITAAAAAEAj7NTxgRXR6S_uhZrk9rn5HyB3", DataManager.getInstance().getConfiguration().getReCaptchaSiteKey());
    }

    /**
     * @see Configuration#getWorkflowRestUrl()
     * @verifies return correct value
     */
    @Test
    void getWorkflowRestUrl_shouldReturnCorrectValue() {
        assertEquals("https://example.com/goobi/api/", DataManager.getInstance().getConfiguration().getWorkflowRestUrl());
    }

    /**
     * @verifies return correct value
     * @see Configuration#getThemeRootPath()
     */
    @Test
    void getThemeRootPath_shouldReturnCorrectValue() {
        assertEquals("/opt/digiverso/goobi-viewer-theme-test/goobi-viewer-theme-mest/WebContent/resources/themes/",
                DataManager.getInstance().getConfiguration().getThemeRootPath());
    }

    /**
     * @see Configuration#isPullThemeEnabled()
     * @verifies return correct value
     */
    @Test
    void isPullThemeEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isPullThemeEnabled());
    }

    /**
     * @see Configuration#isDeveloperPageActive()
     * @verifies return correct value
     */
    @Test
    void isDeveloperPageActive_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isDeveloperPageActive());
    }

    /**
     * @see Configuration#getTocIndentation()
     * @verifies return correct value
     */
    @Test
    void getTocIndentation_shouldReturnCorrectValue() {
        assertEquals(15, DataManager.getInstance().getConfiguration().getTocIndentation());
    }

    /**
     * @see Configuration#getTranskribusUserName()
     * @verifies return correct value
     */
    @Test
    void getTranskribusUserName_shouldReturnCorrectValue() {
        assertEquals("transkribus_user", DataManager.getInstance().getConfiguration().getTranskribusUserName());
    }

    /**
     * @see Configuration#getTranskribusPassword()
     * @verifies return correct value
     */
    @Test
    void getTranskribusPassword_shouldReturnCorrectValue() {
        assertEquals("transkribus_pwd", DataManager.getInstance().getConfiguration().getTranskribusPassword());
    }

    /**
     * @see Configuration#getDfgViewerUrl()
     * @verifies return correct value
     */
    @Test
    void getDfgViewerUrl_shouldReturnCorrectValue() {
        assertEquals("dfg-viewer_value", DataManager.getInstance().getConfiguration().getDfgViewerUrl());
    }

    /**
     * @see Configuration#getDfgViewerSourcefileField()
     * @verifies return correct value
     */
    @Test
    void getDfgViewerSourcefileField_shouldReturnCorrectValue() {
        assertEquals("MD2_DFGVIEWERURL", DataManager.getInstance().getConfiguration().getDfgViewerSourcefileField());
    }

    /**
     * @see Configuration#isDisplayCrowdsourcingModuleLinks()
     * @verifies return correct value
     */
    @Test
    void isDisplayCrowdsourcingModuleLinks_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isDisplayCrowdsourcingModuleLinks());
    }

    /**
     * @see Configuration#isDisplayTitlePURL()
     * @verifies return correct value
     */
    @Test
    void isDisplayTitlePURL_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplayTitlePURL());
    }

    /**
     * @see Configuration#isSearchInItemOnlyIfFullTextAvailable()
     * @verifies return correct value
     */
    @Test
    void isSearchInItemOnlyIfFullTextAvailable_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSearchInItemOnlyIfFullTextAvailable());
    }

    /**
     * @see Configuration#isUseReCaptcha()
     * @verifies return correct value
     */
    @Test
    void isUseReCaptcha_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isUseReCaptcha());
    }

    /**
     * @see Configuration#getWebApiToken()
     * @verifies return correct value
     */
    @Test
    void getWebApiToken_shouldReturnCorrectValue() {
        assertEquals("test", DataManager.getInstance().getConfiguration().getWebApiToken());
    }

    /**
     * @see Configuration#isAddCORSHeader()
     * @verifies return correct value
     */
    @Test
    void isAddCORSHeader_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isAddCORSHeader());
    }

    /**
     * @see Configuration#isCsrfFilterEnabled()
     * @verifies return false by default
     */
    @Test
    void isCsrfFilterEnabled_shouldReturnFalseByDefault() {
        assertFalse(DataManager.getInstance().getConfiguration().isCsrfFilterEnabled());
    }

    /**
     * @see Configuration#getCsrfAdditionalAllowedOrigins()
     * @verifies return empty list when not configured
     */
    @Test
    void getCsrfAdditionalAllowedOrigins_shouldReturnEmptyListWhenNotConfigured() {
        assertTrue(DataManager.getInstance().getConfiguration().getCsrfAdditionalAllowedOrigins().isEmpty());
    }

    /**
     * @see Configuration#isWebSocketOriginValidationEnabled()
     * @verifies return false by default
     */
    @Test
    void isWebSocketOriginValidationEnabled_shouldReturnFalseByDefault() {
        assertFalse(DataManager.getInstance().getConfiguration().isWebSocketOriginValidationEnabled());
    }

    /**
     * @see Configuration#isAllowRedirectCollectionToWork()
     * @verifies return correct value
     */
    @Test
    void isAllowRedirectCollectionToWork_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isAllowRedirectCollectionToWork());
    }

    /**
     * @see Configuration#isLimitImageHeight()
     * @verifies return correct value
     */
    @Test
    void isLimitImageHeight_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isLimitImageHeight());
    }

    /**
     * @see Configuration#getLimitImageHeightLowerRatioThreshold()
     * @verifies return correct value
     */
    @Test
    void getLimitImageHeightLowerRatioThreshold_shouldReturnCorrectValue() {
        assertEquals(0.2f, DataManager.getInstance().getConfiguration().getLimitImageHeightLowerRatioThreshold());
    }

    /**
     * @see Configuration#getLimitImageHeightUpperRatioThreshold()
     * @verifies return correct value
     */
    @Test
    void getLimitImageHeightUpperRatioThreshold_shouldReturnCorrectValue() {
        assertEquals(2.0f, DataManager.getInstance().getConfiguration().getLimitImageHeightUpperRatioThreshold());
    }

    /**
     * @verifies read map box token
     * @see Configuration#getMapBoxToken
     */
    @Test
    void getMapBoxToken_shouldReadMapBoxToken() {
        assertEquals("some.token", DataManager.getInstance().getConfiguration().getMapBoxToken());
    }

    /**
     * @verifies return collection with 2 elements
     * @see Configuration#getLicenseDescriptions()
     */
    @Test
    void getLicenseDescriptions_shouldReturnCollectionWith2Elements() {
        List<LicenseDescription> licenses = DataManager.getInstance().getConfiguration().getLicenseDescriptions();
        assertEquals(2, licenses.size());
        assertEquals("CC0 1.0", licenses.get(0).getLabel());
        assertEquals("http://rightsstatements.org/vocab/InC/1.0/", licenses.get(1).getUrl());
    }

    /**
     * @verifies return collection with 4 elements
     * @see Configuration#getGeoMapMarkerFields()
     */
    @Test
    void getGeoMapMarkerFields_shouldReturnCollectionWith4Elements() {
        List<String> fields = DataManager.getInstance().getConfiguration().getGeoMapMarkerFields();
        assertEquals(4, fields.size());
        assertTrue(fields.contains("MD_GEOJSON_POINT"));
        assertTrue(fields.contains("NORM_COORDS_GEOJSON"));
        assertTrue(fields.contains("MD_COORDINATES"));
        assertTrue(fields.contains("MD_GPS_POLYGON"));
    }

    /**
     * @verifies return collection with 5 elements
     * @see Configuration#getGeoMapMarker(String)
     */
    @Test
    void getGeoMapMarker_shouldReturnCollectionWith5Elements() {
        List<GeoMapMarker> markers = DataManager.getInstance().getConfiguration().getGeoMapMarkers();
        assertEquals(5, markers.size());
        assertEquals("maps__marker_1", markers.get(0).getName());
        assertEquals("fa-circle", markers.get(0).getIcon());
        assertEquals("fa-search", markers.get(1).getIcon());
    }

    /**
     * @verifies return non null result
     * @see Configuration#getGeoMapMarker(String)
     */
    @Test
    void getGeoMapMarker_shouldReturnNonNullResult() {
        GeoMapMarker marker = DataManager.getInstance().getConfiguration().getGeoMapMarker("maps__marker_2");
        assertNotNull(marker);
        assertEquals("maps__marker_2", marker.getName());
        assertEquals("fa-search", marker.getIcon());
    }

    /**
     * @see Configuration#isDisplaySidebarBrowsingTerms()
     * @verifies return correct value
     */
    @Test
    void isDisplaySidebarBrowsingTerms_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplaySidebarBrowsingTerms());
    }

    /**
     * @see Configuration#isSidebarRssFeedWidgetEnabled()
     * @verifies return correct value
     */
    @Test
    void isSidebarRssFeedWidgetEnabled_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isSidebarRssFeedWidgetEnabled());
    }

    /**
     * @see Configuration#isDisplayWidgetDownloadsDownloadOptions()
     * @verifies return correct value
     */
    @Test
    void isDisplayWidgetDownloadsDownloadOptions_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplayWidgetDownloadsDownloadOptions());
    }

    /**
     * @see Configuration#isDisplaySidebarWidgetCitationCitationRecommendation()
     * @verifies return correct value
     */
    @Test
    void isDisplaySidebarWidgetCitationCitationRecommendation_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplaySidebarWidgetCitationCitationRecommendation());
    }

    /**
     * @see Configuration#isDisplaySidebarWidgetCitationCitationLinks()
     * @verifies return correct value
     */
    @Test
    void isDisplaySidebarWidgetCitationCitationLinks_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isDisplaySidebarWidgetCitationCitationLinks());
    }

    /**
     * @verifies return all configured values
     * @see Configuration#getSidebarWidgetCitationCitationRecommendationStyles()
     */
    @Test
    void getSidebarWidgetCitationCitationRecommendationStyles_shouldReturnAllConfiguredValues() {
        List<String> result = DataManager.getInstance().getConfiguration().getSidebarWidgetCitationCitationRecommendationStyles();
        assertEquals(3, result.size());
    }

    /**
     * @verifies return correct configuration
     * @see Configuration#getSidebarWidgetCitationCitationRecommendationSource()
     */
    @Test
    void getSidebarWidgetCitationCitationRecommendationSource_shouldReturnCorrectConfiguration() {
        Metadata result = DataManager.getInstance().getConfiguration().getSidebarWidgetCitationCitationRecommendationSource();
        assertNotNull(result);
        assertEquals("MD_LICENSETEXT", result.getLabel());
    }

    /**
     * @see Configuration#getSidebarWidgetCitationCitationRecommendationDocstructMapping()
     * @verifies return all configured values
     */
    @Test
    void getSidebarWidgetCitationCitationRecommendationDocstructMapping_shouldReturnAllConfiguredValues() {
        Map<String, String> result = DataManager.getInstance().getConfiguration().getSidebarWidgetCitationCitationRecommendationDocstructMapping();
        assertEquals(2, result.size());
        assertEquals("book", result.get("other_monograph"));
        assertEquals("manuscript", result.get("other_manuscript"));
    }

    /**
     * @see Configuration#getSidebarWidgetCitationCitationLinks()
     * @verifies return all configured values
     */
    @Test
    void getSidebarWidgetCitationCitationLinks_shouldReturnAllConfiguredValues() {
        List<CitationLink> result = DataManager.getInstance().getConfiguration().getSidebarWidgetCitationCitationLinks();
        assertEquals(4, result.size());
        {
            CitationLink link = result.get(0);
            assertEquals(CitationLinkType.URL, link.getType());
            assertEquals(CitationLinkLevel.RECORD, link.getLevel());
            assertEquals("LABEL_URN", link.getLabel());
            assertEquals("URN", link.getField());
            assertEquals("https://nbn-resolving.org/{value}/", link.getPattern());
            assertTrue(link.isTopstructValueFallback());
        }
        {
            CitationLink link = result.get(1);
            assertEquals(CitationLinkType.INTERNAL, link.getType());
            assertEquals(CitationLinkLevel.DOCSTRUCT, link.getLevel());
        }
        {
            CitationLink link = result.get(2);
            assertEquals(CitationLinkLevel.IMAGE, link.getLevel());
        }
    }

    /**
     * @see Configuration#getSidebarWidgetDownloadsPageDownloadOptions()
     * @verifies return all configured elements
     */
    @Test
    void getSidebarWidgetDownloadsPageDownloadOptions_shouldReturnAllConfiguredElements() {
        List<DownloadOption> result = DataManager.getInstance().getConfiguration().getSidebarWidgetDownloadsPageDownloadOptions();
        assertEquals(5, result.size());
        DownloadOption option = result.get(4);
        assertEquals("label__download_option_large_4096", option.getLabel());
        assertEquals("jpg", option.getFormat());
        assertEquals("4096" + DownloadOption.TIMES_SYMBOL + "4096", option.getBoxSizeLabel());
    }

    /**
     * @see Configuration#getPageSelectDropdownDisplayMinPages()
     * @verifies return correct value
     */
    @Test
    void getPageSelectDropdownDisplayMinPages_shouldReturnCorrectValue() {
        assertEquals(1, DataManager.getInstance().getConfiguration().getPageSelectDropdownDisplayMinPages());
    }

    /**
     * @verifies return collection with 3 elements
     * @see Configuration#getConfiguredCollectionFields()
     */
    @Test
    void getConfiguredCollectionFields_shouldReturnCollectionWith3Elements() {
        List<String> fields = DataManager.getInstance().getConfiguration().getConfiguredCollectionFields();
        assertEquals(3, fields.size());
        assertTrue(fields.contains("DC"));
        assertTrue(fields.contains("MD_KNOWLEDGEFIELD"));
        assertTrue(fields.contains("MD_HIERARCHICALFIELD"));
    }

    /**
     * @see Configuration#isDocstructNavigationEnabled()
     * @verifies return correct value
     */
    @Test
    void isDocstructNavigationEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isDocstructNavigationEnabled());
    }

    /**
     * @see Configuration#getDocstructNavigationTypes()
     * @verifies return all configured values
     */
    @Test
    void getDocstructNavigationTypes_shouldReturnAllConfiguredValues() {
        {
            List<String> result = DataManager.getInstance().getConfiguration().getDocstructNavigationTypes(Configuration.VALUE_DEFAULT, true);
            assertEquals(2, result.size());
            assertEquals("prologue", result.get(0));
            assertEquals("chapter", result.get(1));
        }
        {
            List<String> result = DataManager.getInstance().getConfiguration().getDocstructNavigationTypes("notfound", true);
            assertEquals(2, result.size());
            assertEquals("prologue", result.get(0));
            assertEquals("chapter", result.get(1));
        }
    }

    /**
     * @see Configuration#getTranslationGroups()
     * @verifies return translation groups with type, name, description, items, and regex flags from config
     */
    @Test
    void getTranslationGroups_shouldReturnTranslationGroupsWithTypeNameDescriptionItemsAndRegexFlagsFromConfig() {
        List<TranslationGroup> result = DataManager.getInstance().getConfiguration().getTranslationGroups();
        assertNotNull(result);
        assertEquals(3, result.size());
        {
            TranslationGroup group = result.get(0);
            assertEquals(TranslationGroupType.SOLR_FIELD_NAMES, group.getType());
            assertEquals("label__translation_group_1", group.getName());
            assertEquals("desc__translation_group_1", group.getDescription());
            assertEquals(5, group.getItems().size());

            TranslationGroupItem item = group.getItems().get(4);
            assertEquals("MD_.*", item.getKey());
            assertTrue(item.isRegex());
        }
        {
            TranslationGroup group = result.get(1);
            assertEquals(TranslationGroupType.SOLR_FIELD_VALUES, group.getType());
            assertEquals("label__translation_group_2", group.getName());
            assertEquals("desc__translation_group_2", group.getDescription());
            assertEquals(2, group.getItems().size());
        }
    }

    /**
     * @see Configuration#isPageBrowseEnabled()
     * @verifies return correct value
     */
    @Test
    void isPageBrowseEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isPageBrowseEnabled());
    }

    /**
     * @see Configuration#getMetadataFromSubnodeConfig(HierarchicalConfiguration,boolean,int)
     * @verifies load metadata config attributes correctly
     */
    @Test
    void getMetadataFromSubnodeConfig_shouldLoadMetadataConfigAttributesCorrectly() {
        HierarchicalConfiguration<ImmutableNode> metadataConfig =
                DataManager.getInstance().getConfiguration().getLocalConfigurationAt("metadata.metadataView(0).template(0).metadata(4)");
        assertNotNull(metadataConfig);
        Metadata md = Configuration.getMetadataFromSubnodeConfig(metadataConfig, false, 0);
        assertNotNull(md);
        assertEquals("MD_CATALOGIDSOURCE", md.getLabel());
        assertEquals("LINK_CATALOGIDSOURCE", md.getMasterValue());
        assertEquals("; ", md.getSeparator());
        assertTrue(md.isTopstructOnly());
    }

    /**
     * @see Configuration#getMetadataFromSubnodeConfig(HierarchicalConfiguration,boolean,int)
     * @verifies load icon attributes correctly
     */
    @Test
    void getMetadataFromSubnodeConfig_shouldLoadIconAttributesCorrectly() {
        List<HierarchicalConfiguration<ImmutableNode>> metadataConfig =
                DataManager.getInstance().getConfiguration().getLocalConfigurationsAt("metadata.metadataView(0).template(0).metadata(4)");
        assertFalse(metadataConfig.isEmpty());
        Metadata md = Configuration.getMetadataFromSubnodeConfig(metadataConfig.get(0), false, 0);
        // React-style name
        assertTrue(md.isHasIcon());
        assertEquals("info-circle", md.getIcon());
        assertTrue(md.isIconFilled());

        // File name style with iconFilled on a nested metadata element
        metadataConfig = DataManager.getInstance().getConfiguration().getLocalConfigurationsAt("metadata.metadataView(1).template(0).metadata(1)");
        assertFalse(metadataConfig.isEmpty());
        Metadata childMd = Configuration.getMetadataFromSubnodeConfig(metadataConfig.get(0), false, 0).getChildMetadata().get(0);
        assertEquals("user", childMd.getIcon());
        assertTrue(childMd.isIconFilled());

        // No icon configured
        metadataConfig = DataManager.getInstance().getConfiguration().getLocalConfigurationsAt("metadata.metadataView(1).template(0).metadata(1)");
        Metadata parentMd = Configuration.getMetadataFromSubnodeConfig(metadataConfig.get(0), false, 0);
        assertFalse(parentMd.isHasIcon());
        assertFalse(parentMd.isIconFilled());
    }

    /**
     * @see Configuration#getMetadataFromSubnodeConfig(HierarchicalConfiguration,boolean)
     * @verifies load parameters correctly
     */
    @Test
    void getMetadataFromSubnodeConfig_shouldLoadParametersCorrectly() {
        HierarchicalConfiguration<ImmutableNode> metadataConfig =
                DataManager.getInstance().getConfiguration().getLocalConfigurationAt("metadata.metadataView(1).template(0).metadata(1)");
        assertNotNull(metadataConfig);
        Metadata md = Configuration.getMetadataFromSubnodeConfig(metadataConfig, false, 0);
        assertNotNull(md);
        assertEquals(5, md.getParams().size());
        assertEquals("EVENTTYPE", md.getParams().get(0).getKey());
        assertEquals(MetadataParameterType.FIELD, md.getParams().get(0).getType());
        assertEquals("EVENTTYPE", md.getLabelField());
    }

    /**
     * @see Configuration#getMetadataFromSubnodeConfig(HierarchicalConfiguration,boolean)
     * @verifies load child metadata configurations recursively
     */
    @Test
    void getMetadataFromSubnodeConfig_shouldLoadChildMetadataConfigurationsRecursively() {
        List<HierarchicalConfiguration<ImmutableNode>> metadataConfig =
                DataManager.getInstance().getConfiguration().getLocalConfigurationsAt("metadata.metadataView(1).template(0).metadata(1)");
        assertNotNull(metadataConfig);
        assertFalse(metadataConfig.isEmpty());
        Metadata md = Configuration.getMetadataFromSubnodeConfig(metadataConfig.get(0), false, 0);
        assertNotNull(md);
        assertEquals(0, md.getIndentation());
        assertEquals(1, md.getChildMetadata().size());
        Metadata childMd = md.getChildMetadata().get(0);
        assertEquals(1, childMd.getIndentation());
        assertEquals(md, childMd.getParentMetadata());
        assertEquals("MD_ARTIST", childMd.getLabel());
        assertEquals("SORT_NAME", childMd.getSortField());
        assertTrue(childMd.isGroup());
        assertFalse(childMd.isSingleString());
        assertEquals(7, childMd.getParams().size());
    }

    /**
     * @see Configuration#isVisibleIIIFRenderingAlto()
     * @verifies return correct value
     */
    @Test
    void isVisibleIIIFRenderingAlto_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingAlto());
    }

    /**
     * @see Configuration#isVisibleIIIFRenderingPDF()
     * @verifies return correct value
     */
    @Test
    void isVisibleIIIFRenderingPDF_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPDF());
    }

    /**
     * @see Configuration#isVisibleIIIFRenderingPlaintext()
     * @verifies return correct value
     */
    @Test
    void isVisibleIIIFRenderingPlaintext_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingPlaintext());
    }

    /**
     * @see Configuration#isVisibleIIIFRenderingViewer()
     * @verifies return correct value
     */
    @Test
    void isVisibleIIIFRenderingViewer_shouldReturnCorrectValue() {
        assertFalse(DataManager.getInstance().getConfiguration().isVisibleIIIFRenderingViewer());
    }

    /**
     * @see Configuration#isRememberImageRotation()
     * @verifies return correct value
     */
    @Test
    void isRememberImageRotation_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isRememberImageRotation());
    }

    /**
     * @see Configuration#isRememberImageZoom()
     * @verifies return correct value
     */
    @Test
    void isRememberImageZoom_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isRememberImageZoom());
    }

    /**
     * @see Configuration#isContentUploadEnabled()
     * @verifies return correct value
     */
    @Test
    void isContentUploadEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isContentUploadEnabled());
    }

    /**
     * @see Configuration#getContentUploadToken()
     * @verifies return correct value
     */
    @Test
    void getContentUploadToken_shouldReturnCorrectValue() {
        assertEquals("12345-GOOBI-WORKFLOW-REST-TOKEN-67890", DataManager.getInstance().getConfiguration().getContentUploadToken());
    }

    /**
     * @see Configuration#getContentUploadDocstruct()
     * @verifies return correct value
     */
    @Test
    void getContentUploadDocstruct_shouldReturnCorrectValue() {
        assertEquals("manuscript", DataManager.getInstance().getConfiguration().getContentUploadDocstruct());
    }

    /**
     * @see Configuration#getContentUploadTemplateName()
     * @verifies return correct value
     */
    @Test
    void getContentUploadTemplateName_shouldReturnCorrectValue() {
        assertEquals("Sample_workflow", DataManager.getInstance().getConfiguration().getContentUploadTemplateName());
    }

    /**
     * @see Configuration#getContentUploadRejectionPropertyName()
     * @verifies return correct value
     */
    @Test
    void getContentUploadRejectionPropertyName_shouldReturnCorrectValue() {
        assertEquals("uploadRejected", DataManager.getInstance().getConfiguration().getContentUploadRejectionPropertyName());
    }

    /**
     * @see Configuration#getContentUploadRejectionReasonPropertyName()
     * @verifies return correct value
     */
    @Test
    void getContentUploadRejectionReasonPropertyName_shouldReturnCorrectValue() {
        assertEquals("uploadRejectedInformation", DataManager.getInstance().getConfiguration().getContentUploadRejectionReasonPropertyName());
    }

    /**
     * @see Configuration#isUseFacetsAsExpandQuery()
     * @verifies return correct value
     */
    @Test
    void isUseFacetsAsExpandQuery_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isUseFacetsAsExpandQuery());
    }

    /**
     * @see Configuration#getAllowedFacetsForExpandQuery()
     * @verifies return all configured elements
     */
    @Test
    void getAllowedFacetsForExpandQuery_shouldReturnAllConfiguredElements() {
        List<String> result = DataManager.getInstance().getConfiguration().getAllowedFacetsForExpandQuery();
        assertEquals(2, result.size());
        assertEquals("(FACET_DC:\"foo\" OR FACET_DC:foo.*)", result.get(0));
        assertEquals("(FACET_DC:\"bar\" OR FACET_DC:bar.*)", result.get(1));
    }

    /**
     * @see Configuration#isSearchResultGroupsEnabled()
     * @verifies return correct value
     */
    @Test
    void isSearchResultGroupsEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isSearchResultGroupsEnabled());
    }

    /**
     * @see Configuration#getSearchResultGroups()
     * @verifies return all configured elements
     */
    @Test
    void getSearchResultGroups_shouldReturnAllConfiguredElements() {
        List<SearchResultGroup> groups = DataManager.getInstance().getConfiguration().getSearchResultGroups();
        assertEquals(3, groups.size());

        assertEquals("lido_objects", groups.get(0).getName());
        assertEquals("SOURCEDOCFORMAT:LIDO", groups.get(0).getQuery());
    }

    /**
     * @see Configuration#getCopyrightIndicatorStyle()
     * @verifies return correct value
     */
    @Test
    void getCopyrightIndicatorStyle_shouldReturnCorrectValue() {
        assertEquals("trafficlight", DataManager.getInstance().getConfiguration().getCopyrightIndicatorStyle());
    }

    /**
     * @see Configuration#getCopyrightIndicatorStatusField()
     * @verifies return correct value
     */
    @Test
    void getCopyrightIndicatorStatusField_shouldReturnCorrectValue() {
        assertEquals("MD_ACCESSCONDITION", DataManager.getInstance().getConfiguration().getCopyrightIndicatorStatusField());
    }

    /**
     * @see Configuration#getCopyrightIndicatorStatusForValue(String)
     * @verifies return correct value
     */
    @Test
    void getCopyrightIndicatorStatusForValue_shouldReturnCorrectValue() {
        CopyrightIndicatorStatus status = DataManager.getInstance().getConfiguration().getCopyrightIndicatorStatusForValue("Freier Zugang");
        assertNotNull(status);
        assertEquals(CopyrightIndicatorStatus.Status.OPEN, status.getStatus());
        assertEquals("COPYRIGHT_STATUS_OPEN", status.getDescription());

        status = DataManager.getInstance().getConfiguration().getCopyrightIndicatorStatusForValue("Eingeschränker Zugang");
        assertNotNull(status);
        assertEquals(CopyrightIndicatorStatus.Status.PARTIAL, status.getStatus());
        assertEquals("COPYRIGHT_STATUS_PARTIAL", status.getDescription());

        status = DataManager.getInstance().getConfiguration().getCopyrightIndicatorStatusForValue("Gesperrter Zugang");
        assertNotNull(status);
        assertEquals(CopyrightIndicatorStatus.Status.LOCKED, status.getStatus());
        assertEquals("COPYRIGHT_STATUS_LOCKED", status.getDescription());

    }

    /**
     * @see Configuration#getCopyrightIndicatorLicenseField()
     * @verifies return correct value
     */
    @Test
    void getCopyrightIndicatorLicenseField_shouldReturnCorrectValue() {
        assertEquals("MD_ACCESSCONDITIONCOPYRIGHT", DataManager.getInstance().getConfiguration().getCopyrightIndicatorLicenseField());
    }

    /**
     * @see Configuration#getCopyrightIndicatorLicenseForValue(String)
     * @verifies return correct value
     */
    @Test
    void getCopyrightIndicatorLicenseForValue_shouldReturnCorrectValue() {
        CopyrightIndicatorLicense result = DataManager.getInstance().getConfiguration().getCopyrightIndicatorLicenseForValue("VGWORT");
        assertNotNull(result);
        assertEquals("COPYRIGHT_DESCRIPTION_VGWORT", result.getDescription());
        assertEquals(1, result.getIcons().size());
        assertEquals("paragraph50.svg", result.getIcons().get(0));
    }

    /**
     * @see Configuration#getCopyrightIndicatorLicenseForValue(String)
     * @verifies return empty icon list when no icons configured
     */
    @Test
    void getCopyrightIndicatorLicenseForValue_shouldReturnEmptyIconListWhenNoIconsConfigured() {
        // Apache Commons Configuration returns [""] when a <value> element has no <icon> children;
        // the method must filter these out so the caller never sees empty strings in the list.
        CopyrightIndicatorLicense result = DataManager.getInstance().getConfiguration().getCopyrightIndicatorLicenseForValue("NO_ICONS");
        assertNotNull(result);
        assertEquals("COPYRIGHT_DESCRIPTION_NO_ICONS", result.getDescription());
        assertTrue(result.getIcons().isEmpty(), "Icons list must be empty when no <icon> elements are configured");
    }

    /**
     * @see Configuration#isProxyEnabled()
     * @verifies return correct value
     */
    @Test
    void isProxyEnabled_shouldReturnCorrectValue() {
        assertTrue(DataManager.getInstance().getConfiguration().isProxyEnabled());
    }

    /**
     * @see Configuration#getProxyUrl()
     * @verifies return correct value
     */
    @Test
    void getProxyUrl_shouldReturnCorrectValue() {
        assertEquals("my.proxy", DataManager.getInstance().getConfiguration().getProxyUrl());
    }

    /**
     * @see Configuration#getProxyPort()
     * @verifies return correct value
     */
    @Test
    void getProxyPort_shouldReturnCorrectValue() {
        assertEquals(9999, DataManager.getInstance().getConfiguration().getProxyPort());
    }

    /**
     * @throws MalformedURLException
     * @throws URISyntaxException
     * @see Configuration#isHostProxyWhitelisted(String)
     * @verifies return true if host whitelisted
     */
    @Test
    void isHostProxyWhitelisted_shouldReturnTrueIfHostWhitelisted() throws MalformedURLException, URISyntaxException {
        assertTrue(DataManager.getInstance().getConfiguration().isHostProxyWhitelisted("http://localhost:1234"));
    }

    /**
     * @verifies return configured values
     * @see Configuration#getAuthorityDataAllowedHosts()
     */
    @Test
    void getAuthorityDataAllowedHosts_shouldReturnConfiguredValues() {
        List<String> hosts = DataManager.getInstance().getConfiguration().getAuthorityDataAllowedHosts();
        assertEquals(2, hosts.size());
        assertTrue(hosts.contains("d-nb.info"));
        assertTrue(hosts.contains("normdata.example.org"));
    }

    /**
     * @verifies return configured values
     * @see Configuration#getHttpHeaderLoginRedirectWhitelist()
     */
    @Test
    void getHttpHeaderLoginRedirectWhitelist_shouldReturnConfiguredValues() {
        List<String> whitelist = DataManager.getInstance().getConfiguration().getHttpHeaderLoginRedirectWhitelist();
        assertEquals(2, whitelist.size());
        assertTrue(whitelist.contains("trusted.example.org"));
        assertTrue(whitelist.contains("sso.example.com"));
    }

    /**
     * @verifies return collection with 3 elements
     * @see Configuration#getGeomapFeatureTitleOptions()
     */
    @Test
    void getGeomapFeatureTitleOptions_shouldReturnCollectionWith3Elements() {
        List<SelectItem> items = DataManager.getInstance().getConfiguration().getGeomapFeatureTitleOptions();
        assertEquals(3, items.size());

        assertEquals("cms__geomaps__popup_content__option__none", items.get(0).getLabel());
        assertEquals("", items.get(0).getValue());

        assertEquals("cms__geomaps__popup_content__option__place", items.get(1).getLabel());
        assertEquals("NORM_NAME", items.get(1).getValue());

        assertEquals("cms__geomaps__popup_content__option__metadata", items.get(2).getLabel());
        assertEquals("MD_VALUE", items.get(2).getValue());

    }

    /**
     * @verifies return collection with 5 elements
     * @see Configuration#getGeomapFilters
     */
    @Test
    void getGeomapFilters_shouldReturnCollectionWith5Elements() {
        List<GeomapItemFilter> filters = DataManager.getInstance().getConfiguration().getGeomapFilters();
        assertEquals(5, filters.size());
        assertEquals("Filter_D", filters.get(0).getLabel());
        assertEquals("D", filters.get(0).getFilters().get(0).getValue());

        assertEquals("Filter_BC", filters.get(2).getLabel());
        assertEquals(2, filters.get(2).getFilters().size());
        assertEquals("B", filters.get(2).getFilters().get(0).getValue());
        assertEquals("C", filters.get(2).getFilters().get(1).getValue());

    }

    /**
     * @verifies get date format
     * @see Configuration#getStringFormat
     */
    @Test
    void getStringFormat_shouldGetDateFormat() {
        assertEquals("dd/MM/yyyy", DataManager.getInstance().getConfiguration().getStringFormat("date", Locale.ENGLISH).orElse("Not configured"));
    }

    /**
     * @see Configuration#getArchivesLazyLoadingThreshold()
     * @verifies return correct value
     */
    @Test
    void getArchivesLazyLoadingThreshold_shouldReturnCorrectValue() {
        assertEquals(100, DataManager.getInstance().getConfiguration().getArchivesLazyLoadingThreshold());
    }

    /**
     * @see Configuration#getCardCatalogRegisterThreshold()
     * @verifies return correct value
     */
    @Test
    void getCardCatalogRegisterThreshold_shouldReturnCorrectValue() {
        assertEquals(2000, DataManager.getInstance().getConfiguration().getCardCatalogRegisterThreshold());
    }

    /**
     * @see Configuration#getCardCatalogZoomFactor()
     * @verifies return correct value
     */
    @Test
    void getCardCatalogZoomFactor_shouldReturnCorrectValue() {
        assertEquals(4, DataManager.getInstance().getConfiguration().getCardCatalogZoomFactor());
    }

    /**
     * @see Configuration#getCardCatalogListPageSize()
     * @verifies return correct value
     */
    @Test
    void getCardCatalogListPageSize_shouldReturnCorrectValue() {
        assertEquals(10, DataManager.getInstance().getConfiguration().getCardCatalogListPageSize());
    }

    /**
     * @see Configuration#getCardCatalogFullViewThreshold()
     * @verifies return correct value
     */
    @Test
    void getCardCatalogFullViewThreshold_shouldReturnCorrectValue() {
        assertEquals(12, DataManager.getInstance().getConfiguration().getCardCatalogFullViewThreshold());
    }

    /**
     * @see Configuration#getCardCatalogRegisterChunkSize()
     * @verifies return correct value
     */
    @Test
    void getCardCatalogRegisterChunkSize_shouldReturnCorrectValue() {
        assertEquals(50, DataManager.getInstance().getConfiguration().getCardCatalogRegisterChunkSize());
    }

    /**
     * @verifies return collection with 3 elements
     * @see Configuration#getCollectionSortOrders(String)
     */
    @Test
    void getCollectionSortOrders_shouldReturnCollectionWith3Elements() {
        Map<String, String> sortOrders = DataManager.getInstance().getConfiguration().getCollectionSortOrders("DC");
        assertEquals(3, sortOrders.size());
        assertEquals("alphanumerical_desc",
                sortOrders.entrySet().stream().filter(e -> "zeitschriften".matches(e.getKey())).map(Entry::getValue).findAny().orElse(""));
        assertEquals("alphanumerical_asc",
                sortOrders.entrySet().stream().filter(e -> "zeitungen.gt".matches(e.getKey())).map(Entry::getValue).findAny().orElse(""));
        assertEquals("numerical_desc",
                sortOrders.entrySet().stream().filter(e -> "jahrbuecher".matches(e.getKey())).map(Entry::getValue).findAny().orElse(""));
        assertEquals("",
                sortOrders.entrySet().stream().filter(e -> "jahrbuecher.andere".matches(e.getKey())).map(Entry::getValue).findAny().orElse(""));

    }

    /**
     * @verifies return collection with 2 elements
     * @see Configuration#getExternalResourceUrlTemplates
     */
    @Test
    void getExternalResourceUrlTemplates_shouldReturnCollectionWith2Elements() {
        List<String> templates = DataManager.getInstance().getConfiguration().getExternalResourceUrlTemplates();
        assertEquals(2, templates.size());
        assertEquals("https://devel.dnb.de/npregional-bereitstellung/objekte?iln=63&idn={MD_FILEURL}", templates.get(1));
        assertEquals("http://d-nb.info/{MD_DOWNLOAD_IDENTIFIER}/34", templates.get(0));
    }

    /**
     * @verifies get external resource url header
     * @see Configuration#getDownloadHeader
     */
    @Test
    void getDownloadHeader_shouldGetExternalResourceUrlHeader() {
        Map<String, String> url1Header = DataManager.getInstance()
                .getConfiguration()
                .getDownloadHeader("https://devel.dnb.de/npregional-bereitstellung/objekte?iln=63&idn={MD_FILEURL}");
        assertEquals(0, url1Header.size());

        Map<String, String> url0Header = DataManager.getInstance()
                .getConfiguration()
                .getDownloadHeader("http://d-nb.info/{MD_DOWNLOAD_IDENTIFIER}/34");
        assertEquals(3, url0Header.size());
        assertEquals("testinsitution", url0Header.get("accountId"));
        assertEquals("Wobblewock", url0Header.get("x-api-key"));
        assertEquals("Bearer $SYS(DNB_DOWNLOAD_KEY)", url0Header.get("Authorization"));
    }

    /**
     * @verifies return non null result
     * @see Configuration#getMainMetadataListItemsForTemplate(int, String)
     */
    @Test
    void getMainMetadataListItemsForTemplate_shouldReturnNonNullResult() {
        List<MetadataListElement> items = DataManager.getInstance().getConfiguration().getMainMetadataListItemsForTemplate(0, "_DEFAULT");
        List<Metadata> metadata = DataManager.getInstance().getConfiguration().getMainMetadataForTemplate(0, "_DEFAULT");

        assertEquals(items.size() - 1, metadata.size());

        List<Metadata> metadataFromItems = items.stream().filter(item -> item instanceof Metadata).map(item -> (Metadata) item).toList();

        assertTrue(CollectionUtils.isEqualCollection(metadata, metadataFromItems));

        MetadataListSeparator fold =
                items.stream().filter(item -> item instanceof MetadataListSeparator).map(item -> (MetadataListSeparator) item).findAny().orElse(null);

        assertNotNull(fold);
        assertEquals(4, items.indexOf(fold));

    }

    /**
     * @see Configuration#getConfigLocalPath()
     * @verifies broken config
     */
    @Test
    void getConfigLocalPath_shouldBrokenConfig() throws Exception {
        // Verify that getConfigLocalPath handles a broken/missing config gracefully by returning a fallback path
        DataManager.getInstance()
                .injectConfiguration(new Configuration(new File("src/test/resources/localConfig/config_viewer_broken.test.xml").getAbsolutePath()));
        String result = DataManager.getInstance().getConfiguration().getConfigLocalPath();
        assertNotNull(result);
        assertTrue(result.endsWith("/"));
    }

    /**
     * @see Configuration#getMetadataListItemsForTemplate(String, String, boolean, boolean)
     * @verifies return empty list if no metadata lists configured
     */
    @Test
    void getMetadataListItemsForTemplate_shouldReturnEmptyListIfNoMetadataListsConfigured() throws Exception {
        // Use a config with no metadata.metadataList elements at all
        DataManager.getInstance()
                .injectConfiguration(
                        new Configuration(new File("src/test/resources/config_viewer_no_metadata_list.test.xml").getAbsolutePath()));
        List<MetadataListElement> result =
                DataManager.getInstance().getConfiguration().getMetadataListItemsForTemplate("searchHit", "_DEFAULT", true, false);
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    /**
     * @see Configuration#getMetadataListItemsForTemplate(String, String, boolean, boolean)
     * @verifies return empty list if metadataList contains no templates
     */
    @Test
    void getMetadataListItemsForTemplate_shouldReturnEmptyListIfMetadataListContainsNoTemplates() throws Exception {
        // Use a config with a metadataList element that has no template children
        DataManager.getInstance()
                .injectConfiguration(
                        new Configuration(new File("src/test/resources/config_viewer_no_templates.test.xml").getAbsolutePath()));
        List<MetadataListElement> result =
                DataManager.getInstance().getConfiguration().getMetadataListItemsForTemplate("emptyType", "_DEFAULT", true, false);
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    /**
     * @see Configuration#getCollectionDisplayDepthForSearch(String)
     * @verifies return 1 if no collection config was found
     */
    @Test
    void getCollectionDisplayDepthForSearch_shouldReturn1IfNoCollectionConfigWasFound() throws Exception {
        // When no collection config exists for a field, the method returns -1 as the default
        assertEquals(-1, DataManager.getInstance().getConfiguration().getCollectionDisplayDepthForSearch("MD_NONEXISTENTFIELD"));
    }

    /**
     * @see Configuration#getPropertyForFacetField(String, String, String)
     * @verifies cache resolved value across repeated calls
     */
    @Test
    void getPropertyForFacetField_shouldCacheResolvedValueAcrossRepeatedCalls() throws Exception {
        // AbstractTest#setUp rebuilds the Configuration before each test, so the cache starts empty
        Configuration config = DataManager.getInstance().getConfiguration();
        assertEquals(0, config.getFacetFieldPropertyCacheSize());

        // First call resolves the XML lookup and stores the result
        assertEquals("numerical", config.getSortOrder("YEAR"));
        assertEquals(1, config.getFacetFieldPropertyCacheSize());

        // Second call must return the same value without growing the cache (pure hit)
        assertEquals("numerical", config.getSortOrder("YEAR"));
        assertEquals(1, config.getFacetFieldPropertyCacheSize());

        // A different (field, property) pair creates an independent cache entry
        assertEquals("alphabetical", config.getSortOrder("MD_CREATOR"));
        assertEquals(2, config.getFacetFieldPropertyCacheSize());
    }

    /**
     * @see Configuration#getPropertyForFacetField(String, String, String)
     * @verifies return default value for blank facet field without populating cache
     */
    @Test
    void getPropertyForFacetField_shouldReturnDefaultValueForBlankFacetFieldWithoutPopulatingCache() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        assertEquals(0, config.getFacetFieldPropertyCacheSize());

        // Blank field is filtered before the cache is touched — verifies short-circuit path
        assertEquals("fallback", config.getPropertyForFacetField("", "[@sortOrder]", "fallback"));
        assertEquals("fallback", config.getPropertyForFacetField(null, "[@sortOrder]", "fallback"));
        assertEquals(0, config.getFacetFieldPropertyCacheSize());
    }

    /**
     * @see Configuration#overrideValue(String, Object)
     * @verifies invalidate facet field property cache for facet paths
     */
    @Test
    void overrideValue_shouldInvalidateFacetFieldPropertyCacheForFacetPaths() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        // Populate the cache with at least one entry
        assertEquals("numerical", config.getSortOrder("YEAR"));
        assertTrue(config.getFacetFieldPropertyCacheSize() > 0);

        // Any override under the search.facets.* path must clear the cache so the next lookup
        // re-reads the XML (regardless of whether the override actually changed a value — the
        // contract is "might be stale, drop it"). The exact XPath below is irrelevant; we are
        // testing the invalidation hook, not the XML mutation.
        config.overrideValue("search.facets.field(1)[@sortOrder]", "alphabetical");
        assertEquals(0, config.getFacetFieldPropertyCacheSize());
    }

    /**
     * @see Configuration#overrideValue(String, Object)
     * @verifies not invalidate facet field property cache for non facet paths
     */
    @Test
    void overrideValue_shouldNotInvalidateFacetFieldPropertyCacheForNonFacetPaths() throws Exception {
        Configuration config = DataManager.getInstance().getConfiguration();
        // Populate the cache with at least one entry
        assertEquals("numerical", config.getSortOrder("YEAR"));
        int populated = config.getFacetFieldPropertyCacheSize();
        assertTrue(populated > 0);

        // Overrides on unrelated config paths must leave the facet cache untouched. Keeps the
        // invalidation tightly scoped so unrelated test setup does not pay the cache-rebuild cost.
        config.overrideValue("viewer.theme.rootPath", "/foo");
        assertEquals(populated, config.getFacetFieldPropertyCacheSize());
    }

    /**
     * @see Configuration#getTokenExpirationDays()
     * @verifies return default value of 7 when not configured
     */
    @Test
    void getTokenExpirationDays_shouldReturnDefaultValueOf7WhenNotConfigured() {
        assertEquals(7, DataManager.getInstance().getConfiguration().getTokenExpirationDays());
    }

    @Test
    void testInstalledContentServerConfig() {
        assertEquals(true, ContentServerConfiguration.getInstance().forceConvertToRGB(null));
        assertEquals(false, ContentServerConfiguration.getInstance().scaleWithScalr(null));
        assertEquals(false, ContentServerConfiguration.getInstance().scaleWithScalr(new ImageType(ImageFileFormat.TIFF)));
        assertEquals(true, ContentServerConfiguration.getInstance().scaleWithScalr(new ImageType(ImageFileFormat.JP2)));
    }
}
