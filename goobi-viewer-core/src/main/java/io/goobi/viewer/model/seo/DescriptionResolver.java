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

import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.pages.content.CMSComponent;
import io.goobi.viewer.model.cms.pages.content.CMSContent;
import io.goobi.viewer.model.cms.pages.content.CMSContentItem;
import io.goobi.viewer.model.cms.pages.content.types.CMSMediumTextContent;
import io.goobi.viewer.model.cms.pages.content.types.CMSShortTextContent;
import io.goobi.viewer.model.translations.TranslatedText;
import io.goobi.viewer.model.viewer.StructElement;

/**
 * Decides the description of record pages and CMS pages as plain text of at most 160 characters.
 */
public class DescriptionResolver {

    static final int MAX_LENGTH = 160;
    static final int MIN_CMS_TEXT_LENGTH = 30;

    private final MetadataRoleResolver roleResolver;
    private final DescriptionSentenceBuilder sentenceBuilder;
    private final Supplier<Optional<String>> siteDescription;
    private final Supplier<Locale> defaultLocale;

    /**
     * Creates a new resolver.
     *
     * @param roleResolver resolver for the description role
     * @param sentenceBuilder builder of the fallback sentence
     * @param siteDescription supplies the website description, if one is configured
     * @param defaultLocale supplies the default language of the instance, used as fallback for CMS texts
     */
    public DescriptionResolver(MetadataRoleResolver roleResolver, DescriptionSentenceBuilder sentenceBuilder,
            Supplier<Optional<String>> siteDescription, Supplier<Locale> defaultLocale) {
        this.roleResolver = roleResolver;
        this.sentenceBuilder = sentenceBuilder;
        this.siteDescription = siteDescription;
        this.defaultLocale = defaultLocale;
    }

    /**
     * Returns the description of a record page.
     *
     * @param top top structure element of the record
     * @param anchor anchor element of the record, if any
     * @param locale current language
     * @return description from the description role, the anchor's description role, the composite sentence or the website description
     * @should use role and report field
     * @should fall back to anchor description
     * @should not use anchor for other roles
     * @should fall back to sentence then site
     * @should return none
     * @should ignore restricted description
     * @should ignore restricted anchor description
     */
    public PageDescription forRecord(StructElement top, Optional<StructElement> anchor, Locale locale) {
        Optional<PageDescription> own = fromRole(top, DescriptionSource.ROLE, locale);
        if (own.isPresent()) {
            return own.get();
        }
        if (anchor.isPresent()) {
            Optional<PageDescription> inherited = fromRole(anchor.get(), DescriptionSource.ANCHOR_ROLE, locale);
            if (inherited.isPresent()) {
                return inherited.get();
            }
        }
        Optional<String> sentence = sentenceBuilder.build(top, locale).map(DescriptionResolver::prepare).filter(StringUtils::isNotBlank);
        if (sentence.isPresent()) {
            return new PageDescription(sentence.get(), DescriptionSource.SENTENCE, null);
        }
        return forSiteOnly();
    }

    /**
     * Returns the description of a CMS page.
     *
     * @param page CMS page
     * @param relatedWork work the page belongs to, if any
     * @param relatedAnchor anchor of that work, if any
     * @param locale current language
     * @return first CMS text, else the record chain of the related work, else the website description; only the website description if the
     *         page is not published
     * @should use work chain if no cms text
     * @should use site description for unpublished page
     * @should use cms text of published page
     */
    public PageDescription forCmsPage(CMSPage page, Optional<StructElement> relatedWork, Optional<StructElement> relatedAnchor, Locale locale) {
        if (!page.isPublished()) {
            return forSiteOnly();
        }
        Optional<String> text = getFirstCmsText(page, locale, defaultLocale.get());
        if (text.isPresent()) {
            return new PageDescription(text.get(), DescriptionSource.CMS_TEXT, null);
        }
        if (relatedWork.isPresent()) {
            return forRecord(relatedWork.get(), relatedAnchor, locale);
        }
        return forSiteOnly();
    }

    /**
     * Returns the website description.
     *
     * @return website description, or a description of source NONE if there is none
     */
    public PageDescription forSiteOnly() {
        return siteDescription.get()
                .map(DescriptionResolver::prepare)
                .filter(StringUtils::isNotBlank)
                .map(t -> new PageDescription(t, DescriptionSource.SITE, null))
                .orElseGet(() -> new PageDescription(null, DescriptionSource.NONE, null));
    }

    /**
     * Returns the text of the first published component with a text of sufficient length.
     *
     * @param page CMS page
     * @param locale current language
     * @param defaultLocale language to use if there is no text in the current one
     * @return plain text truncated to the maximum length; empty if no component qualifies
     * @should skip unpublished components
     * @should skip texts shorter than 30 characters
     * @should fall back to default language
     * @should truncate long text to 160 characters
     */
    public static Optional<String> getFirstCmsText(CMSPage page, Locale locale, Locale defaultLocale) {
        for (CMSComponent component : page.getComponents()) {
            if (!component.isPublished()) {
                continue;
            }
            for (CMSContentItem item : component.getContentItems()) {
                String text = SeoValueFormatter.toPlainText(getText(item.getContent(), locale, defaultLocale));
                if (text.length() >= MIN_CMS_TEXT_LENGTH) {
                    return Optional.of(SeoValueFormatter.truncate(text, MAX_LENGTH));
                }
            }
        }
        return Optional.empty();
    }

    private static String getText(CMSContent content, Locale locale, Locale defaultLocale) {
        TranslatedText text = null;
        if (content instanceof CMSMediumTextContent medium) {
            text = medium.getText();
        } else if (content instanceof CMSShortTextContent shortText) {
            text = shortText.getText();
        }
        return text == null ? "" : text.getTextOrDefault(locale, defaultLocale);
    }

    private Optional<PageDescription> fromRole(StructElement element, DescriptionSource source, Locale locale) {
        Optional<String> field = roleResolver.getWinningField(element, MetadataRole.DESCRIPTION, locale);
        Optional<String> value = roleResolver.getFirstValue(element, MetadataRole.DESCRIPTION, locale)
                .map(DescriptionResolver::prepare)
                .filter(StringUtils::isNotBlank);
        if (field.isEmpty() || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new PageDescription(value.get(), source, field.get()));
    }

    private static String prepare(String html) {
        return SeoValueFormatter.truncate(SeoValueFormatter.toPlainText(html), MAX_LENGTH);
    }
}
