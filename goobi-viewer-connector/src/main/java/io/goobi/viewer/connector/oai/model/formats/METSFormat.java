/*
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
package io.goobi.viewer.connector.oai.model.formats;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpStatus;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.Namespace;

import io.goobi.viewer.connector.DataManager;
import io.goobi.viewer.connector.oai.RequestHandler;
import io.goobi.viewer.connector.oai.enums.Metadata;
import io.goobi.viewer.connector.oai.model.ErrorCode;
import io.goobi.viewer.connector.utils.Utils;
import io.goobi.viewer.connector.utils.XmlConstants;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.solr.SolrConstants;

/**
 * METS
 */
public class METSFormat extends Format {

    private static final Logger logger = LogManager.getLogger(METSFormat.class);

    private static final String METS_FILTER_QUERY = " +(+" + SolrConstants.SOURCEDOCFORMAT + ":METS " + "-" + SolrConstants.DATEDELETED + ":*)";

    /** HTTP timeout for document resolver requests, in ms (mirrors NetTools.HTTP_TIMEOUT). */
    private static final int HTTP_TIMEOUT = 30000;

    static final Namespace METS_NS = Namespace.getNamespace(Metadata.METS.getMetadataNamespacePrefix(), Metadata.METS.getMetadataNamespaceUri());
    static final Namespace MODS_NS = Namespace.getNamespace("mods", "http://www.loc.gov/mods/v3");
    static final Namespace DV_NS = Namespace.getNamespace("dv", "http://dfg-viewer.de/");
    static final Namespace XLINK_NS = Namespace.getNamespace("xlink", "http://www.w3.org/1999/xlink");

    private List<String> setSpecFields =
            DataManager.getInstance().getConfiguration().getSetSpecFieldsForMetadataFormat(Metadata.METS.getMetadataPrefix());

    /** {@inheritDoc} */
    @Override
    public Element createListIdentifiers(RequestHandler handler, int firstVirtualRow, int firstRawRow, int numRows, String versionDiscriminatorField,
            String filterQuerySuffix) throws SolrServerException, IOException {
        Map<String, String> datestamp = Utils.filterDatestampFromRequest(handler);

        Element xmlListIdentifiers = new Element("ListIdentifiers", OAI_NS);

        List<String> fieldList = new ArrayList<>(Arrays.asList(IDENTIFIER_FIELDS));
        fieldList.addAll(Arrays.asList(DATE_FIELDS));
        fieldList.addAll(setSpecFields);

        QueryResponse qr;
        long totalVirtualHits;
        int virtualHitCount = 0;
        long totalRawHits;

        // One OAI record for each record proper
        qr = DataManager.getInstance()
                .getSearchIndex()
                .getListIdentifiers(datestamp, firstRawRow, numRows, METS_FILTER_QUERY, fieldList, null, filterQuerySuffix);
        if (qr.getResults().isEmpty()) {
            return new ErrorCode().getNoRecordsMatch();
        }
        totalRawHits = qr.getResults().getNumFound();
        totalVirtualHits = totalRawHits;
        for (SolrDocument doc : qr.getResults()) {
            Element header = getHeader(doc, null, handler, null, setSpecFields, filterQuerySuffix);
            xmlListIdentifiers.addContent(header);
            virtualHitCount++;
        }

        // Create resumption token
        if (totalRawHits > firstRawRow + numRows) {
            Element resumption = createResumptionTokenAndElement(totalVirtualHits, totalRawHits, firstVirtualRow + virtualHitCount,
                    firstRawRow + numRows, firstVirtualRow, handler);
            xmlListIdentifiers.addContent(resumption);
        }

        return xmlListIdentifiers;
    }

    /** {@inheritDoc} */
    @Override
    public Element createListRecords(RequestHandler handler, int firstVirtualRow, int firstRawRow, int numRows, String versionDiscriminatorField,
            String filterQuerySuffix) throws IOException, SolrServerException {
        List<String> fieldList = new ArrayList<>(Arrays.asList(IDENTIFIER_FIELDS));
        fieldList.addAll(Arrays.asList(DATE_FIELDS));
        fieldList.addAll(setSpecFields);
        QueryResponse qr =
                solr.getListRecords(Utils.filterDatestampFromRequest(handler), firstRawRow, numRows, false, METS_FILTER_QUERY, filterQuerySuffix,
                        fieldList, null);
        if (qr.getResults().isEmpty()) {
            return new ErrorCode().getNoRecordsMatch();
        }

        return generateMetsRecords(qr.getResults(), qr.getResults().getNumFound(), firstRawRow, numRows, handler, "ListRecords", setSpecFields,
                filterQuerySuffix);
    }

