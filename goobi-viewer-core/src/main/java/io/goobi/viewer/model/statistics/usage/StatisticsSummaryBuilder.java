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
package io.goobi.viewer.model.statistics.usage;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.ws.rs.WebApplicationException;

/**
 * Class collecting usage statistics data for a number of days to provide an overall summary for output.
 * 
 * @author Florian Alpers
 */
public class StatisticsSummaryBuilder {

    private final Logger logger = LogManager.getLogger(StatisticsSummaryBuilder.class);

    /**
     * The SOLR interface from which to query the usage statistics.
     */
    private final IndexAccess searchIndex;

    /**
     * Constructor using instances from {@link DataManager}.
     */
    public StatisticsSummaryBuilder() {
        // Usage statistics documents carry no access condition; callers are token-authorized statistics clients
        this(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION));
    }

    /**
     * Default constructor.
     * 
     * @param searchIndex the {@link IndexAccess} to set
     */
    public StatisticsSummaryBuilder(IndexAccess searchIndex) {
        this.searchIndex = searchIndex;
    }

    /**
     * Collect usage statistics from SOLR in a {@link StatisticsSummary}.
     * 
     * @param filter a {@link StatisticsSummaryFilter} to filter results
     * @return a {@link StatisticsSummary}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @should filter results
     */
    public StatisticsSummary loadSummary(StatisticsSummaryFilter filter) throws IndexUnreachableException, PresentationException {
        return loadFromSolr(filter);
    }

    /**
     *
     * @param filter filter criteria for the Solr query
     * @return {@link StatisticsSummary}
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    private StatisticsSummary loadFromSolr(StatisticsSummaryFilter filter) throws IndexUnreachableException, PresentationException {
        List<String> identifiersToInclude = getFilteredIdentifierList(filter);
        if (filter.hasFilterQuery() && identifiersToInclude.isEmpty()) {
            throw new WebApplicationException("No records found matching filter " + filter.getFilterQuery());
        }
        List<String> fields = new ArrayList<>(getFieldListForRecords(identifiersToInclude));
        if (!fields.isEmpty()) {
            fields.add(StatisticsLuceneFields.DATE);
        }
        SolrDocumentList docs =
                // search(getSolrQuery(filter), fields);
                this.searchIndex.search(getSolrQuery(filter), fields);
        return docs.stream().reduce(StatisticsSummary.empty(), this::add, StatisticsSummary::add);
    }

    /**
     *
     * @param s the accumulated summary to add to
     * @param d the Solr document to extract statistics from
     * @return {@link StatisticsSummary}
     */
    private StatisticsSummary add(StatisticsSummary s, SolrDocument d) {
        StatisticsSummary s2 = getStatisticsFromSolrDoc(d);
        return s.add(s2);
    }

    /**
     *
     * @param doc the Solr document containing record request count fields
     * @return {@link StatisticsSummary}
     */
    @SuppressWarnings("unchecked")
    private StatisticsSummary getStatisticsFromSolrDoc(SolrDocument doc) {
        Long[] counts = new Long[] { 0L, 0L, 0L, 0L, 0L, 0L };
        for (String fieldName : doc.getFieldNames()) {
            if (fieldName.startsWith(StatisticsLuceneFields.RECORD_STATISTICS_PREFIX)) {
                try {
                    List<Long> values = (List<Long>) doc.getFieldValue(fieldName);
                    for (int i = 0; i < counts.length; i++) {
                        counts[i] += values.get(i);
                    }
                } catch (ClassCastException e) {
                    logger.warn("Envountered solr doc field of unexcepted type: '{}' : '{}'", fieldName, doc.getFieldValue(fieldName));
                }
            }
        }

        Map<RequestType, RequestTypeSummary> map = new EnumMap<>(RequestType.class);
        LocalDate date = getDate(doc);
        for (int i = 0; i < counts.length; i += 2) {
            RequestType type = RequestType.getTypeForTotalCountIndex(i);
            long total = counts[i];
            long unique = counts[i + 1];
            map.put(type, new RequestTypeSummary(total, unique, date, date));
        }
        return new StatisticsSummary(map);
    }

    private static LocalDate getDate(SolrDocument doc) {
        if (doc.containsKey(StatisticsLuceneFields.DATE)) {
            Date date = (Date) doc.getFieldValue(StatisticsLuceneFields.DATE);
            return new Timestamp(date.getTime()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        }
        return null;
    }

    /**
     *
     * @param identifiersToInclude list of record identifiers to build field names for
     * @return List<String> (immutable!)
     */
    private static List<String> getFieldListForRecords(List<String> identifiersToInclude) {
        return identifiersToInclude.stream().map(StatisticsLuceneFields::getFieldName).toList();
    }

    private static String getSolrQuery(StatisticsSummaryFilter filter) {
        StringBuilder sb = new StringBuilder();
        sb.append("+").append(SolrConstants.DOCTYPE).append(":").append(StatisticsLuceneFields.USAGE_STATISTICS_DOCTYPE);

        if (filter.isDateRange()) {
            sb.append(" +")
                    .append(StatisticsLuceneFields.DATE)
                    .append(":")
                    .append("[")
                    .append(StatisticsLuceneFields.SOLR_DATE_FORMATTER.format(filter.getStartDate().atStartOfDay()))
                    .append(" TO ")
                    .append(StatisticsLuceneFields.SOLR_DATE_FORMATTER.format(filter.getEndDate().atStartOfDay()))
                    .append("]");
        } else if (filter.hasStartDateRestriction()) {
            sb.append(" +")
                    .append(StatisticsLuceneFields.DATE)
                    .append(":")
                    .append("\"")
                    .append(StatisticsLuceneFields.SOLR_DATE_FORMATTER.format(filter.getStartDate().atStartOfDay()))
                    .append("\"");
        }
        return sb.toString();
    }

    /**
     *
     * @param filter filter providing the Solr query to resolve record identifiers
     * @return List<String>
     * @throws IndexUnreachableException if the index cannot be reached
     * @should extract pi from filter correctly
     */
    List<String> getFilteredIdentifierList(StatisticsSummaryFilter filter) throws IndexUnreachableException {
        List<String> identifiersToInclude = new ArrayList<>();
        if (StringUtils.isNotBlank(filter.getFilterQuery())) {
            try {
                String completeFilter = "+({}) +(ISWORK:true ISANCHOR:true DOCTYPE:GROUP)".replace("{}", filter.getFilterQuery());
                identifiersToInclude.addAll(
                        //search(completeFilter, Collections.singletonList(SolrConstants.PI))
                        this.searchIndex.search(completeFilter, Collections.singletonList(SolrConstants.PI))
                                .stream()
                                .map(doc -> doc.getFieldValue(SolrConstants.PI).toString())
                                .toList());
            } catch (PresentationException e) {
                throw new IndexUnreachableException(e.toString());
            }
        }
        return identifiersToInclude;
    }
}
