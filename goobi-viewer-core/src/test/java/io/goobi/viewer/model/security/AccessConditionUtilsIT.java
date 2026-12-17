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
package io.goobi.viewer.model.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpSession;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.api.rest.media.MediaTestRecords;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.dao.IDAO;
import io.goobi.viewer.exceptions.DAOException;
import io.goobi.viewer.exceptions.RecordNotFoundException;
import io.goobi.viewer.managedbeans.UserBean;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.security.user.IpRange;
import io.goobi.viewer.model.security.user.User;
import io.goobi.viewer.solr.SolrConstants;
import io.goobi.viewer.solr.SolrConstants.DocType;
import io.goobi.viewer.solr.SolrSearchIndex;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

class AccessConditionUtilsIT extends AbstractDatabaseAndSolrEnabledTest {

    @BeforeAll
    public static void setUpClass() throws Exception {
        AbstractDatabaseAndSolrEnabledTest.setUpClass();
    }

    /**
     * @verifies return true if required access conditions empty
     */
    @Test
    void checkAccessPermission_shouldReturnTrueIfRequiredAccessConditionsEmpty() throws Exception {
        Assertions.assertTrue(AccessConditionUtils.checkAccessPermission(new ArrayList<LicenseType>(), new HashSet<String>(),
                IPrivilegeHolder.PRIV_VIEW_IMAGES, null, null, Optional.empty(), null).isGranted());
    }

    /**
     * @verifies return true if ip range allows access
     */
    @Test
    void checkAccessPermission_shouldReturnTrueIfIpRangeAllowsAccess() throws Exception {
        Assertions.assertTrue(AccessConditionUtils.checkAccessPermission(DataManager.getInstance().getDao().getAllLicenseTypes(),
                new HashSet<>(Collections.singletonList("license type 3 name")), IPrivilegeHolder.PRIV_LIST, null, "127.0.0.1", Optional.empty(),
                null).isGranted());
    }

