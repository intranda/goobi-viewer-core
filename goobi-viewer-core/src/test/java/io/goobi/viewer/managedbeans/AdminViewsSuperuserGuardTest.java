/**
 * This file is part of the Goobi viewer - a content presentation and management application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free
 * Software Foundation; either version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * LoginFilter admits every user with a backend role (CMS editors, campaign owners, comment moderators) to /admin, so each superuser-only admin
 * view must check the role itself (GVC-2026-50). This test fails when a view in resources/admin/views has no such check and is not listed as
 * meant for other backend roles.
 */
class AdminViewsSuperuserGuardTest {

    private static final Path ADMIN_VIEWS = Paths.get("src/main/resources/META-INF/resources/resources/admin/views");

    /** Admin views meant for users with other backend roles; they check access themselves. */
    private static final Set<String> NOT_SUPERUSER_ONLY = Set.of("adminUserComments.xhtml");

    @Test
    void adminViews_shouldCheckForSuperuser() throws IOException {
        List<Path> views;
        try (Stream<Path> stream = Files.list(ADMIN_VIEWS)) {
            views = stream.filter(p -> p.getFileName().toString().endsWith(".xhtml"))
                    .filter(p -> !NOT_SUPERUSER_ONLY.contains(p.getFileName().toString()))
                    .toList();
        }
        assertTrue(views.size() > 10, "Admin views not found in " + ADMIN_VIEWS.toAbsolutePath());
        for (Path view : views) {
            String content = Files.readString(view, StandardCharsets.UTF_8);
            assertTrue(content.contains("#{userBean.admin"), view.getFileName() + " has no superuser check (rendered=\"#{userBean.admin}\")");
        }
    }
}
