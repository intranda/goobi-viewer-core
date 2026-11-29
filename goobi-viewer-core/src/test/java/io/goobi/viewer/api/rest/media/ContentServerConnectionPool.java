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

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.util.Set;

import org.apache.http.config.RegistryBuilder;
import org.apache.http.conn.DnsResolver;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;

import de.unigoettingen.sub.commons.util.PublicHostPolicy;
import de.unigoettingen.sub.commons.util.StreamUtils;

/**
 * Replaces the shared connection pool of the content server for the duration of a test, so that test servers, which can only listen on the
 * loopback address, can stand in for public hosts. The content server offers no hook for this, hence the reflection.
 */
public final class ContentServerConnectionPool implements AutoCloseable {

    private final Field field;
    private final Object original;
    private final PoolingHttpClientConnectionManager pool;

    private ContentServerConnectionPool(Field field, Object original, PoolingHttpClientConnectionManager pool) {
        this.field = field;
        this.original = original;
        this.pool = pool;
    }

    /**
     * Installs a connection pool for http that resolves host names with the given resolver.
     *
     * @param resolver resolver of the new pool
     * @return the installed pool, which restores the original pool when closed
     * @throws ReflectiveOperationException if the pool of the content server cannot be replaced
     */
    public static ContentServerConnectionPool install(DnsResolver resolver) throws ReflectiveOperationException {
        Field field = StreamUtils.class.getDeclaredField("connectionManager");
        field.setAccessible(true);
        Object original = field.get(null);
        PoolingHttpClientConnectionManager pool = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory> create().register("http", PlainConnectionSocketFactory.getSocketFactory()).build(), null,
                resolver);
        field.set(null, pool);
        return new ContentServerConnectionPool(field, original, pool);
    }

    /**
     * Returns a resolver that connects the given public hosts to the loopback address and resolves everything else with the given resolver.
     *
     * @param publicHosts public address literals or host names to connect to the loopback address
     * @param others resolver for all other hosts
     * @return the resolver
     */
    public static DnsResolver simulatingPublicHosts(Set<String> publicHosts, DnsResolver others) {
        return host -> publicHosts.contains(host) ? new InetAddress[] { InetAddress.getByAddress(host, new byte[] { 127, 0, 0, 1 }) }
                : others.resolve(host);
    }

    /**
     * Returns the public only resolver of the content server on top of the given name service; the content server creates it with the system
     * name service only, which cannot be made to answer with a public address for a test server.
     *
     * @param delegate name service of the resolver
     * @return the public only resolver
     * @throws ReflectiveOperationException if the resolver cannot be created
     */
    public static DnsResolver publicOnlyResolver(DnsResolver delegate) throws ReflectiveOperationException {
        Class<?> type = Class.forName(PublicHostPolicy.class.getName() + "$PublicOnlyDnsResolver");
        Constructor<?> constructor = type.getDeclaredConstructor(DnsResolver.class);
        constructor.setAccessible(true);
        return (DnsResolver) constructor.newInstance(delegate);
    }

    /**
     * Restores the original pool of the content server and closes the installed one.
     *
     * @throws IllegalAccessException if the original pool cannot be restored
     */
    @Override
    public void close() throws IllegalAccessException {
        field.set(null, original);
        pool.close();
    }
}
