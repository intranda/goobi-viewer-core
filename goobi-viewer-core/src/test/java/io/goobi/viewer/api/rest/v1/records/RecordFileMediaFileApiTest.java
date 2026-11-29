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
package io.goobi.viewer.api.rest.v1.records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.media.RecordTextApiChecks;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;

/**
 * Checks the v1 full-text file routes of {@link RecordFileResource} and the record level text routes of {@link RecordResource} against the
 * attack matrix of the media file resolution and the legitimate file names of the synthetic media test records (see {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off. The size limits of the record level texts are lifted,
 * since the test configuration limits them below the texts of the open record.
 */
class RecordFileMediaFileApiTest extends AbstractRestApiTest {

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateAltoSize();
        Mockito.doReturn(Integer.MAX_VALUE).when(config).getMaxAggregateFulltextSize();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getAlto_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "alto", "");
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return 404 for name of other record
     */
    @Test
    void getAlto_shouldReturn404ForNameOfOtherRecord() throws Exception {
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "alto");
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies deliver names with plus or percent encoded space
     */
    @Test
    void getAlto_shouldDeliverNamesWithPlusOrPercentEncodedSpace() throws Exception {
        RecordTextApiChecks.assertAltoNamesDelivered(getBaseUri());
    }

    /**
     * @see RecordFileResource#getAlto(String)
     * @verifies return 400 for invalid record identifier
     */
    @Test
    void getAlto_shouldReturn400ForInvalidRecordIdentifier() throws Exception {
        RecordTextApiChecks.assertInvalidPiRejected(getBaseUri(), "alto", "00000015.xml");
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getPlaintext_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "plaintext", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies prefer stored text file over alto
     */
    @Test
    void getPlaintext_shouldPreferStoredTextFileOverAlto() throws Exception {
        RecordTextApiChecks.assertStoredTextPreferred(getBaseUri());
    }

    /**
     * @see RecordFileResource#getPlaintext(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getPlaintext_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "plaintext");
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getTEI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "tei", "");
        RecordTextApiChecks.assertNameOfOtherRecordNotFound(getBaseUri(), "tei");
    }

    /**
     * @see RecordFileResource#getTEI(String)
     * @verifies return 403 if alto page of text is restricted
     */
    @Test
    void getTEI_shouldReturn403IfAltoPageOfTextIsRestricted() throws Exception {
        RecordTextApiChecks.assertTextOfRestrictedPageDenied(getBaseUri(), "tei");
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getCMDI_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "cmdi", "?lang=de");
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 404 for name other than the cmdi file of the language
     */
    @Test
    void getCMDI_shouldReturn404ForNameOtherThanTheCmdiFileOfTheLanguage() throws Exception {
        RecordTextApiChecks.assertOnlyCmdiFileOfLanguageDelivered(getBaseUri());
    }

    /**
     * @see RecordFileResource#getCMDI(String, String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getCMDI_shouldReturn400ForUnknownLanguage() throws Exception {
        RecordTextApiChecks.assertUnknownLanguageRejected(getBaseUri());
    }

    /**
     * @see RecordFileResource#getTranscript(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getTranscript_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "transcript", "");
    }

    /**
     * @see RecordFileResource#getVttTranscript(String)
     * @verifies reject traversal and injection names with 400 or 404
     */
    @Test
    void getVttTranscript_shouldRejectTraversalAndInjectionNamesWith400Or404() throws Exception {
        RecordTextApiChecks.assertAttacksRejected(getBaseUri(), "transcript/vtt", "");
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies deliver text of pages with at sign in file name
     */
    @Test
    void getPlaintext_shouldDeliverTextOfPagesWithAtSignInFileName() throws Exception {
        Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/plaintext");
        assertEquals(200, answer.status());
        assertTrue(answer.text().contains("mediatestalto7"));
        assertTrue(answer.text().contains("mediatestalto15"));
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies return 403 for restricted record
     */
    @Test
    void getPlaintext_shouldReturn403ForRestrictedRecord() throws Exception {
        for (String route : List.of("/plaintext", "/plaintext.zip", "/alto", "/alto.zip")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + route);
            assertEquals(403, answer.status(), route);
            assertEquals("403 Access denied", RecordImageApiChecks.errorOf(answer), route);
        }
    }

    /**
     * @see RecordResource#getTeiLanguage(String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getTeiLanguage_shouldReturn400ForUnknownLanguage() throws Exception {
        for (String language : List.of("xx", "de1", "a%22", "d")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei/" + language);
            assertEquals(400, answer.status(), language);
            assertEquals("400 Invalid request", RecordImageApiChecks.errorOf(answer), language);
        }
        assertEquals(400, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei.zip?lang=xx").status());
        assertEquals(200, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/tei/ger").status());
    }

    /**
     * @see RecordResource#getTeiLanguage(String)
     * @verifies return 403 for restricted record
     */
    @Test
    void getTeiLanguage_shouldReturn403ForRestrictedRecord() throws Exception {
        // French has no TEI file, so the full texts would be converted; the record decision comes first
        for (String route : List.of("/tei/de", "/tei/fr", "/tei.zip?lang=fr", "/cmdi/de")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + route);
            assertEquals(403, answer.status(), route);
            assertFalse(answer.text().contains("TEI"), route);
        }
    }

    /**
     * @see RecordResource#getTei()
     * @verifies return 403 for restricted record
     */
    @Test
    void getTei_shouldReturn403ForRestrictedRecord() throws Exception {
        Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/tei");
        assertEquals(403, answer.status());
        assertEquals("403 Access denied", RecordImageApiChecks.errorOf(answer));
    }

    /**
     * @see RecordResource#getCmdiLanguage(String)
     * @verifies return 400 for unknown language
     */
    @Test
    void getCmdiLanguage_shouldReturn400ForUnknownLanguage() throws Exception {
        for (String language : List.of("xx", "de1", "a%22")) {
            String path = "/records/" + MediaTestRecords.OPEN_PI + "/cmdi/" + language;
            assertEquals(400, RecordImageApiChecks.get(getBaseUri(), path).status(), language);
        }
        assertEquals(404, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/cmdi/en").status());
    }

    /**
     * @see RecordResource#getPlaintext()
     * @verifies deliver text of pages that grant the full text when the record denies it
     */
    @Test
    void getPlaintext_shouldDeliverTextOfPagesThatGrantTheFullTextWhenTheRecordDeniesIt() throws Exception {
        String plaintext = "/records/" + MediaTestRecords.RESTRICTED_PI + "/plaintext";
        // The page access check of the record level texts evaluates every page with this query; granting it grants the pages, not the record
        String pageQuery = "+" + SolrConstants.PI_TOPSTRUCT + ":" + MediaTestRecords.RESTRICTED_PI + " +" + SolrConstants.DOCTYPE + ":"
                + DocType.PAGE;
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
        try {
            Answer nothingGranted = RecordImageApiChecks.get(getBaseUri(), plaintext);
            assertEquals(200, nothingGranted.status());
            assertEquals("", nothingGranted.text());

            LicenseType cached = DataManager.getInstance().getLicenseTypeCache().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
            cached.getRestrictionsExpired().put(pageQuery, true);
            try {
                Answer pagesGranted = RecordImageApiChecks.get(getBaseUri(), plaintext);
                assertEquals(200, pagesGranted.status());
                assertTrue(pagesGranted.text().contains("mediatestalto3"), pagesGranted.text());
                assertEquals(403, RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.RESTRICTED_PI + "/plaintext.zip").status());
            } finally {
                cached.getRestrictionsExpired().remove(pageQuery);
            }
        } finally {
            licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
            licenseType.getPrivileges().remove(IPrivilegeHolder.PRIV_LIST);
            DataManager.getInstance().getDao().updateLicenseType(licenseType);
        }
    }
}
