package io.goobi.viewer.model.search;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.controller.StringTools;
import jakarta.servlet.http.HttpServletRequest;

class FilterQueryParserTest {

    private static final String URI_FIRST_QUERY =
            "?filterQuery=WKT_COORDS%3A\"Intersects(POINT(11.24626+43.77925))+distErrPct%3D0\"&test=123";

    private static final String URI_MIDDLE_QUERY =
            "?jlksdf=nfkjn&filterQuery=WKT_COORDS%3A\"Intersects(POINT(11.24626+43.77925))+distErrPct%3D0\"&test=123";

    private static final String URI_LAST_QUERY =
            "?jlksdf=nfkjn&filterQuery=WKT_COORDS%3A\"Intersects(POINT(11.24626+43.77925))+distErrPct%3D0\"";

    /**
     * @verifies extract filter when it appears first in query string
     */
    @Test
    void getFilterQuery_shouldExtractFilterWhenFirstInQueryString() {

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getQueryString()).thenReturn(URI_FIRST_QUERY);

        FilterQueryParser parser = new FilterQueryParser();
        Assertions.assertEquals("WKT_COORDS:\"Intersects(POINT(11.24626 43.77925)) distErrPct=0\"",
                parser.getFilterQuery(request).orElse(""));

    }

    /**
     * @verifies extract filter when it appears in the middle of query string
     */
    @Test
    void getFilterQuery_shouldExtractFilterWhenInMiddleOfQueryString() {

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getQueryString()).thenReturn(URI_MIDDLE_QUERY);

        FilterQueryParser parser = new FilterQueryParser();
        Assertions.assertEquals("WKT_COORDS:\"Intersects(POINT(11.24626 43.77925)) distErrPct=0\"",
                parser.getFilterQuery(request).orElse(""));

    }

    /**
     * @verifies extract filter when it appears last in query string
     */
    @Test
    void getFilterQuery_shouldExtractFilterWhenLastInQueryString() {

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getQueryString()).thenReturn(URI_LAST_QUERY);

        FilterQueryParser parser = new FilterQueryParser();
        Assertions.assertEquals("WKT_COORDS:\"Intersects(POINT(11.24626 43.77925)) distErrPct=0\"",
                parser.getFilterQuery(request).orElse(""));

    }

    /**
     * @see FilterQueryParser#getFilterQuery(HttpServletRequest)
     * @verifies reject local parameters
     */
    @Test
    void getFilterQuery_shouldRejectLocalParameters() {
        FilterQueryParser parser = new FilterQueryParser();
        for (String filterQuery : List.of("{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel",
                "_query_:\"{!join from=PI_TOPSTRUCT to=PI}MD_TITLE:Siegel\"")) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            Mockito.when(request.getQueryString()).thenReturn("filterQuery=" + StringTools.encodeUrl(filterQuery));
            Assertions.assertThrows(IllegalArgumentException.class, () -> parser.getFilterQuery(request), filterQuery);
        }
    }

}
