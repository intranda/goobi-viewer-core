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
package io.goobi.viewer.model.cms.widgets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseEnabledTest;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.dao.impl.JPADAO;
import io.goobi.viewer.dao.impl.TestDatabase;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

/**
 * Changes to {@link io.goobi.viewer.model.translations.TranslatedText} fields must reach the database even if the edited instance has been handed to
 * EclipseLink before. Without {@code @Mutable} on the field, the shared cache holds a reference to the edited instance, so the next merge detects no
 * change and writes nothing. The test persistence unit disables the shared cache, so these tests use a factory with the shared cache enabled, as in
 * production.
 */
class TranslatedTextPersistenceTest extends AbstractDatabaseEnabledTest {

    private static EntityManagerFactory emf;
    private static IDAO cachedDao;

    @BeforeAll
    static void setUpCachedFactory() throws Exception {
        String databaseName = TestDatabase.databaseName() + "_sharedcache";
        TestDatabase.recreateDatabase(databaseName);
        Map<String, String> properties = new HashMap<>(TestDatabase.persistenceProperties(databaseName));
        properties.put("eclipselink.cache.shared.default", "true");
        emf = Persistence.createEntityManagerFactory("intranda_viewer_test", properties);
        cachedDao = new JPADAO(emf);
    }

    @AfterAll
    static void tearDownCachedFactory() {
        emf.close();
    }

    /** Simulates an application restart: the next read comes from the database. */
    private static void evictSharedCache(IDAO dao) {
        ((JPADAO) dao).getFactory().getCache().evictAll();
    }

    @Test
    void updateCustomWidget_shouldPersistChangeAfterLoad() throws Exception {
        IDAO dao = cachedDao;
        HtmlSidebarWidget widget = new HtmlSidebarWidget();
        widget.getHtmlText().setValue("v1", Locale.GERMAN);
        dao.addCustomWidget(widget);

        HtmlSidebarWidget edit = (HtmlSidebarWidget) dao.getCustomWidget(widget.getId());
        edit.getHtmlText().setValue("v2", Locale.GERMAN);
        dao.updateCustomWidget(edit);

        evictSharedCache(dao);
        HtmlSidebarWidget fromDb = (HtmlSidebarWidget) dao.getCustomWidget(widget.getId());
        assertEquals("v2", fromDb.getHtmlText().getText(Locale.GERMAN));
    }

    @Test
    void updateCustomWidget_shouldPersistSecondChangeOfSameInstance() throws Exception {
        IDAO dao = cachedDao;
        HtmlSidebarWidget widget = new HtmlSidebarWidget();
        widget.getHtmlText().setValue("v1", Locale.GERMAN);
        dao.addCustomWidget(widget);

        HtmlSidebarWidget edit = (HtmlSidebarWidget) dao.getCustomWidget(widget.getId());
        edit.getHtmlText().setValue("v2", Locale.GERMAN);
        dao.updateCustomWidget(edit);
        // user keeps editing on the same page and saves again
        edit.getHtmlText().setValue("v3", Locale.GERMAN);
        dao.updateCustomWidget(edit);

        evictSharedCache(dao);
        HtmlSidebarWidget fromDb = (HtmlSidebarWidget) dao.getCustomWidget(widget.getId());
        assertEquals("v3", fromDb.getHtmlText().getText(Locale.GERMAN));
    }

    @Test
    void updateCustomWidget_shouldPersistChangeOfInstancePassedToAdd() throws Exception {
        // add, then edit the very instance that was persisted (e.g. bean keeps the new widget after first save)
        IDAO dao = cachedDao;
        HtmlSidebarWidget widget = new HtmlSidebarWidget();
        widget.getHtmlText().setValue("v1", Locale.GERMAN);
        dao.addCustomWidget(widget);
        widget.getHtmlText().setValue("v2", Locale.GERMAN);
        dao.updateCustomWidget(widget);

        evictSharedCache(dao);
        HtmlSidebarWidget fromDb = (HtmlSidebarWidget) dao.getCustomWidget(widget.getId());
        assertEquals("v2", fromDb.getHtmlText().getText(Locale.GERMAN));
    }
}