    /**
     * {@inheritDoc}
     *
     * @should return cannotDisseminateFormat if record not mets
     */
    @Override
    public Element createGetRecord(RequestHandler handler, String filterQuerySuffix) {
        logger.trace("createGetRecord");
        if (handler.getIdentifier() == null) {
            return new ErrorCode().getBadArgument();
        }
        List<String> fieldList = new ArrayList<>(Arrays.asList(IDENTIFIER_FIELDS));
        fieldList.addAll(Arrays.asList(DATE_FIELDS));
        fieldList.add(SolrConstants.SOURCEDOCFORMAT);
        fieldList.addAll(setSpecFields);
        try {
            SolrDocument doc = solr.getListRecord(handler.getIdentifier(), fieldList, filterQuerySuffix);
            if (doc == null) {
                logger.debug("Record not found in index: {}", handler.getIdentifier());
                return new ErrorCode().getIdDoesNotExist();
            }
            // The lookup above matches by identifier only, so a record in a different source format (e.g. LIDO) could be returned. Refuse to
            // disseminate it as METS instead of wrapping foreign content in a <mets> root element.
            if (!"METS".equals(doc.getFieldValue(SolrConstants.SOURCEDOCFORMAT))) {
                return new ErrorCode().getCannotDisseminateFormat();
            }
            return generateMetsRecords(Collections.singletonList(doc), 1L, 0, 1, handler, "GetRecord", setSpecFields, filterQuerySuffix);
        } catch (IOException | SolrServerException e) {
            logger.error(e.getMessage());
            return new ErrorCode().getIdDoesNotExist();
        }
    }

    /**
     * Creates a list of METS documents for the given Solr document list.
     * 
     * @param records Solr documents of the current batch
     * @param totalHits total number of hits for the request
     * @param firstRow index of the first record of the current batch
     * @param numRows maximum number of records per batch
     * @param handler OAI-PMH request handler
     * @param recordType "GetRecord" or "ListRecords"
     * @param setSpecFields Solr fields whose values are added as setSpec elements
     * @param filterQuerySuffix Filter query suffix for the client's session
     * @return {@link Element}
     * @throws JDOMException if the XML cannot be parsed
     * @throws SolrServerException if the Solr server returns an error
     */
    private static Element generateMetsRecords(List<SolrDocument> records, long totalHits, int firstRow, final int numRows, RequestHandler handler,
            String recordType, List<String> setSpecFields, String filterQuerySuffix) throws SolrServerException {
        logger.trace("generateMetsRecords");

        Element xmlListRecords = new Element(recordType, OAI_NS);

        // All records are fetched from the same document resolver host, so the SSRF check and the (DNS-pinned) HTTP client are set up once per
        // batch and reused across the loop. This avoids building a fresh connection pool and resolving DNS for every single record, which caused a
        // load spike (sockets piling up in TIME_WAIT) during large harvests.
        String resolverBaseUrl = DataManager.getInstance().getConfiguration().getDocumentResolverUrl();
        RequestConfig requestConfig = RequestConfig.custom()
                .setSocketTimeout(HTTP_TIMEOUT)
                .setConnectTimeout(HTTP_TIMEOUT)
                .setConnectionRequestTimeout(HTTP_TIMEOUT)
                .build();
        NetTools.validateOutboundUrl(resolverBaseUrl);
        try (CloseableHttpClient httpClient = NetTools.buildHttpClientForUrl(resolverBaseUrl, requestConfig)) {
            for (SolrDocument doc : records) {
                String pi = (String) doc.getFieldValue(SolrConstants.PI_TOPSTRUCT);
                if (pi == null) {
                    pi = (String) doc.getFieldValue(SolrConstants.PI);
                }
                if (pi == null) {
                    xmlListRecords.addContent(new ErrorCode().getIdDoesNotExist());
                    continue;
                }
                String url = new StringBuilder(resolverBaseUrl).append(pi).toString();
                String xml = null;
                try {
                    xml = fetchMetsXml(httpClient, url);
                } catch (HTTPException | IOException e) {
                    logger.error("Could not retrieve METS: {}", url);
                    xmlListRecords.addContent(new ErrorCode().getIdDoesNotExist());
                    continue;
                }

                if (StringUtils.isEmpty(xml)) {
                    logger.error("METS document is empty: {}", url);
                    xmlListRecords.addContent(new ErrorCode().getIdDoesNotExist());
                    continue;
                }

                Element eleRecord = generateMetsRecord(xml, doc, handler, setSpecFields, filterQuerySuffix);
                if (eleRecord != null) {
                    xmlListRecords.addContent(eleRecord);
                } else {
                    xmlListRecords.addContent(new ErrorCode().getIdDoesNotExist());
                }
            }
        } catch (IOException e) {
            // Thrown only when closing the shared HTTP client fails; the per-record fetches handle their own errors above.
            logger.error("Error closing HTTP client: {}", e.getMessage());
        }

        // Create resumption token
        int useNumRows = numRows;
        if (records.size() < useNumRows) {
            useNumRows = records.size();
        }
        if (totalHits > firstRow + useNumRows) {
            Element resumption = createResumptionTokenAndElement(totalHits, firstRow + useNumRows, firstRow, handler);
            xmlListRecords.addContent(resumption);
        }

        return xmlListRecords;
    }

