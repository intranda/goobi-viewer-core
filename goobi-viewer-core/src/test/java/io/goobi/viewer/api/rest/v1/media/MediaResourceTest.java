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

import static io.goobi.viewer.api.rest.v1.ApiUrls.*;
import static org.junit.jupiter.api.Assertions.*;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.api.rest.v1.AbstractRestApiTest;

/**
 * @author florian
 *
 */
class MediaResourceTest extends AbstractRestApiTest {

    private static final Object PI = MediaTestRecords.AV_PI;
    private static final String FILENAME = "ton";
    private static final Object MIMETYPE = "mpeg3";

    /**
     * @verifies return status 200 for existing audio file
     */
    @Test
    void serveAudioContent_shouldReturnStatus200ForExistingAudioFile() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_AUDIO).params(PI, MIMETYPE, FILENAME + ".mp3").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(200, response.getStatus(), "Should return status 200");
        }
    }

    /**
     * @verifies return status 404 for missing audio file
     */
    @Test
    void serveAudioContent_shouldReturnStatus404ForMissingAudioFile() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_AUDIO).params(PI, MIMETYPE, FILENAME + ".mp4").build();
        try (Response response = target(url)
                .request()
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(404, response.getStatus(), "Should return status 404");
        }
    }

    /**
     * @verifies return status 206 for single byte range request
     */
    @Test
    void serveAudioContent_shouldReturnStatus206ForSingleByteRangeRequest() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_AUDIO).params(PI, MIMETYPE, FILENAME + ".mp3").build();
        try (Response response = target(url)
                .request()
                .header("Range", "bytes=0-")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(206, response.getStatus(), "Should return status 206");
        }
    }

    /**
     * @verifies return status 206 for multi byte range request
     */
    @Test
    void serveAudioContent_shouldReturnStatus206ForMultiByteRangeRequest() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_AUDIO).params(PI, MIMETYPE, FILENAME + ".mp3").build();
        try (Response response = target(url)
                .request()
                .header("Range", "bytes=0-4,12-32,100-2000")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(206, response.getStatus(), "Should return status 206");
        }
    }

    /**
     * @verifies return status 416 for malformed range header
     */
    @Test
    void serveAudioContent_shouldReturnStatus416ForMalformedRangeHeader() {
        String url = urls.path(RECORDS_FILES, RECORDS_FILES_AUDIO).params(PI, MIMETYPE, FILENAME + ".mp3").build();
        try (Response response = target(url)
                .request()
                .header("Range", "bytes2342345243645")
                .accept(MediaType.APPLICATION_JSON)
                .get()) {
            assertEquals(416, response.getStatus(), "Should return status 416");
        }
    }
}
