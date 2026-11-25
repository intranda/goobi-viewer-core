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
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.intranda.metadata.multilanguage.IMetadataValue;
import de.intranda.metadata.multilanguage.MultiLanguageMetadataValue;
import de.intranda.metadata.multilanguage.SimpleMetadataValue;
import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.converter.TranslatedTextConverter;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.archives.ArchiveManager;
import io.goobi.viewer.model.archives.ArchiveResource;
import io.goobi.viewer.model.cms.recordnotes.CMSRecordNote;
import io.goobi.viewer.model.cms.recordnotes.CMSSingleRecordNote;
import io.goobi.viewer.model.translations.TranslatedText;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;

/**
 * @author florian
 *
 */
class CmsRecordNoteEditBeanTest extends AbstractDatabaseEnabledTest {

    CmsRecordNoteEditBean bean;

    FacesContext facesContext = ContextMocker.mockFacesContext();

    String englishText = "ENGLISH";
    String germanText = "GERMAN";

    /**
     * @throws java.lang.Exception
     */
    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        bean = new CmsRecordNoteEditBean();
        bean.setSelectedLocale(Locale.ENGLISH);
    }

    /**
     * @throws java.lang.Exception
     */
    @Override
    @AfterEach
    public void tearDown() throws Exception {
        super.tearDown();
    }

    /**
     * @verifies change language
     * @see CmsRecordNoteEditBean#getNote
     */
    @Test
    void getNote_shouldChangeLanguage() {
        bean.setNote(new CMSSingleRecordNote("PI1"));

        bean.setSelectedLocale(Locale.ENGLISH);
        bean.getNote().getNoteText().setText(englishText);
        //set note title as well so the note has valid english translations.
        //Otherwise bean.setSelectedLocale(Locale.GERMAN) won't change locale
        bean.getNote().getNoteTitle().setText(englishText);

        assertEquals(englishText, bean.getNote().getNoteText().getText(Locale.ENGLISH));
        assertEquals("", bean.getNote().getNoteText().getText(Locale.GERMAN));

        bean.setSelectedLocale(Locale.GERMAN);
        assertEquals("", bean.getNote().getNoteText().getText());
        bean.getNote().getNoteText().setText(germanText);
        assertEquals(germanText, bean.getNote().getNoteText().getText());
        assertEquals(germanText, bean.getNote().getNoteText().getText(Locale.GERMAN));
        assertEquals(englishText, bean.getNote().getNoteText().getText(Locale.ENGLISH));
    }

    /**
     * @verifies must fill default language first
     * @see CmsRecordNoteEditBean#setNote
     */
    @Test
    void setNote_shouldMustFillDefaultLanguageFirst() {

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());

        //session language is en
        bean.setSelectedLocale(Locale.GERMAN);

        //note only has german text
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI1");
        note.getNoteText().setText(germanText, Locale.GERMAN);
        note.getNoteTitle().setText(germanText, Locale.GERMAN);

        //when setting note, selected locale should switch to english because english texts are missing
        bean.setNote(note);
        assertEquals(Locale.ENGLISH, bean.getSelectedLocale());
        assertEquals("", bean.getNote().getNoteText().getText());

        //reset bean
        bean.setNote(null);
        bean.setSelectedLocale(Locale.GERMAN);

        //note now has english and german texts
        note.getNoteText().setText(englishText, Locale.ENGLISH);
        note.getNoteTitle().setText(englishText, Locale.ENGLISH);

        //now the selected language remains german because the set note has english texts
        bean.setNote(note);
        assertEquals(Locale.GERMAN, bean.getSelectedLocale());
        assertEquals(germanText, bean.getNote().getNoteText().getText());

    }

    /**
     * @verifies create title label multi language
     * @see CmsRecordNoteEditBean#createRecordTitle
     */
    @Test
    void createRecordTitle_shouldCreateTitleLabelMultiLanguage() {
        IMetadataValue md = new MultiLanguageMetadataValue();
        md.setValue("deutsch", "de");
        md.setValue("english", "en");
        md.setValue("francais", "fr");
        md.setValue("deutsch", "_default");

        TranslatedText text = bean.createRecordTitle(md);

        String data = new TranslatedTextConverter().convertToDatabaseColumn(text);
        String[] expected = { "\"en\":[\"english\"]", "\"de\":[\"deutsch\"]", "\"fr\":[\"francais\"]" };
        assertTrue(data.contains(expected[0]), "data String is " + data);
        assertTrue(data.contains(expected[1]), "data String is " + data);
        assertTrue(data.contains(expected[2]), "data String is " + data);
    }

    /**
     * @verifies create title label single value
     * @see CmsRecordNoteEditBean#createRecordTitle
     */
    @Test
    void createRecordTitle_shouldCreateTitleLabelSingleValue() {
        IMetadataValue md = new SimpleMetadataValue("default");

        TranslatedText text = bean.createRecordTitle(md);

        String data = new TranslatedTextConverter().convertToDatabaseColumn(text);
        assertEquals("default", data);
    }

    /**
     * @verifies confirm filled texts are complete
     * @see CmsRecordNoteEditBean#isComplete
     */
    @Test
    void isComplete_shouldConfirmFilledTextsAreComplete() {
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI1");
        bean.setNote(note);

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());
        bean.getNote().getNoteTitle().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(englishText, Locale.ENGLISH);

        assertTrue(bean.getNote().getNoteTitle().isComplete(Locale.ENGLISH));
        assertTrue(bean.getNote().getNoteText().isComplete(Locale.ENGLISH));
        assertFalse(bean.getNote().getNoteTitle().isComplete(Locale.GERMAN));
        assertFalse(bean.getNote().getNoteText().isComplete(Locale.GERMAN));
    }

    /**
     * @verifies return empty translation if no fields filled
     * @see CmsRecordNoteEditBean#isEmpty
     */
    @Test
    void isEmpty_shouldReturnTrueIfNoFieldsFilled() {
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI1");
        bean.setNote(note);

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());
        bean.getNote().getNoteTitle().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(englishText, Locale.ENGLISH);

        assertFalse(bean.isValid(Locale.GERMAN));
        assertFalse(bean.isComplete(Locale.GERMAN));
        assertTrue(bean.isEmpty(Locale.GERMAN));
    }

    /**
     * @verifies return false if not all fields filled
     * @see CmsRecordNoteEditBean#isComplete
     */
    @Test
    void isComplete_shouldReturnFalseIfNotAllFieldsFilled() {
        CMSRecordNote note = new CMSSingleRecordNote("PI1");
        bean.setNote(note);

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());

        bean.getNote().getNoteTitle().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(germanText, Locale.GERMAN);

        assertFalse(bean.isComplete(Locale.GERMAN));
        assertFalse(bean.isEmpty(Locale.GERMAN));
    }

    /**
     * @verifies return true if same fields filled as in default language
     * @see CmsRecordNoteEditBean#isComplete
     */
    @Test
    void isComplete_shouldReturnTrueIfSameFieldsFilledAsInDefaultLanguage() {
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI1");
        bean.setNote(note);

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());

        bean.getNote().getNoteText().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(germanText, Locale.GERMAN);

        assertTrue(bean.isComplete(Locale.GERMAN));
        assertFalse(bean.isEmpty(Locale.GERMAN));
    }

    /**
     * @verifies return true if all fields filled
     * @see CmsRecordNoteEditBean#isComplete
     */
    @Test
    void isComplete_shouldReturnTrueIfAllFieldsFilled() {
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI1");
        bean.setNote(note);

        //default language is en
        assertEquals(Locale.ENGLISH, BeanUtils.getDefaultLocale());

        bean.getNote().getNoteTitle().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(englishText, Locale.ENGLISH);
        bean.getNote().getNoteText().setText(germanText, Locale.GERMAN);
        bean.getNote().getNoteTitle().setText(germanText, Locale.GERMAN);

        assertTrue(bean.isComplete(Locale.GERMAN));
        assertFalse(bean.isEmpty(Locale.GERMAN));
    }

    /**
     * @throws DAOException
     * @see CmsRecordNoteEditBean#save()
     * @verifies do nothing if note null
     */
    @Test
    void save_shouldDoNothingIfNoteNull() {
        assertNull(bean.getNote());
        bean.save();
        assertNull(bean.getNote());
    }

    /**
     * @throws DAOException
     * @see CmsRecordNoteEditBean#save()
     * @verifies persist a new note to the database and make it retrievable by PI
     */
    @Test
    void save_shouldPersistANewNoteToTheDatabaseAndMakeItRetrievableByPI() throws DAOException {
        bean.setTestMode(true);
        
        CMSSingleRecordNote note = new CMSSingleRecordNote("PI3");
        bean.setNote(note);
        assertNull(bean.getNote().getId());

        assertTrue(DataManager.getInstance().getDao().getRecordNotesForPi("PI3", false).isEmpty());
        bean.save();

        List<CMSSingleRecordNote> notes = DataManager.getInstance().getDao().getRecordNotesForPi("PI3", false);
        assertEquals(1, notes.size());
        CMSRecordNote note2 = notes.get(0);
        assertNotNull(note2);
    }

    /**
     * @throws DAOException
     * @see CmsRecordNoteEditBean#save()
     * @verifies persist changed PI on an existing note when saving
     */
    @Test
    void save_shouldPersistChangedPIOnAnExistingNoteWhenSaving() throws DAOException {
        bean.setTestMode(true);
        
        CMSSingleRecordNote note = (CMSSingleRecordNote) DataManager.getInstance().getDao().getRecordNote(1L);
        assertNotNull(note);
        assertEquals(1L, note.getId());
        
        note.setRecordPi("PI3");
        bean.setNote(note);
        bean.save();

        CMSSingleRecordNote note2 = (CMSSingleRecordNote) DataManager.getInstance().getDao().getRecordNote(1L);
        assertNotNull(note2);
        assertEquals("PI3", note2.getRecordPi());
    }

    /**
     * @verifies offer the archives of the archive manager for selection
     * @see CmsRecordNoteEditBean#getArchives
     */
    @Test
    void getArchives_shouldOfferTheArchivesOfTheArchiveManagerForSelection() {
        ArchiveResource archive = new ArchiveResource("Archive 1", "ARCHIVE_1", "", "1");
        ArchiveManager archiveManager = mock(ArchiveManager.class);
        when(archiveManager.getDatabases()).thenReturn(List.of(archive));
        DataManager.getInstance().injectArchiveManager(archiveManager);
        try {
            assertEquals(List.of(archive), bean.getArchives());
        } finally {
            DataManager.getInstance().injectArchiveManager(null);
        }
    }

    /**
     * @see CmsRecordNoteEditBean#setReturnUrl(String)
     * @verifies accept url of this viewer
     */
    @Test
    void setReturnUrl_shouldAcceptUrlOfThisViewer() {
        mockRequest();
        bean.setReturnUrl("https://viewer.example.org/viewer/record/PPN123/");
        assertEquals("https://viewer.example.org/viewer/record/PPN123/", bean.getReturnUrl());
    }

    /**
     * @see CmsRecordNoteEditBean#setReturnUrl(String)
     * @verifies ignore javascript url
     */
    @Test
    void setReturnUrl_shouldIgnoreJavascriptUrl() {
        mockRequest();
        String defaultUrl = bean.getReturnUrl();
        bean.setReturnUrl("javascript:alert(document.domain)");
        assertEquals(defaultUrl, bean.getReturnUrl());
        bean.setReturnUrl("https://evil.example.org/viewer/");
        assertEquals(defaultUrl, bean.getReturnUrl());
    }

    private void mockRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getScheme()).thenReturn("https");
        when(request.getServerName()).thenReturn("viewer.example.org");
        when(request.getServerPort()).thenReturn(443);
        when(request.getContextPath()).thenReturn("/viewer");
        when(facesContext.getExternalContext().getRequest()).thenReturn(request);
    }
}
