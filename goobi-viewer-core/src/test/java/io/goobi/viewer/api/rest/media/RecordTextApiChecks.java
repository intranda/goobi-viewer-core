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
package io.goobi.viewer.api.rest.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.mockito.Mockito;

import io.goobi.viewer.api.rest.media.RecordImageApiChecks.Answer;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.model.security.IPrivilegeHolder;
import io.goobi.viewer.model.security.LicenseType;

/**
 * Checks shared by the v1 and v2 API tests of the full-text file routes (ALTO, plain text, page TEI, CMDI) and the source file route against
 * the synthetic media test records (see {@link MediaTestRecords}).
 */
public final class RecordTextApiChecks {

    /** Raw (percent-encoded as sent) file name segments that every full-text file route must reject with 400 or 404. */
    public static final List<String> ATTACK_NAMES = List.of(
            "..U002Fmediatest_restrictedU002Fa,b_03.xml",
            "..%2Fmediatest_restricted%2Fa,b_03.xml",
            "..%252Fmediatest_restricted%252Fa,b_03.xml",
            "..U002F..U002FetcU002Fhostname",
            "subU005C..U005C..U005Cx.xml",
            "%2E%2E",
            "%2E",
            "x:a,b_03.xml",
            "file:%2F%2F%2Fetc%2Fhostname",
            "a%22%20OR%20%22b.xml",
            "a%22%20OR%20%22b",
            "*",
            "*.xml",
            "seite*.xml",
            "a))%20OR%20(FILENAME_ALTO:*.xml",
            "unbekannt_98.xml",
            "unbekannt_98.txt");

    /** ALTO name of a page of the record in the test index that the media test records do not list. */
    public static final String NAME_OTHER_RECORD = "00000010.xml";
    /** German CMDI file of {@link MediaTestRecords#OPEN_PI}. */
    public static final String CMDI_DE = "mediatest_open_de.xml";

    /** Raw file name segments that the source file route must reject with 400. */
    public static final List<String> INVALID_SOURCE_NAMES = List.of("%2E%2E", "%2E", "..%2Fmedia%2Fmediatest_open%2Fseite%2001.jpg",
            "sub%5Coriginal.pdf", "orig%00inal.pdf", "orig%0Ainal.pdf", "orig%C3inal.pdf", "orig%EF%BF%BDinal.pdf");

    private static final String DATA_REPOSITORY_MARKER = "/viewer/data/";

    private RecordTextApiChecks() {
    }

    /**
     * Returns the raw path of a full-text file route.
     *
     * @param pi record identifier
     * @param route route below <code>files/</code>, e.g. <code>alto</code>
     * @param rawName file name segment as sent
     * @return path starting with <code>/records/</code>
     */
    public static String files(String pi, String route, String rawName) {
        return "/records/" + pi + "/files/" + route + "/" + rawName;
    }

