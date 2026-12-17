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

import java.io.Serializable;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.HtmlSanitizer;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.StringConstants;
import io.goobi.viewer.controller.StringTools;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider;
import io.goobi.viewer.managedbeans.tabledata.TableDataProvider.SortOrder;
import io.goobi.viewer.managedbeans.tabledata.TableDataSource;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.messages.ViewerResourceBundle;
import io.goobi.viewer.model.cms.CMSCategory;
import io.goobi.viewer.model.cms.CMSProperty;
import io.goobi.viewer.model.cms.Selectable;
import io.goobi.viewer.model.cms.pages.CMSPage;
import io.goobi.viewer.model.cms.pages.CMSPageTemplate;
import io.goobi.viewer.model.search.SearchAggregationType;
import io.goobi.viewer.model.search.SearchHelper;
import io.goobi.viewer.model.security.License;
import io.goobi.viewer.model.security.License.AccessType;
import io.goobi.viewer.model.security.LicenseType;
import io.goobi.viewer.model.security.LicenseTypePlaceholderInfo;
import io.goobi.viewer.model.security.Role;
import io.goobi.viewer.model.security.tickets.AccessTicket;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrTools;
import io.goobi.viewer.solr.access.IndexAccess;
import io.goobi.viewer.solr.access.UnrestrictedUse;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.model.SelectItem;
import jakarta.faces.model.SelectItemGroup;
import jakarta.inject.Named;
import jakarta.mail.MessagingException;

/**
 * Administration backend functions.
 */
@Named
@SessionScoped
public class AdminLicenseBean implements Serializable {

    private static final long serialVersionUID = 4036951960661161323L;

    /** Logger for this class. */
    private static final Logger logger = LogManager.getLogger(AdminLicenseBean.class);

    private static final String MSG_ADMIN_LICENSE_SAVE_FAILURE = "license_licenseSaveFailure";
    private static final String MSG_ADMIN_LICENSE_SAVE_SUCCESS = "license_licenseSaveSuccess";
    private static final String URL_PRETTY_ADMINLICENSES = "pretty:adminLicenses";

    private static final String EXCEPTION_TICKET_MAY_NOT_BE_NULL = "ticket may not be null";

    static final int DEFAULT_ROWS_PER_PAGE = 15;

    private TableDataProvider<AccessTicket> lazyModelTickets;

    private Role currentRole = null;
    private LicenseType currentLicenseType = null;
    private License currentLicense = null;

    private Locale selectedLanguage;

    /**
     * Creates a new AdminBean instance.
     */
    public AdminLicenseBean() {
        // the emptiness inside
    }

    /**
     * init.
     */
    @PostConstruct
    public void init() {
        lazyModelTickets = new TableDataProvider<>(new TableDataSource<AccessTicket>() {

            @Override
            public List<AccessTicket> getEntries(int first, int pageSize, final String sortField, final SortOrder sortOrder,
                    Map<String, String> filters) {
                logger.trace("getEntries<DownloadTicket>, {}-{}", first, first + pageSize);
                try {
                    String useSortField = sortField;
                    SortOrder useSortOrder = sortOrder;
                    if (StringUtils.isBlank(useSortField)) {
                        useSortField = "id";
                    }
                    return DataManager.getInstance()
                            .getDao()
                            .getActiveTickets(first, pageSize, useSortField, useSortOrder.asBoolean(), filters);
                } catch (DAOException e) {
                    logger.error(e.getMessage());
                }
                return Collections.emptyList();
            }

            @Override
            public long getTotalNumberOfRecords(Map<String, String> filters) {
                try {
                    return DataManager.getInstance().getDao().getActiveTicketCount(filters);
                } catch (DAOException e) {
                    logger.error(e.getMessage(), e);
                    return 0;
                }
            }

            @Override
            public void resetTotalNumberOfRecords() {
                // 
            }
        });
        lazyModelTickets.setEntriesPerPage(DEFAULT_ROWS_PER_PAGE);
        lazyModelTickets.getFilter("pi_email_title_requestMessage");
    }

    // LicenseType

