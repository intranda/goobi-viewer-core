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
package io.goobi.viewer.model.viewer;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;

class PhysicalElementTest extends AbstractTest {

    /**
     * @see PhysicalElement#getMediaFormats(String)
     * @verifies return mp4 for audio with mp4 file
     */
    @Test
    void getMediaFormats_shouldReturnMp4ForAudioWithMp4File() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("PPN123").setFilePath("00000001.m4a").setMimeType("audio/mp4").build();
        page.getFileNames().put("mp4", "00000001.m4a");

        Assertions.assertEquals(List.of("mp4"), page.getMediaFormats("audio"));
    }

    /**
     * @see PhysicalElement#getMediaFormats(String)
     * @verifies list mp4 after mpeg and ogg for audio
     */
    @Test
    void getMediaFormats_shouldListMp4AfterMpegAndOggForAudio() {
        PhysicalElement page = new PhysicalElementBuilder().setPi("PPN123").setFilePath("00000001.mp3").setMimeType("audio/mpeg").build();
        page.getFileNames().put("mpeg", "00000001.mp3");
        page.getFileNames().put("ogg", "00000001.ogg");
        page.getFileNames().put("mp4", "00000001.m4a");

        Assertions.assertEquals(List.of("ogg", "mpeg", "mp3", "mp4"), page.getMediaFormats("audio"));
    }
}
