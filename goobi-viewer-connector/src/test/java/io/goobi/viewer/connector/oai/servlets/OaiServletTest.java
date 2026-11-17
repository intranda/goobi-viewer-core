/**
 * This file is part of the Goobi viewer Connector - OAI-PMH and SRU interfaces for digital objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.connector.oai.servlets;

import java.io.IOException;

import javax.xml.transform.Templates;

import org.jdom2.Document;
import org.jdom2.Element;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.connector.AbstractTest;
import io.goobi.viewer.connector.oai.model.formats.Format;

class OaiServletTest extends AbstractTest {
    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return false if from is not well formed
     */
    @Test
    void checkDatestamps_shouldReturnFalseIfFromIsNotWellFormed() {
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30T15:00:00X", "2015-09-30T15:00:01"));
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-2X", "2015-09-30"));
    }

    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return false if until is not well formed
     */
    @Test
    void checkDatestamps_shouldReturnFalseIfUntilIsNotWellFormed() {
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30T15:00:00", "2015-09-30T15:00:01Z"));
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30", "2015-09-31"));
    }

    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return false if from after until
     */
    @Test
    void checkDatestamps_shouldReturnFalseIfFromAfterUntil() {
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30T15:00:01", "2015-09-30T15:00:00"));
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30", "2015-09-29"));
    }

    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return true if from and until correct
     */
    @Test
    void checkDatestamps_shouldReturnTrueIfFromAndUntilCorrect() {
        Assertions.assertTrue(OaiServlet.checkDatestamps("2015-09-30T15:00:00Z", "2015-09-30T15:00:01Z"));
        Assertions.assertTrue(OaiServlet.checkDatestamps("2015-09-29", "2015-09-30"));
    }

    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return false if from and until different types
     */
    @Test
    void checkDatestamps_shouldReturnFalseIfFromAndUntilDifferentTypes() {
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-30", "2015-09-30T15:00:00Z"));
        Assertions.assertFalse(OaiServlet.checkDatestamps("2015-09-29T15:00:00:Z", "2015-09-30"));
    }

    /**
     * @see OaiServlet#checkDatestamps(String,String)
     * @verifies return true if only one datestamp given
     */
    @Test
    void checkDatestamps_shouldReturnTrueIfOnlyOneDatestampGiven() {
        Assertions.assertTrue(OaiServlet.checkDatestamps("2015-09-30T15:00:00Z", null));
        Assertions.assertTrue(OaiServlet.checkDatestamps(null, "2015-09-30"));
    }

    /**
     * @see OaiServlet#isClientAbort(Throwable)
     * @verifies return true when exception class name contains ClientAbortException
     */
    @Test
    void isClientAbort_shouldReturnTrueWhenExceptionClassNameContainsClientAbortException() {
        // Use a locally defined subclass whose simple name matches the Tomcat exception so the
        // class-name based heuristic can be exercised without pulling Tomcat onto the test classpath.
        Assertions.assertTrue(OaiServlet.isClientAbort(new ClientAbortException("upstream gone")));
    }

    /**
     * @see OaiServlet#isClientAbort(Throwable)
     * @verifies return true when message contains broken pipe
     */
    @Test
    void isClientAbort_shouldReturnTrueWhenMessageContainsBrokenPipe() {
        Assertions.assertTrue(OaiServlet.isClientAbort(new IOException("Broken pipe")));
    }

    /**
     * @see OaiServlet#isClientAbort(Throwable)
     * @verifies return true when message contains connection reset
     */
    @Test
    void isClientAbort_shouldReturnTrueWhenMessageContainsConnectionReset() {
        Assertions.assertTrue(OaiServlet.isClientAbort(new IOException("Connection reset by peer")));
    }

    /**
     * @see OaiServlet#isClientAbort(Throwable)
     * @verifies return false for generic IOException
     */
    @Test
    void isClientAbort_shouldReturnFalseForGenericIOException() {
        Assertions.assertFalse(OaiServlet.isClientAbort(new IOException("Disk full")));
    }

    /**
     * @see OaiServlet#isClientAbort(Throwable)
     * @verifies be case insensitive
     */
    @Test
    void isClientAbort_shouldBeCaseInsensitive() {
        Assertions.assertTrue(OaiServlet.isClientAbort(new IOException("BROKEN PIPE")));
        Assertions.assertTrue(OaiServlet.isClientAbort(new IOException("Connection RESET")));
    }

    /**
     * @see OaiServlet#handleOutputException(IOException,String,String)
     * @verifies return true and log at debug for a client abort
     */
    @Test
    void handleOutputException_shouldReturnTrueAndLogAtDebugForAClientAbort() {
        Assertions.assertTrue(OaiServlet.handleOutputException(new IOException("Broken pipe"), "10.0.0.1", "verb=Identify"));
        Assertions.assertTrue(OaiServlet.handleOutputException(new IOException("Connection reset by peer"), "10.0.0.1", "verb=Identify"));
    }

    /**
     * @see OaiServlet#handleOutputException(IOException,String,String)
     * @verifies return false for a generic io exception
     */
    @Test
    void handleOutputException_shouldReturnFalseForAGenericIoException() {
        Assertions.assertFalse(OaiServlet.handleOutputException(new IOException("Disk full"), "10.0.0.1", "verb=Identify"));
    }

    /**
     * @see OaiServlet#handleOutputException(IOException,String,String)
     * @verifies tolerate a null query string
     */
    @Test
    void handleOutputException_shouldTolerateANullQueryString() {
        Assertions.assertTrue(OaiServlet.handleOutputException(new IOException("Broken pipe"), "10.0.0.1", null));
        Assertions.assertFalse(OaiServlet.handleOutputException(new IOException("Disk full"), "10.0.0.1", null));
    }

    /** 
     * @see OaiServlet#isSolrUrlMismatch(String, String)
     * @verifies return false when either url is null
     */
    @Test
    void isSolrUrlMismatch_shouldReturnFalseWhenEitherUrlIsNull() {
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch(null, "http://localhost:8983/solr"));
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch("http://localhost:8983/solr", null));
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch(null, null));
    }

    /**
     * @see OaiServlet#isSolrUrlMismatch(String, String)
     * @verifies return false when urls are equal
     */
    @Test
    void isSolrUrlMismatch_shouldReturnFalseWhenUrlsAreEqual() {
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch("http://localhost:8983/solr", "http://localhost:8983/solr"));
    }

    /**
     * @see OaiServlet#isSolrUrlMismatch(String, String)
     * @verifies return false when urls differ only by trailing slash
     */
    @Test
    void isSolrUrlMismatch_shouldReturnFalseWhenUrlsDifferOnlyByTrailingSlash() {
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch("http://localhost:8983/solr/", "http://localhost:8983/solr"));
        Assertions.assertFalse(OaiServlet.isSolrUrlMismatch("http://localhost:8983/solr", "http://localhost:8983/solr/"));
    }

    /**
     * @see OaiServlet#isSolrUrlMismatch(String, String)
     * @verifies return true when urls differ
     */
    @Test
    void isSolrUrlMismatch_shouldReturnTrueWhenUrlsDiffer() {
        Assertions.assertTrue(OaiServlet.isSolrUrlMismatch("http://localhost:8983/solr", "http://other-host:8983/solr"));
    }

    /**
     * @see OaiServlet#prefersHtml(String)
     * @verifies return true for a typical browser accept header
     */
    @Test
    void prefersHtml_shouldReturnTrueForATypicalBrowserAcceptHeader() {
        Assertions.assertTrue(OaiServlet.prefersHtml(
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"));
    }

    /**
     * @see OaiServlet#prefersHtml(String)
     * @verifies return false for a missing accept header
     */
    @Test
    void prefersHtml_shouldReturnFalseForAMissingAcceptHeader() {
        Assertions.assertFalse(OaiServlet.prefersHtml(null));
        Assertions.assertFalse(OaiServlet.prefersHtml(""));
    }

    /**
     * @see OaiServlet#prefersHtml(String)
     * @verifies return false for a wildcard accept header
     */
    @Test
    void prefersHtml_shouldReturnFalseForAWildcardAcceptHeader() {
        Assertions.assertFalse(OaiServlet.prefersHtml("*/*"));
    }

    /**
     * @see OaiServlet#prefersHtml(String)
     * @verifies return false if xml is ranked equal to or above html
     */
    @Test
    void prefersHtml_shouldReturnFalseIfXmlIsRankedEqualToOrAboveHtml() {
        Assertions.assertFalse(OaiServlet.prefersHtml("application/xml, text/html"));
        Assertions.assertFalse(OaiServlet.prefersHtml("text/xml, text/html;q=0.5"));
    }

    /**
     * @see OaiServlet#prefersHtml(String)
     * @verifies return false if html has quality zero
     */
    @Test
    void prefersHtml_shouldReturnFalseIfHtmlHasQualityZero() {
        Assertions.assertFalse(OaiServlet.prefersHtml("text/html;q=0, */*"));
    }

    /**
     * @see OaiServlet#transformToHtml(Document, Templates)
     * @verifies render the response as html
     */
    @Test
    void transformToHtml_shouldRenderTheResponseAsHtml() {
        String html = OaiServlet.transformToHtml(createListMetadataFormatsResponse());
        Assertions.assertNotNull(html);
        Assertions.assertTrue(html.contains("<html"), html);
        Assertions.assertTrue(html.contains("OAI 2.0 Request Results"), html);
    }

    /**
     * @see OaiServlet#transformToHtml(Document, Templates)
     * @verifies list the metadata formats without fetching them over http
     */
    @Test
    void transformToHtml_shouldListTheMetadataFormatsWithoutFetchingThemOverHttp() {
        String html = OaiServlet.transformToHtml(createListMetadataFormatsResponse());
        Assertions.assertNotNull(html);
        // The quicklinks are built from the document() lookup; the request URL is unresolvable, so they only appear if it was answered locally
        Assertions.assertTrue(html.contains("ListRecords (oai_dc)"), html);
    }

    /**
     * @see OaiServlet#isXmlOnlyPath(String)
     * @verifies return true for the xml path with and without trailing slash
     */
    @Test
    void isXmlOnlyPath_shouldReturnTrueForTheXmlPathWithAndWithoutTrailingSlash() {
        Assertions.assertTrue(OaiServlet.isXmlOnlyPath("/oai/xml"));
        Assertions.assertTrue(OaiServlet.isXmlOnlyPath("/oai/xml/"));
    }

    /**
     * @see OaiServlet#isXmlOnlyPath(String)
     * @verifies return false for the regular oai path
     */
    @Test
    void isXmlOnlyPath_shouldReturnFalseForTheRegularOaiPath() {
        Assertions.assertFalse(OaiServlet.isXmlOnlyPath("/oai"));
        Assertions.assertFalse(OaiServlet.isXmlOnlyPath("/oai/"));
    }

    /**
     * @see OaiServlet#isXmlOnlyPath(String)
     * @verifies return false for null
     */
    @Test
    void isXmlOnlyPath_shouldReturnFalseForNull() {
        Assertions.assertFalse(OaiServlet.isXmlOnlyPath(null));
    }

    /**
     * @see OaiServlet#transformToHtml(Document, Templates)
     * @verifies return null if the stylesheet is unavailable
     */
    @Test
    void transformToHtml_shouldReturnNullIfTheStylesheetIsUnavailable() {
        Assertions.assertNull(OaiServlet.transformToHtml(createListMetadataFormatsResponse(), null));
    }

    /**
     * @see OaiServlet#compileStylesheet(String)
     * @verifies return compiled templates for the bundled stylesheet
     */
    @Test
    void compileStylesheet_shouldReturnCompiledTemplatesForTheBundledStylesheet() {
        Templates templates = OaiServlet.compileStylesheet("META-INF/resources/oai2.xsl");
        Assertions.assertNotNull(templates);
    }

    /**
     * @see OaiServlet#compileStylesheet(String)
     * @verifies return null if the stylesheet is missing
     */
    @Test
    void compileStylesheet_shouldReturnNullIfTheStylesheetIsMissing() {
        Assertions.assertNull(OaiServlet.compileStylesheet("META-INF/resources/does-not-exist.xsl"));
    }

    /**
     * @see OaiServlet#compileStylesheet(String)
     * @verifies return null if the stylesheet is invalid
     */
    @Test
    void compileStylesheet_shouldReturnNullIfTheStylesheetIsInvalid() {
        Assertions.assertNull(OaiServlet.compileStylesheet("oai/invalid_stylesheet.xsl"));
    }

    private static Document createListMetadataFormatsResponse() {
        Element root = Format.getOaiPmhElement("OAI-PMH");
        Element responseDate = new Element("responseDate", Format.OAI_NS);
        responseDate.setText("2026-11-11T12:00:00Z");
        root.addContent(responseDate);
        Element request = new Element("request", Format.OAI_NS);
        request.setAttribute("verb", "ListMetadataFormats");
        request.setText("http://oai.invalid/viewer/oai");
        root.addContent(request);
        root.addContent(Format.createMetadataFormats());
        return new Document(root);
    }

    /**
     * Local stand-in for org.apache.catalina.connector.ClientAbortException so the simple-class-name
     * heuristic in isClientAbort can be exercised without depending on Tomcat at test time.
     */
    private static class ClientAbortException extends IOException {
        private static final long serialVersionUID = 1L;

        ClientAbortException(String msg) {
            super(msg);
        }
    }
}
