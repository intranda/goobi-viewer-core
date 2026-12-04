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
package io.goobi.viewer.api.rest.v2.cms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.api.rest.filters.UserLoggedInFilter;
import io.goobi.viewer.api.rest.media.MediaFileKind;
import io.goobi.viewer.api.rest.media.MediaFiles;
import io.goobi.viewer.api.rest.media.ResolvedMediaFile;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import io.goobi.viewer.model.security.user.User;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;

class CMSMediaResourceTest extends AbstractDatabaseEnabledTest {

    CMSMediaResource resource;

    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        // v2 CMSMediaResource has only a default constructor with @Context fields;
        // we don't need to wire the IDAO for the helper-static tests below.
        resource = new CMSMediaResource();
    }

    /**
     * @see CMSMediaResource#listMediaFilenames(Path, int, int)
     * @verifies respect first and count parameters
     */
    @Test
    void listMediaFilenames_shouldRespectFirstAndCountParameters(@TempDir Path folder) throws Exception {
        for (int i = 0; i < 5; i++) {
            Files.createFile(folder.resolve("file" + i + ".jpg"));
        }
        List<String> slice = CMSMediaResource.listMediaFilenames(folder, 1, 2);
        assertEquals(2, slice.size(), "first=1,count=2 must return two filenames");
    }

    /**
     * @see CMSMediaResource#listMediaFilenames(Path, int, int)
     * @verifies return empty list when count is zero
     */
    @Test
    void listMediaFilenames_shouldReturnEmptyListWhenCountIsZero(@TempDir Path folder) throws Exception {
        Files.createFile(folder.resolve("only.jpg"));
        List<String> slice = CMSMediaResource.listMediaFilenames(folder, 0, 0);
        assertEquals(0, slice.size());
    }

    /**
     * @see CMSMediaResource#getAllFiles(int, int)
     * @verifies reject negative first
     */
    @Test
    void getAllFiles_shouldRejectNegativeFirst() {
        assertThrows(BadRequestException.class, () -> resource.getAllFiles(-1, 10));
    }

    /**
     * @see CMSMediaResource#getAllFiles(int, int)
     * @verifies reject negative count
     */
    @Test
    void getAllFiles_shouldRejectNegativeCount() {
        assertThrows(BadRequestException.class, () -> resource.getAllFiles(0, -1));
    }

    /**
     * Uploads a small text file under a unique name as the given user.
     *
     * @param user current user; may be null
     * @return response and the target file
     * @throws Exception
     */
    private Object[] uploadAs(User user) throws Exception {
        String filename = "upload-test-" + System.nanoTime() + ".jpg";
        Path mediaFile = Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder()).resolve(filename);
        try (MockedStatic<UserLoggedInFilter> filter = Mockito.mockStatic(UserLoggedInFilter.class);
                InputStream in = new ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8))) {
            filter.when(() -> UserLoggedInFilter.getCurrentUser(ArgumentMatchers.any())).thenReturn(Optional.ofNullable(user));
            Response response = resource.uploadMediaFiles(true, filename, in, null);
            return new Object[] { response, mediaFile };
        } finally {
            Files.deleteIfExists(mediaFile);
        }
    }

    /**
     * @see CMSMediaResource#uploadMediaFiles(boolean, String, InputStream, org.glassfish.jersey.media.multipart.FormDataContentDisposition)
     * @verifies refuse upload by user without cms rights
     */
    @Test
    void uploadMediaFiles_shouldRefuseUploadByUserWithoutCmsRights() throws Exception {
        User user = Mockito.mock(User.class);
        Mockito.when(user.isCmsAdmin()).thenReturn(false);
        Object[] result = uploadAs(user);
        assertEquals(403, ((Response) result[0]).getStatus());
        assertFalse(Files.exists((Path) result[1]));
    }

    /**
     * @see CMSMediaResource#uploadMediaFiles(boolean, String, InputStream, org.glassfish.jersey.media.multipart.FormDataContentDisposition)
     * @verifies refuse upload without user
     */
    @Test
    void uploadMediaFiles_shouldRefuseUploadWithoutUser() throws Exception {
        Object[] result = uploadAs(null);
        assertEquals(403, ((Response) result[0]).getStatus());
        assertFalse(Files.exists((Path) result[1]));
    }

    /**
     * @see CMSMediaResource#uploadMediaFiles(boolean, String, InputStream, FormDataContentDisposition)
     * @verifies reject file types outside the media filter
     */
    @Test
    void uploadMediaFiles_shouldRejectFileTypesOutsideTheMediaFilter() throws Exception {
        Path mediaFolder = getCmsMediaFolder();
        for (String name : List.of("poc.html", "poc.HTML", "poc.xml", "poc.svg.html")) {
            InputStream in = new ByteArrayInputStream("<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
            Response response = resource.uploadMediaFiles(true, name, in, null);
            assertEquals(Response.Status.UNSUPPORTED_MEDIA_TYPE.getStatusCode(), response.getStatus(), name);
            assertFalse(Files.exists(mediaFolder.resolve(name)), name);
        }
    }

    /**
     * @see CMSMediaResource#uploadMediaFiles(boolean, String, InputStream, FormDataContentDisposition)
     * @verifies reject file names outside the media file name rules
     */
    @Test
    void uploadMediaFiles_shouldRejectFileNamesOutsideTheMediaFileNameRules() throws Exception {
        Path mediaFolder = getCmsMediaFolder();
        for (String name : List.of("x:y.jpg", "a$b.jpg", "aU0025b.png")) {
            InputStream in = new ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8));
            Response response = resource.uploadMediaFiles(true, name, in, null);
            assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus(), name);
            assertFalse(Files.exists(mediaFolder.resolve(name)), name);
        }
    }

    /**
     * @see CMSMediaResource#getSvgContent(ContainerRequestContext, HttpServletResponse)
     * @verifies set sandbox and nosniff headers
     */
    @Test
    void getSvgContent_shouldSetSandboxAndNosniffHeaders() throws Exception {
        Path file = createCmsMediaFile("gvc-sandbox-test-v2.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
        try {
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            assertNotNull(CMSMediaResource.getSvgContent(resolvedContext(file), response));
            Mockito.verify(response).setHeader("Content-Security-Policy", "sandbox");
            Mockito.verify(response).setHeader("X-Content-Type-Options", "nosniff");
        } finally {
            deleteCmsMediaFile(file);
        }
    }

    /**
     * @see CMSMediaResource#getMediaItemContent(ContainerRequestContext, HttpServletResponse)
     * @verifies set sandbox and nosniff headers
     */
    @Test
    void getMediaItemContent_shouldSetSandboxAndNosniffHeaders() throws Exception {
        Path file = createCmsMediaFile("gvc-sandbox-test-v2.html", "<p>fragment</p>");
        try {
            HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
            assertTrue(CMSMediaResource.getMediaItemContent(resolvedContext(file), response).contains("fragment"));
            Mockito.verify(response).setHeader("Content-Security-Policy", "sandbox");
            Mockito.verify(response).setHeader("X-Content-Type-Options", "nosniff");
        } finally {
            deleteCmsMediaFile(file);
        }
    }

    private static Path getCmsMediaFolder() {
        return Paths.get(DataManager.getInstance().getConfiguration().getViewerHome(),
                DataManager.getInstance().getConfiguration().getCmsMediaFolder());
    }

    private static Path createCmsMediaFile(String name, String content) throws IOException {
        Path folder = getCmsMediaFolder();
        Files.createDirectories(folder);
        return Files.writeString(folder.resolve(name), content);
    }

    private static void deleteCmsMediaFile(Path file) throws IOException {
        Files.deleteIfExists(file);
        try (Stream<Path> rest = Files.list(file.getParent())) {
            if (rest.findAny().isEmpty()) {
                Files.delete(file.getParent());
            }
        }
    }

    /**
     * Returns a request context carrying the resolution of a CMS media file, as the media file resolution filter stores it.
     */
    private static ContainerRequestContext resolvedContext(Path file) {
        ContainerRequestContext ret = Mockito.mock(ContainerRequestContext.class);
        Mockito.when(ret.getProperty(MediaFiles.PROPERTY)).thenReturn(new ResolvedMediaFile(null, MediaFileKind.CMS_MEDIA_FILE,
                List.of(file.getFileName().toString()), List.of(file), null, AccessPermission.granted(), RequiredPrivileges.of(), true));
        return ret;
    }
}
