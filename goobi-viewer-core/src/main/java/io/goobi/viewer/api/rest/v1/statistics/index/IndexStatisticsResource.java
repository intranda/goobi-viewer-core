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
package io.goobi.viewer.api.rest.v1.statistics.index;

import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.Map;

import de.unigoettingen.sub.commons.contentlib.exceptions.IllegalRequestException;
import io.goobi.viewer.api.rest.bindings.ViewerRestServiceBinding;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.statistics.index.IndexStatisticsService;
import io.goobi.viewer.model.statistics.index.StatisticsUnavailableException;
import io.goobi.viewer.solr.access.FilterInput;
import io.goobi.viewer.solr.access.QueryInput;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.CacheControl;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Index-level statistics for the Chart.js-driven CMS components. All endpoints emit JSON; the JAX-RS/Jersey stack
 * registers this class via package scanning ({@code io.goobi.viewer.api.rest.v1.*}). Access is deliberately
 * unauthenticated (no {@code @AuthorizationBinding}): the charts are embedded in public CMS pages, and every endpoint
 * returns nothing but aggregate counts that are already computed with the calling session's own access filter.
 *
 * <p>
 * Each endpoint translates {@link StatisticsUnavailableException} (raised by {@link IndexStatisticsService} when Solr
 * is unreachable AND no cached snapshot is available) to HTTP 503 with a small JSON error body, so the frontend can
 * differentiate "really down" from "empty result". On success the response carries
 * {@code Cache-Control: private, max-age=3600} and {@code Vary: Cookie}, since results are access filtered;
 * the service layer keeps an additional day-long internal cache.
 * </p>
 */
@Path("/statistics/index")
@ViewerRestServiceBinding
public class IndexStatisticsResource {

    /** Private cache lifetime of one hour; service has its own day-long internal cache on top of that. */
    private static final int CACHE_MAX_AGE_SECONDS = 3600;

    private final IndexStatisticsService service;

    public IndexStatisticsResource() {
        this(new IndexStatisticsService());
    }

    /** Test-only constructor that injects a mock service. */
    IndexStatisticsResource(IndexStatisticsService service) {
        this.service = service;
    }

    /**
     * Resolves the locale for label translation. Prefers an explicit {@code lang} query parameter (the composite
     * forwards {@code #{navigationHelper.localeString}}, which is the user's session-bound UI language) because
     * JAX-RS requests do not always have an active CDI session-scope and {@link BeanUtils#getLocale()} would then
     * silently fall back to the FacesContext default. Falls back to {@code BeanUtils.getLocale()} when the parameter
     * is absent — keeps the endpoint usable from non-JSF callers (curl, sitemap probes, etc.).
     */
    private Locale resolveLocale(String langParam) {
        if (langParam != null && !langParam.isBlank()) {
            try {
                return Locale.forLanguageTag(langParam);
            } catch (IllformedLocaleException e) {
                // Bad client input — ignore and fall through to the BeanUtils path.
            }
        }
        return BeanUtils.getLocale();
    }

    /**
     * Lists each top-level docstruct type with its record count.
     *
     * @param lang IETF BCP 47 language tag (e.g. {@code de}, {@code en}); typically supplied by the composite as
     *            {@code #{navigationHelper.localeString}} so the response matches the user's UI language
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}; restricts the docstruct facet to a subset of the index. The service
     *            wraps the parsed value in MUST so it can only narrow.
     * @return 200 + JSON list on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should return service result with a private cache control header
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward lang query parameter to service
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     * @should forward parsed filter to service
     * @should accept stored chart filter in the grammar
     */
    @GET
    @Path("/publication-types")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getPublicationTypes(@QueryParam("lang") String lang, @QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getPublicationTypes(resolveLocale(lang), parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Cumulative-count time-series of imported records for a line chart.
     *
     * @param days size of the look-back window
     * @param buckets number of data points to produce
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}; restricts the time-series.
     * @return 200 + JSON list on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should pass through query parameters
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     */
    @GET
    @Path("/import-trend")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getImportTrend(
            @QueryParam("days") @DefaultValue("180") int days,
            @QueryParam("buckets") @DefaultValue("12") int buckets,
            @QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getImportTrend(days, buckets, parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Total page and full-text counts in the index.
     *
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}; applies to both counts.
     * @return 200 + JSON summary on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should return summary from service
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     */
    @GET
    @Path("/imports-summary")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getImportSummary(@QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getImportSummary(parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Histogram of works by publication century.
     *
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}.
     * @return 200 + JSON list on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should return service result with a private cache control header
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     */
    @GET
    @Path("/publication-centuries")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getPublicationCenturies(@QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getPublicationCenturies(parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Distribution of works by language with locale-translated labels.
     *
     * @param lang IETF BCP 47 language tag for label translation; typically supplied by the composite as
     *            {@code #{navigationHelper.localeString}}.
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}.
     * @return 200 + JSON list on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should return service result with a private cache control header
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     */
    @GET
    @Path("/languages")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getLanguages(@QueryParam("lang") String lang, @QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getLanguages(resolveLocale(lang), parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Top {@code size} collections by record count, with locale-translated labels.
     *
     * @param size maximum number of collections to return
     * @param lang IETF BCP 47 language tag for label translation
     * @param filter optional filter forwarded from the CMS-admin filter input, in the grammar of
     *            {@link FilterInput#parse(String)}.
     * @return 200 + JSON list on success, 503 + JSON error body when the service signals unavailability
     * @throws IllegalRequestException if the filter is outside the grammar of {@link FilterInput#parse(String)}
     * @should return service result with a private cache control header
     * @should return 503 when service throws StatisticsUnavailableException
     * @should forward filter query parameter to service
     * @should reject filter outside allowlist
     */
    @GET
    @Path("/top-collections")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getTopCollections(
            @QueryParam("size") @DefaultValue("10") int size,
            @QueryParam("lang") String lang,
            @QueryParam("filter") String filter) throws IllegalRequestException {
        try {
            return ok(service.getTopCollections(size, resolveLocale(lang), parseFilter(filter)));
        } catch (StatisticsUnavailableException e) {
            return unavailable(e);
        }
    }

    /**
     * Returns the given client filter rebuilt by {@link FilterInput#parse(String)}.
     *
     * @param filter filter sent by the client; may be null or blank
     * @return the rebuilt filter; null or blank if filter is
     * @throws IllegalRequestException with the message {@value QueryInput#MESSAGE} if the filter is outside the grammar
     */
    private static String parseFilter(String filter) throws IllegalRequestException {
        try {
            return FilterInput.parse(filter);
        } catch (IllegalArgumentException e) {
            throw new IllegalRequestException(QueryInput.MESSAGE);
        }
    }

    private Response ok(Object body) {
        CacheControl cc = new CacheControl();
        cc.setMaxAge(CACHE_MAX_AGE_SECONDS);
        cc.setPrivate(true);
        return Response.ok(body, MediaType.APPLICATION_JSON).cacheControl(cc).header("Vary", "Cookie").build();
    }

    private Response unavailable(StatisticsUnavailableException e) {
        return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("error", e.getMessage()))
                .build();
    }
}
