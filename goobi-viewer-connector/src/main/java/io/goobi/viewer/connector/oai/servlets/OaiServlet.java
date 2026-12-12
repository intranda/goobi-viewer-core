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
import java.io.InputStream;
import java.io.StringWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Map.Entry;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.transform.Templates;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrServerException;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.ProcessingInstruction;
import org.jdom2.output.XMLOutputter;
import org.jdom2.transform.JDOMSource;

import io.goobi.viewer.connector.DataManager;
import io.goobi.viewer.connector.oai.RequestHandler;
import io.goobi.viewer.connector.oai.enums.Metadata;
import io.goobi.viewer.connector.oai.model.ErrorCode;
import io.goobi.viewer.connector.oai.model.formats.Format;
import io.goobi.viewer.connector.utils.SolrSearchTools;
import io.goobi.viewer.connector.utils.Utils;

/**
 * <p>
 * OaiServlet class.
 * </p>
 *
 */
public class OaiServlet extends HttpServlet {

    private static final long serialVersionUID = -2357047964682340928L;

    private static final Logger logger = LogManager.getLogger(OaiServlet.class);

    private static final String PARAM_RESUMPTION_TOKEN = "resumptionToken";

    /** Arguments defined by the protocol, besides the verb; anything else makes a request illegal. */
    private static final Set<String> PROTOCOL_ARGUMENTS =
            Set.of("identifier", "metadataPrefix", "from", "until", "set", PARAM_RESUMPTION_TOKEN);

    /**
     * Answers an OAI-PMH request with the records the client may download metadata of.
     *
     * @should return open record for GetRecord
     * @should return idDoesNotExist for inaccessible record anonymously
     * @should list accessible identifiers of set
     * @should apply metadata download privilege for licensed user
     * @should withhold record with metadata download but without list privilege for licensed user
     * @should withhold ip only record without metadata download privilege for ip range
     * @should apply metadata download condition independently of other cached conditions
     * @should withhold record without list privilege even if metadata download is permitted
     */
    @Override
    public void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        response.setContentType("text/xml;charset=UTF-8");
        response.setHeader("Vary", "Accept");

        String queryString = (request.getQueryString() != null ? "?" + request.getQueryString() : "");
        if (logger.isDebugEnabled()) {
            logger.debug("REQUEST URL: {}{}", request.getRequestURL(), queryString);
        }

        // Delegate the actual comparison to a pure, unit-testable helper so the singleton-backed URL
        // lookups stay in doGet but the mismatch logic itself can be covered without servlet mocking.
        String connectorSolrUrl = DataManager.getInstance().getConfiguration().getIndexUrl();
        String coreSolrUrl = io.goobi.viewer.controller.DataManager.getInstance().getConfiguration().getSolrUrl();
        if (isSolrUrlMismatch(connectorSolrUrl, coreSolrUrl)) {
            logger.warn("Solr URL mismatch: connector is configured with '{}' but viewer-core is configured with '{}'.",
                    connectorSolrUrl, coreSolrUrl);
        }

        String filterQuerySuffix = "";
        filterQuerySuffix = SolrSearchTools.getAllSuffixes(request);
        // logger.trace("filterQuerySuffix: {}",filterQuerySuffix);

        // /oai/xml always returns plain XML, without stylesheet, regardless of the Accept header (e.g. for debugging in a browser)
        boolean xmlOnly = isXmlOnlyPath(request.getServletPath());

        Document doc = new Document();
        if (!xmlOnly) {
            doc.addContent(new ProcessingInstruction("xml-stylesheet", "type='text/xsl' href='./oai2.xsl'"));
        }
        // generate root element
        Element root = Format.getOaiPmhElement("OAI-PMH");

        Element responseDate = new Element("responseDate", Format.OAI_NS);

        responseDate.setText(Utils.getCurrentUTCTime(LocalDateTime.now()));
        root.addContent(responseDate);

        RequestHandler handler = new RequestHandler(request);