    /**
     * Fetches a single METS document via HTTP GET using the given, already-built and SSRF-validated HTTP client. Mirrors the response handling of
     * {@link NetTools#getWebContentGET(String, int)} but reuses the shared client instead of creating a new one per call.
     *
     * @param httpClient Shared {@link CloseableHttpClient} to execute the request with
     * @param url URL of the METS document
     * @return the METS document as a string
     * @throws IOException if the request fails
     * @throws HTTPException if the response status code is not 200
     */
    private static String fetchMetsXml(CloseableHttpClient httpClient, String url) throws IOException, HTTPException {
        HttpGet get = new HttpGet(url);
        try (CloseableHttpResponse response = httpClient.execute(get)) {
            int code = response.getStatusLine().getStatusCode();
            if (code == HttpStatus.SC_OK) {
                return EntityUtils.toString(response.getEntity(), StringTools.DEFAULT_ENCODING);
            }
            throw new HTTPException(code, response.getStatusLine().getReasonPhrase());
        }
    }

    /**
     *
     * @param xml METS document of the record as an XML string
     * @param doc Solr document of the record
     * @param handler OAI-PMH request handler
     * @param setSpecFields Solr fields whose values are added as setSpec elements
     * @param filterQuerySuffix filter query suffix for the client's session
     * @return {@link Element}
     * @throws SolrServerException if the Solr server returns an error
     * @should generate element correctly
     * @should return null if xml empty
     */
    static Element generateMetsRecord(String xml, SolrDocument doc, RequestHandler handler, List<String> setSpecFields, String filterQuerySuffix)
            throws SolrServerException {
        logger.trace("generateMetsRecord");
        if (StringUtils.isEmpty(xml)) {
            return null;
        }

        try {
            org.jdom2.Document metsFile = XmlTools.getDocumentFromString(xml, null);
            Element metsRoot = metsFile.getRootElement();
            Element newMetsRoot = new Element(Metadata.METS.getMetadataPrefix(), METS_NS);
            newMetsRoot.addNamespaceDeclaration(XSI_NS);
            newMetsRoot.addNamespaceDeclaration(MODS_NS);
            newMetsRoot.addNamespaceDeclaration(DV_NS);
            newMetsRoot.addNamespaceDeclaration(XLINK_NS);
            newMetsRoot.setAttribute("schemaLocation",
                    "http://www.loc.gov/mods/v3 http://www.loc.gov/standards/mods/v3/mods-3-3.xsd http://www.loc.gov/METS/ http://www.loc.gov/standards/mets/version17/mets.v1-7.xsd",
                    XSI_NS);
            if (metsRoot.getAttributeValue(XmlConstants.ATT_NAME_OBJID) != null) {
                newMetsRoot.setAttribute(XmlConstants.ATT_NAME_OBJID, metsRoot.getAttributeValue(XmlConstants.ATT_NAME_OBJID));
            }
            newMetsRoot.addContent(metsRoot.cloneContent());

            Element eleRecord = new Element(XmlConstants.ELE_NAME_RECORD, OAI_NS);
            Element header = getHeader(doc, null, handler, null, setSpecFields, filterQuerySuffix);
            eleRecord.addContent(header);
            Element metadata = new Element(XmlConstants.ELE_NAME_METADATA, OAI_NS);
            metadata.addContent(newMetsRoot);
            eleRecord.addContent(metadata);

            return eleRecord;
        } catch (IOException | JDOMException e) {
            logger.error("{}", e.getMessage());
            logger.trace(xml);
            return null;
        }
    }

    /* (non-Javadoc)
     * @see io.goobi.viewer.connector.oai.model.formats.AbstractFormat#getTotalHits(java.util.Map, java.lang.String, java.lang.String)
     */
    /** {@inheritDoc} */
    @Override
    public long getTotalHits(Map<String, String> params, String versionDiscriminatorField, String filterQuerySuffix)
            throws IOException, SolrServerException {
        return solr.getTotalHitNumber(params, false, METS_FILTER_QUERY, null, filterQuerySuffix);
    }

}
