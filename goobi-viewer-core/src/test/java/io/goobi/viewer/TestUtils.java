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
package io.goobi.viewer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.ContextMocker;
import io.goobi.viewer.model.security.authentication.AuthenticationProviderException;
import io.goobi.viewer.model.security.authentication.IAuthenticationProvider;
import io.goobi.viewer.model.security.authentication.LoginResult;
import io.goobi.viewer.model.security.user.User;

public class TestUtils {
    
    public static final String APPLICATION_ROOT_URL = "https://viewer.goobi.io/";
    public static final int NUM_ALL_SEARCH_SORTING_OPTIONS = 12;

    /**
     * Creates a session mock with a random id that stores its attributes like a servlet container session.
     *
     * @return Mock HttpSession
     */
    public static HttpSession mockHttpSession() {
        Map<String, Object> attributes = new LinkedHashMap<>();
        HttpSession session = Mockito.mock(HttpSession.class);
        String id = UUID.randomUUID().toString();
        Mockito.when(session.getId()).thenReturn(id);
        Mockito.when(session.getAttribute(Mockito.any())).thenAnswer(i -> attributes.get(i.getArgument(0, String.class)));
        Mockito.when(session.getAttributeNames()).thenAnswer(i -> Collections.enumeration(new ArrayList<>(attributes.keySet())));
        Mockito.doAnswer(storeAttribute(attributes)).when(session).setAttribute(Mockito.any(), Mockito.any());
        Mockito.doAnswer(i -> attributes.remove(i.getArgument(0, String.class))).when(session).removeAttribute(Mockito.any());
        return session;
    }

    /**
     * Creates a request mock for a local request to http://localhost:80 with an empty context path and English locale.
     *
     * <p>Like a servlet container for a plain request dispatch, the mock stores its attributes, creates a session from
     * {@link #mockHttpSession()} on {@code getSession()} or {@code getSession(true)}, returns null from {@code getSession(false)} until then,
     * and returns one {@link RequestDispatcher} mock per path. Parameters and further values are stubbed by the test.
     *
     * @return Mock HttpServletRequest
     */
    public static HttpServletRequest mockHttpServletRequest() {
        return mockHttpServletRequest(null);
    }

