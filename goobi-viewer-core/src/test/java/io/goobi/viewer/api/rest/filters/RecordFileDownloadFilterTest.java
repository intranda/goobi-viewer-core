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

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.statistics.usage.RequestType;
import io.goobi.viewer.model.statistics.usage.UsageStatisticsRecorder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.container.ContainerRequestContext;

class RecordFileDownloadFilterTest {

    @AfterEach
    void tearDown() {
        DataManager.getInstance().setUsageStatisticsRecorder(null);
    }

    /**
     * @see RecordFileDownloadFilter#filter(ContainerRequestContext)
     * @verifies record download for record of resolved file
     */
    @Test
    void filter_shouldRecordDownloadForRecordOfResolvedFile() throws Exception {
        UsageStatisticsRecorder recorder = Mockito.mock(UsageStatisticsRecorder.class);
        DataManager.getInstance().setUsageStatisticsRecorder(recorder);
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getAttribute(FilterTools.ATTRIBUTE_PI)).thenReturn("PPN_REQUESTED");
        ContainerRequestContext context = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(context.getProperty(MediaFiles.PROPERTY))
                .thenReturn(new ResolvedMediaFile("PPN_RESOLVED", MediaFileKind.PAGE_PDF, List.of("00000001.tif"),
                        List.of(Path.of("/data/media/PPN_RESOLVED/00000001.tif")), null, AccessPermission.granted(), RequiredPrivileges.of(), true));

        new RecordFileDownloadFilter(request).filter(context);

        Mockito.verify(recorder).recordRequest(RequestType.FILE_DOWNLOAD, "PPN_RESOLVED", request);
        Mockito.verifyNoMoreInteractions(recorder);
    }
}