    /**
     * Returns all existing license types. Required for admin tabs.
     *
     * @return all license types in the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<LicenseType> getAllLicenseTypes() throws DAOException {
        return DataManager.getInstance().getDao().getAllLicenseTypes();
    }

    /**
     *
     * @return Two SelectItemGroups for core and regular license types
     * @throws DAOException if a database error occurs
     * @should return two SelectItemGroups with 1 core and 5 non-core license types
     */
    public List<SelectItem> getGroupedLicenseTypeSelectItems() throws DAOException {
        List<LicenseType> licenseTypes = getAllLicenseTypes();
        if (licenseTypes.isEmpty()) {
            return Collections.emptyList();
        }

        List<LicenseType> list1 = new ArrayList<>();
        List<LicenseType> list2 = new ArrayList<>();
        for (LicenseType licenseType : licenseTypes) {
            if (licenseType.isCore()) {
                list1.add(licenseType);
            } else {
                list2.add(licenseType);
            }
        }
        List<SelectItem> ret = new ArrayList<>(licenseTypes.size());

        SelectItemGroup group1 = new SelectItemGroup(ViewerResourceBundle.getTranslation("admin__license_function", null));
        SelectItem[] array1 = new SelectItem[list1.size()];
        for (int i = 0; i < array1.length; ++i) {
            array1[i] = new SelectItem(list1.get(i), ViewerResourceBundle.getTranslation(list1.get(i).getName(), null));
        }
        group1.setSelectItems(array1);
        ret.add(group1);

        SelectItemGroup group2 = new SelectItemGroup(ViewerResourceBundle.getTranslation("admin__license", null));
        SelectItem[] array2 = new SelectItem[list2.size()];
        for (int i = 0; i < array2.length; ++i) {
            array2[i] = new SelectItem(list2.get(i), ViewerResourceBundle.getTranslation(list2.get(i).getName(), null));
        }
        group2.setSelectItems(array2);
        ret.add(group2);

        return ret;
    }

    /**
     *
     * @param core true to return core license types; false for regular ones
     * @return all license types in the database where this.core=core
     * @throws DAOException if a database error occurs
     */
    private List<LicenseType> getFilteredLicenseTypes(boolean core) throws DAOException {
        List<LicenseType> all = getAllLicenseTypes();
        if (all.isEmpty()) {
            return Collections.emptyList();
        }

        List<LicenseType> ret = new ArrayList<>(all.size());
        for (LicenseType lt : all) {
            if (lt.isCore() == core) {
                ret.add(lt);
            }
        }

        return ret;
    }

    /**
     * getAllCoreLicenseTypes.
     *
     * @return all license types in the database where core=true
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<LicenseType> getAllCoreLicenseTypes() throws DAOException {
        return getFilteredLicenseTypes(true);
    }

    /**
     * getAllRecordLicenseTypes.
     *
     * @return all license types in the database where core=false
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<LicenseType> getAllRecordLicenseTypes() throws DAOException {
        return getFilteredLicenseTypes(false);
    }

    /**
     * Returns all existing non-core license types minus <code>currentLicenseType</code>. Used for overriding license type selection.
     *
     * @return a list of all non-core license types excluding the currently selected one
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public List<LicenseType> getOtherLicenseTypes() throws DAOException {
        List<LicenseType> all = DataManager.getInstance().getDao().getAllLicenseTypes();
        if (all.isEmpty() || all.get(0).equals(this.currentLicenseType)) {
            return Collections.emptyList();
        }

        List<LicenseType> ret = new ArrayList<>(all.size() - 1);
        for (LicenseType licenseType : all) {
            if (licenseType.equals(this.currentLicenseType) || licenseType.isCore()) {
                continue;
            }
            ret.add(licenseType);
        }

        return ret;
    }

    /**
     * saveLicenseTypeAction.
     *
     * @return the navigation outcome after saving the current license type to the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String saveCurrentLicenseTypeAction() throws DAOException {
        if (currentLicenseType == null) {
            Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return URL_PRETTY_ADMINLICENSES;
        }

        // Adopt changes made to the privileges
        if (!currentLicenseType.getPrivileges().equals(currentLicenseType.getPrivilegesCopy())) {
            logger.trace("Saving changes to privileges");
            currentLicenseType.setPrivileges(new HashSet<>(currentLicenseType.getPrivilegesCopy()));
        }

        if (!currentLicenseType.isRedirect()) {
            currentLicenseType.setRedirectUrl(null);
        }

        // Sanitize HTML license-placeholder descriptions before persisting. Switched from
        // regex-based StringTools.stripJS to HtmlSanitizer.cleanRichText so all event-handler
        // attributes and javascript:/data: URI schemes are also neutralized.
        for (LicenseTypePlaceholderInfo info : currentLicenseType.getImagePlaceholders()) {
            String desc = currentLicenseType.getPlaceholderDescription(info.getLanguage()).getTranslationValue();
            if (StringUtils.isNotEmpty(desc)) {
                currentLicenseType.getPlaceholderDescription(info.getLanguage()).setTranslationValue(HtmlSanitizer.cleanRichText(desc));
            }
        }

        // Reject configurations where the license type's overrides form a cycle back to itself. A reciprocal/cyclic override
        // has no well-defined public baseline; it is rejected here rather than allowed to reach the access check.
        if (createsOverrideCycle(currentLicenseType)) {
            logger.warn("Rejected license type '{}': overridden licenses form a cycle.", currentLicenseType.getName());
            Messages.error("admin__license_override_cycle_error");
            return currentLicenseType.getId() != null ? "pretty:adminLicenseEdit" : "pretty:adminLicenseNew";
        }

        if (currentLicenseType.getId() != null) {
            LicenseType updated = DataManager.getInstance().getDao().updateLicenseType(currentLicenseType);
            if (updated != null) {
                // Continue working with the persisted instance so children added during this edit (e.g. image
                // placeholders) carry their generated id for subsequent saves in this session.
                currentLicenseType = updated;
                logger.trace("License type '{}' updated successfully", currentLicenseType.getName());
                Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
            } else {
                Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminLicenseEdit";
            }
        } else {
            LicenseType added = DataManager.getInstance().getDao().addLicenseType(currentLicenseType);
            if (added != null) {
                currentLicenseType = added;
                Messages.info(StringConstants.MSG_ADMIN_ADDED_SUCCESSFULLY);
            } else {
                Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
                return "pretty:adminLicenseNew";
            }
        }

        return URL_PRETTY_ADMINLICENSES;
    }

    /**
     * Checks whether the proposed overridden license types of the given license type create an override cycle that returns
     * to the type itself (including it overriding itself). {@link LicenseType#equals(Object)}/{@code hashCode} are name-based,
     * so the graph is keyed by license type name.
     *
     * @param start the license type being saved, with its proposed {@code overriddenLicenseTypes}
     * @return true if saving would create a cyclic override configuration
     * @throws DAOException if the license types cannot be loaded
     */
    boolean createsOverrideCycle(LicenseType start) throws DAOException {
        return createsOverrideCycle(start, DataManager.getInstance().getDao().getAllLicenseTypes());
    }