    /**
     * Checks that every attack name is rejected with 400 or 404 on the given route of {@link MediaTestRecords#OPEN_PI}, without disclosing paths.
     *
     * @param baseUri base uri of the test container
     * @param route route below <code>files/</code>
     * @param query query appended to every request, e.g. <code>?lang=de</code>; empty for none
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertAttacksRejected(URI baseUri, String route, String query) throws IOException, InterruptedException {
        List<String> failures = new ArrayList<>();
        for (String name : ATTACK_NAMES) {
            String path = files(MediaTestRecords.OPEN_PI, route, name) + query;
            Answer answer = RecordImageApiChecks.get(baseUri, path);
            if (answer.status() != 400 && answer.status() != 404) {
                failures.add(answer.status() + " " + path);
            } else if (answer.text().contains(DATA_REPOSITORY_MARKER)) {
                failures.add("path disclosed: " + path);
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /**
     * Checks that the record identifier is validated: identifiers with query or path syntax are answered with 400 (404 if the container already
     * rejects the path), never with 500.
     *
     * @param baseUri base uri of the test container
     * @param route route below <code>files/</code>
     * @param rawName file name segment as sent
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertInvalidPiRejected(URI baseUri, String route, String rawName) throws IOException, InterruptedException {
        for (String pi : List.of("a%22%20OR%20%22b", "mediatest_open*", "..")) {
            Answer answer = RecordImageApiChecks.get(baseUri, files(pi, route, rawName));
            assertTrue(answer.status() == 400 || answer.status() == 404, pi + ": " + answer.status());
        }
    }

    /**
     * Checks that the ALTO file name of a page of another record is not found in {@link MediaTestRecords#OPEN_PI}.
     *
     * @param baseUri base uri of the test container
     * @param route route below <code>files/</code>
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertNameOfOtherRecordNotFound(URI baseUri, String route) throws IOException, InterruptedException {
        Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, route, NAME_OTHER_RECORD));
        assertEquals(404, answer.status());
        assertEquals("404 File not found", RecordImageApiChecks.errorOf(answer));
    }

    /**
     * Checks that ALTO files are delivered for names with special characters, the space encoded as <code>+</code> and as <code>%20</code>
     * alike.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertAltoNamesDelivered(URI baseUri) throws IOException, InterruptedException {
        Answer plus = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "alto", "seite+01.xml"));
        Answer percent = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "alto", "seite%2001.xml"));
        assertEquals(200, plus.status());
        assertEquals(200, percent.status());
        assertEquals(percent.text(), plus.text());
        for (String name : List.of("x@7.xml", "a&b_10.xml", "03+04_11.xml", "SF=08.xml", "l'image_06.xml", "Übersicht_05.xml",
                "00000012..xml")) {
            Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "alto", RecordImageApiChecks.encodePercent(name)));
            assertEquals(200, answer.status(), name);
            assertTrue(answer.text().contains("<alto"), name);
        }
    }

    /**
     * Checks that the plain text route delivers the stored text file of a page named by its ALTO or plain text name, and converts the ALTO
     * file only if no stored text file exists. The missing text file is simulated by pointing the plain text folder of the configuration, which
     * must be a Mockito spy, to an empty folder, so that the shared test data stay untouched for tests running in parallel.
     *
     * @param baseUri base uri of the test container
     * @param emptyFolder empty folder that stands in for the plain text folder
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertStoredTextPreferred(URI baseUri, Path emptyFolder) throws IOException, InterruptedException {
        for (String name : List.of("00000015.xml", "00000015.txt")) {
            Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "plaintext", name));
            assertEquals(200, answer.status(), name);
            assertEquals("mediatestfulltext15", answer.text().trim(), name);
        }
        Mockito.doReturn(emptyFolder.toString()).when(DataManager.getInstance().getConfiguration()).getFulltextFolder();
        Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "plaintext", "00000015.txt"));
        assertEquals(200, answer.status());
        assertEquals("mediatestalto15", answer.text().trim());
    }

    /**
     * Checks that the plain text of a page is decided by the documents of the page that list the file, also when the text is found through the
     * ALTO name of the page: denied for the restricted record, delivered as soon as its licence grants the full text.
     *
     * @param baseUri base uri of the test container
     * @param route <code>plaintext</code> or <code>tei</code>
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     * @throws DAOException if the licence type cannot be loaded or saved
     */
    public static void assertTextOfRestrictedPageDenied(URI baseUri, String route) throws IOException, InterruptedException, DAOException {
        for (String name : List.of("a,b_03.xml", "a,b_03.txt")) {
            assertEquals(403, RecordImageApiChecks.get(baseUri, files(MediaTestRecords.RESTRICTED_PI, route, name)).status(), name);
        }
        LicenseType licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
        licenseType.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_FULLTEXT);
        DataManager.getInstance().getDao().updateLicenseType(licenseType);
        try {
            for (String name : List.of("a,b_03.xml", "a,b_03.txt")) {
                Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.RESTRICTED_PI, route, name));
                assertEquals(200, answer.status(), name);
                assertTrue(answer.text().contains("mediatestfulltext3"), name);
            }
        } finally {
            licenseType = DataManager.getInstance().getDao().getLicenseType(MediaTestRecords.RESTRICTED_ACCESS_CONDITION);
            licenseType.getPrivileges().remove(IPrivilegeHolder.PRIV_VIEW_FULLTEXT);
            DataManager.getInstance().getDao().updateLicenseType(licenseType);
        }
    }

    /**
     * Checks that the CMDI file route delivers only the CMDI file the language selects, under its own name.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertOnlyCmdiFileOfLanguageDelivered(URI baseUri) throws IOException, InterruptedException {
        Answer german = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE) + "?lang=de");
        assertEquals(200, german.status());
        assertTrue(german.text().contains("<CMD"));
        for (String path : List.of(files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE) + "?lang=en",
                files(MediaTestRecords.OPEN_PI, "cmdi", "mediatest_restricted_de.xml") + "?lang=de",
                files(MediaTestRecords.OPEN_PI, "cmdi", RecordImageApiChecks.encode(MediaTestRecords.NAME_TIF)) + "?lang=de",
                files(MediaTestRecords.OPEN_PI, "cmdi", "mediatest_open_en.xml") + "?lang=en")) {
            Answer answer = RecordImageApiChecks.get(baseUri, path);
            assertEquals(404, answer.status(), path);
            assertFalse(answer.text().contains("<CMD"), path);
        }
        assertEquals(403, RecordImageApiChecks.get(baseUri, files(MediaTestRecords.RESTRICTED_PI, "cmdi", "mediatest_restricted_de.xml")
                + "?lang=de").status());
    }

    /**
     * Checks that a language that is no configured language code is answered with 400 on the CMDI file route.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertUnknownLanguageRejected(URI baseUri) throws IOException, InterruptedException {
        for (String language : List.of("xx", "de1", "a%22", "%2E%2E", "d")) {
            Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "cmdi", CMDI_DE) + "?lang=" + language);
            assertEquals(400, answer.status(), language);
            assertEquals("400 Invalid request", RecordImageApiChecks.errorOf(answer), language);
        }
    }

    /**
     * Checks that the source file route rejects invalid file names with 400 and a fixed message.
     *
     * @param baseUri base uri of the test container
     * @throws IOException if a request fails
     * @throws InterruptedException if interrupted
     */
    public static void assertInvalidSourceNamesRejected(URI baseUri) throws IOException, InterruptedException {
        for (String name : INVALID_SOURCE_NAMES) {
            Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", name));
            assertEquals(400, answer.status(), name);
            assertEquals("400 Invalid request", RecordImageApiChecks.errorOf(answer), name);
        }
    }

    /**
     * Checks that the source file route delivers files of the source folder of the record, but no file that a symbolic link in that folder
     * points to outside of it. The configuration must name <code>sourceFolder</code> as source folder.
     *
     * @param baseUri base uri of the test container
     * @param sourceFolder source folder of the configuration
     * @param outsideFolder folder outside of the source folder
     * @throws IOException if a request or a file operation fails
     * @throws InterruptedException if interrupted
     */
    public static void assertSourceSymlinkNotFollowed(URI baseUri, Path sourceFolder, Path outsideFolder) throws IOException, InterruptedException {
        Path recordFolder = Files.createDirectories(sourceFolder.resolve(MediaTestRecords.OPEN_PI));
        Files.writeString(recordFolder.resolve("mets.xml"), "<mets/>");
        Path secret = Files.writeString(outsideFolder.resolve("geheim.xml"), "<secret/>");
        Files.createSymbolicLink(recordFolder.resolve("link.xml"), secret);

        Answer delivered = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", "mets.xml"));
        assertEquals(200, delivered.status());
        assertEquals("<mets/>", delivered.text());
        Answer link = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", "link.xml"));
        assertEquals(404, link.status());
        assertFalse(link.text().contains("secret"));
        assertEquals(404, RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", "fehlt.xml")).status());
    }

    /**
     * Raw and stored names of customer-named files that the routes reading files directly must deliver: a plus sign, a percent sign, a colon
     * and a dollar sign in the name.
     */
    public static final List<String[]> CUSTOMER_NAMES = List.of(new String[] { "a%2Bb.pdf", "a+b.pdf" }, new String[] { "50%25.pdf", "50%.pdf" },
            new String[] { "x:y.pdf", "x:y.pdf" }, new String[] { "a$b.pdf", "a$b.pdf" });

    /**
     * Checks that the source file route delivers customer-named files (see {@link #CUSTOMER_NAMES}). The configuration must name
     * <code>sourceFolder</code> as source folder.
     *
     * @param baseUri base uri of the test container
     * @param sourceFolder source folder of the configuration
     * @throws IOException if a request or a file operation fails
     * @throws InterruptedException if interrupted
     */
    public static void assertCustomerNamedSourceFilesDelivered(URI baseUri, Path sourceFolder) throws IOException, InterruptedException {
        Path recordFolder = Files.createDirectories(sourceFolder.resolve(MediaTestRecords.OPEN_PI));
        for (String[] name : CUSTOMER_NAMES) {
            Files.writeString(recordFolder.resolve(name[1]), name[1]);
            Answer answer = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", name[0]));
            assertEquals(200, answer.status(), name[1]);
            assertEquals(name[1], answer.text(), name[1]);
        }
    }

    /**
     * Checks that the source file route delivers files of a record folder that is a relative symbolic link to another folder, but no file that is
     * itself a symbolic link. The configuration must name <code>sourceFolder</code> as source folder.
     *
     * @param baseUri base uri of the test container
     * @param sourceFolder source folder of the configuration
     * @throws IOException if a request or a file operation fails
     * @throws InterruptedException if interrupted
     */
    public static void assertLinkedRecordFolderDelivered(URI baseUri, Path sourceFolder) throws IOException, InterruptedException {
        Path realFolder = Files.createDirectories(sourceFolder.resolve(MediaTestRecords.OPEN_PI + "_001"));
        Files.writeString(realFolder.resolve("mets.xml"), "<mets/>");
        Files.createSymbolicLink(realFolder.resolve("link.xml"), realFolder.resolve("mets.xml"));
        Files.createSymbolicLink(sourceFolder.resolve(MediaTestRecords.OPEN_PI), Path.of(MediaTestRecords.OPEN_PI + "_001"));

        Answer delivered = RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", "mets.xml"));
        assertEquals(200, delivered.status());
        assertEquals("<mets/>", delivered.text());
        assertEquals(404, RecordImageApiChecks.get(baseUri, files(MediaTestRecords.OPEN_PI, "source", "link.xml")).status());
    }
}