    /**
     * Creates a request mock like {@link #mockHttpServletRequest()} that belongs to the given existing session.
     *
     * @param existingSession Session of the request, or null for a request without session
     * @return Mock HttpServletRequest
     */
    public static HttpServletRequest mockHttpServletRequest(HttpSession existingSession) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        AtomicReference<HttpSession> session = new AtomicReference<>(existingSession);
        Map<String, RequestDispatcher> dispatchers = new HashMap<>();
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        Mockito.when(request.getScheme()).thenReturn("http");
        Mockito.when(request.getServerName()).thenReturn("localhost");
        Mockito.when(request.getServerPort()).thenReturn(80);
        Mockito.when(request.getContextPath()).thenReturn("");
        Mockito.when(request.getRequestURI()).thenReturn("");
        Mockito.when(request.getRequestURL()).thenAnswer(i -> new StringBuffer("http://localhost"));
        Mockito.when(request.getLocale()).thenReturn(Locale.ENGLISH);
        Mockito.when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        Mockito.when(request.getRequestDispatcher(Mockito.anyString()))
                .thenAnswer(i -> dispatchers.computeIfAbsent(i.getArgument(0), path -> Mockito.mock(RequestDispatcher.class)));
        Mockito.when(request.getAttribute(Mockito.any())).thenAnswer(i -> attributes.get(i.getArgument(0, String.class)));
        Mockito.when(request.getAttributeNames()).thenAnswer(i -> Collections.enumeration(new ArrayList<>(attributes.keySet())));
        Mockito.doAnswer(storeAttribute(attributes)).when(request).setAttribute(Mockito.any(), Mockito.any());
        Mockito.doAnswer(i -> attributes.remove(i.getArgument(0, String.class))).when(request).removeAttribute(Mockito.any());
        Mockito.when(request.getSession()).thenAnswer(i -> session.updateAndGet(s -> s != null ? s : mockHttpSession()));
        Mockito.when(request.getSession(Mockito.anyBoolean()))
                .thenAnswer(i -> Boolean.TRUE.equals(i.getArgument(0)) ? request.getSession() : session.get());
        return request;
    }

    /**
     * Returns an answer for {@code setAttribute(name, value)} that stores the value in the given map and, as the servlet API specifies, removes the
     * attribute for a null value.
     */
    private static Answer<Void> storeAttribute(Map<String, Object> attributes) {
        return i -> {
            if (i.getArgument(1) == null) {
                attributes.remove(i.getArgument(0, String.class));
            } else {
                attributes.put(i.getArgument(0), i.getArgument(1));
            }
            return null;
        };
    }

    /**
     * Stubs {@code getOutputStream()} of the given response mock so that everything written to it is collected.
     *
     * @param response Mock HttpServletResponse
     * @return Buffer holding the bytes written to the response
     * @throws IOException never; declared by the stubbed method
     */
    public static ByteArrayOutputStream captureOutputStream(HttpServletResponse response) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        Mockito.when(response.getOutputStream()).thenReturn(new ServletOutputStream() {

            @Override
            public void write(int b) {
                body.write(b);
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener writeListener) {
                // Writes are synchronous
            }
        });
        return body;
    }

    /**
     * Records what a servlet writes to a response mock: status, error message, headers and body.
     */
    public static final class RecordedResponse {

        private final HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        private final AtomicInteger status = new AtomicInteger(HttpServletResponse.SC_OK);
        private final AtomicReference<String> errorMessage = new AtomicReference<>();
        private final Map<String, String> headers = new HashMap<>();
        private final ByteArrayOutputStream body;
        private final PrintWriter writer;

        private RecordedResponse() throws IOException {
            body = captureOutputStream(response);
            writer = new PrintWriter(new OutputStreamWriter(body, StandardCharsets.UTF_8));
            Mockito.when(response.getWriter()).thenReturn(writer);
            Mockito.when(response.getStatus()).thenAnswer(i -> status.get());
            Mockito.doAnswer(i -> {
                status.set(i.getArgument(0));
                return null;
            }).when(response).setStatus(Mockito.anyInt());
            Mockito.doAnswer(i -> {
                status.set(i.getArgument(0));
                return null;
            }).when(response).sendError(Mockito.anyInt());
            Mockito.doAnswer(i -> {
                status.set(i.getArgument(0));
                errorMessage.set(i.getArgument(1));
                return null;
            }).when(response).sendError(Mockito.anyInt(), Mockito.any());
            Mockito.doAnswer(i -> {
                status.set(HttpServletResponse.SC_FOUND);
                headers.put("Location", i.getArgument(0));
                return null;
            }).when(response).sendRedirect(Mockito.any());
            Mockito.doAnswer(i -> headers.put(i.getArgument(0), i.getArgument(1))).when(response).setHeader(Mockito.any(), Mockito.any());
            Mockito.doAnswer(i -> headers.putIfAbsent(i.getArgument(0), i.getArgument(1))).when(response).addHeader(Mockito.any(), Mockito.any());
            Mockito.when(response.getHeader(Mockito.any())).thenAnswer(i -> headers.get(i.getArgument(0, String.class)));
        }

        /**
         * Returns the response mock to hand to the servlet.
         *
         * @return Mock HttpServletResponse
         */
        public HttpServletResponse getResponse() {
            return response;
        }

        public int getStatus() {
            return status.get();
        }

        public String getErrorMessage() {
            return errorMessage.get();
        }

        public String getHeader(String name) {
            return headers.get(name);
        }

        /**
         * Returns everything written to the output stream or the writer, decoded as UTF-8.
         *
         * @return Response body
         */
        public String getContentAsString() {
            writer.flush();
            return body.toString(StandardCharsets.UTF_8);
        }
    }

    /**
     * Creates a response mock that records status, error message, headers and body like a servlet container response.
     *
     * <p>{@code sendRedirect} sets status 302 and the Location header; the status is 200 until set.
     *
     * @return Recording wrapper around the response mock
     * @throws IOException never; declared by the stubbed methods
     */
    public static RecordedResponse recordHttpServletResponse() throws IOException {
        return new RecordedResponse();
    }

    /**
     * Creates a Mockito-created FacesContext with an ExternalContext, ServletContext and session map. It can then be extended by tests to return
     * beans, etc.
     *
     * @return Mock FacesContext
     */
    public static FacesContext mockFacesContext() {
        FacesContext facesContext = ContextMocker.mockFacesContext();

        ExternalContext externalContext = Mockito.mock(ExternalContext.class);
        Mockito.when(facesContext.getExternalContext()).thenReturn(externalContext);

        ServletContext servletContext = Mockito.mock(ServletContext.class);
        Mockito.when(externalContext.getContext()).thenReturn(servletContext);

        Map<String, Object> sessionMap = new HashMap<>();
        Mockito.when(externalContext.getSessionMap()).thenReturn(sessionMap);

        return facesContext;
    }

    public static IAuthenticationProvider testAuthenticationProvider = new IAuthenticationProvider() {

        private User user = null;

        @Override
        public void logout() throws AuthenticationProviderException {
            //F
        }

        @Override
        public CompletableFuture<LoginResult> login(String loginName, String password) throws AuthenticationProviderException {
            LoginResult result;
            try {
                user = DataManager.getInstance().getDao().getUserByEmail(loginName);
                if (user != null && user.getPasswordHash().equals(password)) {
                    result = new LoginResult(null, null, Optional.ofNullable(user), false);
                } else {
                    result = new LoginResult(null, null, Optional.empty(), true);
                }
            } catch (DAOException e) {
                throw new AuthenticationProviderException(e);
            }
            return CompletableFuture.completedFuture(result);
        }

        @Override
        public String getType() {
            return "test";
        }

        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean allowsPasswordChange() {
            return false;
        }

        @Override
        public boolean allowsNicknameChange() {
            return true;
        }

        @Override
        public boolean allowsEmailChange() {
            return false;
        }

        @Override
        public List<String> getAddUserToGroups() {
            return Collections.emptyList();
        }

        @Override
        public void setAddUserToGroups(List<String> addUserToGroups) {
            //
        }

        @Override
        public String getRedirectUrl() {
            return null;
        }

        @Override
        public void setRedirectUrl(String redirectUrl) {
            //            
        }
    };

    /**
     * Action executed while log output is captured.
     */
    @FunctionalInterface
    public interface LoggedAction {
        void run() throws Exception;
    }

    /**
     * Runs the given action and returns everything the logger of the given class wrote at TRACE level and above meanwhile.
     *
     * <p>The test log configuration filters these levels, so the capture uses its own logger configuration for the duration of the action.
     *
     * @param source class whose logger is captured
     * @param action action to run
     * @return captured log messages, one per line
     * @throws Exception if the action throws
     */
    public static String captureLog(Class<?> source, LoggedAction action) throws Exception {
        StringWriter out = new StringWriter();
        LoggerContext ctx = LoggerContext.getContext(false);
        Configuration config = ctx.getConfiguration();
        WriterAppender appender = WriterAppender.newBuilder()
                .setName("capture-" + source.getName())
                .setTarget(out)
                .setLayout(PatternLayout.newBuilder().withPattern("%m%n").build())
                .build();
        appender.start();
        LoggerConfig loggerConfig = new LoggerConfig(source.getName(), Level.TRACE, false);
        loggerConfig.addAppender(appender, Level.TRACE, null);
        config.addLogger(source.getName(), loggerConfig);
        ctx.updateLoggers();
        try {
            action.run();
        } finally {
            config.removeLogger(source.getName());
            ctx.updateLoggers();
            appender.stop();
        }
        return out.toString();
    }
}
