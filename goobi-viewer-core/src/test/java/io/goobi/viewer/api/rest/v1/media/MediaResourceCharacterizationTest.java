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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;

/**
 * Pins the current behaviour of the v1 audio and video streaming routes for the synthetic media test records.
 *
 * <p>The tests need the synthetic mediatest records (see {@link MediaTestRecords}) in the Solr index and their files in the data repository
 * named by the index. Tests whose Javadoc says "pins current behaviour" describe behaviour that is arguably defective and is expected to change.
 *
 * <p>Requests are made from localhost, so full access for localhost is switched off; otherwise every access condition would be granted.
 */
class MediaResourceCharacterizationTest extends AbstractRestApiTest {

    private static final String CACHE_MEDIA = "private, no-cache";
    private static final String RANGE_FIRST_100_BYTES = "bytes=0-99";

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(false).when(config).isFullAccessForLocalhost();
        DataManager.getInstance().injectConfiguration(config);
    }

    /**
     * @see MediaResource#serveVideoContent(String, String)
     * @verifies return whole video with inline disposition
     */
    @Test
    void serveVideoContent_shouldReturnWholeVideoWithInlineDisposition() {
        try (Response response = request(media("video/mp4", MediaTestRecords.NAME_VIDEO_MP4)).get()) {
            assertEquals(200, response.getStatus());
            assertEquals("video/mp4", response.getHeaderString(HttpHeaders.CONTENT_TYPE));
            assertEquals(CACHE_MEDIA, response.getHeaderString(HttpHeaders.CACHE_CONTROL));
            assertEquals("inline;filename=\"clip.mp4\"", response.getHeaderString("Content-Disposition"));
            byte[] body = response.readEntity(byte[].class);
            assertEquals("bytes 0-" + (body.length - 1) + "/" + body.length, response.getHeaderString("Content-Range"));
            assertTrue(startsWith(Arrays.copyOfRange(body, 4, body.length), "ftyp"));
        }
    }

    /**
     * @see MediaResource#serveVideoContent(String, String)
     * @verifies return 206 with content range for range request
     */
    @Test
    void serveVideoContent_shouldReturn206WithContentRangeForRangeRequest() {
        for (String[] video : List.of(new String[] { "video/mp4", MediaTestRecords.NAME_VIDEO_MP4 },
                new String[] { "video/webm", MediaTestRecords.NAME_VIDEO_WEBM })) {
            long length = fullLength(media(video[0], video[1]));
            try (Response response = request(media(video[0], video[1])).header("Range", RANGE_FIRST_100_BYTES).get()) {
                assertEquals(206, response.getStatus(), video[1]);
                assertEquals(video[0], response.getHeaderString(HttpHeaders.CONTENT_TYPE), video[1]);
                assertEquals(CACHE_MEDIA, response.getHeaderString(HttpHeaders.CACHE_CONTROL), video[1]);
                assertEquals("bytes 0-99/" + length, response.getHeaderString("Content-Range"), video[1]);
                assertEquals(100, response.readEntity(byte[].class).length, video[1]);
            }
        }
    }

    /**
     * @see MediaResource#serveAudioContent(String, String)
     * @verifies return audio and 206 with content range for range request
     */
    @Test
    void serveAudioContent_shouldReturnAudioAnd206WithContentRangeForRangeRequest() {
        for (String[] audio : List.of(new String[] { "audio/mpeg", MediaTestRecords.NAME_AUDIO_MP3 },
                new String[] { "audio/ogg", MediaTestRecords.NAME_AUDIO_OGG })) {
            long length = fullLength(media(audio[0], audio[1]));
            try (Response response = request(media(audio[0], audio[1])).header("Range", RANGE_FIRST_100_BYTES).get()) {
                assertEquals(206, response.getStatus(), audio[1]);
                assertEquals(audio[0], response.getHeaderString(HttpHeaders.CONTENT_TYPE), audio[1]);
                assertEquals(CACHE_MEDIA, response.getHeaderString(HttpHeaders.CACHE_CONTROL), audio[1]);
                assertEquals("bytes 0-99/" + length, response.getHeaderString("Content-Range"), audio[1]);
                assertEquals(100, response.readEntity(byte[].class).length, audio[1]);
            }
        }
    }

    /**
     * The restricted record lists no audio or video files, so the media file resolution does not find them before access is decided; denied
     * access to a listed file is answered with 403 (see {@link MediaResourceMediaFileApiTest}).
     *
     * @see MediaResource#serveVideoContent(String, String)
     * @verifies return 404 for files the restricted record does not list as audio or video
     */
    @Test
    void serveVideoContent_shouldReturn404ForFilesTheRestrictedRecordDoesNotListAsAudioOrVideo() {
        for (String url : List.of(restrictedMedia("video/mp4", MediaTestRecords.NAME_VIDEO_MP4),
                restrictedMedia("audio/mpeg", MediaTestRecords.NAME_AUDIO_MP3),
                restrictedMedia("video/mp4", "seite%2001.jpg"))) {
            try (Response response = request(url).get()) {
                assertEquals(404, response.getStatus(), url);
                assertEquals("application/json", response.getHeaderString(HttpHeaders.CONTENT_TYPE), url);
                assertEquals("no-store", response.getHeaderString(HttpHeaders.CACHE_CONTROL), url);
            }
        }
    }

    /**
     * Returns the length of the whole file as announced by a request without range.
     */
    private long fullLength(String url) {
        try (Response response = request(url).get()) {
            assertEquals(200, response.getStatus(), url);
            return response.readEntity(byte[].class).length;
        }
    }

    private static String media(String mimeType, String name) {
        return "/records/" + MediaTestRecords.AV_PI + "/files/" + mimeType + "/" + name;
    }

    private static String restrictedMedia(String mimeType, String name) {
        return "/records/" + MediaTestRecords.RESTRICTED_PI + "/files/" + mimeType + "/" + name;
    }

    private Invocation.Builder request(String path) {
        return target(path).property(ClientProperties.FOLLOW_REDIRECTS, false).request();
    }

    private static boolean startsWith(byte[] body, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.US_ASCII);
        return body.length >= expected.length && Arrays.equals(Arrays.copyOf(body, expected.length), expected);
    }
}
