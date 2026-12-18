/*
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

import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.managedbeans.tabledata.TableDataSourceException;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.security.clients.ClientApplication;
import io.goobi.viewer.model.security.clients.ClientApplication.AccessStatus;
import io.goobi.viewer.model.security.clients.ClientApplicationManager;
import jakarta.enterprise.context.SessionScoped;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Backing bean for pages adminClientEdit.xhtml and adminClients.xhtml.
 * 
 * @author Florian Alpers
 */
@Named
@SessionScoped
public class AdminClientsBean implements Serializable {

    /** Default table filter key covering name, IP address, and client identifier columns. */
    public static final String DEFAULT_TABLE_FILTER = "name_ip_identifier";
    private static final long serialVersionUID = -614644783330750969L;
    private static final Logger logger = LogManager.getLogger(AdminClientsBean.class);
    private static final int LIST_ENTRIES_PER_PAGE = 10;

    private final IDAO dao;

    private ClientApplication selectedClient = null;

    private final TableDataProvider<ClientApplication> configuredClientsModel;

    /**
     * Creates a new AdminClientsBean instance for testing.
     * 
     * @param dao DAO instance used for database access
     * @param listEntriesPerPage number of entries shown per page in the client list
     */
    AdminClientsBean(IDAO dao, int listEntriesPerPage) {
        this.dao = dao;
        configuredClientsModel = createDataTableProvider(listEntriesPerPage);
    }

    /**
     * Creates a new AdminClientsBean instance.
     */
    public AdminClientsBean() {
        try {
            dao = DataManager.getInstance().getDao();
            configuredClientsModel = createDataTableProvider(LIST_ENTRIES_PER_PAGE);
        } catch (DAOException e) {
            logger.error(e.toString(), e);
            throw new IllegalStateException("Cannot initialize bean without connection to dao");
        }
    }

    /**
     * Gets the model used for paginated listing configured clients.
     *
     * @return the {@link io.goobi.viewer.managedbeans.tabledata.TableDataProvider} used for paginated listing of configured client applications
     * @should table data provider
     */
    public TableDataProvider<ClientApplication> getConfiguredClientsModel() {
        return configuredClientsModel;
    }

