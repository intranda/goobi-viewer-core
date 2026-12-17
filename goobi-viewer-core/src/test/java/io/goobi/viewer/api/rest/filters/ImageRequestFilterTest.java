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
package io.goobi.viewer.api.rest.filters;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;

class ImageRequestFilterTest extends AbstractTest {

    private static final String PI = "12345";

    /**
     * @see ImageRequestFilter#isRemoteSource(String)
     * @verifies accept http urls only
     */
    @Test
    void isRemoteSource_shouldAcceptHttpUrlsOnly() {
        assertTrue(ImageRequestFilter.isRemoteSource("https://example.org/image.jpg"));
        assertTrue(ImageRequestFilter.isRemoteSource("HTTP:U002FU002Fexample.orgU002Fimage.jpg"));
        assertFalse(ImageRequestFilter.isRemoteSource("00000001.tif"));
        assertFalse(ImageRequestFilter.isRemoteSource("file:///opt/digiverso/viewer/data/1/media/PPN123/00000001.tif"));
        assertFalse(ImageRequestFilter.isRemoteSource(null));
    }

    /**
     * @see ImageRequestFilter#filter(ContainerRequestContext)
     * @verifies never look up or redirect names
     */
    @Test
    void filter_shouldNeverLookUpOrRedirectNames() {
        SolrSearchIndex previousIndex = DataManager.getInstance().getSearchIndex();
        SolrSearchIndex searchIndex = Mockito.mock(SolrSearchIndex.class);
        DataManager.getInstance().injectSearchIndex(searchIndex);
        try {
            for (String imageName : new String[] { "1", "2147483648", "00000001", "x OR PI_TOPSTRUCT:*", "seite*" }) {
                HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
                Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_PI)).thenReturn(PI);
                Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_FILENAME)).thenReturn(imageName);
                ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);

                new ImageRequestFilter(request).filter(requestContext);

                Mockito.verify(requestContext, Mockito.never()).abortWith(Mockito.any());
            }
            Mockito.verifyNoInteractions(searchIndex);
        } finally {
            DataManager.getInstance().injectSearchIndex(previousIndex);
        }
    }

    /**
     * @see ImageRequestFilter#filter(ContainerRequestContext)
     * @verifies never disclose content location of local files
     */
    @Test
    void filter_shouldNeverDiscloseContentLocationOfLocalFiles() {
        assertTrue(DataManager.getInstance().getConfiguration().isDiscloseImageContentLocation());
        for (String imageName : new String[] { "00000001.tif", "file:///opt/digiverso/viewer/cms_media/x.jpg", null }) {
            HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
            Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_FILENAME)).thenReturn(imageName);
            ContainerRequestContext requestContext = Mockito.mock(ContainerRequestContext.class);
            new ImageRequestFilter(request).filter(requestContext);
            Mockito.verify(requestContext).setProperty("param:disclose-content-location", "false");
        }
    }
}