    /**
     * Detects whether {@code start}'s proposed overridden license types create an override cycle that returns to
     * {@code start} (including a self-override), given the full set of license types. Exposed as a static, list-taking
     * method so the graph traversal can be unit-tested without a DAO.
     *
     * @param start the license type being saved, with its proposed {@code overriddenLicenseTypes}
     * @param allLicenseTypes all persisted license types (the edges for {@code start} are taken from {@code start} itself)
     * @return true if saving would create a cyclic override configuration
     * @should detect reciprocal override cycle
     * @should detect self override cycle
     * @should return false for acyclic overrides
     */
    static boolean createsOverrideCycle(LicenseType start, List<LicenseType> allLicenseTypes) {
        String startName = start.getName();
        if (startName == null) {
            return false;
        }
        // Build the override graph (license type name -> names it overrides), then substitute the proposed edges of the
        // type being saved (which may not be persisted yet, or may differ from its persisted state).
        Map<String, Set<String>> graph = new HashMap<>();
        for (LicenseType licenseType : allLicenseTypes) {
            graph.put(licenseType.getName(), overriddenNames(licenseType));
        }
        graph.put(startName, overriddenNames(start));

        // A cycle through the saved type exists if, following override edges from its proposed targets, we can reach it again.
        Deque<String> stack = new ArrayDeque<>(graph.get(startName));
        Set<String> visited = new HashSet<>();
        while (!stack.isEmpty()) {
            String current = stack.pop();
            if (startName.equals(current)) {
                return true;
            }
            if (visited.add(current)) {
                Set<String> next = graph.get(current);
                if (next != null) {
                    stack.addAll(next);
                }
            }
        }
        return false;
    }

    private static Set<String> overriddenNames(LicenseType licenseType) {
        Set<String> names = new HashSet<>(licenseType.getOverriddenLicenseTypes().size());
        for (LicenseType overridden : licenseType.getOverriddenLicenseTypes()) {
            names.add(overridden.getName());
        }
        return names;
    }

    /**
     * deleteLicenseTypeAction.
     *
     * @param licenseType a {@link io.goobi.viewer.model.security.LicenseType} object.
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteLicenseTypeAction(LicenseType licenseType) throws DAOException {
        if (licenseType == null) {
            return "";
        }

        if (DataManager.getInstance().getDao().deleteLicenseType(licenseType)) {
            Messages.info(StringConstants.MSG_ADMIN_DELETED_SUCCESSFULLY);

        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        }

        return licenseType.isCore() ? "pretty:adminRoles" : "pretty:adminLicenseTypes";
    }

    /**
     * newCurrentLicenseTypeAction.
     *
     * @param name name to assign to the new license type
     */
    public void newCurrentLicenseTypeAction(String name) {
        logger.trace("newCurrentLicenseTypeAction({})", name);
        currentLicenseType = new LicenseType(name);
    }

    /**
     * resetCurrentRoleLicenseAction.
     */
    public void resetCurrentRoleLicenseAction() {
        currentLicenseType = new LicenseType();
        currentLicenseType.setCore(true);
    }

