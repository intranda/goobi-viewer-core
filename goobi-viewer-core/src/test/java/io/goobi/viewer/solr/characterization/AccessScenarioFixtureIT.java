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
package io.goobi.viewer.solr.characterization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.ACCESS_RESTRICTED;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.IP_ONLY;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.ServletDeploymentContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.v1.ApiUrls;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.solr.access.IndexAccess;

/**
 * Verifies that the access scenarios of the characterization tests reach the access filter of the index.
 */
@Tag("characterization")
class AccessScenarioFixtureIT extends AbstractCharacterizationRestTest {

    private static final AtomicReference<String> SEEN_BY_BEAN_UTILS = new AtomicReference<>();

    /**
     * Records the remote address that {@link BeanUtils#getRequest()} reports while a REST call is processed.
     */
    public static class RequestProbeFilter implements Filter {

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
            HttpServletRequest seen = BeanUtils.getRequest();
            SEEN_BY_BEAN_UTILS.set(seen != null ? seen.getRemoteAddr() : null);
            chain.doFilter(request, response);
        }
    }

    @BeforeAll
    static void assertRecordsPresent() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, IP_ONLY));
    }

    @Override
    protected void addFilters(ServletDeploymentContext.Builder builder) {
        builder.addFilter(RequestProbeFilter.class, "requestProbe");
    }

    private static String suffix(AccessScenario scenario) throws DAOException {
        return SearchHelper.getAllSuffixes(AccessScenarios.request(scenario), false, false);
    }

    /**
     * @see SearchHelper#getAllSuffixes(HttpServletRequest, boolean, boolean)
     * @verifies return non-empty suffix for anonymous external request
     */
    @Test
    void request_shouldProduceNonEmptySuffixForAnonymousExternal() throws Exception {
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        assertTrue(!suffix(AccessScenario.ANONYMOUS_EXTERNAL).isEmpty());
    }

    /**
     * @see SearchHelper#getAllSuffixes(HttpServletRequest, boolean, boolean)
     * @verifies return different suffixes for anonymous external, ip range and licensed user requests
     */
    @Test
    void request_shouldProduceDistinctSuffixesPerScenario() throws Exception {
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        String anonymous = suffix(AccessScenario.ANONYMOUS_EXTERNAL);
        String ipRange = suffix(AccessScenario.IP_RANGE);
        String licensed = suffix(AccessScenario.USER_LICENSED);
        assertNotEquals(anonymous, ipRange);
        assertNotEquals(anonymous, licensed);
        assertNotEquals(ipRange, licensed);
    }

    /**
     * @see SearchHelper#getAllSuffixes(HttpServletRequest, boolean, boolean)
     * @verifies return no access filter for localhost with full access and for superuser
     */
    @Test
    void request_shouldProduceNoAccessFilterForLocalhostAndSuperuser() throws Exception {
        // No access condition clause; only the filter for unpublished annotations, which applies to everybody
        as(AccessScenario.LOCALHOST);
        assertEquals(SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX, suffix(AccessScenario.LOCALHOST));
        as(AccessScenario.SUPERUSER);
        assertEquals(SearchHelper.ANNOTATION_STATUS_FILTER_SUFFIX, suffix(AccessScenario.SUPERUSER));
    }

    /**
     * @see SearchHelper#getPersonalFilterQuerySuffixForPrivilege(HttpServletRequest, String)
     * @verifies include license type access condition for licensed user
     */
    @RepeatedTest(2)
    void request_shouldSeeLicenceTypesInConsecutiveTests() throws Exception {
        as(AccessScenario.USER_LICENSED);
        String suffix = SearchHelper.getPersonalFilterQuerySuffixForPrivilege(AccessScenarios.request(AccessScenario.USER_LICENSED),
                IPrivilegeHolder.PRIV_LIST);
        assertTrue(suffix.contains(ACCESS_RESTRICTED), suffix);
    }

    /**
     * @see BeanUtils#getRequest()
     * @verifies return request bound to current rest call
     */
    @Test
    void restRequest_shouldRunAsAnonymousExternalWithoutChoosingScenario() throws Exception {
        assertFalse(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
        SEEN_BY_BEAN_UTILS.set(null);
        try (Response response = target(ApiUrls.INDEX + ApiUrls.INDEX_STATISTICS).request().get()) {
            assertEquals(200, response.getStatus());
        }
        assertEquals("203.0.113.10", SEEN_BY_BEAN_UTILS.get());
    }

    /**
     * @see io.goobi.viewer.controller.Configuration#isFullAccessForLocalhost()
     * @verifies return configured value after temporary override
     */
    @Test
    void scenario_shouldRestoreFullAccessForLocalhostAfterTest() throws Exception {
        boolean configured = new Configuration(AbstractTest.TEST_CONFIG_PATH).isFullAccessForLocalhost();
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        assertFalse(DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
        AccessScenarios.reset();
        assertEquals(configured, DataManager.getInstance().getConfiguration().isFullAccessForLocalhost());
    }

    /**
     * @see IndexAccess#filtered(HttpServletRequest)
     * @verifies list ip restricted record for ip range request only
     */
    @Test
    void filtered_shouldListIpRestrictedRecordForIpRangeRequestOnly() throws Exception {
        String raw = "PI:" + IP_ONLY;
        as(AccessScenario.IP_RANGE);
        String forIpRange = SearchHelper.buildFinalQuery(raw, false, AccessScenarios.request(AccessScenario.IP_RANGE),
                SearchAggregationType.NO_AGGREGATION);
        assertEquals(1, IndexAccess.filtered(AccessScenarios.request(AccessScenario.IP_RANGE)).getHitCount(forIpRange));
        as(AccessScenario.ANONYMOUS_EXTERNAL);
        String forAnonymous = SearchHelper.buildFinalQuery(raw, false, AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL),
                SearchAggregationType.NO_AGGREGATION);
        assertEquals(0, IndexAccess.filtered(AccessScenarios.request(AccessScenario.ANONYMOUS_EXTERNAL)).getHitCount(forAnonymous));
    }
}
