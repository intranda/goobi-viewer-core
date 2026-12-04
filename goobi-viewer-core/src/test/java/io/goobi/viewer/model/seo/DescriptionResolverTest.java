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
package io.goobi.viewer.model.seo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.pages.content.CMSComponent;
import io.goobi.viewer.model.cms.pages.content.CMSContentItem;
import io.goobi.viewer.model.cms.pages.content.types.CMSMediumTextContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSShortTextContent;
import io.goobi.viewer.model.translations.TranslatedText;
import io.goobi.viewer.model.viewer.StructElement;

class DescriptionResolverTest {

    private static final String LONG_TEXT = "This is a sufficiently long descriptive text for a page.";

    private static DescriptionResolver resolver(Optional<String> site) {
        MetadataRoleResolver roles = new MetadataRoleResolver(role -> switch (role) {
            case CREATOR -> List.of("MD_CREATOR");
            case DATE -> List.of("MD_DATE");
            case DESCRIPTION -> List.of("MD_INFORMATION", "MD_ABSTRACT");
            default -> List.of();
        }, role -> false, () -> Locale.GERMAN);
        DescriptionSentenceBuilder sentence = new DescriptionSentenceBuilder(roles, new DateNormalizer(roles),
                (k, l) -> "document".equals(k) ? Optional.of("Dokument") : Optional.empty(), () -> "Example Library");
        return new DescriptionResolver(roles, sentence, () -> site, () -> Locale.GERMAN);
    }

    private static StructElement element(Map<String, List<String>> fields) {
        StructElement e = new StructElement();
        e.setDocStructType("document");
        e.setMetadataFields(new HashMap<>(fields));
        return e;
    }

    private static CMSComponent component(boolean published, CMSContentItem... items) {
        CMSComponent c = mock(CMSComponent.class);
        when(c.isPublished()).thenReturn(published);
        when(c.getContentItems()).thenReturn(List.of(items));
        return c;
    }

    private static CMSContentItem mediumItem(TranslatedText text) {
        CMSMediumTextContent content = mock(CMSMediumTextContent.class);
        when(content.getText()).thenReturn(text);
        CMSContentItem item = mock(CMSContentItem.class);
        when(item.getContent()).thenReturn(content);
        return item;
    }

    private static CMSContentItem shortItem(TranslatedText text) {
        CMSShortTextContent content = mock(CMSShortTextContent.class);
        when(content.getText()).thenReturn(text);
        CMSContentItem item = mock(CMSContentItem.class);
        when(item.getContent()).thenReturn(content);
        return item;
    }

    private static TranslatedText text(String value, Locale locale) {
        TranslatedText t = new TranslatedText();
        t.setText(value, locale);
        return t;
    }

