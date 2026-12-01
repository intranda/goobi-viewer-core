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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import de.intranda.api.iiif.image.ImageInformation;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;

class ImageInformationFilterTest extends AbstractTest {

    private final ImageInformationFilter filter = new ImageInformationFilter();

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(0).when(config).getUnzoomedImageAccessMaxWidth();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see ImageInformationFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies derive sizes from the page type of each request without carrying over state
     */
    @Test
    void filter_shouldDeriveSizesFromThePageTypeOfEachRequestWithoutCarryingOverState() throws IOException {
        ImageInformation fullscreen = info();
        filter.filter(request("viewFullscreen"), response(fullscreen));
        ImageInformation editing = info();
        filter.filter(request("editContent"), response(editing));
        ImageInformation fullscreenAgain = info();
        filter.filter(request("viewFullscreen"), response(fullscreenAgain));

        assertEquals(Arrays.asList(1000, 2000, 3000), widths(fullscreen));
        assertEquals(Arrays.asList(200, 300, 400), widths(editing));
        assertEquals(widths(fullscreen), widths(fullscreenAgain));
    }

    /**
     * @see ImageInformationFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies not declare request specific instance fields
     */
    @Test
    void filter_shouldNotDeclareRequestSpecificInstanceFields() {
        for (Field field : ImageInformationFilter.class.getDeclaredFields()) {
            assertFalse("pageType".equals(field.getName()) || "imageType".equals(field.getName()), field.getName());
        }
    }

    /**
     * @see ImageInformationFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies take zoom decision from resolved media file
     */
    @Test
    void filter_shouldTakeZoomDecisionFromResolvedMediaFile() throws IOException {
        Mockito.doReturn(2).when(DataManager.getInstance().getConfiguration()).getUnzoomedImageAccessMaxWidth();

        ImageInformation zoomable = info();
        ContainerRequestContext zoomRequest = request("viewFullscreen");
        Mockito.when(zoomRequest.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved(true));
        filter.filter(zoomRequest, response(zoomable));
        assertFalse(zoomable.getTiles() == null || zoomable.getTiles().isEmpty());

        ImageInformation unzoomable = info();
        ContainerRequestContext noZoomRequest = request("viewFullscreen");
        Mockito.when(noZoomRequest.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved(false));
        filter.filter(noZoomRequest, response(unzoomable));
        assertNull(unzoomable.getTiles());
        assertEquals(List.of(2), widths(unzoomable));
    }

    /**
     * @see ImageInformationFilter#filter(ContainerRequestContext, ContainerResponseContext)
     * @verifies not allow zooming without resolved media file
     */
    @Test
    void filter_shouldNotAllowZoomingWithoutResolvedMediaFile() throws IOException {
        Mockito.doReturn(2).when(DataManager.getInstance().getConfiguration()).getUnzoomedImageAccessMaxWidth();
        ImageInformation info = info();
        filter.filter(request("viewFullscreen"), response(info));
        assertNull(info.getTiles());
    }

    private static ResolvedMediaFile resolved(boolean zoomAllowed) {
        return new ResolvedMediaFile("PPN123", MediaFileKind.PAGE_IMAGE, List.of("00000001.tif"), List.of(Paths.get("/data/00000001.tif")), null,
                AccessPermission.granted(), RequiredPrivileges.of(), zoomAllowed);
    }

    private static ImageInformation info() {
        ImageInformation info = new ImageInformation("https://example.com/iiif/image/PPN123/00000001.tif");
        info.setWidth(4000);
        info.setHeight(3000);
        return info;
    }

    private static List<Integer> widths(ImageInformation info) {
        return info.getSizes().stream().map(size -> size.getWidth()).toList();
    }

    private static ContainerRequestContext request(String pageType) {
        MultivaluedMap<String, String> params = new MultivaluedHashMap<>();
        params.putSingle("pageType", pageType);
        UriInfo uriInfo = Mockito.mock(UriInfo.class);
        Mockito.when(uriInfo.getPath()).thenReturn("image/PPN123/00000001.tif/info.json");
        Mockito.when(uriInfo.getQueryParameters()).thenReturn(params);
        ContainerRequestContext request = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(request.getUriInfo()).thenReturn(uriInfo);
        return request;
    }

    private static ContainerResponseContext response(ImageInformation entity) {
        ContainerResponseContext response = Mockito.mock(ContainerResponseContext.class);
        Mockito.when(response.getEntity()).thenReturn(entity);
        return response;
    }
}
