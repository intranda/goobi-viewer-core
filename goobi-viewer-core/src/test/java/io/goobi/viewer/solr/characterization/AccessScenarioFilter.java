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
package io.goobi.viewer.solr.characterization;

import java.io.IOException;

import jakarta.faces.context.FacesContext;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpSession;

import io.goobi.viewer.exceptions.DAOException;

/**
 * Applies the current {@link AccessScenario} to every request of a REST test deployment and binds the wrapped request as current request of
 * the thread.
 */
public class AccessScenarioFilter implements Filter {

    private static volatile AccessScenario current = AccessScenario.ANONYMOUS_EXTERNAL;

    /**
     * Sets the scenario that applies to all following requests.
     *
     * @param scenario access scenario
     */
    public static void setCurrent(AccessScenario scenario) {
        current = scenario;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        AccessScenario scenario = current;
        if (!(request instanceof HttpServletRequest httpRequest)) {
            chain.doFilter(request, response);
            return;
        }
        HttpSession session;
        HttpSession created;
        try {
            session = AccessScenarios.session(scenario);
            created = session != null ? session : AccessScenarios.newSession(null);
        } catch (DAOException e) {
            throw new ServletException(e);
        }
        HttpServletRequest wrapped = new HttpServletRequestWrapper(httpRequest) {

            @Override
            public String getRemoteAddr() {
                return scenario.remoteAddress();
            }

            @Override
            public HttpSession getSession() {
                return created;
            }

            @Override
            public HttpSession getSession(boolean create) {
                return create ? created : session;
            }
        };
        FacesContext facesContext = AccessScenarios.bind(wrapped);
        try {
            chain.doFilter(wrapped, response);
        } finally {
            facesContext.release();
        }
    }
}