    // License

    public List<License> getAllLicenses() throws DAOException {
        return DataManager.getInstance().getDao().getAllLicenses();
    }

    /**
     *
     * @param licenseType the license type to check for usage
     * @return true if at least one license uses the given license type; false otherwise
     * @throws DAOException if a database error occurs
     */
    public boolean isLicenseTypeInUse(LicenseType licenseType) throws DAOException {
        if (licenseType == null) {
            return false;
        }

        return DataManager.getInstance().getDao().getLicenseCount(licenseType) > 0;
    }

    /**
     *
     * @param licenseTypeName name of the license type to query records for
     * @return Number of records with the given licenseTypeName that have the ACCESSCONDITION_CONCURRENTUSE field
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public long getConcurrentViewsLimitRecordCountForLicenseType(String licenseTypeName) throws IndexUnreachableException, PresentationException {
        return IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION)
                .getHitCount("+" + SolrConstants.ACCESSCONDITION + ":\"" + licenseTypeName
                        + "\" +" + SolrConstants.ISWORK + ":true +" + SolrConstants.ACCESSCONDITION_CONCURRENTUSE + ":*");
    }

    /**
     *
     * @param licenseTypeName name of the license type to query records for
     * @return Number of records with the given licenseTypeName that have the ACCESSCONDITION_PDF_PERCENTAGE_QUOTA field
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public long getPdfQuotaRecordCountForLicenseType(String licenseTypeName) throws IndexUnreachableException, PresentationException {
        return IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION)
                .getHitCount("+" + SolrConstants.ACCESSCONDITION + ":\"" + licenseTypeName
                        + "\" +" + SolrConstants.ISWORK + ":true +" + SolrConstants.ACCESSCONDITION_PDF_PERCENTAGE_QUOTA + ":*");
    }

    /**
     *
     * @param licenseType the license type to retrieve licenses for
     * @return Number of licenses with of given {@link LicenseType}
     * @throws DAOException if a database error occurs
     */
    public List<License> getLicenses(LicenseType licenseType) throws DAOException {
        return DataManager.getInstance().getDao().getLicenses(licenseType);
    }

    /**
     * Creates <code>currentLicense</code> to a new instance.
     */
    public void newCurrentLicenseAction() {
        logger.trace("newCurrentLicenseAction");
        setCurrentLicense(new License());
    }

    /**
     * Adds the current License to the licensee (User, UserGroup or IpRange). It is imperative that the licensee object is refreshed after updating so
     * that a new license object is an ID attached. Otherwise the list of licenses will throw an NPE!
     *
     * @return Navigation outcome
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public String saveCurrentLicenseAction() throws DAOException, PresentationException {
        logger.trace("saveCurrentLicenseAction");
        if (currentLicense == null) {
            Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
            return "";
        }

        // Sync changes made to the privileges
        if (!currentLicense.getPrivileges().equals(currentLicense.getPrivilegesCopy())) {
            logger.trace("Saving changes to privileges");
            currentLicense.setPrivileges(new HashSet<>(currentLicense.getPrivilegesCopy()));
        }
        // Sync changes made to allowed subthemes
        if (currentLicense.getSelectableSubthemes() != null && !currentLicense.getSelectableSubthemes().isEmpty()) {
            currentLicense.getSubthemeDiscriminatorValues().clear();
            for (Selectable<String> selectable : currentLicense.getSelectableSubthemes()) {
                if (selectable.isSelected()) {
                    currentLicense.getSubthemeDiscriminatorValues().add(selectable.getValue());
                }
            }
        }
        // Sync changes made to allowed categories
        if (currentLicense.getSelectableCategories() != null && !currentLicense.getSelectableCategories().isEmpty()) {
            currentLicense.getAllowedCategories().clear();
            for (Selectable<CMSCategory> selectable : currentLicense.getSelectableCategories()) {
                if (selectable.isSelected()) {
                    currentLicense.getAllowedCategories().add(selectable.getValue());
                }
            }
        }
        // Sync changes made to allowed templates
        if (currentLicense.getSelectableTemplates() != null && !currentLicense.getSelectableTemplates().isEmpty()) {
            currentLicense.getAllowedCmsTemplates().clear();
            for (Selectable<CMSPageTemplate> selectable : currentLicense.getSelectableTemplates()) {
                if (selectable.isSelected()) {
                    currentLicense.getAllowedCmsTemplates().add(selectable.getValue());
                }
            }
        }

        boolean error = false;
        if (currentLicense.getId() != null) {
            License updated = DataManager.getInstance().getDao().updateLicense(currentLicense);
            if (updated != null) {
                // Continue working with the persisted instance so licensees added during this edit carry their
                // generated id for subsequent saves in this session.
                currentLicense = updated;
                logger.trace("License '{}' updated successfully", currentLicense.getId());
                Messages.info(MSG_ADMIN_LICENSE_SAVE_SUCCESS);
            } else {
                Messages.error(MSG_ADMIN_LICENSE_SAVE_FAILURE);
                error = true;
            }
        } else {
            License added = DataManager.getInstance().getDao().addLicense(currentLicense);
            if (added != null) {
                currentLicense = added;
                Messages.info(MSG_ADMIN_LICENSE_SAVE_SUCCESS);
            } else {
                Messages.error(MSG_ADMIN_LICENSE_SAVE_FAILURE);
                error = true;
            }
        }

        if (error) {
            if (currentLicense.getId() != null) {
                return "pretty:adminRightsEdit";
            }
            return "pretty:adminRightsNew";
        }

        return "pretty:adminRights";
    }

    /**
     * deleteLicenseAction.
     *
     * @param license a {@link io.goobi.viewer.model.security.License} object.
     * @return the navigation outcome after deleting the given license from the database
     * @throws io.goobi.viewer.exceptions.DAOException if any.
     */
    public String deleteLicenseAction(License license) throws DAOException {
        if (license == null) {
            throw new IllegalArgumentException("license may not be null");
        }

        logger.debug("removing license: {}", license.getLicenseType().getName());
        if (DataManager.getInstance().getDao().deleteLicense(license)) {
            Messages.info("license_deleteSuccess");
        } else {
            Messages.error("license_deleteFailure");
        }

        return "pretty:adminRights";
    }