    /**
     * @verifies return true if required access conditions contain only open access
     */
    @Test
    void checkAccessPermission_shouldReturnTrueIfRequiredAccessConditionsContainOnlyOpenAccess() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>();
        LicenseType lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type1");
        lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type2");

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add(SolrConstants.OPEN_ACCESS_VALUE);
        Assertions
                .assertTrue(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_VIEW_IMAGES, null,
                        null, Optional.empty(), null).isGranted());

        recordAccessConditions.add("type1");
        recordAccessConditions.add("type2");
        Assertions
                .assertFalse(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_VIEW_IMAGES, null,
                        null, Optional.empty(), null).isGranted());
    }

    /**
     * @verifies return true if all license types allow privilege by default
     */
    @Test
    void checkAccessPermission_shouldReturnTrueIfAllLicenseTypesAllowPrivilegeByDefault() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>();
        LicenseType lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type1");
        lt.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type2");
        lt.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_IMAGES);

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add("type1");
        recordAccessConditions.add("condition2");

        Assertions
                .assertTrue(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_VIEW_IMAGES, null,
                        null, Optional.empty(), null).isGranted());
    }

    /**
     * @verifies return false if not all license types allow privilege by default
     */
    @Test
    void checkAccessPermission_shouldReturnFalseIfNotAllLicenseTypesAllowPrivilegeByDefault() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>();
        LicenseType lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type1");
        lt.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        lt = new LicenseType();
        licenseTypes.add(lt);
        lt.setName("type2");

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add("type1");
        recordAccessConditions.add("type2");

        Assertions
                .assertFalse(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_VIEW_IMAGES, null,
                        null, Optional.empty(), null).isGranted());
    }

    /**
     * @verifies return true if ip range allows access to all conditions
     */
    @Test
    void checkAccessPermission_shouldReturnTrueIfIpRangeAllowsAccessToAllConditions() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>();
        {
            // 'license type 1 name' doesn't allow anything by default
            LicenseType lt = new LicenseType();
            lt.setName("license type 1 name");
            licenseTypes.add(lt);
        }
        {
            // IP range has an explicit license for PRIV_LIST for 'license type 3 name'
            LicenseType lt = new LicenseType();
            lt.setName("license type 3 name");
            licenseTypes.add(lt);
        }

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add("license type 3 name");
        Assertions.assertTrue(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_LIST, null,
                "127.0.0.1", Optional.empty(), null).isGranted());

        // localhost always gets access now
        //        recordAccessConditions.add("license type 1 name");
        //        Assertions.assertFalse(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_LIST, null,
        //                "127.0.0.1", null));
    }

    /**
     * @verifies not return true if no ip range matches
     */
    @Test
    void checkAccessPermission_shouldNotReturnTrueIfNoIpRangeMatches() throws Exception {
        List<LicenseType> licenseTypes = new ArrayList<>();
        {
            // 'license type 1 name' doesn't allow anything by default
            LicenseType lt = new LicenseType();
            lt.setName("license type 1 name");
            licenseTypes.add(lt);
        }

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add("license type 1 name");
        Assertions.assertFalse(AccessConditionUtils.checkAccessPermission(licenseTypes, recordAccessConditions, IPrivilegeHolder.PRIV_LIST, null,
                "11.22.33.44", Optional.empty(), null).isGranted());
    }

    /**
     * A record carries two access conditions: ticket-requiring type "A" and type "B" which overrides "A". A user that satisfies the overriding type
     * "B" must be granted access <b>without</b> an access ticket.
     *
     * @verifies not require access ticket if user satisfies overriding license type
     */
    @Test
    void checkAccessPermission_shouldNotRequireAccessTicketIfUserSatisfiesOverridingLicenseType() throws Exception {
        LicenseType a = new LicenseType();
        a.setName("A");
        a.setAccessTicketRequired(true);
        LicenseType b = new LicenseType();
        b.setName("B");
        b.getOverriddenLicenseTypes().add(a);

        // User that holds a (ticket-free) license for the overriding type "B" only
        User user = new User() {
            @Override
            public AccessPermission canSatisfyAllAccessConditions(Set<String> conditions, String privilegeName, String pi) {
                return conditions.contains("B") ? AccessPermission.granted() : AccessPermission.denied();
            }
        };

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_VIEW_IMAGES, user, null, Optional.empty(), null);
        assertTrue(access.isGranted());
        assertFalse(access.isAccessTicketRequired());
    }

    /**
     * A user that does not satisfy the overriding type "B" remains subject to the ticket requirement of type "A".
     *
     * @verifies require access ticket if user does not satisfy overriding license type
     */
    @Test
    void checkAccessPermission_shouldRequireAccessTicketIfUserDoesNotSatisfyOverridingLicenseType() throws Exception {
        LicenseType a = new LicenseType();
        a.setName("A");
        a.setAccessTicketRequired(true);
        LicenseType b = new LicenseType();
        b.setName("B");
        b.getOverriddenLicenseTypes().add(a);

        // User that holds a license for the ticket-requiring type "A" only (not the overriding type "B")
        User user = new User() {
            @Override
            public AccessPermission canSatisfyAllAccessConditions(Set<String> conditions, String privilegeName, String pi) {
                return conditions.contains("A") ? AccessPermission.granted() : AccessPermission.denied();
            }
        };

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_VIEW_IMAGES, user, null, Optional.empty(), null);
        assertTrue(access.isGranted());
        assertTrue(access.isAccessTicketRequired());
    }

    /**
     * The general public must retain the ticket-based access granted by overridden type "A" even though overriding type "B" is also present on the
     * record.
     *
     * @verifies keep public access ticket path if overriding license type present
     */
    @Test
    void checkAccessPermission_shouldKeepPublicAccessTicketPathIfOverridingLicenseTypePresent() throws Exception {
        // "A" grants the privilege by default but requires an access ticket
        LicenseType a = new LicenseType();
        a.setName("A");
        a.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        a.setAccessTicketRequired(true);
        LicenseType b = new LicenseType();
        b.setName("B");
        b.getOverriddenLicenseTypes().add(a);

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_LIST, null, null, Optional.empty(), null);
        assertTrue(access.isGranted());
        assertTrue(access.isAccessTicketRequired());
    }

    /**
     * Without an override relationship, a restrictive second license type still denies the general public, preserving the "all access conditions must
     * be satisfied" semantics.
     *
     * @verifies deny public access if restrictive license type does not override
     */
    @Test
    void checkAccessPermission_shouldDenyPublicAccessIfRestrictiveLicenseTypeDoesNotOverride() throws Exception {
        LicenseType a = new LicenseType();
        a.setName("A");
        a.getPrivileges().add(IPrivilegeHolder.PRIV_LIST);
        a.setAccessTicketRequired(true);
        // "B" neither grants the privilege by default nor overrides "A"
        LicenseType b = new LicenseType();
        b.setName("B");

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_LIST, null, null, Optional.empty(), null);
        assertFalse(access.isGranted());
    }

    /**
     * Two license types that reciprocally override each other are both treated as overriding types and thus skipped by the default-privilege check.
     * This must not leave the public baseline grant enabled: an anonymous caller must be denied (fail closed), not granted access to a restricted
     * record.
     *
     * @verifies deny anonymous access on reciprocal override cycle
     */
    @Test
    void checkAccessPermission_shouldDenyAnonymousAccessOnReciprocalOverrideCycle() throws Exception {
        // Both types are restrictive (no privilege by default, not open access) and override each other.
        LicenseType a = new LicenseType();
        a.setName("A");
        LicenseType b = new LicenseType();
        b.setName("B");
        a.getOverriddenLicenseTypes().add(b);
        b.getOverriddenLicenseTypes().add(a);

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_LIST, null, null, Optional.empty(), null);
        assertFalse(access.isGranted());
    }

    /**
     * When overriding license types are present AND a user satisfies access conditions but the returned AccessPermission carries a secondary
     * requirement that fails, the baseline public grant must still fire.
     *
     * @verifies fall through to baseline grant if secondary access check invalidates licensee access
     */
    @Test
    void checkAccessPermission_shouldFallThroughToBaselineGrantIfSecondaryAccessCheckInvalidatesLicenseeAccess()
            throws Exception {
        // "A" grants the privilege by default (non-overriding)
        LicenseType a = new LicenseType();
        a.setName("A");
        a.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        // "B" overrides "A" and does not grant the privilege by default
        LicenseType b = new LicenseType();
        b.setName("B");
        b.getOverriddenLicenseTypes().add(a);

        // A different user that will be embedded as the secondary requirement
        User secondaryUser = new User();
        secondaryUser.setId(999L);

        // Session user whose canSatisfyAllAccessConditions passes but returns an AccessPermission
        // that demands a secondary check against a different user (will fail)
        User sessionUser = new User() {
            @Override
            public AccessPermission canSatisfyAllAccessConditions(Set<String> conditions, String privilegeName, String pi) {
                return AccessPermission.granted().setAddionalCheckRequired(secondaryUser);
            }
        };

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_VIEW_IMAGES, sessionUser, null, Optional.empty(), null);
        // Secondary check fails (sessionUser != secondaryUser), but the baseline grant fires
        // because type "A" allows the privilege by default
        assertTrue(access.isGranted());
    }

    /**
     * When the overridden type "A" both grants the privilege by default and requires an access ticket, a user that satisfies the overriding type "B"
     * must still be granted access <b>without</b> a ticket. The licensee route is evaluated before the public baseline grant, so the ticket
     * suppression takes effect for the privileged user.
     *
     * @verifies not require access ticket for overriding user when overridden type grants by default
     */
    @Test
    void checkAccessPermission_shouldNotRequireAccessTicketForOverridingUserWhenOverriddenTypeGrantsByDefault() throws Exception {
        LicenseType a = new LicenseType();
        a.setName("A");
        a.getPrivileges().add(IPrivilegeHolder.PRIV_VIEW_IMAGES);
        a.setAccessTicketRequired(true);
        LicenseType b = new LicenseType();
        b.setName("B");
        b.getOverriddenLicenseTypes().add(a);

        // User that holds a (ticket-free) license for the overriding type "B" only
        User user = new User() {
            @Override
            public AccessPermission canSatisfyAllAccessConditions(Set<String> conditions, String privilegeName, String pi) {
                return conditions.contains("B") ? AccessPermission.granted() : AccessPermission.denied();
            }
        };

        Set<String> recordAccessConditions = new HashSet<>(Arrays.asList("A", "B"));
        AccessPermission access = AccessConditionUtils.checkAccessPermission(Arrays.asList(a, b), recordAccessConditions,
                IPrivilegeHolder.PRIV_VIEW_IMAGES, user, null, Optional.empty(), null);
        assertTrue(access.isGranted());
        assertFalse(access.isAccessTicketRequired());
    }

    /**
     * @verifies remove license types whose names do not match access conditions
     */
    @Test
    void getRelevantLicenseTypesOnly_shouldRemoveLicenseTypesWhoseNamesDoNotMatchAccessConditions() throws Exception {
        List<LicenseType> allLicenseTypes = new ArrayList<>();

        LicenseType lt = new LicenseType();
        allLicenseTypes.add(lt);
        lt.setName("type1");

        lt = new LicenseType();
        allLicenseTypes.add(lt);
        lt.setName("type2");

        Set<String> recordAccessConditions = new HashSet<>();
        recordAccessConditions.add("type2");

        List<LicenseType> result = AccessConditionUtils.getRelevantLicenseTypesOnly(allLicenseTypes, recordAccessConditions,
                "+" + SolrConstants.PI_TOPSTRUCT + ":PPN517154005");
        Assertions.assertNotNull(result);
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals("type2", result.get(0).getName());
    }

    /**
     * @verifies not remove moving wall license types to open access if condition query excludes given pi
     */
    @Test
    void getRelevantLicenseTypesOnly_shouldNotRemoveMovingWallLicenseTypesToOpenAccessIfConditionQueryExcludesGivenPi() throws Exception {
        LicenseType lt = new LicenseType();
        lt.setName("type1");
        lt.setMovingWall(true);

        String query = "+" + SolrConstants.PI_TOPSTRUCT + ":PPN517154005";
        List<LicenseType> result =
                AccessConditionUtils.getRelevantLicenseTypesOnly(Collections.singletonList(lt), Collections.singleton("type1"), query);
        Assertions.assertNotNull(result);
        Assertions.assertEquals(1, result.size());
        Assertions.assertTrue(result.get(0).isRestrictionsExpired(query));
        Assertions.assertEquals("type1", result.get(0).getName());
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies use correct field name for AV files
     */
    @Test
    void generateAccessCheckQuery_shouldUseCorrectFieldNameForAVFiles() throws Exception {
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.tif");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.tif\" "
                    + SolrConstants.FILENAME + "_TIFF:\"00000001.tif\")", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.webm");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.mp4");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.mp3");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.ogg");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result);
        }
        for (String extension : List.of("m4a", "m4v", "aac", "flac", "oga", "opus", "mov", "mkv")) {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001." + extension);
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result,
                    extension);
        }
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies use correct file name for text files
     */
    @Test
    void generateAccessCheckQuery_shouldUseCorrectFileNameForTextFiles() throws Exception {
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "alto/PPN123456789/00000001.txt");
            Assertions.assertEquals(
                    "+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME_FULLTEXT
                            + ":\"alto/PPN123456789/00000001.txt\" " + SolrConstants.FILENAME_FULLTEXT_SHORT + ":\"00000001.txt\")",
                    result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "alto/PPN123456789/00000001.xml");
            Assertions.assertEquals(
                    "+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME_ALTO
                            + ":\"alto/PPN123456789/00000001.xml\" " + SolrConstants.FILENAME_ALTO_SHORT + ":\"00000001.xml\")",
                    result);
        }
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies use correct file name for pdf files
     */
    @Test
    void generateAccessCheckQuery_shouldUseCorrectFileNameForPdfFiles() {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "12345.pdf");
        Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":\"12345.pdf\"", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies use correct field names for json files
     */
    @Test
    void generateAccessCheckQuery_shouldUseCorrectFieldNamesForJsonFiles() {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "8a9f3800-574f-4e03.json");
        Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":8a9f3800\\-574f\\-4e03.json.* "
                + SolrConstants.FILENAME_JSON + ":\"8a9f3800-574f-4e03.json\")", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies use correct field names for vtt files
     */
    @Test
    void generateAccessCheckQuery_shouldUseCorrectFieldNamesForVttFiles() {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "8a9f3800-574f-4e03.vtt");
        Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":8a9f3800\\-574f\\-4e03.vtt.* "
                + SolrConstants.FILENAME + "_VTT:\"8a9f3800-574f-4e03.vtt\")", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies adapt basic alto file name
     */
    @Test
    void generateAccessCheckQuery_shouldAdaptBasicAltoFileName() throws Exception {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.xml");
        Assertions.assertEquals(
                "+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME_ALTO
                        + ":*\\/PPN123456789\\/00000001.xml " + SolrConstants.FILENAME_ALTO_SHORT + ":\"00000001.xml\")",
                result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies escape file name for wildcard search correctly
     */
    @Test
    void generateAccessCheckQuery_shouldEscapeFileNameForWildcardSearchCorrectly() throws Exception {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001 (1)");
        Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001\\ \\(1\\).*", result);
    }

    /**
     * @verifies use full name for image formats
     */
    @Test
    void generateAccessCheckQuery_shouldUseFullNameForImageFormats() throws Exception {
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.tif");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.tif\" "
                    + SolrConstants.FILENAME + "_TIFF:\"00000001.tif\")", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.jpeg");
            Assertions.assertEquals(
                    "+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.jpeg\" " + SolrConstants.FILENAME
                            + "_JPEG:\"00000001.jpeg\")",
                    result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.png");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.png\" "
                    + SolrConstants.FILENAME + "_PNG:\"00000001.png\")", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.jp2");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.jp2\" "
                    + SolrConstants.FILENAME + "_JP2:\"00000001.jp2\")", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.jpg");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.jpg\" "
                    + SolrConstants.FILENAME + "_JPEG:\"00000001.jpg\")", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.gif");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"00000001.gif\" "
                    + SolrConstants.FILENAME + "_GIF:\"00000001.gif\")", result);
        }
    }

    /**
     * @verifies use full name for 3D object formats
     */
    @Test
    void generateAccessCheckQuery_shouldUseFullNameFor3dObjectFormats() throws Exception {
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.gltf");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":\"00000001.gltf\"", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.glb");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":\"00000001.glb\"", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001.obj");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":\"00000001.obj\"", result);
        }
    }

    /**
     * @verifies use base name for formatless files
     */
    @Test
    void generateAccessCheckQuery_shouldUseBaseNameForFormatlessFiles() throws Exception {
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "00000001");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":00000001.*", result);
        }
        {
            String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "SM.1.6.001");
            Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +" + SolrConstants.FILENAME + ":SM.1.6.001.*", result);
        }
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies work correctly with urls
     */
    @Test
    void generateAccessCheckQuery_shouldWorkCorrectlyWithUrls() throws Exception {
        String result = AccessConditionUtils.generateAccessCheckQuery("PPN123456789", "file:///opt/digiverso/viewer/cms_media/bild4.png");
        Assertions.assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN123456789 +(" + SolrConstants.FILENAME + ":\"bild4.png\" "
                + SolrConstants.FILENAME + "_PNG:\"bild4.png\")", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies escape file name
     */
    @ParameterizedTest
    @ValueSource(strings = { "a\" ORDER:1 FILENAME:\"\\x.tif", "a\" * \"\\x.tif", "a * \\x.xml", "a {!terms f=PI_TOPSTRUCT}mediatest_open \\x.xml",
            "*", "?", "seite*", "x)) OR ((PI_TOPSTRUCT:*", "seite 01.*", "$fn", "${fn}", "${x:seite 01.jpg}", "${x:seite 01.xml}" })
    void generateAccessCheckQuery_shouldEscapeFileName(String name) throws Exception {
        for (String fileName : List.of(name, name + ".jpg", name + ".mp3", name + ".txt", name + ".xml", name + ".json", name + ".pdf",
                "https://example.com/" + name)) {
            String query = AccessConditionUtils.generateAccessCheckQuery(MediaTestRecords.OPEN_PI, fileName);
            assertFalse(query.replace("\\$", "").contains("${"), query);
            assertTrue(DataManager.getInstance().getSearchIndex().search(query, 10, null, List.of(SolrConstants.IDDOC)).isEmpty(), query);
        }
        // Indexed names are still found
        for (String fileName : List.of(MediaTestRecords.NAME_SPACE, MediaTestRecords.NAME_TIF)) {
            String query = AccessConditionUtils.generateAccessCheckQuery(MediaTestRecords.OPEN_PI, fileName);
            assertFalse(DataManager.getInstance().getSearchIndex().search(query, 10, null, List.of(SolrConstants.IDDOC)).isEmpty(), query);
        }
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQuery(String,String)
     * @verifies build exactly escaped query for injection forms
     */
    @Test
    void generateAccessCheckQuery_shouldBuildExactlyEscapedQueryForInjectionForms() {
        String prefix = "+" + SolrConstants.PI_TOPSTRUCT + ":PPN\\-1 +";
        String quoted = "\"a\\\" ORDER:1 FILENAME:\\\"\\\\x.tif\"";
        assertEquals(prefix + "(" + SolrConstants.FILENAME + ":" + quoted + " " + SolrConstants.FILENAME + "_TIFF:" + quoted + ")",
                AccessConditionUtils.generateAccessCheckQuery("PPN-1", "a\" ORDER:1 FILENAME:\"\\x.tif"));
        assertEquals(prefix + SolrConstants.FILENAME + ":\"\\${fn}.pdf\"", AccessConditionUtils.generateAccessCheckQuery("PPN-1", "${fn}.pdf"));
        assertEquals(prefix + SolrConstants.FILENAME + ":seite\\*.*", AccessConditionUtils.generateAccessCheckQuery("PPN-1", "seite*"));
    }

    /**
     * @see AccessConditionUtils#generateThumbnailAccessCheckQuery(String,String)
     * @verifies escape file name
     */
    @ParameterizedTest
    @ValueSource(strings = { "a\" OR THUMBNAIL:*", "\\\" OR \"", "*", "${x:seite 01.jpg}", "${fn}" })
    void generateThumbnailAccessCheckQuery_shouldEscapeFileName(String name) throws Exception {
        String query = AccessConditionUtils.generateThumbnailAccessCheckQuery(MediaTestRecords.OPEN_PI, name);
        assertFalse(query.replace("\\$", "").contains("${"), query);
        assertTrue(DataManager.getInstance().getSearchIndex().search(query, 10, null, List.of(SolrConstants.IDDOC)).isEmpty(), query);
    }

    /**
     * @see AccessConditionUtils#generateGroupThumbnailAccessCheckClause(String,String)
     * @verifies escape file name
     */
    @Test
    void generateGroupThumbnailAccessCheckClause_shouldEscapeFileName() throws Exception {
        assertEquals("+" + SolrConstants.DOCTYPE + ":GROUP +" + SolrConstants.THUMBNAIL + ":\"EPISODE1/a\\\" OR \\${x}.jpg\"",
                AccessConditionUtils.generateGroupThumbnailAccessCheckClause("EPISODE1", "a\" OR ${x}.jpg"));
    }

    /**
     * @see AccessConditionUtils#generateThumbnailAccessCheckQuery(String,String)
     * @verifies build valid query for url file name
     */
    @Test
    void generateThumbnailAccessCheckQuery_shouldBuildValidQueryForUrlFileName() throws Exception {
        String result = AccessConditionUtils.generateThumbnailAccessCheckQuery("9315", "https://av.tib.eu/player/9315");
        Assertions.assertEquals(
                "+" + SolrConstants.PI + ":9315 +" + SolrConstants.THUMBNAIL + ":\"https://av.tib.eu/player/9315\"", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQueryWithGroupThumbnail(String,String)
     * @verifies add group thumbnail clause for image files
     */
    @Test
    void generateAccessCheckQueryWithGroupThumbnail_shouldAddGroupThumbnailClauseForImageFiles() throws Exception {
        String result = AccessConditionUtils.generateAccessCheckQueryWithGroupThumbnail("EPISODE1", "PODCAST123.png");
        Assertions.assertEquals("(" + AccessConditionUtils.generateAccessCheckQuery("EPISODE1", "PODCAST123.png") + ") OR (+"
                + SolrConstants.DOCTYPE + ":GROUP +" + SolrConstants.THUMBNAIL + ":\"EPISODE1/PODCAST123.png\")", result);
    }

    /**
     * @see AccessConditionUtils#generateAccessCheckQueryWithGroupThumbnail(String,String)
     * @verifies not add group thumbnail clause for non image files
     */
    @Test
    void generateAccessCheckQueryWithGroupThumbnail_shouldNotAddGroupThumbnailClauseForNonImageFiles() throws Exception {
        Assertions.assertEquals(AccessConditionUtils.generateAccessCheckQuery("EPISODE1", "EPISODE1.mp3"),
                AccessConditionUtils.generateAccessCheckQueryWithGroupThumbnail("EPISODE1", "EPISODE1.mp3"));
        Assertions.assertEquals(AccessConditionUtils.generateAccessCheckQuery("EPISODE1", "EPISODE1.json"),
                AccessConditionUtils.generateAccessCheckQueryWithGroupThumbnail("EPISODE1", "EPISODE1.json"));
    }

    /**
     * @see AccessConditionUtils#generateGroupThumbnailAccessCheckClause(String,String)
     * @verifies build clause for image file
     */
    @Test
    void generateGroupThumbnailAccessCheckClause_shouldBuildClauseForImageFile() throws Exception {
        Assertions.assertEquals("+" + SolrConstants.DOCTYPE + ":GROUP +" + SolrConstants.THUMBNAIL + ":\"EPISODE1/PODCAST123.jpg\"",
                AccessConditionUtils.generateGroupThumbnailAccessCheckClause("EPISODE1", "PODCAST123.jpg"));
    }

    /**
     * @see AccessConditionUtils#generateGroupThumbnailAccessCheckClause(String,String)
     * @verifies return null for non image file
     */
    @Test
    void generateGroupThumbnailAccessCheckClause_shouldReturnNullForNonImageFile() throws Exception {
        Assertions.assertNull(AccessConditionUtils.generateGroupThumbnailAccessCheckClause("EPISODE1", "EPISODE1.vtt"));
    }

    /**
     * @see AccessConditionUtils#generateGroupThumbnailAccessCheckClause(String,String)
     * @verifies return null for url
     */
    @Test
    void generateGroupThumbnailAccessCheckClause_shouldReturnNullForUrl() throws Exception {
        Assertions.assertNull(AccessConditionUtils.generateGroupThumbnailAccessCheckClause("EPISODE1", "https://example.com/podcast.png"));
    }

    /**
     * @see AccessConditionUtils#getPdfDownloadQuotaForRecord(String)
     * @verifies throw RecordNotFoundException if record not found
     */
    @Test
    void getPdfDownloadQuotaForRecord_shouldThrowRecordNotFoundExceptionIfRecordNotFound() throws Exception {
        Assertions.assertThrows(RecordNotFoundException.class, () -> AccessConditionUtils.getPdfDownloadQuotaForRecord("notfound"));
    }

    /**
     * @see AccessConditionUtils#getPdfDownloadQuotaForRecord(String)
     * @verifies return 100 if record has no quota value
     */
    @Test
    void getPdfDownloadQuotaForRecord_shouldReturn100IfRecordHasNoQuotaValue() throws Exception {
        Assertions.assertEquals(100, AccessConditionUtils.getPdfDownloadQuotaForRecord("34115495_1940"));
    }

    /**
     * @see AccessConditionUtils#getPdfDownloadQuotaForRecord(String)
     * @verifies return 100 if record open access
     */
    @Test
    void getPdfDownloadQuotaForRecord_shouldReturn100IfRecordOpenAccess() throws Exception {
        Assertions.assertEquals(100, AccessConditionUtils.getPdfDownloadQuotaForRecord("PPN517154005"));
    }

    /**
     * @verifies return false if access conditions null or empty
     */
    @Test
    void isConcurrentViewsLimitEnabledForAnyAccessCondition_shouldReturnFalseIfAccessConditionsNullOrEmpty() throws Exception {
        Assertions.assertFalse(AccessConditionUtils.isConcurrentViewsLimitEnabledForAnyAccessCondition(null));
        Assertions.assertFalse(AccessConditionUtils.isConcurrentViewsLimitEnabledForAnyAccessCondition(Collections.emptyList()));
    }

    /**
     * @verifies return true if any license type has limit enabled
     */
    @Test
    void isConcurrentViewsLimitEnabledForAnyAccessCondition_shouldReturnTrueIfAnyLicenseTypeHasLimitEnabled() throws Exception {
        String[] licenseTypes = new String[] { "license type 1 name", "license type 4 name" };
        Assertions.assertTrue(AccessConditionUtils.isConcurrentViewsLimitEnabledForAnyAccessCondition(Arrays.asList(licenseTypes)));
    }

    /**
     * @verifies return empty collection for given input
     */
    @Test
    void getApplyingLicenses_shouldReturnEmptyCollectionForGivenInput() throws DAOException {

        LicenseType licenseType = new LicenseType();

        IpRange ipRangeMatch = new IpRange();
        ipRangeMatch.setSubnetMask("192.168.0.10/32");

        IpRange ipRangeNoMatch = new IpRange();
        ipRangeNoMatch.setSubnetMask("172.168.0.11/32");

        License license = new License();
        license.setLicenseType(licenseType);
        license.setIpRange(ipRangeMatch);

        IDAO dao = Mockito.mock(IDAO.class);
        Mockito.when(dao.getLicenses(licenseType)).thenReturn(Arrays.asList(license));
        Mockito.when(dao.getAllIpRanges()).thenReturn(Arrays.asList(ipRangeMatch, ipRangeNoMatch));

        List<License> licenses = AccessConditionUtils.getApplyingLicenses(Optional.empty(), "192.168.0.10", licenseType, dao);
        assertFalse(licenses.isEmpty());
        assertEquals(license, licenses.get(0));

        license.setIpRange(ipRangeNoMatch);
        licenses = AccessConditionUtils.getApplyingLicenses(Optional.empty(), "192.168.0.10", licenseType, dao);
        assertTrue(licenses.isEmpty());
    }

    /**
     * @verifies return false for given input
     */
    @Test
    void addSessionPermission_shouldReturnFalseForGivenInput() {
        jakarta.servlet.http.HttpSession session = Mockito.mock(jakarta.servlet.http.HttpSession.class);
        // Simulate a session that has already been invalidated
        Mockito.doThrow(new IllegalStateException("setAttribute: Session [null] has already been invalidated"))
                .when(session)
                .setAttribute(Mockito.anyString(), Mockito.any());

        // Must not throw; must return false gracefully
        assertFalse(AccessConditionUtils.addSessionPermission("PRIV_TEST", "value", session));
    }

    /**
     * @see AccessConditionUtils#addSessionPermission(String, Object, HttpSession)
     * @verifies return false when session is null
     */
    @Test
    void addSessionPermission_shouldReturnFalseWhenSessionIsNull() {
        assertFalse(AccessConditionUtils.addSessionPermission("PRIV_TEST", "value", null));
    }

    /**
     * @verifies return null for null session
     * @see AccessConditionUtils#retrieveUserFromContext(HttpSession)
     */
    @Test
    void retrieveUserFromContext_shouldReturnNullForNullSession() {
        Assertions.assertNull(AccessConditionUtils.retrieveUserFromContext(null));
    }

    /**
     * @see AccessConditionUtils#retrieveUserFromContext(HttpSession)
     * @verifies not look up user bean via cdi if no session exists
     *
     *           Looking up the @SessionScoped UserBean would make Weld create a new http session for sessionless requests (e.g. IIIF info.json).
     */
    @Test
    void retrieveUserFromContext_shouldNotLookUpUserBeanViaCdiIfNoSessionExists() {
        try (MockedStatic<BeanUtils> mockedBeanUtils = Mockito.mockStatic(BeanUtils.class)) {
            Assertions.assertNull(AccessConditionUtils.retrieveUserFromContext(null));
            mockedBeanUtils.verify(BeanUtils::getUserBean, Mockito.never());
            mockedBeanUtils.verify(() -> BeanUtils.getUserFromSession(Mockito.any()), Mockito.never());
        }
    }

    /**
     * @see AccessConditionUtils#retrieveUserFromContext(HttpSession)
     * @verifies use session from faces context if given session is null
     */
    @Test
    void retrieveUserFromContext_shouldUseSessionFromFacesContextIfGivenSessionIsNull() {
        User user = new User();
        UserBean userBean = new UserBean();
        userBean.setUser(user);
        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("userBean")).thenReturn(userBean);

        FacesContext facesContext = Mockito.mock(FacesContext.class);
        ExternalContext externalContext = Mockito.mock(ExternalContext.class);
        Mockito.when(facesContext.getExternalContext()).thenReturn(externalContext);
        Mockito.when(externalContext.getSession(false)).thenReturn(session);

        try (MockedStatic<FacesContext> mockedFacesContext = Mockito.mockStatic(FacesContext.class)) {
            mockedFacesContext.when(FacesContext::getCurrentInstance).thenReturn(facesContext);
            Assertions.assertEquals(user, AccessConditionUtils.retrieveUserFromContext(null));
            Mockito.verify(externalContext, Mockito.never()).getSession(true);
        }
    }

    /**
     * @verifies return user from direct session attribute
     */
    @Test
    void retrieveUserFromContext_shouldReturnUserFromDirectSessionAttribute() {
        User user = new User();
        UserBean userBean = new UserBean();
        userBean.setUser(user);

        HttpSession session = Mockito.mock(HttpSession.class);
        Mockito.when(session.getAttribute("userBean")).thenReturn(userBean);

        Assertions.assertEquals(user, AccessConditionUtils.retrieveUserFromContext(session));
    }

    /**
     * @verifies return null without session scan when cdi returns null user
     *
     *           When CDI is active and returns a UserBean with null user (anonymous visitor), the method must return null directly without falling
     *           through to the expensive O(N) session scan.
     */
    @Test
    void retrieveUserFromContext_shouldReturnNullWithoutSessionScanWhenCdiReturnsNullUser() {
        UserBean userBean = new UserBean(); // user field is null — anonymous visitor

        HttpSession session = Mockito.mock(HttpSession.class);

        try (MockedStatic<BeanUtils> mockedBeanUtils = Mockito.mockStatic(BeanUtils.class)) {
            mockedBeanUtils.when(BeanUtils::getUserBean).thenReturn(userBean);

            User result = AccessConditionUtils.retrieveUserFromContext(session);

            Assertions.assertNull(result);
            // The session must not be scanned — getAttributeNames() is the entry point of the scan
            Mockito.verify(session, Mockito.never()).getAttributeNames();
        }
    }

    /**
     * @verifies return user via session scan when stored under non standard key
     *
     *           In CDI/Weld environments, session-scoped beans may be stored under a generated key rather than the EL name "userBean". This test
     *           verifies that the fallback scan (findInstanceInSessionAttributes) correctly locates the UserBean in that case.
     */
    @Test
    void retrieveUserFromContext_shouldReturnUserViaSessionScanWhenStoredUnderNonStandardKey() {
        User user = new User();
        UserBean userBean = new UserBean();
        userBean.setUser(user);

        HttpSession session = Mockito.mock(HttpSession.class);
        // Standard key returns nothing — simulates CDI storing the bean under a generated key
        Mockito.when(session.getAttribute("userBean")).thenReturn(null);
        Mockito.when(session.getAttributeNames()).thenReturn(Collections.enumeration(List.of("weld_generated_key")));
        Mockito.when(session.getAttribute("weld_generated_key")).thenReturn(userBean);

        Assertions.assertEquals(user, AccessConditionUtils.retrieveUserFromContext(session));
    }

    // --- fetchAccessibleFileNames ---

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies return empty list for blank pi
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnEmptyListForBlankPi() throws Exception {
        Assertions.assertTrue(
                AccessConditionUtils.fetchAccessibleFileNames("", SolrConstants.FILENAME_ALTO,
                        IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null).isEmpty());
        Assertions.assertTrue(
                AccessConditionUtils.fetchAccessibleFileNames("   ", SolrConstants.FILENAME_ALTO,
                        IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null).isEmpty());
    }

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies return empty list for null pi
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnEmptyListForNullPi() throws Exception {
        Assertions.assertTrue(
                AccessConditionUtils.fetchAccessibleFileNames(null, SolrConstants.FILENAME_ALTO,
                        IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null).isEmpty());
    }

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies return filenames for open access record
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnFilenamesForOpenAccessRecord() throws Exception {
        List<String> result = AccessConditionUtils.fetchAccessibleFileNames(
                "306653648_1892", SolrConstants.FILENAME_ALTO,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null);
        Assertions.assertFalse(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies return empty list for record with no files indexed
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnEmptyListForRecordWithNoFilesIndexed() throws Exception {
        // 3550404786 is open access and has pages, but none of them has an ALTO file
        List<String> result = AccessConditionUtils.fetchAccessibleFileNames(
                "3550404786", SolrConstants.FILENAME_ALTO,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null);
        Assertions.assertTrue(result.isEmpty());
    }

    /**
     * @verifies return empty list for restricted record anonymous
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnEmptyListForRestrictedRecordAnonymous() throws Exception {
        // Confirm the test Solr has FILENAME_ALTO docs for this PI; skip if data is missing
        // to distinguish "no documents found" from "access denied"
        SolrDocumentList docs = DataManager.getInstance()
                .getSearchIndex()
                .search("+PI_TOPSTRUCT:34115495_1940 +DOCTYPE:PAGE +FILENAME_ALTO:[* TO *]",
                        10, null, Arrays.asList("FILENAME_ALTO", "ACCESSCONDITION"));
        org.junit.jupiter.api.Assumptions.assumeTrue(docs != null && !docs.isEmpty(),
                "Skipping: 34115495_1940 has no FILENAME_ALTO pages in the test Solr");

        // 34115495_1940 has access condition "fulltext_locked" — anonymous access must be denied
        List<String> result = AccessConditionUtils.fetchAccessibleFileNames(
                "34115495_1940", SolrConstants.FILENAME_ALTO,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null);
        Assertions.assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies return bare filenames not full paths
     */
    @Test
    void fetchAccessibleFileNames_shouldReturnBareFilenamesNotFullPaths() throws Exception {
        List<String> result = AccessConditionUtils.fetchAccessibleFileNames(
                "306653648_1892", SolrConstants.FILENAME_ALTO,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null);
        Assertions.assertFalse(result.isEmpty());
        // Results must be ordered by Solr page ORDER — first file corresponds to page 1
        Assertions.assertEquals("00000001.xml", result.get(0),
                "First result should be page-1 file (ORDER=1)");
        for (String filename : result) {
            Assertions.assertFalse(filename.contains("/"),
                    "Expected bare filename without path separator, got: " + filename);
        }
    }

    /**
     * @see AccessConditionUtils#fetchAccessibleFileNames(String,String,String,HttpServletRequest)
     * @verifies work for fulltext field
     */
    @Test
    void fetchAccessibleFileNames_shouldWorkForFulltextField() throws Exception {
        // khi_escidoc_7101 is OPENACCESS with FILENAME_FULLTEXT entries in the test Solr
        List<String> result = AccessConditionUtils.fetchAccessibleFileNames(
                "khi_escidoc_7101", SolrConstants.FILENAME_FULLTEXT,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null);
        Assertions.assertFalse(result.isEmpty());
    }

    // --- fetchPagePermissions ---

    /**
     * @verifies return empty for blank pi
     * @see AccessConditionUtils#fetchPagePermissions(String, HttpServletRequest)
     */
    @Test
    void fetchPagePermissions_shouldReturnEmptyForBlankPi() {
        PagePermissions result = AccessConditionUtils.fetchPagePermissions("", null);
        assertTrue(result.isEmpty());
    }

    /**
     * @verifies return empty for null pi
     * @see AccessConditionUtils#fetchPagePermissions(String, HttpServletRequest)
     */
    @Test
    void fetchPagePermissions_shouldReturnEmptyForNullPi() {
        PagePermissions result = AccessConditionUtils.fetchPagePermissions(null, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @verifies return granted permissions for open access record
     * @see AccessConditionUtils#fetchPagePermissions(String, HttpServletRequest)
     */
    @Test
    void fetchPagePermissions_shouldReturnGrantedPermissionsForOpenAccessRecord() {
        // PPN517154005 is an OPENACCESS record in the test Solr index; page order 1 always exists
        PagePermissions result = AccessConditionUtils.fetchPagePermissions(PI_KLEIUNIV, null);
        assertFalse(result.isEmpty(), "Expected non-empty PagePermissions for open-access record " + PI_KLEIUNIV);
        assertTrue(result.isImageGranted(1),
                "Expected image access granted for page 1 of open-access record");
        assertTrue(result.isFulltextGranted(1),
                "Expected fulltext access granted for page 1 of open-access record");
        assertTrue(result.isPdfGranted(1),
                "Expected PDF access granted for page 1 of open-access record");
    }

    /**
     * @see AccessConditionUtils#fetchPagePermissions(String, jakarta.servlet.http.HttpServletRequest)
     * @verifies populate all six privilege maps for open access record
     */
    @Test
    void fetchPagePermissions_shouldPopulateAllSixPrivilegeMapsForOpenAccessRecord() throws Exception {
        PagePermissions result = AccessConditionUtils.fetchPagePermissions(PI_KLEIUNIV, null);
        assertFalse(result.isEmpty());
        assertTrue(result.isImageGranted(1));
        assertTrue(result.isThumbnailGranted(1));
        assertTrue(result.isZoomGranted(1));
        assertTrue(result.isDownloadGranted(1));
        assertTrue(result.isFulltextGranted(1));
        assertTrue(result.isPdfGranted(1));
    }

    /**
     * @see AccessConditionUtils#removePrivAttributesForPi(HttpSession, String)
     * @verifies remove only PRIV_ attributes of the given pi
     */
    @Test
    void removePrivAttributesForPi_shouldRemoveOnlyPrivAttributesOfTheGivenPi() {
        // Stub HttpSession that tracks attribute state in a local map; we mutate the map via the
        // setAttribute/removeAttribute mocks and enumerate it through getAttributeNames.
        java.util.Map<String, Object> store = new java.util.concurrent.ConcurrentHashMap<>();
        HttpSession session = mock(HttpSession.class);
        when(session.getAttributeNames())
                .thenAnswer(inv -> Collections.enumeration(new java.util.ArrayList<>(store.keySet())));
        doAnswer(inv -> {
            store.remove(inv.getArgument(0));
            return null;
        }).when(session).removeAttribute(anyString());

        // PRIV_ entries for OLD_PI — must all be removed. Covers all three key schemes.
        store.put("PRIV_VIEW_IMAGES_OLD_PI_page1.png", new java.util.HashMap<>()); // fileName scheme
        store.put("PRIV_DOWNLOAD_PDF_OLD_PI_page1.pdf", new java.util.HashMap<>()); // fileName scheme
        store.put("PRIV_VIEW_FULLTEXT_OLD_PI", new java.util.HashMap<>()); // no fileName (suffix match)
        store.put("PRIV_DOWNLOAD_ORIGINAL_CONTENT_OLD_PI", new Object()); // no fileName (suffix match)
        // PRIV_ entries for KEEP_PI — must remain.
        store.put("PRIV_VIEW_IMAGES_KEEP_PI_page1.png", new java.util.HashMap<>());
        store.put("PRIV_VIEW_FULLTEXT_KEEP_PI_page1.txt", new java.util.HashMap<>());
        store.put("PRIV_VIEW_FULLTEXT_KEEP_PI", new java.util.HashMap<>());
        // non-PRIV attributes must stay untouched.
        store.put("currentPi", "OLD_PI");
        store.put("user", new Object());

        AccessConditionUtils.removePrivAttributesForPi(session, "OLD_PI");

        assertFalse(store.containsKey("PRIV_VIEW_IMAGES_OLD_PI_page1.png"));
        assertFalse(store.containsKey("PRIV_DOWNLOAD_PDF_OLD_PI_page1.pdf"));
        assertFalse(store.containsKey("PRIV_VIEW_FULLTEXT_OLD_PI"));
        assertFalse(store.containsKey("PRIV_DOWNLOAD_ORIGINAL_CONTENT_OLD_PI"));
        assertTrue(store.containsKey("PRIV_VIEW_IMAGES_KEEP_PI_page1.png"));
        assertTrue(store.containsKey("PRIV_VIEW_FULLTEXT_KEEP_PI_page1.txt"));
        assertTrue(store.containsKey("PRIV_VIEW_FULLTEXT_KEEP_PI"));
        assertTrue(store.containsKey("currentPi"));
        assertTrue(store.containsKey("user"));
    }

    /**
     * @see AccessConditionUtils#removePrivAttributesForPi(HttpSession, String)
     * @verifies remove media resolutions of the given pi only
     */
    @Test
    void removePrivAttributesForPi_shouldRemoveMediaResolutionsOfTheGivenPiOnly() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|1:a|b_c.jpg", new Object());
        session.setAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|3:a_b|c.jpg", new Object());
        session.setAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|2:ab|c.jpg", new Object());

        assertEquals(1, AccessConditionUtils.removePrivAttributesForPi(session, "a"));

        assertNull(session.getAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|1:a|b_c.jpg"));
        assertNotNull(session.getAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|3:a_b|c.jpg"));
        assertNotNull(session.getAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|2:ab|c.jpg"));
        assertEquals(1, AccessConditionUtils.removePrivAttributesForPi(session, "a_b"));
        assertNotNull(session.getAttribute("PRIV_MEDIA|PAGE_IMAGE|VIEW_IMAGES|2:ab|c.jpg"));
    }

    /**
     * @see AccessConditionUtils#switchCurrentRecord(HttpSession, String)
     * @verifies remove permissions of previous record on change
     */
    @Test
    void switchCurrentRecord_shouldRemovePermissionsOfPreviousRecordOnChange() {
        MockHttpSession session = new MockHttpSession();
        assertTrue(AccessConditionUtils.switchCurrentRecord(session, "OLD_PI"));
        session.setAttribute("PRIV_VIEW_IMAGES_OLD_PI_page1.png", new HashMap<>());
        session.setAttribute("PRIV_VIEW_IMAGES_NEW_PI_page1.png", new HashMap<>());

        assertTrue(AccessConditionUtils.switchCurrentRecord(session, "NEW_PI"));

        assertNull(session.getAttribute("PRIV_VIEW_IMAGES_OLD_PI_page1.png"));
        assertNotNull(session.getAttribute("PRIV_VIEW_IMAGES_NEW_PI_page1.png"));
        assertEquals("NEW_PI", session.getAttribute("currentPi"));
    }

    /**
     * @see AccessConditionUtils#switchCurrentRecord(HttpSession, String)
     * @verifies keep permissions if record unchanged
     */
    @Test
    void switchCurrentRecord_shouldKeepPermissionsIfRecordUnchanged() {
        MockHttpSession session = new MockHttpSession();
        AccessConditionUtils.switchCurrentRecord(session, "PI");
        session.setAttribute("PRIV_VIEW_IMAGES_PI_page1.png", new HashMap<>());

        assertFalse(AccessConditionUtils.switchCurrentRecord(session, "PI"));
        assertFalse(AccessConditionUtils.switchCurrentRecord(null, "PI"));

        assertNotNull(session.getAttribute("PRIV_VIEW_IMAGES_PI_page1.png"));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndLogIdInContext(String, String, String, AccessContext)
     * @verifies use user of context
     */
    @Test
    void checkAccessPermissionByIdentifierAndLogIdInContext_shouldUseUserOfContext() throws Exception {
        User superuser = new User();
        superuser.setSuperuser(true);
        AccessContext anonymous = new AccessContext(new MockHttpSession(), null, "192.0.2.1", Optional.empty());
        AccessContext admin = new AccessContext(new MockHttpSession(), superuser, "192.0.2.1", Optional.empty());

        assertFalse(AccessConditionUtils.checkAccessPermissionByIdentifierAndLogIdInContext(MediaTestRecords.RESTRICTED_PI, null,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, anonymous).isGranted());
        assertTrue(AccessConditionUtils.checkAccessPermissionByIdentifierAndLogIdInContext(MediaTestRecords.RESTRICTED_PI, null,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, admin).isGranted());
        assertTrue(AccessConditionUtils.checkAccessPermissionByIdentifierAndLogIdInContext(MediaTestRecords.OPEN_PI, null,
                IPrivilegeHolder.PRIV_VIEW_FULLTEXT, anonymous).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndLogIdInContext(String, String, String, AccessContext)
     * @verifies throw RecordNotFoundException if record not found
     */
    @Test
    void checkAccessPermissionByIdentifierAndLogIdInContext_shouldThrowRecordNotFoundExceptionIfRecordNotFound() {
        AccessContext anonymous = new AccessContext(null, null, "192.0.2.1", Optional.empty());
        assertThrows(RecordNotFoundException.class, () -> AccessConditionUtils.checkAccessPermissionByIdentifierAndLogIdInContext("mediatest_unknown",
                null, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, anonymous));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentiferForAllLogids(String, String, jakarta.servlet.http.HttpServletRequest)
     * @verifies fill map completely
     */
    @Test
    void checkAccessPermissionByIdentiferForAllLogids_shouldFillMapCompletely() throws Exception {
        // Volume "306653648_1891" exists in the test Solr index with multiple LOGIDs
        Map<String, AccessPermission> result = AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids(
                "306653648_1891", IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, null);
        assertFalse(result.isEmpty(), "Expected non-empty permission map for PI 306653648_1891");
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentiferForAllLogids(String, String, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when identifier is blank
     */
    @Test
    void checkAccessPermissionByIdentiferForAllLogids_shouldReturnEmptyMapWhenIdentifierIsBlank() throws Exception {
        Map<String, AccessPermission> result = AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids(
                "", IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentiferForAllLogids(String, String, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when identifier is null
     */
    @Test
    void checkAccessPermissionByIdentiferForAllLogids_shouldReturnEmptyMapWhenIdentifierIsNull() throws Exception {
        Map<String, AccessPermission> result = AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids(
                null, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when privileges set is null
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldReturnEmptyMapWhenPrivilegesSetIsNull() throws Exception {
        Map<String, Map<String, AccessPermission>> result =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("306653648_1891", null, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when privileges set is empty
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldReturnEmptyMapWhenPrivilegesSetIsEmpty() throws Exception {
        Map<String, Map<String, AccessPermission>> result =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("306653648_1891", new HashSet<>(), null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty submap for each privilege when identifier is blank
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldReturnEmptySubmapForEachPrivilegeWhenIdentifierIsBlank() throws Exception {
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, IPrivilegeHolder.PRIV_DOWNLOAD_PDF));
        Map<String, Map<String, AccessPermission>> result =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("", privileges, null);
        assertEquals(2, result.size());
        assertTrue(result.get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS).isEmpty());
        assertTrue(result.get(IPrivilegeHolder.PRIV_DOWNLOAD_PDF).isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies return same result as single-privilege call for each privilege
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldReturnSameResultAsSinglePrivilegeCallForEachPrivilege() throws Exception {
        String pi = "306653648_1891";
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, IPrivilegeHolder.PRIV_DOWNLOAD_PDF));

        // Reference: single-privilege calls (legacy path)
        Map<String, AccessPermission> singleThumb =
                AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids(pi, IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, null);
        Map<String, AccessPermission> singlePdf =
                AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids(pi, IPrivilegeHolder.PRIV_DOWNLOAD_PDF, null);

        // Subject: batch call
        Map<String, Map<String, AccessPermission>> batch =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(pi, privileges, null);

        // Equivalence per privilege: same set of LOGIDs and same isGranted() outcome
        assertPermissionMapsEqual(singleThumb, batch.get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        assertPermissionMapsEqual(singlePdf, batch.get(IPrivilegeHolder.PRIV_DOWNLOAD_PDF));
    }

    private static void assertPermissionMapsEqual(Map<String, AccessPermission> expected, Map<String, AccessPermission> actual) {
        assertNotNull(actual);
        assertEquals(expected.keySet(), actual.keySet(), "LOGID sets differ");
        for (Map.Entry<String, AccessPermission> e : expected.entrySet()) {
            AccessPermission a = actual.get(e.getKey());
            assertEquals(e.getValue().isGranted(), a.isGranted(),
                    "isGranted() differs for LOGID " + e.getKey());
        }
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies handle three or more privileges in one batch
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldHandleThreeOrMorePrivilegesInOneBatch() throws Exception {
        String pi = "306653648_1891";
        Set<String> privileges = new HashSet<>(Arrays.asList(
                IPrivilegeHolder.PRIV_VIEW_THUMBNAILS,
                IPrivilegeHolder.PRIV_DOWNLOAD_PDF,
                IPrivilegeHolder.PRIV_VIEW_IMAGES));
        Map<String, Map<String, AccessPermission>> result =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(pi, privileges, null);

        assertEquals(privileges, result.keySet(), "Result must contain exactly the requested privileges");
        Set<String> logIdsOfFirst = result.get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS).keySet();
        assertFalse(logIdsOfFirst.isEmpty(), "Expected non-empty LOGID set for PI " + pi);
        assertEquals(logIdsOfFirst, result.get(IPrivilegeHolder.PRIV_DOWNLOAD_PDF).keySet());
        assertEquals(logIdsOfFirst, result.get(IPrivilegeHolder.PRIV_VIEW_IMAGES).keySet());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(String, java.util.Set,
     *      jakarta.servlet.http.HttpServletRequest)
     * @verifies populate session cache per privilege so subsequent calls hit cache
     */
    @Test
    void checkAccessPermissionByIdentifierForAllLogidsAndPrivileges_shouldPopulateSessionCachePerPrivilegeSoSubsequentCallsHitCache()
            throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        Map<String, Object> sessionAttrs = new HashMap<>();
        doAnswer(inv -> sessionAttrs.get(inv.getArgument(0, String.class))).when(session).getAttribute(anyString());
        doAnswer(inv -> {
            sessionAttrs.put(inv.getArgument(0, String.class), inv.getArgument(1));
            return null;
        })
                .when(session)
                .setAttribute(anyString(), Mockito.any());
        // retrieveUserFromContext scans session attributes via getAttributeNames(); return empty enumeration
        // since no user is stored in this test session.
        when(session.getAttributeNames()).thenReturn(Collections.enumeration(new ArrayList<>()));

        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, IPrivilegeHolder.PRIV_DOWNLOAD_PDF));
        AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("306653648_1891", privileges, request);

        // Two cache entries expected, one per privilege, each keyed PREFIX_PRIV + privilege + "_" + identifier
        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_VIEW_THUMBNAILS + "_306653648_1891"));
        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_DOWNLOAD_PDF + "_306653648_1891"));

        // A subsequent single-privilege call must hit cache (return same map reference)
        Map<String, AccessPermission> cached =
                AccessConditionUtils.checkAccessPermissionByIdentiferForAllLogids("306653648_1891", IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, request);
        assertSame(sessionAttrs.get(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_VIEW_THUMBNAILS + "_306653648_1891"), cached);
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when identifiers is null
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnEmptyMapWhenIdentifiersIsNull() throws Exception {
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        Map<String, Map<String, Map<String, AccessPermission>>> result =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(null, privileges, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when identifiers is empty
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnEmptyMapWhenIdentifiersIsEmpty() throws Exception {
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
        Map<String, Map<String, Map<String, AccessPermission>>> result =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(new HashSet<>(), privileges, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when privileges is null
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnEmptyMapWhenPrivilegesIsNull() throws Exception {
        Set<String> identifiers = new HashSet<>(Arrays.asList("306653648_1891"));
        Map<String, Map<String, Map<String, AccessPermission>>> result =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, null, null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return empty map when privileges is empty
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnEmptyMapWhenPrivilegesIsEmpty() throws Exception {
        Set<String> identifiers = new HashSet<>(Arrays.asList("306653648_1891"));
        Map<String, Map<String, Map<String, AccessPermission>>> result =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, new HashSet<>(), null);
        assertTrue(result.isEmpty());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return same result as per-identifier batch call
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnSameResultAsPerIdentifierBatchCall() throws Exception {
        Set<String> identifiers = new HashSet<>(Arrays.asList("306653648_1891", "306653648_1892"));
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, IPrivilegeHolder.PRIV_DOWNLOAD_PDF));

        // Reference: call Phase B method per identifier
        Map<String, Map<String, AccessPermission>> ref1891 =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("306653648_1891", privileges, null);
        Map<String, Map<String, AccessPermission>> ref1892 =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges("306653648_1892", privileges, null);

        // Subject: cross-PI call
        Map<String, Map<String, Map<String, AccessPermission>>> subject =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, privileges, null);

        assertEquals(2, subject.size(), "Expected exactly 2 identifier entries");
        assertEquals(ref1891.keySet(), subject.get("306653648_1891").keySet());
        assertEquals(ref1892.keySet(), subject.get("306653648_1892").keySet());
        for (String privilege : privileges) {
            assertPermissionMapsEqual(ref1891.get(privilege), subject.get("306653648_1891").get(privilege));
            assertPermissionMapsEqual(ref1892.get(privilege), subject.get("306653648_1892").get(privilege));
        }
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies return same result as Phase B method for singleton identifier
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldReturnSameResultAsPhaseBMethodForSingletonIdentifier() throws Exception {
        String pi = "306653648_1891";
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));

        Map<String, Map<String, AccessPermission>> ref =
                AccessConditionUtils.checkAccessPermissionByIdentifierForAllLogidsAndPrivileges(pi, privileges, null);
        Map<String, Map<String, Map<String, AccessPermission>>> subject =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(Collections.singleton(pi), privileges, null);

        assertEquals(1, subject.size());
        assertPermissionMapsEqual(ref.get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS),
                subject.get(pi).get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies populate session cache per identifier and privilege
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldPopulateSessionCachePerIdentifierAndPrivilege() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        Map<String, Object> sessionAttrs = new HashMap<>();
        doAnswer(inv -> sessionAttrs.get(inv.getArgument(0, String.class))).when(session).getAttribute(anyString());
        doAnswer(inv -> {
            sessionAttrs.put(inv.getArgument(0, String.class), inv.getArgument(1));
            return null;
        }).when(session).setAttribute(anyString(), Mockito.any());
        when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());

        Set<String> identifiers = new HashSet<>(Arrays.asList("306653648_1891", "306653648_1892"));
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS, IPrivilegeHolder.PRIV_DOWNLOAD_PDF));
        AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, privileges, request);

        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_VIEW_THUMBNAILS + "_306653648_1891"));
        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_VIEW_THUMBNAILS + "_306653648_1892"));
        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_DOWNLOAD_PDF + "_306653648_1891"));
        assertTrue(sessionAttrs.containsKey(IPrivilegeHolder.PREFIX_PRIV + IPrivilegeHolder.PRIV_DOWNLOAD_PDF + "_306653648_1892"));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionsForPisAndPrivileges(java.util.Set, java.util.Set, jakarta.servlet.http.HttpServletRequest)
     * @verifies hit session cache on subsequent call without additional Solr roundtrip
     */
    @Test
    void checkAccessPermissionsForPisAndPrivileges_shouldHitSessionCacheOnSubsequentCallWithoutAdditionalSolrRoundtrip() throws Exception {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        Map<String, Object> sessionAttrs = new HashMap<>();
        doAnswer(inv -> sessionAttrs.get(inv.getArgument(0, String.class))).when(session).getAttribute(anyString());
        doAnswer(inv -> {
            sessionAttrs.put(inv.getArgument(0, String.class), inv.getArgument(1));
            return null;
        }).when(session).setAttribute(anyString(), Mockito.any());
        when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());

        Set<String> identifiers = new HashSet<>(Arrays.asList("306653648_1891"));
        Set<String> privileges = new HashSet<>(Arrays.asList(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS));

        Map<String, Map<String, Map<String, AccessPermission>>> first =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, privileges, request);
        Map<String, AccessPermission> firstThumb = first.get("306653648_1891").get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);

        Map<String, Map<String, Map<String, AccessPermission>>> second =
                AccessConditionUtils.checkAccessPermissionsForPisAndPrivileges(identifiers, privileges, request);
        Map<String, AccessPermission> secondThumb = second.get("306653648_1891").get(IPrivilegeHolder.PRIV_VIEW_THUMBNAILS);

        assertSame(firstThumb, secondThumb, "Second call must return cached map reference");
    }

    /**
     * @see AccessConditionUtils#buildSinglePiPermissionQuery(String)
     * @verifies produce legacy single-pi format byte-for-byte for moving-wall cache key compatibility
     */
    @Test
    void buildSinglePiPermissionQuery_shouldProduceLegacySinglePiFormatByteForByteForMovingWallCacheKeyCompatibility() {
        // The string format MUST match the legacy single-PI methods byte-for-byte. LicenseType.isRestrictionsExpired
        // uses this string as a Map key in `restrictionsExpired`; the moving-wall hit-count check builds a Solr query
        // around it. Any drift in this string (whitespace, quoting, field order) breaks moving-wall semantics across
        // all cross-PI permission paths.
        assertEquals("+PI_TOPSTRUCT:\"306653648_1891\" +DOCTYPE:DOCSTRCT",
                AccessConditionUtils.buildSinglePiPermissionQuery("306653648_1891"));
        assertEquals("+PI_TOPSTRUCT:\"34994703_2021_06_09\" +DOCTYPE:DOCSTRCT",
                AccessConditionUtils.buildSinglePiPermissionQuery("34994703_2021_06_09"));
    }

    /**
     * @see AccessConditionUtils#checkContentFileAccessPermission(String,HttpServletRequest)
     * @verifies return denied permission if identifier empty
     */
    @Test
    void checkContentFileAccessPermission_shouldReturnDeniedPermissionIfIdentifierEmpty() throws Exception {
        // All callers dereference the result directly (.isGranted()), so the method must never return null
        for (String identifier : Arrays.asList(null, "")) {
            AccessPermission permission = AccessConditionUtils.checkContentFileAccessPermission(identifier, null);
            assertNotNull(permission);
            assertFalse(permission.isGranted());
        }
    }

    private static final RequiredPrivileges IMAGE_OR_BORN_DIGITAL = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES)
            .withDocType(DocType.DOWNLOAD_RESOURCE, IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES);

    private static List<LicenseType> restrictedLicenseTypeAllowing(String... privileges) {
        LicenseType lt = new LicenseType();
        lt.setName("restricted");
        lt.getPrivileges().addAll(Arrays.asList(privileges));
        return Collections.singletonList(lt);
    }

    private static SolrDocument fileHit(DocType docType) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.ACCESSCONDITION, Collections.singletonList("restricted"));
        if (docType != null) {
            doc.setField(SolrConstants.DOCTYPE, docType.name());
        }
        return doc;
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies use default privileges for page hits
     */
    @Test
    void checkAccessPermissionForFileHits_shouldUseDefaultPrivilegesForPageHits() throws Exception {
        assertTrue(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.PAGE)), IMAGE_OR_BORN_DIGITAL,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies use mapped privileges for download resource hits
     */
    @Test
    void checkAccessPermissionForFileHits_shouldUseMappedPrivilegesForDownloadResourceHits() throws Exception {
        // VIEW_IMAGES alone must not unlock a born-digital download resource, regardless of its file type
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.DOWNLOAD_RESOURCE)),
                IMAGE_OR_BORN_DIGITAL, restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null)
                .isGranted());
        assertTrue(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.DOWNLOAD_RESOURCE)),
                IMAGE_OR_BORN_DIGITAL, restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES), null, null,
                Optional.empty(), null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies use default privileges if doc type missing
     */
    @Test
    void checkAccessPermissionForFileHits_shouldUseDefaultPrivilegesIfDocTypeMissing() throws Exception {
        assertTrue(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(null)), IMAGE_OR_BORN_DIGITAL,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies deny if any hit is denied
     */
    @Test
    void checkAccessPermissionForFileHits_shouldDenyIfAnyHitIsDenied() throws Exception {
        // Same file name indexed both as page and as download resource: the stricter requirement wins
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Arrays.asList(fileHit(DocType.PAGE), fileHit(DocType.DOWNLOAD_RESOURCE)),
                IMAGE_OR_BORN_DIGITAL, restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null)
                .isGranted());
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Arrays.asList(fileHit(DocType.DOWNLOAD_RESOURCE), fileHit(DocType.PAGE)),
                IMAGE_OR_BORN_DIGITAL, restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null)
                .isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies require all privileges
     */
    @Test
    void checkAccessPermissionForFileHits_shouldRequireAllPrivileges() throws Exception {
        RequiredPrivileges zoom = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES);
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.PAGE)), zoom,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null).isGranted());
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.PAGE)), zoom,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_ZOOM_IMAGES), null, null, Optional.empty(), null).isGranted());
        assertTrue(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.PAGE)), zoom,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_ZOOM_IMAGES), null, null, Optional.empty(),
                null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies require download ticket if any granted privilege requires one
     */
    @Test
    void checkAccessPermissionForFileHits_shouldRequireDownloadTicketIfAnyGrantedPrivilegeRequiresOne() throws Exception {
        // The licence type grants viewing to everyone; the page pdf download is granted by a user licence that requires a ticket
        User user = mock(User.class);
        when(user.canSatisfyAllAccessConditions(any(), eq(IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF), any()))
                .thenReturn(AccessPermission.granted().setDownloadTicketRequired(true));
        RequiredPrivileges pagePdf = RequiredPrivileges.of(IPrivilegeHolder.PRIV_VIEW_IMAGES, IPrivilegeHolder.PRIV_DOWNLOAD_PAGE_PDF);

        AccessPermission access = AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(fileHit(DocType.PAGE)), pagePdf,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), user, null, Optional.empty(), null);

        assertTrue(access.isGranted());
        assertTrue(access.isDownloadTicketRequired());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies deny if access conditions missing
     */
    @Test
    void checkAccessPermissionForFileHits_shouldDenyIfAccessConditionsMissing() throws Exception {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.DOCTYPE, DocType.PAGE.name());
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.singletonList(doc), IMAGE_OR_BORN_DIGITAL,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionForFileHits(List,RequiredPrivileges,List,User,String,Optional,String)
     * @verifies deny if no hits
     */
    @Test
    void checkAccessPermissionForFileHits_shouldDenyIfNoHits() throws Exception {
        assertFalse(AccessConditionUtils.checkAccessPermissionForFileHits(Collections.emptyList(), IMAGE_OR_BORN_DIGITAL,
                restrictedLicenseTypeAllowing(IPrivilegeHolder.PRIV_VIEW_IMAGES), null, null, Optional.empty(), null).isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndFileNameWithSessionMap(HttpSession,String,String,RequiredPrivileges,String,User)
     * @verifies grant access to open access page file and cache under combined key
     */
    @Test
    void checkAccessPermissionByIdentifierAndFileNameWithSessionMap_shouldGrantAccessToOpenAccessPageFileAndCacheUnderCombinedKey()
            throws Exception {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttributeNames()).thenReturn(Collections.emptyEnumeration());
        AccessPermission access = AccessConditionUtils.checkAccessPermissionByIdentifierAndFileNameWithSessionMap(session, "15920242",
                "01_portrait_wseeost.pdf", IMAGE_OR_BORN_DIGITAL, null, null);
        assertTrue(access.isGranted());
        verify(session).setAttribute(
                Mockito.eq(IPrivilegeHolder.PREFIX_PRIV + IMAGE_OR_BORN_DIGITAL.getCacheKey() + "_15920242_01_portrait_wseeost.pdf"),
                Mockito.any());
    }

    /**
     * @see AccessConditionUtils#getRequiredPrivilegesForImageAction(String)
     * @verifies require born digital privilege for download resources
     */
    @Test
    void getRequiredPrivilegesForImageAction_shouldRequireBornDigitalPrivilegeForDownloadResources() {
        for (String fileName : Arrays.asList("file.pdf", "file.jpg")) {
            assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_BORN_DIGITAL_FILES },
                    AccessConditionUtils.getRequiredPrivilegesForImageAction(fileName).getPrivileges(DocType.DOWNLOAD_RESOURCE));
        }
    }

    /**
     * @see AccessConditionUtils#getRequiredPrivilegesForImageAction(String)
     * @verifies keep previous privileges for page files
     */
    @Test
    void getRequiredPrivilegesForImageAction_shouldKeepPreviousPrivilegesForPageFiles() {
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_DOWNLOAD_PDF },
                AccessConditionUtils.getRequiredPrivilegesForImageAction("file.PDF").getPrivileges(DocType.PAGE));
        assertArrayEquals(new String[] { IPrivilegeHolder.PRIV_VIEW_IMAGES },
                AccessConditionUtils.getRequiredPrivilegesForImageAction("file.jpg").getPrivileges(DocType.PAGE));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndPageOrder(String, Integer, String, HttpServletRequest)
     * @verifies check access conditions of page document
     */
    @Test
    void checkAccessPermissionByIdentifierAndPageOrder_shouldCheckAccessConditionsOfPageDocument() throws Exception {
        assertTrue(AccessConditionUtils.checkAccessPermissionByIdentifierAndPageOrder(PI_KLEIUNIV, 1, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null)
                .isGranted());
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndPageOrder(String, Integer, String, HttpServletRequest)
     * @verifies deny access if page not found
     */
    @Test
    void checkAccessPermissionByIdentifierAndPageOrder_shouldDenyAccessIfPageNotFound() throws Exception {
        assertFalse(AccessConditionUtils
                .checkAccessPermissionByIdentifierAndPageOrder(PI_KLEIUNIV, 99999, IPrivilegeHolder.PRIV_VIEW_FULLTEXT, null)
                .isGranted());
    }

    /**
     * @see AccessConditionUtils#isAllPagesGrantedForPdf(String, String, HttpServletRequest)
     * @verifies return true for open access record
     */
    @Test
    void isAllPagesGrantedForPdf_shouldReturnTrueForOpenAccessRecord() {
        assertTrue(AccessConditionUtils.isAllPagesGrantedForPdf(PI_KLEIUNIV, null, null));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGrantedForPdf(String, String, HttpServletRequest)
     * @verifies return false for blank pi
     */
    @Test
    void isAllPagesGrantedForPdf_shouldReturnFalseForBlankPi() {
        assertFalse(AccessConditionUtils.isAllPagesGrantedForPdf("", null, null));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGranted(Set, String)
     * @verifies return true if no page is denied
     */
    @Test
    void isAllPagesGranted_shouldReturnTrueIfNoPageIsDenied() {
        assertTrue(AccessConditionUtils.isAllPagesGranted(Collections.emptySet(), null));
        assertTrue(AccessConditionUtils.isAllPagesGranted(Collections.emptySet(), "LOG_0001"));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGranted(Set, String)
     * @verifies return false for record if any page is denied
     */
    @Test
    void isAllPagesGranted_shouldReturnFalseForRecordIfAnyPageIsDenied() {
        Set<String> denied = Set.of("LOG_0000", "LOG_0008");
        assertFalse(AccessConditionUtils.isAllPagesGranted(denied, null));
        assertFalse(AccessConditionUtils.isAllPagesGranted(denied, "-"));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGranted(Set, String)
     * @verifies return false for structure element containing denied page
     */
    @Test
    void isAllPagesGranted_shouldReturnFalseForStructureElementContainingDeniedPage() {
        assertFalse(AccessConditionUtils.isAllPagesGranted(Set.of("LOG_0000", "LOG_0008"), "LOG_0008"));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGranted(Set, String)
     * @verifies return true for structure element not containing denied page
     */
    @Test
    void isAllPagesGranted_shouldReturnTrueForStructureElementNotContainingDeniedPage() {
        assertTrue(AccessConditionUtils.isAllPagesGranted(Set.of("LOG_0000", "LOG_0008"), "LOG_0009"));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGranted(Set, String)
     * @verifies return false if permissions could not be determined
     */
    @Test
    void isAllPagesGranted_shouldReturnFalseIfPermissionsCouldNotBeDetermined() {
        Set<String> denied = Set.of(AccessConditionUtils.LOGID_ALL_PAGES_DENIED);
        assertFalse(AccessConditionUtils.isAllPagesGranted(denied, null));
        assertFalse(AccessConditionUtils.isAllPagesGranted(denied, "LOG_0009"));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGrantedForPdf(String, String, HttpServletRequest)
     * @verifies return true for known logId of open access record
     */
    @Test
    void isAllPagesGrantedForPdf_shouldReturnTrueForKnownLogIdOfOpenAccessRecord() {
        assertTrue(AccessConditionUtils.isAllPagesGrantedForPdf(PI_KLEIUNIV, "LOG_0002", null));
    }

    /**
     * @see AccessConditionUtils#isAllPagesGrantedForPdf(String, String, HttpServletRequest)
     * @verifies return false for unknown logId
     */
    @Test
    void isAllPagesGrantedForPdf_shouldReturnFalseForUnknownLogId() {
        assertFalse(AccessConditionUtils.isAllPagesGrantedForPdf(PI_KLEIUNIV, "LOG_9999", null));
        // Injection payload: never contained in the denied set, must still be denied
        assertFalse(AccessConditionUtils.isAllPagesGrantedForPdf(PI_KLEIUNIV, "* OR x' or @ID='LOG_0002' or @ID='y", null));
    }

    /**
     * @see AccessConditionUtils#isKnownLogId(Set, String)
     * @verifies return true for entire record
     */
    @Test
    void isKnownLogId_shouldReturnTrueForEntireRecord() {
        assertTrue(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000"), null));
        assertTrue(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000"), ""));
        assertTrue(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000"), "-"));
    }

    /**
     * @see AccessConditionUtils#isKnownLogId(Set, String)
     * @verifies return true if no logIds known
     */
    @Test
    void isKnownLogId_shouldReturnTrueIfNoLogIdsKnown() {
        assertTrue(AccessConditionUtils.isKnownLogId(Collections.emptySet(), "LOG_0001"));
    }

    /**
     * @see AccessConditionUtils#isKnownLogId(Set, String)
     * @verifies return true for known logId
     */
    @Test
    void isKnownLogId_shouldReturnTrueForKnownLogId() {
        assertTrue(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000", "LOG_0001"), "LOG_0001"));
    }

    /**
     * @see AccessConditionUtils#isKnownLogId(Set, String)
     * @verifies return false for unknown logId
     */
    @Test
    void isKnownLogId_shouldReturnFalseForUnknownLogId() {
        assertFalse(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000", "LOG_0001"), "LOG_0002"));
        assertFalse(AccessConditionUtils.isKnownLogId(Set.of("LOG_0000", "LOG_0001"), "* OR x"));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndLogId(String, String, String, HttpServletRequest)
     * @verifies escape identifier and logId in query
     */
    @Test
    void checkAccessPermissionByIdentifierAndLogId_shouldEscapeIdentifierAndLogIdInQuery() {
        assertEquals("+" + SolrConstants.PI_TOPSTRUCT + ":PPN\\-1 +" + SolrConstants.LOGID + ":\\*\\ OR\\ x +" + SolrConstants.DOCTYPE
                + ":(DOCSTRCT ARCHIVE)", AccessConditionUtils.buildAccessCheckQueryForIdentifierAndLogId("PPN-1", "* OR x"));
        assertEquals("+" + SolrConstants.PI + ":PPN\\:1\\ OR\\ \\*",
                AccessConditionUtils.buildAccessCheckQueryForIdentifierAndLogId("PPN:1 OR *", null));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndLogId(String, String, String, HttpServletRequest)
     * @verifies throw RecordNotFoundException if logId contains query syntax
     */
    @Test
    void checkAccessPermissionByIdentifierAndLogId_shouldThrowRecordNotFoundExceptionIfLogIdContainsQuerySyntax() {
        // Unescaped, "* OR x" would turn the LOGID clause into an optional one and let the first structure element decide
        Assertions.assertThrows(RecordNotFoundException.class, () -> AccessConditionUtils
                .checkAccessPermissionByIdentifierAndLogId(PI_KLEIUNIV, "* OR x", IPrivilegeHolder.PRIV_DOWNLOAD_PDF, null));
    }

    /**
     * @see AccessConditionUtils#checkAccessPermissionByIdentifierAndLogId(String, String, String, HttpServletRequest)
     * @verifies deny access if more than one structure element matches
     */
    @Test
    void checkAccessPermissionByIdentifierAndLogId_shouldDenyAccessIfMoreThanOneStructureElementMatches() throws Exception {
        SolrDocumentList docs = new SolrDocumentList();
        docs.add(new SolrDocument(Map.of(SolrConstants.ACCESSCONDITION, SolrConstants.OPEN_ACCESS_VALUE)));
        docs.add(new SolrDocument(Map.of(SolrConstants.ACCESSCONDITION, SolrConstants.OPEN_ACCESS_VALUE)));
        SolrSearchIndex searchIndex = mock(SolrSearchIndex.class);
        when(searchIndex.search(anyString(), Mockito.eq(2), Mockito.isNull(), Mockito.anyList(), Mockito.anyList())).thenReturn(docs);
        DataManager.getInstance().injectSearchIndex(searchIndex);

        assertFalse(AccessConditionUtils
                .checkAccessPermissionByIdentifierAndLogId("PPN123", "LOG_0001", IPrivilegeHolder.PRIV_DOWNLOAD_PDF, null)
                .isGranted());
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies mark owner and all ancestors of denied page
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldMarkOwnerAndAllAncestorsOfDeniedPage() {
        List<SolrDocument> docstructDocs = createDocstructTree();
        List<SolrDocument> pageDocs = List.of(createPageDoc("1", SolrConstants.OPEN_ACCESS_VALUE), createPageDoc("3", "restricted"));

        Set<String> result =
                AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, docstructDocs, List.of(), c -> !c.contains("restricted"));
        assertEquals(Set.of("LOG_0000", "LOG_0001", "LOG_0002"), result);
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies not mark anything if all pages granted
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldNotMarkAnythingIfAllPagesGranted() {
        List<SolrDocument> pageDocs = List.of(createPageDoc("1", SolrConstants.OPEN_ACCESS_VALUE), createPageDoc("3", "restricted"));

        assertTrue(AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, createDocstructTree(), List.of(), c -> true).isEmpty());
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies mark top element for denied page without known owner
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldMarkTopElementForDeniedPageWithoutKnownOwner() {
        List<SolrDocument> pageDocs = List.of(createPageDoc(null, "restricted"), createPageDoc("999", "restricted"));

        Set<String> result =
                AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, createDocstructTree(), List.of(), c -> !c.contains("restricted"));
        assertEquals(Set.of("LOG_0000"), result);
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies mark top element of volume for denied page without known owner
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldMarkTopElementOfVolumeForDeniedPageWithoutKnownOwner() {
        // The top element of a volume has an IDDOC_PARENT that refers to its anchor, which is not part of the record
        List<SolrDocument> docstructDocs = List.of(createDocstructDoc("1", "anchor", "LOG_0000"), createDocstructDoc("2", "1", "LOG_0001"));
        List<SolrDocument> pageDocs = List.of(createPageDoc(null, "restricted"), createPageDoc("999", "restricted"));

        Set<String> result =
                AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, docstructDocs, List.of(), c -> !c.contains("restricted"));
        assertEquals(Set.of("LOG_0000"), result);
        assertFalse(AccessConditionUtils.isAllPagesGranted(result, null));
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies mark owner and all ancestors of area on denied page
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldMarkOwnerAndAllAncestorsOfAreaOnDeniedPage() {
        // Page 6 is owned by the top element; LOG_0002 only has an area on page 6, LOG_0003 an area on open page 5
        List<SolrDocument> pageDocs = List.of(createPageDoc("1", 5, SolrConstants.OPEN_ACCESS_VALUE), createPageDoc("1", 6, "restricted"));
        List<SolrDocument> shapeDocs = List.of(createShapeDoc("3", 6), createShapeDoc("4", 5));

        Set<String> result =
                AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, createDocstructTree(), shapeDocs, c -> !c.contains("restricted"));
        assertEquals(Set.of("LOG_0000", "LOG_0001", "LOG_0002"), result);
    }

    /**
     * @see AccessConditionUtils#collectLogIdsWithDeniedPages(List, List, List, java.util.function.Predicate)
     * @verifies not mark owner of area on granted page
     */
    @Test
    void collectLogIdsWithDeniedPages_shouldNotMarkOwnerOfAreaOnGrantedPage() {
        List<SolrDocument> pageDocs = List.of(createPageDoc("1", 5, SolrConstants.OPEN_ACCESS_VALUE), createPageDoc("2", 6, "restricted"));
        List<SolrDocument> shapeDocs = List.of(createShapeDoc("4", 5));

        Set<String> result =
                AccessConditionUtils.collectLogIdsWithDeniedPages(pageDocs, createDocstructTree(), shapeDocs, c -> !c.contains("restricted"));
        assertEquals(Set.of("LOG_0000", "LOG_0001"), result);
    }

    /**
     * @return Structure element docs: LOG_0000 (IDDOC 1) with children LOG_0001 (IDDOC 2) and LOG_0003 (IDDOC 4); LOG_0002 (IDDOC 3) is a
     *         child of LOG_0001
     */
    private static List<SolrDocument> createDocstructTree() {
        return List.of(createDocstructDoc("1", null, "LOG_0000"), createDocstructDoc("2", "1", "LOG_0001"), createDocstructDoc("3", "2", "LOG_0002"),
                createDocstructDoc("4", "1", "LOG_0003"));
    }

    private static SolrDocument createDocstructDoc(String iddoc, String parentIddoc, String logId) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC, iddoc);
        if (parentIddoc != null) {
            doc.setField(SolrConstants.IDDOC_PARENT, parentIddoc);
        }
        doc.setField(SolrConstants.LOGID, logId);
        return doc;
    }

    private static SolrDocument createPageDoc(String ownerIddoc, String accessCondition) {
        return createPageDoc(ownerIddoc, null, accessCondition);
    }

    private static SolrDocument createPageDoc(String ownerIddoc, Integer order, String accessCondition) {
        SolrDocument doc = new SolrDocument();
        if (ownerIddoc != null) {
            doc.setField(SolrConstants.IDDOC_OWNER, ownerIddoc);
        }
        if (order != null) {
            doc.setField(SolrConstants.ORDER, order);
        }
        doc.addField(SolrConstants.ACCESSCONDITION, accessCondition);
        return doc;
    }

    private static SolrDocument createShapeDoc(String ownerIddoc, int order) {
        SolrDocument doc = new SolrDocument();
        doc.setField(SolrConstants.IDDOC_OWNER, ownerIddoc);
        doc.setField(SolrConstants.ORDER, order);
        return doc;
    }
}
