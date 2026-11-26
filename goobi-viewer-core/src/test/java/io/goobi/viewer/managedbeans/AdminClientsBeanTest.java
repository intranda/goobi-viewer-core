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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;

/**
 * @author florian
 *
 */
class AdminClientsBeanTest {

    /**
     * @see AdminClientsBean#getConfiguredClientsModel()
     * @verifies table data provider
     */
    @Test
    void getConfiguredClientsModel_shouldTableDataProvider() throws DAOException {
        
        List<ClientApplication> clients = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            clients.add(createClient(i+1));
        }

        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getAllClientApplications()).thenReturn(clients);
        
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        
        List<ClientApplication> pageList = bean.getConfiguredClientsModel().getPaginatorList();
        assertEquals(10, pageList.size());
        assertEquals("Name_1", pageList.get(0).getName());
        
        bean.getConfiguredClientsModel().cmdMoveNext();
        pageList = bean.getConfiguredClientsModel().getPaginatorList();
        assertEquals(10, pageList.size());
        assertEquals("Name_11", pageList.get(0).getName());
        
        bean.getConfiguredClientsModel().getFilter(AdminClientsBean.DEFAULT_TABLE_FILTER).setValue("10");
        bean.getConfiguredClientsModel().cmdMoveFirst();
        pageList = bean.getConfiguredClientsModel().getPaginatorList();
        assertEquals(2, pageList.size());
        assertEquals("Name_10", pageList.get(0).getName());
        assertEquals("Name_100", pageList.get(1).getName());
        
        bean.getConfiguredClientsModel().setSortField("name");
        bean.getConfiguredClientsModel().setSortOrder(SortOrder.DESCENDING);
        pageList = bean.getConfiguredClientsModel().getPaginatorList();
        assertEquals(2, pageList.size());
        assertEquals("Name_10", pageList.get(1).getName());
        assertEquals("Name_100", pageList.get(0).getName());
    }

    /**
     * @see AdminClientsBean#setSelectedClientId(Long)
     * @verifies select client for superuser
     */
    @Test
    void setSelectedClientId_shouldSelectClientForSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        ClientApplication client = createClient(5);
        Mockito.when(dao.getClientApplication(5L)).thenReturn(client);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.setSelectedClientId(5L);
        }
        assertSame(client, bean.getSelectedClient());
    }

    /**
     * @see AdminClientsBean#setSelectedClientId(Long)
     * @verifies not select client for non superuser
     */
    @Test
    void setSelectedClientId_shouldNotSelectClientForNonSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getClientApplication(5L)).thenReturn(createClient(5));
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.setSelectedClientId(5L);
        }
        assertNull(bean.getSelectedClient());
        verify(dao, never()).getClientApplication(anyLong());
    }

    /**
     * @see AdminClientsBean#accept(ClientApplication)
     * @verifies not grant access for non superuser
     */
    @Test
    void accept_shouldNotGrantAccessForNonSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        ClientApplication client = createClient(5);
        client.setAccessStatus(AccessStatus.REQUESTED);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.accept(client);
        }
        assertEquals(AccessStatus.REQUESTED, client.getAccessStatus());
        verify(dao, never()).saveClientApplication(any());
    }

    /**
     * @see AdminClientsBean#save(ClientApplication)
     * @verifies save client for superuser
     */
    @Test
    void save_shouldSaveClientForSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        ClientApplication client = createClient(5);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.save(client);
        }
        verify(dao).saveClientApplication(client);
    }

    /**
     * @see AdminClientsBean#save(ClientApplication)
     * @verifies not save client for non superuser
     */
    @Test
    void save_shouldNotSaveClientForNonSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.save(createClient(5));
        }
        verify(dao, never()).saveClientApplication(any());
    }

    /**
     * @see AdminClientsBean#delete(ClientApplication)
     * @verifies delete client for superuser
     */
    @Test
    void delete_shouldDeleteClientForSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        ClientApplication client = createClient(5);
        client.setId(5L);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            bean.delete(client);
        }
        verify(dao).deleteClientApplication(5L);
    }

    /**
     * @see AdminClientsBean#delete(ClientApplication)
     * @verifies not delete client for non superuser
     */
    @Test
    void delete_shouldNotDeleteClientForNonSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        ClientApplication client = createClient(5);
        client.setId(5L);
        // No user bean at all, as for an anonymous request
        try (MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getUserBean).thenReturn(null);
            bean.delete(client);
        }
        verify(dao, never()).deleteClientApplication(anyLong());
    }

    /**
     * @see AdminClientsBean#reject(ClientApplication)
     * @verifies not delete client for non superuser
     */
    @Test
    void reject_shouldNotDeleteClientForNonSuperuser() throws DAOException {
        IDAO dao = Mockito.mock(IDAO.class);
        AdminClientsBean bean = new AdminClientsBean(dao, 10);
        ClientApplication client = createClient(5);
        client.setId(5L);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            bean.reject(client);
        }
        verify(dao, never()).deleteClientApplication(anyLong());
    }

    /**
     * Mocks {@link BeanUtils#getUserBean()} with a user bean whose {@link UserBean#isAdmin()} returns the given value. The caller must close the
     * returned mock.
     *
     * @param admin true for a superuser
     * @return Static mock of {@link BeanUtils}
     */
    private static MockedStatic<BeanUtils> mockUserBean(boolean admin) {
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.isAdmin()).thenReturn(admin);
        MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class);
        beanUtils.when(BeanUtils::getUserBean).thenReturn(userBean);
        return beanUtils;
    }

    /**
     * @param i
     * @return
     */
    private ClientApplication createClient(int i) {
        ClientApplication client = new ClientApplication(Integer.toString(i));
        client.setName("Name_" + i);
        client.setClientIp(i + "." + i + "." + i + "." + i);
        client.setAccessStatus(AccessStatus.GRANTED);
        return client;
    }

}
