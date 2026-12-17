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
package io.goobi.viewer.model.search;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.exceptions.ViewerConfigurationException;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.QueryInput;
import io.goobi.viewer.solr.access.RejectedQueryException;
import jakarta.mail.MessagingException;

/**
 * Sends email notifications to users when new search hits appear for their saved searches.
 */
public class SearchHitsNotifier {

    private static final Logger logger = LogManager.getLogger(SearchHitsNotifier.class);

    /**
     * Sends a notification for every saved search with notifications enabled that has new hits since the last run.
     *
     * <p>A saved search whose query the index access does not accept is skipped, and the next one is processed.
     *
     * @return debug text
     * @throws DAOException if any.
     * @throws PresentationException if any.
     * @throws IndexUnreachableException if any.
     * @throws ViewerConfigurationException if any.
     * @should continue with the next saved search if the index access rejects one
     */
    public String sendNewHitsNotifications() throws DAOException, PresentationException, IndexUnreachableException, ViewerConfigurationException {
        logger.trace("sendNewHitsNotifications");
        Map<String, String> filters = new HashMap<>();
        filters.put("newHitsNotification", "1");
        long searchCount = DataManager.getInstance().getDao().getSearchCount(null, filters);
        logger.info("Found {} saved searches with notifications enabled.", searchCount);
        int pageSize = 100;

        StringBuilder sbDebug = new StringBuilder();
        for (int i = 0; i < searchCount; i += pageSize) {
            logger.debug("Getting searches {}-{}", i, i + pageSize);
            List<Search> searches = DataManager.getInstance().getDao().getSearches(null, i, pageSize, null, false, filters);
            for (Search search : searches) {
                // TODO access condition filters for each user
                List<SearchHit> newHits;
                try {
                    newHits = getNewHits(search);
                } catch (RejectedQueryException e) {
                    logger.warn("Saved search {} skipped: the index access does not accept its query.", search.getId());
                    continue;
                }
                if (!newHits.isEmpty()) {
                    String email = search.getOwner().getEmail();
                    sendEmailNotification(newHits, search.getName(), email);
                    DataManager.getInstance().getDao().updateSearch(search);
                }
            }
        }

        return sbDebug.toString();
    }

    /**
     * @param newHits list of new search hits to include in notification
     * @param searchName name of the saved search
     * @param address email address to send the notification to
     */
    private static void sendEmailNotification(List<SearchHit> newHits, String searchName, String address) {
        StringBuilder sb = new StringBuilder();
        sb.append("<table>");
        int count = 0;
        for (SearchHit newHit : newHits) {
            logger.trace("New hit: {}", newHit.getBrowseElement().getPi());
            count++;
            sb.append(newHit.generateNotificationFragment(count));
        }
        sb.append("</table>");

        // TODO Send notification
        String subject = ViewerResourceBundle.getTranslation("user_mySearches_notificationMailSubject", null);
        subject = subject.replace("{0}", searchName);
        String body = ViewerResourceBundle.getTranslation("user_mySearches_notificationMailBody", null);
        body = body.replace("{0}", searchName);
        body = body.replace("{1}", sb.toString());
        body = body.replace("{2}", "Goobi viewer");

        if (StringUtils.isNotEmpty(address)) {
            try {
                NetTools.postMail(Collections.singletonList(address), null, null, subject, body);
            } catch (UnsupportedEncodingException | MessagingException e) {
                logger.error(e.getMessage(), e);
            }
        }

    }

    /**
     * Executes the given search. If after {@link Search#execute(SearchFacets, Map, int, java.util.Locale, boolean, SearchAggregationType) execution}
     * the {@link Search#getHitsCount()} is larger than {@link Search#getLastHitsCount()} the newest (hitsCount - lastHitsCount) hits are returned and
     * the lastHitsCount of the search is updated
     *
     * <p>A search whose stored query carries syntax that clients may no longer send (see {@link QueryInput#requireNoLocalParams(String)}) is
     * skipped: it yields no hits and its last hit count stays unchanged. Date item conditions in the form of earlier versions are rewritten
     * before the check.
     *
     * @param search the saved search to execute and compare against last hit count
     * @return A list of new hits (based on {@link Search#getLastHitsCount()}
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws DAOException if a database error occurs
     * @throws ViewerConfigurationException if an essential configuration element is missing
     * @should return new hits when count exceeds last hits count
     * @should report open work among new hits of saved search with empty hit list
     * @should not report inaccessible work
     * @should skip search whose stored query carries local parameters
     * @should accept stored query with legacy date item join
     */
    public List<SearchHit> getNewHits(Search search)
            throws PresentationException, IndexUnreachableException, DAOException, ViewerConfigurationException {
        try {
            QueryInput.requireNoLocalParams(SearchHelper.withoutLegacyDateItemJoins(search.getQuery()));
        } catch (IllegalArgumentException e) {
            logger.warn("Saved search {} skipped: its query uses syntax that is no longer accepted.", search.getId());
            return new ArrayList<>();
        }
        //clone the search so any alterations are discarded later
        Search tempSearch = new Search(search);
        //Set owner to null so no access condition check is performed for thumbnail display. This is not needed here and saves time
        tempSearch.setOwner(null);
        SearchFacets facets = new SearchFacets();
        facets.setActiveFacetString(tempSearch.getFacetString());
        // Notifications go out by mail without a request of their recipient, so they list only what an anonymous agent may list
        IndexAccess index = IndexAccess.anonymous();
        tempSearch.execute(index, facets, null, 0, null, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        // TODO what if there're >100 new hits?
        if (tempSearch.getHitsCount() > tempSearch.getLastHitsCount()) {
            int newHitsCount = (int) (tempSearch.getHitsCount() - tempSearch.getLastHitsCount());
            newHitsCount = Math.min(100, newHitsCount); //don't query more than 100 hits
            //sort so newest hits come first
            tempSearch.setSortString('!' + SolrConstants.DATECREATED);
            //after last execution, page is 0, set back to 1 to actually get some results
            tempSearch.setPage(1);
            //reset hits count to 0 to actually perform search
            tempSearch.setHitsCount(0);
            tempSearch.execute(index, facets, null, newHitsCount, null, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
            List<SearchHit> newHits = tempSearch.getHits();

            // Update last count
            search.setLastHitsCount(tempSearch.getHitsCount());
            return newHits;
        }
        return new ArrayList<>();
    }
}