        // handle request
        Element argumentError = createArgumentError(request, handler);
        if (argumentError != null) {
            // The specification asks for the bare base URL in badVerb and badArgument responses
            root.addContent(createBaseUrlOnlyRequestElement(request));
            root.addContent(argumentError);
        } else {
            Element requestType = new Element("request", Format.OAI_NS);
            requestType.setAttribute("verb", handler.getVerb().getTitle());
            if (handler.getMetadataPrefix() != null) {
                requestType.setAttribute("metadataPrefix", handler.getMetadataPrefix().getMetadataPrefix());
            }
            if (StringUtils.isNotEmpty(handler.getIdentifier())) {
                requestType.setAttribute("identifier", handler.getIdentifier());
            }
            if (StringUtils.isNotEmpty(handler.getFrom())) {
                requestType.setAttribute("from", handler.getFrom());
            }
            if (StringUtils.isNotEmpty(handler.getUntil())) {
                requestType.setAttribute("until", handler.getUntil());
            }
            if (StringUtils.isNotEmpty(handler.getSet())) {
                requestType.setAttribute("set", handler.getSet());
            }
            if (DataManager.getInstance().getConfiguration().isBaseUrlUseInRequestElement()) {
                requestType.setText(DataManager.getInstance().getConfiguration().getBaseURL());
            } else {
                requestType.setText(request.getRequestURL().toString().replace("/M2M/", "/viewer/"));
            }
            root.addContent(requestType);
            //  resumptionToken
            if (request.getParameter(PARAM_RESUMPTION_TOKEN) != null) {
                String resumptionToken = request.getParameterValues(PARAM_RESUMPTION_TOKEN)[0];
                requestType.setAttribute(PARAM_RESUMPTION_TOKEN, resumptionToken);
                root.addContent(Format.handleToken(resumptionToken, filterQuerySuffix));
                Format.removeExpiredTokens();
            } else {
                switch (handler.getVerb()) {
                    case IDENTIFY:
                        try {
                            root.addContent(Format.getIdentifyXML(filterQuerySuffix));
                        } catch (IOException | SolrServerException e) {
                            logger.error(e.getMessage(), e);
                            try {
                                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                            } catch (IOException e1) {
                                logger.error(e1.getMessage());
                            }
                            return;
                        }
                        break;
                    case LISTIDENTIFIERS:
                        logger.debug("ListIdentifiers");
                        if (handler.getMetadataPrefix() == null) {
                            root.addContent(createUnresolvedMetadataPrefixError(handler));
                        } else if (!DataManager.getInstance()
                                .getConfiguration()
                                .isMetadataFormatEnabled(handler.getMetadataPrefix().getMetadataPrefix())) {
                            // Deny access to disabled formats
                            root.addContent(new ErrorCode().getCannotDisseminateFormat());
                        } else {
                            try {
                                int hitsPerToken =
                                        DataManager.getInstance()
                                                .getConfiguration()
                                                .getHitsPerTokenForMetadataFormat(handler.getMetadataPrefix().getMetadataPrefix());
                                String versionDiscriminatorField = DataManager.getInstance()
                                        .getConfiguration()
                                        .getVersionDisriminatorFieldForMetadataFormat(handler.getMetadataPrefix().getMetadataPrefix());
                                Format format = Format.getFormatByMetadataPrefix(handler.getMetadataPrefix());
                                if (format != null) {
                                    root.addContent(
                                            format.createListIdentifiers(handler, 0, 0, hitsPerToken, versionDiscriminatorField, filterQuerySuffix));
                                } else {
                                    root.addContent(new ErrorCode().getBadArgument());
                                }
                            } catch (IOException | SolrServerException e) {
                                logger.error(e.getMessage(), e);
                                try {
                                    response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                                } catch (IOException e1) {
                                    logger.error(e1.getMessage());
                                }
                                return;
                            }
                        }
                        break;
                    case LISTRECORDS:
                        if (handler.getMetadataPrefix() == null) {
                            root.addContent(createUnresolvedMetadataPrefixError(handler));
                        } else if (!DataManager.getInstance()
                                .getConfiguration()
                                .isMetadataFormatEnabled(handler.getMetadataPrefix().getMetadataPrefix())) {
                            // Deny access to disabled formats
                            root.addContent(new ErrorCode().getCannotDisseminateFormat());
                        } else {
                            if (handler.getUntil() == null) {
                                String until = Utils.convertDate(System.currentTimeMillis());
                                handler.setUntil(until);
                                logger.debug("No 'until' parameter, setting 'now' ({})", until);
                            }
                            try {
                                int hitsPerToken =
                                        DataManager.getInstance()
                                                .getConfiguration()
                                                .getHitsPerTokenForMetadataFormat(handler.getMetadataPrefix().getMetadataPrefix());
                                String versionDiscriminatorField = DataManager.getInstance()
                                        .getConfiguration()
                                        .getVersionDisriminatorFieldForMetadataFormat(handler.getMetadataPrefix().getMetadataPrefix());
                                logger.trace(handler.getMetadataPrefix().getMetadataPrefix());
                                Format format = Format.getFormatByMetadataPrefix(handler.getMetadataPrefix());
                                if (format != null) {
                                    root.addContent(
                                            format.createListRecords(handler, 0, 0, hitsPerToken, versionDiscriminatorField, filterQuerySuffix));
                                } else {
                                    root.addContent(new ErrorCode().getBadArgument());
                                }
                            } catch (IOException | SolrServerException e) {
                                logger.error(e.getMessage(), e);
                                try {
                                    response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                                } catch (IOException e1) {
                                    logger.error(e1.getMessage());
                                }
                                return;
                            }
                        }
                        break;
                    case GETRECORD:
                        if (handler.getMetadataPrefix() == null) {
                            root.addContent(createUnresolvedMetadataPrefixError(handler));
                        } else if (!DataManager.getInstance()
                                .getConfiguration()
                                .isMetadataFormatEnabled(handler.getMetadataPrefix().getMetadataPrefix())) {
                            // Deny access to disabled formats
                            root.addContent(new ErrorCode().getCannotDisseminateFormat());
                        } else {
                            Format format = Format.getFormatByMetadataPrefix(handler.getMetadataPrefix());
                            if (format != null) {
                                root.addContent(format.createGetRecord(handler, filterQuerySuffix));
                            } else {
                                root.addContent(new ErrorCode().getBadArgument());
                            }
                        }
                        break;
                    case LISTMETADATAFORMATS:
                        root.addContent(Format.createMetadataFormats());
                        break;
                    case LISTSETS:
                        try {
                            root.addContent(
                                    Format.createListSets(DataManager.getInstance().getConfiguration().getDefaultLocale(), filterQuerySuffix));
                        } catch (IOException | SolrServerException e) {
                            logger.error(e.getMessage(), e);
                            try {
                                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                            } catch (IOException e1) {
                                logger.error(e1.getMessage());
                            }
                            return;
                        }
                        break;
                    default:
                        root.addContent(new ErrorCode().getBadArgument());
                }
            }
        }
        doc.setRootElement(root);
        org.jdom2.output.Format format = org.jdom2.output.Format.getPrettyFormat();
        format.setEncoding("utf-8");
        XMLOutputter xmlOut = new XMLOutputter(format);
        try {
            if (!xmlOnly && prefersHtml(request.getHeader("Accept"))) {
                String html = transformToHtml(doc);
                if (html != null) {
                    response.setContentType("text/html;charset=UTF-8");
                    response.getWriter().write(html);
                    return;
                }
            }
            if (handler.getMetadataPrefix() != null && handler.getMetadataPrefix().equals(Metadata.EPICUR)) {
                String ueblerhack = xmlOut.outputString(doc);
                ueblerhack = ueblerhack.replace("<epicur", "<epicur xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"");
                response.setCharacterEncoding("utf-8");
                ServletOutputStream out = response.getOutputStream();
                out.print(ueblerhack);
            } else {
                xmlOut.output(doc, response.getOutputStream());
            }
        } catch (IOException e) {
            // Client disconnects (harvester timeouts etc.) are normal network behavior.
            // Downgrade to DEBUG so they don't pollute the error log.
            if (isClientAbort(e)) {
                // Use the container-resolved remote address. X-Forwarded-For is attacker-controlled and must
                // not be trusted in application code; the reverse proxy's RemoteIpValve resolves the real
                // client IP into getRemoteAddr().
                logger.debug("Client {} disconnected during OAI response for '{}': {}",
                        request.getRemoteAddr(), request.getQueryString(), e.getMessage());
            } else {
                logger.error(e.getMessage(), e);
                try {
                    response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                } catch (IOException e1) {
                    logger.error(e1.getMessage());
                }
            }
        }
    }

