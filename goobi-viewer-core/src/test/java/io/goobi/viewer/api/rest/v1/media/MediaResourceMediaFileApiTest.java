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
package io.goobi.viewer.api.rest.v1.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks;
import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.solr.SolrConstants;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Checks the v1 audio and video routes of {@link MediaResource} against the media file resolution, for the synthetic media test records (see
 * {@link MediaTestRecords}).
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off.
 */
class MediaResourceMediaFileApiTest extends AbstractRestApiTest {

    private static final String RANGE = "Range";
    private static final String CONTENT_RANGE = "Content-Range";
    private static final String APPLICATION_JSON = "application/json";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see MediaResource#serveAudioContent(String, String)
     * @verifies answer range requests with partial content
     */
    @Test
    void serveAudioContent_shouldAnswerRangeRequestsWithPartialContent() {
        byte[] whole;
        try (Response response = request(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3)).get()) {
            assertEquals(200, response.getStatus());
            assertEquals("audio/mpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            whole = response.readEntity(byte[].class);
        }
        int length = whole.length;
        assertRange(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3), "bytes=0-99", 0, 99, whole);
        assertRange(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3), "bytes=100-", 100, length - 1, whole);
        assertRange(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3), "bytes=-100", length - 100, length - 1, whole);

        // The content type is taken from the index, whatever spelling of the subtype the client uses
        for (String format : List.of("mp3", "MPEG", "mpeg3")) {
            try (Response response = request(av("audio", format, MediaTestRecords.NAME_AUDIO_MP3)).header(RANGE, "bytes=0-99").get()) {
                assertEquals(206, response.getStatus(), format);
                assertEquals("audio/mpeg", response.getHeaderString(HttpHeaders.CONTENT_TYPE), format);
                assertEquals("bytes 0-99/" + length, response.getHeaderString(CONTENT_RANGE), format);
            }
        }
        try (Response response = request(av("video", "webm", MediaTestRecords.NAME_VIDEO_WEBM)).header(RANGE, "bytes=0-99").get()) {
            assertEquals(206, response.getStatus());
            assertEquals("video/webm", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(100, response.readEntity(byte[].class).length);
        }
    }

    /**
     * @see MediaResource#serveAudioContent(String, String)
     * @verifies return 403 for restricted record
     */
    @Test
    void serveAudioContent_shouldReturn403ForRestrictedRecord() throws Exception {
        // A licence type for the open access condition restricts open access records to its privileges
        LicenseType openAccess = new LicenseType(SolrConstants.OPEN_ACCESS_VALUE);
        openAccess.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        DataManager.getInstance().getDao().addLicenseType(openAccess);
        try {
            for (String url : List.of(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3), av("audio", "ogg", MediaTestRecords.NAME_AUDIO_OGG),
                    av("video", "mp4", MediaTestRecords.NAME_VIDEO_MP4))) {
                try (Response response = request(url).header(RANGE, "bytes=0-99").get()) {
                    assertEquals(403, response.getStatus(), url);
                    assertEquals(APPLICATION_JSON, response.getHeaderString(HttpHeaders.CONTENT_TYPE), url);
                    assertFalse(response.readEntity(String.class).contains(MediaTestRecords.AV_PI), url);
                }
            }
        } finally {
            DataManager.getInstance().getDao().deleteLicenseType(DataManager.getInstance().getDao().getLicenseType(SolrConstants.OPEN_ACCESS_VALUE));
        }
        try (Response response = request(av("audio", "mpeg", MediaTestRecords.NAME_AUDIO_MP3)).get()) {
            assertEquals(200, response.getStatus());
        }
    }

    /**
     * @see MediaResource#serveAudioContent(String, String)
     * @verifies return 404 for name not listed in index
     */
    @Test
    void serveAudioContent_shouldReturn404ForNameNotListedInIndex() throws Exception {
        for (String name : List.of("ton.wav", "ton", "TON.MP3", MediaTestRecords.NAME_SPACE.replace(" ", "%20"))) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.AV_PI + "/files/audio/mpeg/" + name);
            assertEquals(404, answer.status(), name);
        }
        // Files of other records and other kinds are not delivered either
        Answer image = RecordImageApiChecks.get(getBaseUri(), "/records/" + MediaTestRecords.OPEN_PI + "/files/audio/jpeg/seite%2001.jpg");
        assertEquals(404, image.status());
    }

    /**
     * @see MediaResource#serveAudioContent(String, String)
     * @verifies return 400 for format other than listed type
     */
    @Test
    void serveAudioContent_shouldReturn400ForFormatOtherThanListedType() throws Exception {
        for (String format : List.of("text%2Fhtml", "html", "ogg", "mp%0A3", "mp%003", "mp%203", "%2E%2E", "mpeg%3Bcharset=x")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(),
                    "/records/" + MediaTestRecords.AV_PI + "/files/audio/" + format + "/" + MediaTestRecords.NAME_AUDIO_MP3);
            assertEquals(400, answer.status(), format);
            assertEquals(APPLICATION_JSON, answer.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse(null), format);
        }
    }

    /**
     * @see MediaResource#serveVideoContent(String, String)
     * @verifies return 404 for audio file
     */
    @Test
    void serveVideoContent_shouldReturn404ForAudioFile() throws Exception {
        for (String format : List.of("mpeg", "mp4")) {
            Answer answer = RecordImageApiChecks.get(getBaseUri(),
                    "/records/" + MediaTestRecords.AV_PI + "/files/video/" + format + "/" + MediaTestRecords.NAME_AUDIO_MP3);
            assertEquals(404, answer.status(), format);
        }
        Answer audio = RecordImageApiChecks.get(getBaseUri(),
                "/records/" + MediaTestRecords.AV_PI + "/files/audio/mp4/" + MediaTestRecords.NAME_VIDEO_MP4);
        assertEquals(404, audio.status());
    }

    private void assertRange(String url, String range, int first, int last, byte[] whole) {
        try (Response response = request(url).header(RANGE, range).get()) {
            assertEquals(206, response.getStatus(), range);
            assertEquals("bytes " + first + "-" + last + "/" + whole.length, response.getHeaderString(CONTENT_RANGE), range);
            assertArrayEquals(Arrays.copyOfRange(whole, first, last + 1), response.readEntity(byte[].class), range);
        }
    }

    private static String av(String type, String format, String name) {
        return "/records/" + MediaTestRecords.AV_PI + "/files/" + type + "/" + format + "/" + name;
    }

    private Invocation.Builder request(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request();
    }
}