    /**
     * Getter for the field <code>lazyModelTickets</code>.
     *
     * @return the {@link io.goobi.viewer.managedbeans.tabledata.TableDataProvider} used for paginated access ticket listing in the admin interface
     */
    public TableDataProvider<AccessTicket> getLazyModelTickets() {
        return lazyModelTickets;
    }

    /**
     * getPageTickets.
     *
     * @return a list of access tickets for the current page in the paginated ticket list
     */
    public List<AccessTicket> getPageTickets() {
        return lazyModelTickets.getPaginatorList();
    }

    /**
     * 
     * @return List of existing tickets that are in request status
     * @throws DAOException if a database error occurs
     */
    public List<AccessTicket> getTicketRequests() throws DAOException {
        return DataManager.getInstance().getDao().getTicketRequests();
    }

    /**
     *
     * @param ticket the access ticket to persist
     * @throws DAOException if a database error occurs
     */
    private static void saveTicket(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }

        // Persist changes
        if (DataManager.getInstance().getDao().updateTicket(ticket) != null) {
            logger.trace("Ticket '{}' updated successfully", ticket.getId());
            Messages.info(StringConstants.MSG_ADMIN_UPDATED_SUCCESSFULLY);
        } else {
            Messages.error(StringConstants.MSG_ADMIN_SAVE_ERROR);
        }
    }

    /**
     *
     * @param ticket the access ticket whose owner should be notified
     * @param emailSubjectKey message key for the email subject line
     * @param emailBodyKey message key for the email body text
     * @param emailBodyParams parameter values substituted into the email body
     * @return Navigation outcome
     */
    private static String notifyOwner(AccessTicket ticket, String emailSubjectKey, String emailBodyKey, List<String> emailBodyParams) {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        if (emailSubjectKey == null) {
            throw new IllegalArgumentException("emailSubjectKey may not be null");
        }
        if (emailBodyKey == null) {
            throw new IllegalArgumentException("emailBodyKey may not be null");
        }

        String subject = ViewerResourceBundle.getTranslation(emailSubjectKey, BeanUtils.getLocale()).replace("{0}", ticket.getLabel());
        String body = ViewerResourceBundle.getTranslation(emailBodyKey, BeanUtils.getLocale());
        if (emailBodyParams != null) {
            for (int i = 0; i < emailBodyParams.size(); ++i) {
                body = body.replace("{" + i + "}", emailBodyParams.get(i) != null ? emailBodyParams.get(i) : "NOT FOUND");
            }
        }

        try {
            if (NetTools.postMail(Collections.singletonList(ticket.getEmail()), null, null, subject, body)) {
                Messages.info("admin__email_sent");
            } else {
                Messages.error(StringConstants.MSG_ERR_SEND_EMAIL);
            }
        } catch (UnsupportedEncodingException | MessagingException e) {
            logger.error(e.getMessage());
            Messages.error(StringConstants.MSG_ERR_SEND_EMAIL);
        }

        return "";
    }

    /**
     *
     * @param ticket the access ticket to activate
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     */
    public String activateTicketAction(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        logger.trace("activateDownloadTicketAction: {}", ticket.getId());

        // Set creation and expiration dates
        ticket.activate();

        saveTicket(ticket);

        // Notify owner
        return notifyOwner(ticket, StringConstants.MSG_DOWNLOAD_TICKET_EMAIL_SUBJECT, "download_ticket__email_body_activation",
                Arrays.asList(ticket.getPi(), ticket.getPassword(), DateTools.FORMATTERDEDATETIMENOSECONDS.format(ticket.getExpirationDate())));
    }

    /**
     *
     * @param ticket the access ticket to extend
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     */
    public String extendTicketAction(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        logger.trace("extendTicketAction: {}", ticket.getId());

        // Set new expiration date
        ticket.extend(AccessTicket.VALIDITY_DAYS);

        saveTicket(ticket);

        return notifyOwner(ticket, StringConstants.MSG_DOWNLOAD_TICKET_EMAIL_SUBJECT, "download_ticket__email_body_extention",
                Arrays.asList(ticket.getPi(), DateTools.FORMATTERDEDATETIMENOSECONDS.format(ticket.getExpirationDate())));
    }

    /**
     *
     * @param ticket the access ticket to renew with a new password
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     */
    public String renewTicketAction(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        logger.trace("renewTicketAction: {}", ticket.getId());

        // Generate new password and reset expiration date
        ticket.reset();

        saveTicket(ticket);

        // Notify owner
        return notifyOwner(ticket, StringConstants.MSG_DOWNLOAD_TICKET_EMAIL_SUBJECT, "download_ticket__email_body_renewal",
                Arrays.asList(ticket.getPi(), ticket.getPassword(), DateTools.FORMATTERDEDATETIMENOSECONDS.format(ticket.getExpirationDate())));
    }

    /**
     *
     * @param ticket the access ticket request to reject and delete
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     */
    public String rejectTicketAction(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        logger.trace("rejectTicketAction: {}", ticket.getId());

        if (DataManager.getInstance().getDao().deleteTicket(ticket)) {
            Messages.info("deletedSuccessfully");
        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
            return "";
        }

        return notifyOwner(ticket, StringConstants.MSG_DOWNLOAD_TICKET_EMAIL_SUBJECT, "download_ticket__email_body_rejection",
                Arrays.asList(ticket.getPi(), "info@example.com"));
    }

    /**
     *
     * @param ticket the access ticket to delete
     * @return Navigation outcome
     * @throws DAOException if a database error occurs
     */
    public String deleteTicketAction(AccessTicket ticket) throws DAOException {
        if (ticket == null) {
            throw new IllegalArgumentException(EXCEPTION_TICKET_MAY_NOT_BE_NULL);
        }
        logger.trace("deleteTicketAction: {}", ticket.getId());

        if (DataManager.getInstance().getDao().deleteTicket(ticket)) {
            Messages.info("deletedSuccessfully");
        } else {
            Messages.error(StringConstants.MSG_ADMIN_DELETE_FAILURE);
        }

        return "";
    }

    /**
     * Getter for the field <code>currentRole</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.Role} currently being edited in the license admin interface, or null if none selected
     */
    public Role getCurrentRole() {
        return currentRole;
    }

    /**
     * Setter for the field <code>currentRole</code>.
     *
     * @param currentRole the role currently being edited in the license admin interface
     */
    public void setCurrentRole(Role currentRole) {
        this.currentRole = currentRole;
    }

    /**
     * Getter for the field <code>currentLicenseType</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.LicenseType} currently being edited in the admin interface, or null if none selected
     */
    public LicenseType getCurrentLicenseType() {
        return currentLicenseType;
    }

    /**
     * Setter for the field <code>currentLicenseType</code>.
     *
     * @param currentLicenseType the license type currently being edited in the admin interface
     */
    public void setCurrentLicenseType(LicenseType currentLicenseType) {
        if (currentLicenseType != null) {
            logger.trace("setCurrentLicenseType: {}", currentLicenseType.getName());
            // Prepare privileges working copy (but only if the same license type is not already set)
            if (!currentLicenseType.equals(this.currentLicenseType)) {
                currentLicenseType.setPrivilegesCopy(new HashSet<>(currentLicenseType.getPrivileges()));
            }
        }
        this.currentLicenseType = currentLicenseType;
    }

    /**
     * Returns the user ID of <code>currentLicenseType</code>.
     *
     * @return <code>currentLicenseType.id</code> if loaded and has ID; null if not
     */
    public Long getCurrentLicenseTypeId() {
        if (currentLicenseType != null && currentLicenseType.getId() != null) {
            return currentLicenseType.getId();
        }

        return null;
    }

    /**
     * Sets <code>currentUserGroup</code> by loading it from the DB via the given ID.
     *
     * @param id database ID of the license type to load
     * @throws DAOException if a database error occurs
     */
    public void setCurrentLicenseTypeId(Long id) throws DAOException {
        setCurrentLicenseType(DataManager.getInstance().getDao().getLicenseType(id));
    }

    /**
     * Getter for the field <code>currentLicense</code>.
     *
     * @return the {@link io.goobi.viewer.model.security.License} currently being edited in the admin interface, or null if none selected
     */
    public License getCurrentLicense() {
        return currentLicense;
    }

    /**
     * Setter for the field <code>currentLicense</code>.
     *
     * @param currentLicense the license currently being edited in the admin interface
     */
    public void setCurrentLicense(License currentLicense) {
        if (currentLicense != null) {
            logger.trace("setCurrentLicense: {}", currentLicense);
            // Prepare privileges working copy (but only if the same license is not already set)
            currentLicense.resetTempData();
            if (!currentLicense.equals(this.currentLicense)) {
                currentLicense.setPrivilegesCopy(new HashSet<>(currentLicense.getPrivileges()));
            }
        }
        this.currentLicense = currentLicense;
    }

    /**
     * Returns the user ID of <code>currentLicense</code>.
     *
     * @return <code>currentLicense.id</code> if loaded and has ID; null if not
     */
    public Long getCurrentLicenseId() {
        if (currentLicense != null && currentLicense.getId() != null) {
            return currentLicense.getId();
        }

        return null;
    }

    /**
     * Sets <code>currentLicense</code> by loading it from the DB via the given ID.
     *
     * @param id database ID of the license to load
     * @throws DAOException if a database error occurs
     */
    public void setCurrentLicenseId(Long id) throws DAOException {
        if (ObjectUtils.notEqual(getCurrentLicenseId(), id)) {
            setCurrentLicense(DataManager.getInstance().getDao().getLicense(id));
        }
    }

    
    public Locale getSelectedLanguage() {
        return selectedLanguage;
    }

    
    public void setSelectedLanguage(Locale selectedLanguage) {
        this.selectedLanguage = selectedLanguage;
    }

    /**
     * Queries Solr for a list of all values of the set ACCESSCONDITION.
     *
     * @return Combined List of access condition values from the index and CMS pages
     * @throws DAOException if a database error occurs
     * @throws io.goobi.viewer.exceptions.IndexUnreachableException if any.
     * @throws io.goobi.viewer.exceptions.PresentationException if any.
     */
    public List<String> getPossibleAccessConditions() throws DAOException, IndexUnreachableException, PresentationException {
        // From Solr
        List<String> ret = SearchHelper.getFacetValues(IndexAccess.unrestricted(UnrestrictedUse.ADMINISTRATION),
                "+" + SolrConstants.ACCESSCONDITION + ":[* TO *] -" + SolrConstants.ACCESSCONDITION + ":" + SolrConstants.OPEN_ACCESS_VALUE,
                SolrConstants.ACCESSCONDITION, 1);

        // From CMS pages
        List<String> dbAccessConditions = DataManager.getInstance().getDao().getCMSPageAccessConditions();
        if (dbAccessConditions != null) {
            ret.addAll(dbAccessConditions);
        }

        Collections.sort(ret);
        return ret;
    }

    /**
     *
     * @return List of access condition values that have no corresponding license type in the database
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws DAOException if a database error occurs
     */
    public List<String> getNotConfiguredAccessConditions() throws PresentationException, DAOException {
        List<String> accessConditions;
        try {
            accessConditions = getPossibleAccessConditions();
        } catch (IndexUnreachableException e) {
            logger.error("Solr error: {}", SolrTools.extractExceptionMessageHtmlTitle(e.getMessage()));
            return Collections.emptyList();
        } catch (PresentationException e) {
            logger.error(e.getMessage());
            return Collections.emptyList();
        }

        if (accessConditions.isEmpty()) {
            return Collections.emptyList();
        }

        List<LicenseType> licenseTypes = getAllLicenseTypes();
        if (licenseTypes.isEmpty()) {
            return accessConditions;
        }

        List<String> ret = new ArrayList<>();
        for (String accessCondition : accessConditions) {
            boolean found = false;
            for (LicenseType licenseType : licenseTypes) {
                if (licenseType.getName().equals(accessCondition)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                ret.add(accessCondition);
            }
        }

        return ret;

    }

    /**
     * Record count for non-configured access conditions.
     *
     * @param accessCondition access condition value to count records for
     * @return Number of records containing the given access condition value
     * @throws DAOException if a database error occurs
     * @throws PresentationException if an error occurs while loading or presenting record data
     * @throws IndexUnreachableException if the index cannot be reached
     */
    public long getNumRecordsWithAccessCondition(String accessCondition) throws DAOException, IndexUnreachableException, PresentationException {
        long records = countRecordsForAccessConditionQuery(SearchHelper.getQueryForAccessCondition(accessCondition, false));
        if (records == 0) {
            // Alternative query for metadata-only restrictions
            records = countRecordsForAccessConditionQuery("+DOCTYPE:METADATA +" + SolrConstants.ACCESSCONDITION + ":\"" + accessCondition + "\"");
        }
        if (records == 0) {
            // Alternative query for CMS pages with access conditions
            records =
                    DataManager.getInstance().getDao().getCMSPageCountByPropertyValue(CMSProperty.KEY_ACCESS_CONDITION, accessCondition);
        }

        return records;
    }

    /**
     * Record count for configured access conditions.
     *
     * @param licenseType the license type whose record count to retrieve
     * @return Number of records containing the given access condition value
     * @throws DAOException if a database error occurs
     * @throws IndexUnreachableException if the index cannot be reached
     * @throws PresentationException if an error occurs while loading or presenting record data
     */
    public long getRecordCountForLicenseType(LicenseType licenseType) throws DAOException, IndexUnreachableException, PresentationException {
        if (licenseType == null) {
            throw new IllegalArgumentException("licenseType may not be null");
        }

        if (licenseType.getRecordCount() == null) {
            licenseType.setRecordCount(countRecordsForAccessConditionQuery(SearchHelper.getQueryForAccessCondition(licenseType.getName(), false)));
            if (licenseType.getRecordCount() == 0) {
                // Alternative query for metadata-only restrictions
                licenseType.setRecordCount(countRecordsForAccessConditionQuery(
                        "+DOCTYPE:METADATA +" + SolrConstants.ACCESSCONDITION + ":\"" + licenseType.getName() + "\""));
            }
            if (licenseType.getRecordCount() == 0) {
                // Alternative query for CMS pages with access conditions
                licenseType.setRecordCount(
                        DataManager.getInstance().getDao().getCMSPageCountByPropertyValue(CMSProperty.KEY_ACCESS_CONDITION, licenseType.getName()));
                licenseType.setDisplayRecordLink(false);
            }
        }

        return licenseType.getRecordCount();
    }

    /**
     *
     * @param accessCondition access condition value to generate a query for
     * @return Generated query for given accessCondition
     */
    public String getUrlQueryForAccessCondition(String accessCondition) {
        String query = SearchHelper.getQueryForAccessCondition(accessCondition, true);
        if (query == null) {
            return null;
        }
        query = BeanUtils.escapeCriticalUrlChracters(query);
        try {
            return URLEncoder.encode(query, StringTools.DEFAULT_ENCODING);
        } catch (UnsupportedEncodingException e) {
            return query;
        }
    }

    /**
     * Counts the records matching the given raw access condition query the same way the search does when the user
     * follows the link generated by {@link #getUrlQueryForAccessCondition(String)}, i.e. aggregated to the top-level
     * record ({@link SearchAggregationType#AGGREGATE_TO_TOPSTRUCT}) and constrained by the standard search suffixes
     * (hidden-record filter, collection blacklist, access privilege filter). Building the final query via
     * {@link SearchHelper#buildFinalQuery(String, boolean, jakarta.servlet.http.HttpServletRequest, SearchAggregationType)}
     * guarantees that the displayed record count matches the number of hits the search link returns.
     *
     * @param query raw access condition query (see {@link SearchHelper#getQueryForAccessCondition(String, boolean)})
     * @return Number of records the corresponding search would return
     * @throws IndexUnreachableException if any.
     * @throws PresentationException if any.
     */
    private static long countRecordsForAccessConditionQuery(String query) throws IndexUnreachableException, PresentationException {
        IndexAccess index = IndexAccess.filtered();
        String finalQuery = SearchHelper.buildFinalQuery(index, query, false, SearchAggregationType.AGGREGATE_TO_TOPSTRUCT);
        return index.getHitCount(finalQuery, SearchHelper.getAggregationScopeFilterQueries(SearchAggregationType.AGGREGATE_TO_TOPSTRUCT));
    }

    /**
     *
     * @param licenseType the license type whose access condition to search for in CMS pages
     * @return List of CMSPages that have the access condition of the given LicenseType assigned
     * @throws DAOException if a database error occurs
     */
    public List<CMSPage> getCMSPagesUsingLicenseType(LicenseType licenseType) throws DAOException {
        if (licenseType == null) {
            return Collections.emptyList();
        }

        return DataManager.getInstance().getDao().getCMSPagesByPropertyValue(CMSProperty.KEY_ACCESS_CONDITION, licenseType.getName());
    }

    /**
     *
     * @param privilege privilege name to build a message key for
     * @return Composite message key for the given privilege name
     */
    public String getMessageKeyForPrivilege(String privilege) {
        return "license_priv_" + privilege.toLowerCase();
    }

    public AccessType[] getAccessTypeValues() {
        return AccessType.values();
    }
}