    /**
     * Checks whether a request was made to the XML-only endpoint /oai/xml.
     *
     * @param servletPath servlet path of the request; may be null
     * @return true if the path is /oai/xml or /oai/xml/
     * @should return true for the xml path with and without trailing slash
     * @should return false for the regular oai path
     * @should return false for null
     */
    static boolean isXmlOnlyPath(String servletPath) {
        return "/oai/xml".equals(servletPath) || "/oai/xml/".equals(servletPath);
    }

    /**
     * Checks whether the client prefers HTML over XML according to its Accept header.
     *
     * <p>Browsers rank text/html above XML, whereas harvesters send a wildcard or an XML type. On a tie XML wins, so that only clients that
     * explicitly prefer HTML get the rendered page.
     *
     * @param accept value of the Accept header; may be null
     * @return true if text/html or application/xhtml+xml has a higher quality value than any XML type
     * @should return true for a typical browser accept header
     * @should return false for a missing accept header
     * @should return false for a wildcard accept header
     * @should return false if xml is ranked equal to or above html
     * @should return false if html has quality zero
     */
    static boolean prefersHtml(String accept) {
        if (StringUtils.isBlank(accept)) {
            return false;
        }
        double htmlQuality = 0;
        double xmlQuality = 0;
        for (String range : accept.split(",")) {
            String[] parts = range.split(";");
            String mediaType = parts[0].trim().toLowerCase();
            double quality = parseQuality(parts);
            switch (mediaType) {
                case "text/html", "application/xhtml+xml":
                    htmlQuality = Math.max(htmlQuality, quality);
                    break;
                case "text/xml", "application/xml":
                    xmlQuality = Math.max(xmlQuality, quality);
                    break;
                default:
                    break;
            }
        }
        return htmlQuality > xmlQuality;
    }

