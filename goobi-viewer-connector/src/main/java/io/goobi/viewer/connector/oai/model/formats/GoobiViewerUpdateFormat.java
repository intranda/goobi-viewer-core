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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.common.SolrDocument;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.json.JSONArray;
import org.json.JSONObject;

import io.goobi.viewer.connector.DataManager;
import io.goobi.viewer.connector.oai.RequestHandler;
import io.goobi.viewer.connector.oai.enums.Metadata;
import io.goobi.viewer.connector.oai.model.ErrorCode;
import io.goobi.viewer.connector.utils.Utils;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.HTTPException;
import io.goobi.viewer.solr.SolrConstants;

/**
 * Crowdsourcing and overview page data.
 */
public class GoobiViewerUpdateFormat extends Format {

    private static final Logger logger = LogManager.getLogger(GoobiViewerUpdateFormat.class);

    private static final String URL_PARAM_FROM = "&from=";
    private static final String URL_PARAM_UNTIL = "&until=";

    /**
     * Returns the from and until parameters of the given request for the harvest URL, each value URL-encoded.
     *
     * @param handler OAI request
     * @return parameters, each starting with an ampersand; empty if the request has neither
     * @should encode the values
     */
    static String dateParams(RequestHandler handler) {
        StringBuilder sb = new StringBuilder();
        if (handler.getFrom() != null) {
            sb.append(URL_PARAM_FROM).append(URLEncoder.encode(handler.getFrom(), StandardCharsets.UTF_8));
        }
        if (handler.getUntil() != null) {
            sb.append(URL_PARAM_UNTIL).append(URLEncoder.encode(handler.getUntil(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    /**
     * Returns the identifier parameter for the harvest URL, with the value URL-encoded.
     *
     * @param identifier record identifier
     * @return parameter starting with an ampersand
     * @should encode the identifier
     */
    static String identifierParam(String identifier) {
        return "&identifier=" + URLEncoder.encode(identifier, StandardCharsets.UTF_8);
    }

    /** {@inheritDoc} */
    @Override
    public Element createListRecords(RequestHandler handler, int firstVirtualRow, int firstRawRow, int numRows, String versionDiscriminatorField,
            String filterQuerySuffix) throws IOException, SolrServerException {
        StringBuilder sbUrl = new StringBuilder(100);
        sbUrl.append(DataManager.getInstance().getConfiguration().getHarvestUrl()).append("?action=");
        switch (handler.getMetadataPrefix()) {
            case IV_OVERVIEWPAGE:
                sbUrl.append("getlist_overviewpage");
                break;
            case IV_CROWDSOURCING:
                sbUrl.append("getlist_crowdsourcing");
                break;
            default:
                return new ErrorCode().getBadArgument();
        }
        sbUrl.append(dateParams(handler));
        sbUrl.append("&first=").append(firstVirtualRow).append("&pageSize=").append(numRows);

        try {
            String rawJSON = NetTools.getWebContentGET(sbUrl.toString());
            JSONArray jsonArray = null;
            long totalHits = 0;
            if (StringUtils.isNotEmpty(rawJSON)) {
                jsonArray = new JSONArray(rawJSON);
                totalHits = (int) jsonArray.get(0);
                jsonArray.remove(0);
            }
            if (totalHits == 0) {
                return new ErrorCode().getNoRecordsMatch();
            }
            return generateGoobiViewerUpdates(jsonArray, totalHits, firstVirtualRow, numRows, handler, "ListRecords");
        } catch (HTTPException e) {
            throw new IOException(e.getCode() + ": " + e.getMessage());
        }
    }

    /** {@inheritDoc} */
    @Override
    public Element createGetRecord(RequestHandler handler, String filterQuerySuffix) {
        logger.trace("createGetRecord: {}", handler.getIdentifier());
        if (handler.getIdentifier() == null) {
            return new ErrorCode().getBadArgument();
        }
        try {
            StringBuilder sbUrlRoot = new StringBuilder(DataManager.getInstance().getConfiguration().getHarvestUrl()).append('?');
            sbUrlRoot.append(dateParams(handler)).append(identifierParam(handler.getIdentifier())).append("&action=");
            String urlRoot = sbUrlRoot.toString();
            switch (handler.getMetadataPrefix()) {
                case IV_OVERVIEWPAGE:
                    if (Utils.getHttpResponseStatus(urlRoot + "snoop_overviewpage") != 200) {
                        logger.trace("Overview page not found for {}", handler.getIdentifier());
                        return new ErrorCode().getCannotDisseminateFormat();
                    }
                    break;
                case IV_CROWDSOURCING:
                    if (Utils.getHttpResponseStatus(urlRoot + "snoop_cs") != 200) {
                        logger.trace("Crowdsourcing not found for {}", handler.getIdentifier());
                        return new ErrorCode().getCannotDisseminateFormat();
                    }
                    break;
                default:
                    logger.trace("Unknown metadata format: {}", handler.getMetadataPrefix().getMetadataPrefix());
                    return new ErrorCode().getCannotDisseminateFormat();
            }
            JSONArray jsonArray = new JSONArray();
            JSONObject jsonObj = new JSONObject();
            jsonObj.put("id", handler.getIdentifier());
            jsonArray.put(jsonObj);
            return generateGoobiViewerUpdates(jsonArray, 1L, 0, 1, handler, "GetRecord");
        } catch (IOException e) {
            return new ErrorCode().getIdDoesNotExist();
        }
    }

    /**
     * Creates a list of overview page documents for the given Solr document list.
     * 
     * @param jsonArray update entries, each with the record identifier (id) and update timestamp (du)
     * @param totalHits total number of hits for the request
     * @param firstRow index of the first record of the current batch
     * @param numRows maximum number of records per batch
     * @param handler OAI-PMH request handler
     * @param recordType "GetRecord" or "ListRecords"
     * @return {@link Element}
     * @throws IOException if an I/O error occurs
     */
    private Element generateGoobiViewerUpdates(JSONArray jsonArray, long totalHits, int firstRow, final int numRows, RequestHandler handler,
            String recordType) throws IOException {
        if (jsonArray == null) {
            throw new IllegalArgumentException("jsonArray may not be null");
        }
        if (handler.getMetadataPrefix() == null) {
            throw new IllegalArgumentException("metadataPrefix may not be null");
        }
        logger.trace("generateIntrandaViewerUpdates: {}", handler.getMetadataPrefix().getMetadataPrefix());

        Namespace nsOverviewPage =
                Namespace.getNamespace(Metadata.IV_OVERVIEWPAGE.getMetadataNamespacePrefix(), Metadata.IV_OVERVIEWPAGE.getMetadataNamespaceUri());
        Namespace nsCrowdsourcingUpdates =
                Namespace.getNamespace(Metadata.IV_CROWDSOURCING.getMetadataNamespacePrefix(), Metadata.IV_CROWDSOURCING.getMetadataNamespaceUri());
        Element xmlListRecords = new Element(recordType, OAI_NS);

        StringBuilder sbUrlRoot = new StringBuilder(DataManager.getInstance().getConfiguration().getHarvestUrl()).append('?');
        sbUrlRoot.append(dateParams(handler));
        String urlRoot = sbUrlRoot.toString();
        for (int i = 0; i < jsonArray.length(); ++i) {
            JSONObject jsonObj = (JSONObject) jsonArray.get(i);
            String identifier = (String) jsonObj.get("id");

            Element eleRecord = new Element("record", OAI_NS);
            xmlListRecords.addContent(eleRecord);

            // Header
            Element header = new Element("header", OAI_NS);

            Element eleIdentifier = new Element("identifier", OAI_NS);
            eleIdentifier.setText(identifier);
            header.addContent(eleIdentifier);

            // datestamp
            Long timestamp = null;
            try {
                timestamp = (Long) jsonObj.get("du");
            } catch (ClassCastException e) {
                timestamp = Long.valueOf((Integer) jsonObj.get("du"));
            }
            if (timestamp == null) {
                timestamp = 0L;
            }
            Element eleDatestamp = new Element("datestamp", OAI_NS);
            // long untilTimestamp = RequestHandler.getUntilTimestamp(handler.getUntil());
            eleDatestamp.setText(Utils.parseDate(timestamp));
            header.addContent(eleDatestamp);

            eleRecord.addContent(header);

            Element metadata = new Element("metadata", OAI_NS);
            try {
                // Add process ID, if available
                String processId = null;
                StringBuilder sb = new StringBuilder();
                sb.append(SolrConstants.PI).append(':').append(identifier);
                try {
                    SolrDocument doc = solr.getFirstDoc(sb.toString(), Collections.singletonList("MD_PROCESSID"));
                    if (doc != null) {
                        processId = (String) doc.getFirstValue("MD_PROCESSID");
                    }
                } catch (SolrServerException e) {
                    logger.error(e.getMessage(), e);
                }
                if (processId != null) {
                    Element eleId = new Element("processId", nsOverviewPage);
                    eleId.setText(processId);
                    metadata.addContent(eleId);
                }

                // Add dataset URL
                String url = urlRoot + identifierParam(identifier) + "&action=";
                switch (handler.getMetadataPrefix()) {
                    case IV_OVERVIEWPAGE:
                        Element eleUrl = new Element("url", nsOverviewPage);
                        eleUrl.setText(url + "get_overviewpage");
                        metadata.addContent(eleUrl);
                        break;
                    case IV_CROWDSOURCING:
                        eleUrl = new Element("url", nsCrowdsourcingUpdates);
                        eleUrl.setText(url + "get_cs");
                        metadata.addContent(eleUrl);
                        break;
                    default:
                        break;
                }
                eleRecord.addContent(metadata);
            } catch (UnsupportedOperationException e) {
                logger.error(e.getMessage(), e);
                xmlListRecords.addContent(new ErrorCode().getCannotDisseminateFormat());
            }
        }

        // Create resumption token
        int useNumRows = numRows;
        if (jsonArray.length() < useNumRows) {
            useNumRows = jsonArray.length();
        }
        if (totalHits > firstRow + useNumRows) {
            Element resumption = createResumptionTokenAndElement(totalHits, firstRow + useNumRows, firstRow, handler);
            xmlListRecords.addContent(resumption);
        }

        return xmlListRecords;
    }

    /* (non-Javadoc)
     * @see io.goobi.viewer.connector.oai.model.formats.AbstractFormat#getTotalHits(java.util.Map, java.lang.String, java.lang.String)
     */
    /** {@inheritDoc} */
    @Override
    public long getTotalHits(Map<String, String> params, String versionDiscriminatorField, String filterQuerySuffix)
            throws IOException, SolrServerException {
        String url = DataManager.getInstance().getConfiguration().getHarvestUrl() + "?action=getlist_" + params.get("metadataPrefix").substring(3);
        try {
            String rawJSON = NetTools.getWebContentGET(url);
            if (StringUtils.isNotEmpty(rawJSON)) {
                JSONArray jsonArray = new JSONArray(rawJSON);
                return Long.valueOf((int) jsonArray.get(0));
            }
        } catch (HTTPException e) {
            throw new IOException(e.getCode() + ": " + e.getMessage());
        }

        return 0;
    }

}
