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

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.goobi.viewer.api.rest.media.JavaSourceScan.MethodSpan;
import io.goobi.viewer.api.rest.media.JavaSourceScan.SourceFile;
import io.goobi.viewer.api.rest.media.MediaFileResolutionFilter.RouteRole;
import io.goobi.viewer.model.security.AccessPermission;
import io.goobi.viewer.model.security.RequiredPrivileges;
import jakarta.ws.rs.container.ContainerRequestContext;

class MediaFilesTest {

    private static final Pattern REQUIRE_FOR_INFO_CALL = Pattern.compile("\\brequireForInfo\\s*\\(|::\\s*requireForInfo\\b");
    private static final Set<RouteRole> INFO_ROLES = Set.of(RouteRole.INFO_JSON, RouteRole.ROOT_REDIRECT);
    /** Methods other than image information routes that may call {@link MediaFiles#requireForInfo(ContainerRequestContext)}, with reason. */
    private static final Map<String, String> REQUIRE_FOR_INFO_CALLERS = Map.of(
            "MediaFiles#require", "checks the access decision itself",
            "TempMediaImageResource#getResourceURI", "builds the public uri from the resolved name only; called by the info routes and the"
                    + " root redirect, and by info.xml after MediaFiles.require has checked the access decision");

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies return resolved file
     */
    @Test
    void require_shouldReturnResolvedFile() {
        ResolvedMediaFile resolved = new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.jpg"), List.of(), null,
                AccessPermission.granted(), RequiredPrivileges.of(), true);
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved);
        assertSame(resolved, MediaFiles.require(ctx));
    }

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies throw when not resolved
     */
    @Test
    void require_shouldThrowWhenNotResolved() {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn("not a resolved file");
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
    }

    private static ResolvedMediaFile denied() {
        return new ResolvedMediaFile("PPN1", MediaFileKind.PAGE_IMAGE, List.of("1.jpg"), List.of(), null, AccessPermission.denied(),
                RequiredPrivileges.of(), true);
    }

    /**
     * @see MediaFiles#require(ContainerRequestContext)
     * @verifies throw when not granted
     */
    @Test
    void require_shouldThrowWhenNotGranted() {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(denied());
        assertThrows(IllegalStateException.class, () -> MediaFiles.require(ctx));
    }

    /**
     * @see MediaFiles#requireForInfo(ContainerRequestContext)
     * @verifies return denied file
     */
    @Test
    void requireForInfo_shouldReturnDeniedFile() {
        ResolvedMediaFile resolved = denied();
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(MediaFiles.PROPERTY)).thenReturn(resolved);
        assertSame(resolved, MediaFiles.requireForInfo(ctx));
    }

    /**
     * @see MediaFiles#requireForInfo(ContainerRequestContext)
     * @verifies throw when not resolved
     */
    @Test
    void requireForInfo_shouldThrowWhenNotResolved() {
        assertThrows(IllegalStateException.class, () -> MediaFiles.requireForInfo(mock(ContainerRequestContext.class)));
        assertThrows(IllegalStateException.class, () -> MediaFiles.requireForInfo(null));
    }

    /**
     * @see MediaFiles#requireForInfo(ContainerRequestContext)
     * @verifies only be called by json image information routes and root redirects
     */
    @Test
    void requireForInfo_shouldOnlyBeCalledByJsonImageInformationRoutesAndRootRedirects() throws IOException, ClassNotFoundException {
        List<String> problems = new ArrayList<>();
        Set<String> listedCallers = new HashSet<>();
        int calls = 0;
        for (SourceFile source : JavaSourceScan.read("")) {
            Matcher matcher = REQUIRE_FOR_INFO_CALL.matcher(source.code());
            while (matcher.find()) {
                if (source.className().equals("MediaFiles") && source.enclosingMethod(matcher.start()).isEmpty()) {
                    continue;
                }
                calls++;
                String where = source.file() + ":" + source.line(matcher.start());
                MethodSpan span = source.enclosingMethod(matcher.start()).orElse(null);
                if (span == null) {
                    problems.add("Call outside of a method: " + where);
                    continue;
                }
                String caller = source.className() + "#" + span.name();
                if (REQUIRE_FOR_INFO_CALLERS.containsKey(caller)) {
                    listedCallers.add(caller);
                    continue;
                }
                List<Method> methods = Arrays.stream(Class.forName(source.qualifiedClassName()).getDeclaredMethods())
                        .filter(m -> m.getName().equals(span.name()))
                        .toList();
                if (methods.isEmpty() || !methods.stream().allMatch(m -> INFO_ROLES.contains(MediaFileResolutionFilter.role(m)))) {
                    problems.add("Called by " + caller + ", which is no json image information route or root redirect: " + where);
                }
            }
        }
        assertTrue(calls > 0, "No calls found");
        for (String caller : REQUIRE_FOR_INFO_CALLERS.keySet()) {
            if (!listedCallers.contains(caller)) {
                problems.add("Listed caller does not call it any more: " + caller);
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }
}