    /**
     * Returns the quality value of one media range of an Accept header.
     *
     * @param parts media range split at semicolons; the first element is the media type
     * @return the q parameter, 1.0 if absent, 0 if malformed
     */
    private static double parseQuality(String[] parts) {
        for (int i = 1; i < parts.length; i++) {
            String param = parts[i].trim();
            if (param.startsWith("q=")) {
                try {
                    return Double.parseDouble(param.substring(2).trim());
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 1.0;
    }

    /**
     * Renders an OAI-PMH response document as HTML with the bundled oai2.xsl.
     *
     * @param doc complete OAI-PMH response document
     * @return the HTML page, or null if the stylesheet is unavailable or the transformation failed
     * @see #transformToHtml(Document, Templates)
     */
    static String transformToHtml(Document doc) {
        return transformToHtml(doc, HtmlTemplatesHolder.TEMPLATES);
    }

    /**
     * Renders an OAI-PMH response document as HTML with the given compiled stylesheet.
     *
     * <p>The stylesheet loads the metadata formats via document() from the base URL in the request element. A URI resolver answers that
     * call with the locally generated format list, so the transformation never issues HTTP requests to a URL derived from the Host header.
     *
     * @param doc complete OAI-PMH response document
     * @param templates compiled oai2.xsl; null if it could not be loaded
     * @return the HTML page, or null if the stylesheet is unavailable or the transformation failed
     * @should render the response as html
     * @should list the metadata formats without fetching them over http
     * @should return null if the stylesheet is unavailable
     */
    static String transformToHtml(Document doc, Templates templates) {
        if (templates == null) {
            return null;
        }
        try {
            Transformer transformer = templates.newTransformer();
            transformer.setURIResolver((href, base) -> {
                Element oaiPmh = Format.getOaiPmhElement("OAI-PMH");
                if (href != null && href.contains("verb=ListMetadataFormats")) {
                    oaiPmh.addContent(Format.createMetadataFormats());
                }
                return new JDOMSource(new Document(oaiPmh));
            });
            StringWriter writer = new StringWriter();
            transformer.transform(new JDOMSource(doc), new StreamResult(writer));
            return writer.toString();
        } catch (TransformerException e) {
            logger.error("Could not render OAI response as HTML, falling back to XML: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Compiles an XSLT stylesheet from the classpath.
     *
     * <p>Failures are logged and reported as null instead of thrown, so that a missing or broken stylesheet only disables the HTML
     * rendering and browsers get the XML response.
     *
     * @param resource classpath location of the stylesheet
     * @return the compiled stylesheet, or null if it is missing or cannot be compiled
     * @should return compiled templates for the bundled stylesheet
     * @should return null if the stylesheet is missing
     * @should return null if the stylesheet is invalid
     */
    static Templates compileStylesheet(String resource) {
        try (InputStream in = OaiServlet.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                logger.error("Stylesheet not found on classpath: {}; browsers will get XML", resource);
                return null;
            }
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            return factory.newTemplates(new StreamSource(in));
        } catch (IOException | TransformerConfigurationException e) {
            logger.error("Could not compile stylesheet {}; browsers will get XML: {}", resource, e.getMessage());
            return null;
        }
    }

    /**
     * Holds the compiled oai2.xsl; compiled on first use because most requests come from harvesters that never need it. TEMPLATES is
     * null if the stylesheet could not be loaded; the failure is then logged once and every browser request gets XML.
     */
    private static final class HtmlTemplatesHolder {

        private static final String STYLESHEET = "META-INF/resources/oai2.xsl";

        private static final Templates TEMPLATES = compileStylesheet(STYLESHEET);

        private HtmlTemplatesHolder() {
        }
    }

    /**
     * Checks the request against the argument rules of the OAI-PMH specification.
     *
     * @param request request being answered
     * @param handler parsed request arguments
     * @return the error element to answer with, or null if the arguments are acceptable
     * @should return badVerb if the verb is missing or repeated
     * @should return badArgument if a datestamp range is invalid
     * @should return badArgument if an argument is illegal or repeated
     * @should return badArgument if the resumption token is not exclusive
     * @should return null for an acceptable request
     */
    static Element createArgumentError(HttpServletRequest request, RequestHandler handler) {
        if (handler.getVerb() == null || isRepeated(request, "verb")) {
            return new ErrorCode().getBadVerb();
        }
        if (!checkDatestamps(handler.getFrom(), handler.getUntil())) {
            logger.trace("Invalid timestamps");
            return new ErrorCode().getBadArgument();
        }
        if (hasIllegalOrRepeatedArgument(request)) {
            logger.trace("Illegal or repeated argument");
            return new ErrorCode().getBadArgument();
        }
        if (isExclusiveResumptionTokenViolated(request)) {
            logger.trace("resumptionToken combined with other arguments");
            return new ErrorCode().getBadArgument();
        }

        return null;
    }

    /**
     * Returns whether the request carries the given argument more than once.
     *
     * @param request request being answered
     * @param argument name of the argument
     * @return true if the argument is present more than once
     */
    static boolean isRepeated(HttpServletRequest request, String argument) {
        String[] values = request.getParameterValues(argument);
        return values != null && values.length > 1;
    }

    /**
     * Returns whether the request carries an argument that the protocol does not define, or any argument twice.
     *
     * <p>The verb is checked separately, because a repeated verb is a badVerb rather than a badArgument condition.
     *
     * @param request request being answered
     * @return true if an argument is not part of the protocol or occurs more than once
     * @should return true for an unknown argument
     * @should return true for a repeated argument
     * @should return false for the arguments of the protocol
     */
    static boolean hasIllegalOrRepeatedArgument(HttpServletRequest request) {
        for (Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
            if ("verb".equals(entry.getKey())) {
                continue;
            }
            if (!PROTOCOL_ARGUMENTS.contains(entry.getKey()) || entry.getValue().length > 1) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns whether the request combines the exclusive resumptionToken argument with another one.
     *
     * <p>The specification declares resumptionToken exclusive: a request carrying it must not carry any argument
     * besides the verb. The combination is rejected before the token itself is looked at, because the request is
     * already malformed regardless of whether the token would have been valid.
     *
     * @param request request being answered
     * @return true if a resumption token is present alongside another argument
     * @should return false if only a resumption token is given
     * @should return true if another argument accompanies the resumption token
     */
    static boolean isExclusiveResumptionTokenViolated(HttpServletRequest request) {
        if (request.getParameter(PARAM_RESUMPTION_TOKEN) == null) {
            return false;
        }
        for (String parameter : request.getParameterMap().keySet()) {
            if (!"verb".equals(parameter) && !PARAM_RESUMPTION_TOKEN.equals(parameter)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Creates the error for a request whose metadata prefix could not be resolved.
     *
     * <p>A prefix that was not supplied at all is a missing argument; one that was supplied but names no known format
     * is a format the repository cannot disseminate. The specification reserves badArgument for the former case.
     *
     * @param handler request being answered
     * @return badArgument if no prefix was given, cannotDisseminateFormat otherwise
     * @should return badArgument if no prefix was given
     * @should return cannotDisseminateFormat if the prefix is unknown
     */
    static Element createUnresolvedMetadataPrefixError(RequestHandler handler) {
        if (handler.getRawMetadataPrefix() == null) {
            return new ErrorCode().getBadArgument();
        }
        return new ErrorCode().getCannotDisseminateFormat();
    }

    /**
     * Creates the request element for a badVerb or badArgument response.
     *
     * <p>The OAI-PMH specification requires the base URL of the request and nothing else in these two cases: the
     * arguments must not be echoed, because they are the ones that could not be interpreted.
     *
     * @param request request being answered
     * @return request element carrying the base URL as its only content
     * @should carry no attributes
     */
    static Element createBaseUrlOnlyRequestElement(HttpServletRequest request) {
        Element requestType = new Element("request", Format.OAI_NS);
        if (DataManager.getInstance().getConfiguration().isBaseUrlUseInRequestElement()) {
            requestType.setText(DataManager.getInstance().getConfiguration().getBaseURL());
        } else {
            requestType.setText(request.getRequestURL().toString().replace("/M2M/", "/viewer/"));
        }
        return requestType;
    }

    /**
     * Logs an exception thrown while writing the OAI response and reports whether it was a client disconnect.
     *
     * <p>Client disconnects (harvester timeouts etc.) are normal network behavior and are logged at DEBUG so they do not pollute the error log.
     * Everything else is a genuine error and is logged as such; the caller then still owes the client an error response.
     *
     * <p>The client address is passed in as the container-resolved remote address. Application code must never read {@code X-Forwarded-For} itself,
     * because that header is attacker-controlled; the reverse proxy's {@code RemoteIpValve} resolves the real client address into
     * {@code getRemoteAddr()}. Taking the address as a parameter keeps the branch unit-testable without mocking HttpServletRequest.
     *
     * @param e the exception thrown while writing the response
     * @param remoteAddr container-resolved remote address of the client
     * @param queryString query string of the request, may be null
     * @return true if the exception was a client disconnect and needs no further handling
     * @should return true and log at debug for a client abort
     * @should return false for a generic io exception
     * @should tolerate a null query string
     */
    static boolean handleOutputException(IOException e, String remoteAddr, String queryString) {
        if (isClientAbort(e)) {
            logger.debug("Client {} disconnected during OAI response for '{}': {}", remoteAddr, queryString, e.getMessage());
            return true;
        }

        logger.error(e.getMessage(), e);
        return false;
    }

    /**
     * Returns true if the given exception indicates a client disconnect (broken pipe, connection reset, ClientAbortException).
     *
     * Visibility relaxed from private to package-private so the heuristic can be unit-tested directly.
     *
     * @param e the exception to test
     * @return true if the exception is caused by a client disconnect
     * @should return true when exception class name contains ClientAbortException
     * @should return true when message contains broken pipe
     * @should return true when message contains connection reset
     * @should return false for generic IOException
     * @should be case insensitive
     */
    static boolean isClientAbort(Throwable e) {
        String simpleName = e.getClass().getSimpleName().toLowerCase();
        String message = e.toString().toLowerCase();
        return simpleName.contains("clientabortexception")
                || message.contains("broken pipe")
                || message.contains("connection reset")
                || message.contains("clientabort");
    }

    /**
     * Returns true if the connector and viewer-core Solr URLs are both configured but point to different endpoints. A single trailing slash on either
     * URL is ignored for the comparison so "http://host/solr" and "http://host/solr/" are treated as equal.
     *
     * Extracted from doGet so the mismatch logic can be unit-tested without mocking the configuration singletons.
     *
     * @param connectorSolrUrl Solr URL configured for the connector (may be null)
     * @param coreSolrUrl Solr URL configured for viewer-core (may be null)
     * @return true if both URLs are non-null and differ after stripping trailing slashes
     * @should return false when either url is null
     * @should return false when urls are equal
     * @should return false when urls differ only by trailing slash
     * @should return true when urls differ
     */
    static boolean isSolrUrlMismatch(String connectorSolrUrl, String coreSolrUrl) {
        return connectorSolrUrl != null && coreSolrUrl != null
                && !StringUtils.stripEnd(connectorSolrUrl, "/").equals(StringUtils.stripEnd(coreSolrUrl, "/"));
    }

    /**
     * <p>
     * checkDatestamps.
     * </p>
     *
     * @param from a {@link java.lang.String} object.
     * @param until a {@link java.lang.String} object.
     * @return false if from after until; true otherwise
     * @should return false if from is not well formed
     * @should return false if until is not well formed
     * @should return false if from after until
     * @should return true if from and until correct
     * @should return false if from and until different types
     * @should return true if only one datestamp given
     */
    public static boolean checkDatestamps(String from, String until) {
        boolean fromJustDate = false;
        boolean untilJustDate = false;
        LocalDateTime ldtFrom = null;
        LocalDateTime ldtUntil = null;
        if (from != null) {
            if (from.contains("T")) {
                // Date/time
                try {
                    ldtFrom = LocalDateTime.parse(from, Utils.FORMATTER_ISO8601_DATETIME_WITH_OFFSET);
                } catch (DateTimeParseException e) {
                    logger.warn(e.getMessage());
                    return false;
                }
            } else {
                // Just date
                try {
                    ldtFrom = LocalDate.parse(from, Utils.FORMATTER_ISO8601_DATE).atStartOfDay();
                    fromJustDate = true;
                } catch (DateTimeParseException e) {
                    logger.warn(e.getMessage());
                    return false;
                }
            }
        }
        if (until != null) {
            if (until.contains("T")) {
                // Date/time
                try {
                    ldtUntil = LocalDateTime.parse(until, Utils.FORMATTER_ISO8601_DATETIME_WITH_OFFSET);
                } catch (DateTimeParseException e) {
                    logger.warn(e.getMessage());
                    return false;
                }
            } else {
                // Just date
                try {
                    ldtUntil = LocalDate.parse(until, Utils.FORMATTER_ISO8601_DATE).atStartOfDay();
                    untilJustDate = true;
                } catch (DateTimeParseException e) {
                    logger.warn(e.getMessage());
                    return false;
                }
            }
        }
        // Different types not allowed
        if (from != null && until != null && fromJustDate != untilJustDate) {
            return false;
        }
        if (ldtFrom != null && ldtUntil != null) {
            try {
                return !ldtFrom.isAfter(ldtUntil);
            } catch (DateTimeParseException e) {
                logger.warn(e.getMessage());
                return false;
            }
        }

        return true;
    }

    /** {@inheritDoc} */
    @Override
    public void doPost(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        try {
            doGet(request, response);
        } catch (IOException | ServletException e) {
            try {
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
            } catch (IOException e1) {
                logger.error(e1.getMessage());
            }
        }
    }
}