    private static CMSPage page(boolean published, CMSComponent... components) {
        CMSPage p = mock(CMSPage.class);
        when(p.isPublished()).thenReturn(published);
        when(p.getComponents()).thenReturn(List.of(components));
        return p;
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies use role and report field
     */
    @Test
    void forRecord_shouldUseRoleAndReportField() {
        PageDescription d = resolver(Optional.empty())
                .forRecord(element(Map.of("MD_ABSTRACT", List.of("<p>An abstract.</p>"))), Optional.empty(), Locale.GERMAN);
        assertEquals("An abstract.", d.text());
        assertEquals(DescriptionSource.ROLE, d.source());
        assertEquals("MD_ABSTRACT", d.field());
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies fall back to anchor description
     */
    @Test
    void forRecord_shouldFallBackToAnchorDescription() {
        PageDescription d = resolver(Optional.empty()).forRecord(element(Map.of()),
                Optional.of(element(Map.of("MD_INFORMATION", List.of("Anchor text")))), Locale.GERMAN);
        assertEquals("Anchor text", d.text());
        assertEquals(DescriptionSource.ANCHOR_ROLE, d.source());
        assertEquals("MD_INFORMATION", d.field());
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies not use anchor for other roles
     */
    @Test
    void forRecord_shouldNotUseAnchorForOtherRoles() {
        PageDescription d = resolver(Optional.empty()).forRecord(element(Map.of("MD_DATE", List.of("1900"))),
                Optional.of(element(Map.of("MD_CREATOR", List.of("Max Mustermann")))), Locale.GERMAN);
        assertEquals(DescriptionSource.SENTENCE, d.source());
        assertEquals("Dokument · 1900 · Example Library", d.text());
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies fall back to sentence then site
     */
    @Test
    void forRecord_shouldFallBackToSentenceThenSite() {
        DescriptionResolver r = resolver(Optional.of("Site text"));
        PageDescription sentence = r.forRecord(element(Map.of("MD_DATE", List.of("1900"))), Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.SENTENCE, sentence.source());
        StructElement bare = new StructElement();
        bare.setMetadataFields(new HashMap<>());
        PageDescription site = r.forRecord(bare, Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.SITE, site.source());
        assertEquals("Site text", site.text());
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies return none
     */
    @Test
    void forRecord_shouldReturnNone() {
        StructElement bare = new StructElement();
        bare.setMetadataFields(new HashMap<>());
        PageDescription d = resolver(Optional.empty()).forRecord(bare, Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.NONE, d.source());
        assertNull(d.text());
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies ignore restricted description
     */
    @Test
    void forRecord_shouldIgnoreRestrictedDescription() {
        StructElement e = new StructElement();
        e.setMetadataFields(new HashMap<>(Map.of("MD_INFORMATION", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED))));
        PageDescription d = resolver(Optional.of("Site text")).forRecord(e, Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.SITE, d.source());
        assertEquals("Site text", d.text());
    }

    /**
     * @see DescriptionResolver#getFirstCmsText(CMSPage, Locale, Locale)
     * @verifies skip unpublished components
     */
    @Test
    void getFirstCmsText_shouldSkipUnpublishedComponents() {
        CMSPage p = page(true, component(false, mediumItem(text("Hidden " + LONG_TEXT, Locale.GERMAN))),
                component(true, shortItem(text(LONG_TEXT, Locale.GERMAN))));
        assertEquals(LONG_TEXT, DescriptionResolver.getFirstCmsText(p, Locale.GERMAN, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionResolver#getFirstCmsText(CMSPage, Locale, Locale)
     * @verifies skip texts shorter than 30 characters
     */
    @Test
    void getFirstCmsText_shouldSkipTextsShorterThan30Characters() {
        CMSPage p = page(true, component(true, shortItem(text("<p>Too short</p>", Locale.GERMAN))),
                component(true, mediumItem(text("<p>" + LONG_TEXT + "</p>", Locale.GERMAN))));
        assertEquals(LONG_TEXT, DescriptionResolver.getFirstCmsText(p, Locale.GERMAN, Locale.GERMAN).orElseThrow());
    }

    /**
     * @see DescriptionResolver#getFirstCmsText(CMSPage, Locale, Locale)
     * @verifies fall back to default language
     */
    @Test
    void getFirstCmsText_shouldFallBackToDefaultLanguage() {
        CMSPage p = page(true, component(true, mediumItem(text(LONG_TEXT, Locale.GERMAN))));
        assertEquals(LONG_TEXT, DescriptionResolver.getFirstCmsText(p, Locale.FRENCH, Locale.GERMAN).orElseThrow());
        assertTrue(DescriptionResolver.getFirstCmsText(page(true), Locale.FRENCH, Locale.GERMAN).isEmpty());
    }

    /**
     * @see DescriptionResolver#forCmsPage(CMSPage, Optional, Optional, Locale)
     * @verifies use work chain if no cms text
     */
    @Test
    void forCmsPage_shouldUseWorkChainIfNoCmsText() {
        PageDescription d = resolver(Optional.of("Site text")).forCmsPage(page(true),
                Optional.of(element(Map.of("MD_ABSTRACT", List.of("Work abstract")))), Optional.empty(), Locale.GERMAN);
        assertEquals("Work abstract", d.text());
        assertEquals(DescriptionSource.ROLE, d.source());
    }

    /**
     * @see DescriptionResolver#forCmsPage(CMSPage, Optional, Optional, Locale)
     * @verifies use site description for unpublished page
     */
    @Test
    void forCmsPage_shouldUseSiteDescriptionForUnpublishedPage() {
        CMSPage p = page(false, component(true, mediumItem(text(LONG_TEXT, Locale.GERMAN))));
        PageDescription d = resolver(Optional.of("Site text")).forCmsPage(p, Optional.empty(), Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.SITE, d.source());
        assertEquals("Site text", d.text());
    }

    /**
     * @see DescriptionResolver#forCmsPage(CMSPage, Optional, Optional, Locale)
     * @verifies use cms text of published page
     */
    @Test
    void forCmsPage_shouldUseCmsTextOfPublishedPage() {
        CMSPage p = page(true, component(true, mediumItem(text(LONG_TEXT, Locale.GERMAN))));
        PageDescription d = resolver(Optional.of("Site text")).forCmsPage(p, Optional.empty(), Optional.empty(), Locale.GERMAN);
        assertEquals(DescriptionSource.CMS_TEXT, d.source());
        assertEquals(LONG_TEXT, d.text());
    }

    /**
     * @see DescriptionResolver#getFirstCmsText(CMSPage, Locale, Locale)
     * @verifies truncate long text to 160 characters
     */
    @Test
    void getFirstCmsText_shouldTruncateLongTextTo160Characters() {
        CMSPage p = page(true, component(true, mediumItem(text(LONG_TEXT.repeat(5), Locale.GERMAN))));
        String result = DescriptionResolver.getFirstCmsText(p, Locale.GERMAN, Locale.GERMAN).orElseThrow();
        assertTrue(result.length() <= 160);
        assertTrue(result.endsWith("…"));
    }

    /**
     * @see DescriptionResolver#forRecord(StructElement, Optional, Locale)
     * @verifies ignore restricted anchor description
     */
    @Test
    void forRecord_shouldIgnoreRestrictedAnchorDescription() {
        StructElement bare = new StructElement();
        bare.setMetadataFields(new HashMap<>());
        StructElement anchor = new StructElement();
        anchor.setMetadataFields(new HashMap<>(Map.of("MD_INFORMATION", List.of(StringConstants.ACCESSCONDITION_METADATA_ACCESS_RESTRICTED))));
        PageDescription d = resolver(Optional.of("Site text")).forRecord(bare, Optional.of(anchor), Locale.GERMAN);
        assertEquals(DescriptionSource.SITE, d.source());
        assertEquals("Site text", d.text());
    }
}