    /**
     * Set the client currently being edited by its database id.
     * 
     * @param id database id. If null or not matching an existing client, the selected client will be null
     * @throws DAOException if a database error occurs
     * @should select client for superuser
     * @should not select client for non superuser
     */
    public void setSelectedClientId(Long id) throws DAOException {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Client {} not selected for editing: current user is not a superuser.", id);
            this.setSelectedClient(null);
            return;
        }
        if (id != null) {
            this.setSelectedClient(dao.getClientApplication(id));
        } else {
            this.setSelectedClient(null);
        }
    }

    /**
     * Gets the id of the client currently being edited.
     * 
     * @return client database id or null if no client is selected
     */
    public Long getSelectedClientId() {
        if (this.selectedClient != null) {
            return this.selectedClient.getId();
        }
        return null;
    }

    /**
     * Sets the currently edited client.
     *
     * @param selectedClient the client application currently being edited in the admin interface
     */
    public void setSelectedClient(ClientApplication selectedClient) {
        this.selectedClient = selectedClient;
    }

    /**
     * Gets the currently edited client.
     *
     * @return the {@link io.goobi.viewer.model.security.clients.ClientApplication} currently being edited, or null if none selected
     */
    public ClientApplication getSelectedClient() {
        return selectedClient;
    }

    /**
     * 'Accept' a registered client by setting its {@link ClientApplication#getAccessStatus()} to {@link AccessStatus#GRANTED}.
     * 
     * @param client client application to grant access to
     * @should not grant access for non superuser
     */
    public void accept(ClientApplication client) {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Client not accepted: current user is not a superuser.");
            return;
        }
        client.setAccessStatus(AccessStatus.GRANTED);
        client.initializeSubnetMask();
        save(client);
    }

    /**
     * Reject a registered client by calling {@link #delete(ClientApplication)} on it.
     * 
     * @param client client application to reject and delete
     * @return pretty url of admin/clients overview page
     * @should not delete client for non superuser
     */
    public String reject(ClientApplication client) {
        delete(client);
        return "pretty:adminClients";
    }

    /**
     * Saves the given client to database.
     * 
     * @param client client application to persist
     * @should save client for superuser
     * @should not save client for non superuser
     */
    public void save(ClientApplication client) {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Client not saved: current user is not a superuser.");
            return;
        }
        String clientId = Optional.ofNullable(client).map(ClientApplication::getClientIdentifier).orElse("-");
        try {
            if (client != null && dao.saveClientApplication(client) != null) {
                Messages.info(null, "admin__clients__save_client__success", clientId);
            } else {
                Messages.error(null, "admin__clients__save_client__error", clientId);
            }
        } catch (DAOException e) {
            logger.error(e.toString(), e);
            Messages.error(null, "admin__clients__save_client__error", clientId);
        }
    }

    /**
     * Deletes given client from database.
     * 
     * @param client client application to remove from the database
     * @return Navigation outcome
     * @should delete client for superuser
     * @should not delete client for non superuser
     */
    public String delete(ClientApplication client) {
        if (!isSuperuserLoggedIn()) {
            logger.warn("Client not deleted: current user is not a superuser.");
            return "pretty:adminClients";
        }
        String clientId = Optional.ofNullable(client).map(ClientApplication::getClientIdentifier).orElse("-");
        try {
            if (client != null && dao.deleteClientApplication(client.getId())) {
                Messages.info(null, "admin__clients__delete_client__success", clientId);
            } else {
                Messages.error(null, "admin__clients__delete_client__error", clientId);
            }
        } catch (DAOException e) {
            logger.error(e.toString(), e);
            Messages.error(null, "admin__clients__delete_client__error", clientId);
        }
        return "pretty:adminClients";
    }

    private TableDataProvider<ClientApplication> createDataTableProvider(int entriesPerPage) {
        TableDataProvider<ClientApplication> provider = new TableDataProvider<>(new TableDataSource<ClientApplication>() {

            private long totalNumberOfRecords = 0;

            @Override
            public List<ClientApplication> getEntries(int first, int pageSize, String sortField, SortOrder sortOrder, Map<String, String> filters)
                    throws TableDataSourceException {
                Stream<ClientApplication> stream;
                try {
                    //get all configured clients
                    List<ClientApplication> list = dao.getAllClientApplications();
                    stream = list.stream()
                            .filter(c -> AccessStatus.NON_APPLICABLE != c.getAccessStatus())
                            .filter(c -> AccessStatus.REQUESTED != c.getAccessStatus());

                    //filters
                    for (Entry<String, String> entry : filters.entrySet()) {
                        String filterValue = entry.getValue();
                        if (StringUtils.isNotBlank(filterValue)) {
                            stream = stream.filter(c -> matchesFilter(c, entry.getKey(), filterValue));
                        }
                    }

                    //sorting
                    int sortDirectionFactor = SortOrder.DESCENDING.equals(sortOrder) ? -1 : 1; // desc - asc
                    if ("name".equals(sortField)) {
                        stream = stream.sorted((c1, c2) -> sortDirectionFactor * Strings.CS.compare(c1.getName(), c2.getName()))
                                .sorted((c1, c2) -> sortDirectionFactor * Strings.CS.compare(c1.getClientIdentifier(), c2.getClientIdentifier()));
                    } else if ("ip".equals(sortField)) {
                        stream = stream.sorted((c1, c2) -> sortDirectionFactor * Strings.CS.compare(c1.getClientIp(), c2.getClientIp()));
                    } else if ("dateRegistered".equals(sortField)) {
                        stream = stream.sorted((c1, c2) -> sortDirectionFactor * c1.getDateRegistered().compareTo(c2.getDateRegistered()));
                    } else if ("dateLastAccess".equals(sortField)) {
                        stream = stream.sorted((c1, c2) -> sortDirectionFactor * c1.getDateLastAccess().compareTo(c2.getDateLastAccess()));
                    }

                    //from-to
                    stream = stream.skip(first).limit(pageSize);

                    return stream.collect(Collectors.toList());

                } catch (DAOException e) {
                    throw new TableDataSourceException(e);
                }

            }

            @Override
            public long getTotalNumberOfRecords(Map<String, String> filters) {
                if (totalNumberOfRecords == 0) {
                    Stream<ClientApplication> stream;
                    try {
                        stream = dao.getAllClientApplications().stream();

                        //filters
                        for (Entry<String, String> entry : filters.entrySet()) {
                            String filterValue = entry.getValue();
                            if (StringUtils.isNotBlank(filterValue)) {
                                stream = stream.filter(c -> matchesFilter(c, entry.getKey(), filterValue));
                            }
                        }

                        this.totalNumberOfRecords = stream.count();
                    } catch (DAOException e) {
                        throw new TableDataSourceException(e);
                    }
                }
                return this.totalNumberOfRecords;
            }

            @Override
            public void resetTotalNumberOfRecords() {
                this.totalNumberOfRecords = 0;
            }

            private boolean matchesFilter(ClientApplication client, String filterName, String filterValue) {
                if (filterName.equals(DEFAULT_TABLE_FILTER)) {
                    return Optional.ofNullable(client.getName()).map(value -> value.contains(filterValue)).orElse(false)
                            || Optional.ofNullable(client.getClientIp()).map(value -> value.contains(filterValue)).orElse(false)
                            || Optional.ofNullable(client.getClientIdentifier()).map(value -> value.contains(filterValue)).orElse(false);
                }
                return true;
            }
        });

        provider.setEntriesPerPage(entriesPerPage);
        provider.getFilter(DEFAULT_TABLE_FILTER);
        return provider;
    }

    /**
     * Get a list of all clients with {@link AccessStatus#REQUESTED}.
     * 
     * @return List of clients that are not configured
     * @throws DAOException if a database error occurs
     */
    public List<ClientApplication> getNotConfiguredClients() throws DAOException {
        return dao.getAllClientApplications()
                .stream()
                .filter(c -> c.getAccessStatus().equals(AccessStatus.REQUESTED))
                .collect(Collectors.toList());
    }

    /**
     * Get a list of all clients with {@link AccessStatus#GRANTED}.
     * 
     * @return List of clients that have been granted
     * @throws DAOException if a database error occurs
     */
    public List<ClientApplication> getAllAcceptedClients() throws DAOException {
        return dao.getAllClientApplications()
                .stream()
                .filter(c -> c.getAccessStatus().equals(AccessStatus.GRANTED))
                .collect(Collectors.toList());
    }

    /**
     * Get a list of all clients with {@link AccessStatus#GRANTED} pr {@link AccessStatus#DENIED}.
     * 
     * @return List of clients that have been either granted or denied
     * @throws DAOException if a database error occurs
     */
    public List<ClientApplication> getAllConfiguredClients() throws DAOException {
        return dao.getAllClientApplications()
                .stream()
                .filter(c -> c.getAccessStatus().equals(AccessStatus.DENIED) || c.getAccessStatus().equals(AccessStatus.GRANTED))
                .collect(Collectors.toList());
    }

    /**
     * Gets the internally created client representing all clients for access rights purposes.
     *
     * @return the {@link io.goobi.viewer.model.security.clients.ClientApplication} representing all clients in access rights configuration
     * @throws DAOException if a database error occurs
     */
    public ClientApplication getAllClients() throws DAOException {
        return DataManager.getInstance().getClientManager().getAllClients();
    }

    /**
     * Check if the current session is with a client application, i.e. if client requests contain the client-application-id header
     * 
     * @return true if session belongs to a client application
     */
    public boolean isClientLoggedIn() {
        return !ClientApplicationManager.getClientFromSession(BeanUtils.getSession()).isEmpty();
    }

    /**
     * Checks if a client application is logged in that is applicable for access privileges.
     * 
     * @return true if the session contains a clientApplication with the accessStatus {@link AccessStatus#GRANTED} and if the request ip matches the
     *         client's subnet mask
     */
    public boolean isLoggedInClientAccessGranted() {
        return ClientApplicationManager.getClientFromRequest(BeanUtils.getRequest())
                .map(ClientApplication::isAccessGranted)
                .orElse(false);
    }

    public boolean isLoggedInClientFromAllowedIP() {
        HttpServletRequest request = BeanUtils.getRequest();
        if (request != null) {
            return ClientApplicationManager.getClientFromRequest(BeanUtils.getRequest())
                    .map(client -> client.matchIp(NetTools.getIpAddress(request)))
                    .orElse(false);
        }
        return false;
    }

    /**
     * The admin area also admits CMS editors, campaign owners and comment moderators (LoginFilter), so changes to client applications check the
     * role here. Read-only methods stay open: some are used outside the admin area.
     *
     * @return true if the current user is a superuser; false otherwise
     */
    private static boolean isSuperuserLoggedIn() {
        UserBean userBean = BeanUtils.getUserBean();
        return userBean != null && userBean.isAdmin();
    }
}
