package io.goobi.viewer.managedbeans;

import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.*;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.omnifaces.util.Faces;
import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.model.administration.configeditor.BackupRecord;
import io.goobi.viewer.model.administration.configeditor.FileRecord;
import io.goobi.viewer.model.administration.configeditor.VimSwapFile;

class AdminConfigEditorBeanTest extends AbstractTest {

    private Path tempDir;
    private Path testFile;

    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        tempDir = Files.createTempDirectory("configeditor-test");
        testFile = tempDir.resolve("config.xml");
        Files.writeString(testFile, "<config/>");
    }

    @AfterEach
    void tearDown() throws IOException {
        Path swp = VimSwapFile.getSwapFilePath(testFile);
        Files.deleteIfExists(swp);
        Files.deleteIfExists(testFile);
        Files.deleteIfExists(tempDir);
        AdminConfigEditorBean.clearLocksForSessionId("session-a");
        AdminConfigEditorBean.clearLocksForSessionId("session-b");
    }

    @Test
    void unlockFile_shouldDeleteSwpFile() throws IOException {
        AdminConfigEditorBean.lockFile(testFile, "session-a");

        AdminConfigEditorBean.unlockFile(testFile, "session-a");
        assertFalse(Files.exists(VimSwapFile.getSwapFilePath(testFile)),
                "unlockFile should delete the Web-UI swap file");
    }

    /**
     * @see AdminConfigEditorBean#lockFile(Path, String)
     * @verifies create owner-tagged swap file on lock
     */
    @Test
    void lockFile_shouldCreateOwnerTaggedSwapFileOnLock() {
        assertTrue(AdminConfigEditorBean.lockFile(testFile, "session-a"));
        assertTrue(Files.exists(VimSwapFile.getSwapFilePath(testFile)));
    }

    /**
     * @see AdminConfigEditorBean#renewLock(Path, String)
     * @verifies renew lock held by same session
     */
    @Test
    void renewLock_shouldRenewLockHeldBySameSession() {
        AdminConfigEditorBean.lockFile(testFile, "session-a");
        assertTrue(AdminConfigEditorBean.renewLock(testFile, "session-a"));
    }

    /**
     * @see AdminConfigEditorBean#renewLock(Path, String)
     * @verifies return false for foreign or absent lock
     */
    @Test
    void renewLock_shouldReturnFalseForForeignOrAbsentLock() {
        AdminConfigEditorBean.lockFile(testFile, "session-a");
        assertFalse(AdminConfigEditorBean.renewLock(testFile, "session-b"));
        assertFalse(AdminConfigEditorBean.renewLock(tempDir.resolve("never-locked.xml"), "session-a"));
    }

    /**
     * @see AdminConfigEditorBean#removeExpiredLocks()
     * @verifies not throw when no locks present
     */
    @Test
    void removeExpiredLocks_shouldNotThrowWhenNoLocksPresent() {
        assertDoesNotThrow(AdminConfigEditorBean::removeExpiredLocks);
    }

    /**
     * @see AdminConfigEditorBean#unlockFile(Path, String)
     * @verifies delete only own swap file
     */
    @Test
    void unlockFile_shouldDeleteOnlyOwnSwapFile() {
        AdminConfigEditorBean.lockFile(testFile, "session-a");
        AdminConfigEditorBean.unlockFile(testFile, "session-b"); // not the owner
        assertTrue(Files.exists(VimSwapFile.getSwapFilePath(testFile)));
        AdminConfigEditorBean.unlockFile(testFile, "session-a"); // owner
        assertFalse(Files.exists(VimSwapFile.getSwapFilePath(testFile)));
    }

    @Test
    void unlockFile_shouldNotDeleteVimSwpFile() throws IOException {
        Path swp = VimSwapFile.getSwapFilePath(testFile);
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4096).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buf.put(0, (byte) 'b').put(1, (byte) '0');
        buf.putInt(24, 42); // pid != 0
        Files.write(swp, buf.array());

        AdminConfigEditorBean.unlockFile(testFile, "session-a");
        assertTrue(Files.exists(swp), "vim-owned .swp must not be deleted by unlockFile");
        Files.delete(swp);
    }

    @Test
    void clearLocksForSessionId_shouldNotThrow() {
        assertDoesNotThrow(() -> AdminConfigEditorBean.clearLocksForSessionId("session-a"));
    }

    /**
     * @see AdminConfigEditorBean#isFileLocked(Path, String)
     * @verifies return true if file locked by other session id
     */
    @Test
    void isFileLocked_shouldReturnTrueIfFileLockedByOtherSessionId() {
        AdminConfigEditorBean.lockFile(testFile, "session-a");
        assertTrue(AdminConfigEditorBean.isFileLocked(testFile, "session-b"));
    }

    /**
     * @see AdminConfigEditorBean#isFileLocked(Path, String)
     * @verifies return false if file locked by own session id
     */
    @Test
    void isFileLocked_shouldReturnFalseIfFileLockedByOwnSessionId() {
        AdminConfigEditorBean.lockFile(testFile, "session-a");
        assertFalse(AdminConfigEditorBean.isFileLocked(testFile, "session-a"));
    }

    /**
     * @see AdminConfigEditorBean#isFileLocked(Path, String)
     * @verifies return false if file not locked
     */
    @Test
    void isFileLocked_shouldReturnFalseIfFileNotLocked() {
        assertFalse(AdminConfigEditorBean.isFileLocked(testFile, "session-a"));
    }

    /**
     * @see AdminConfigEditorBean#setCurrentFileName(String)
     * @verifies not change selection on postback
     */
    @Test
    void setCurrentFileName_shouldNotChangeSelectionOnPostback() throws Exception {
        FacesContext facesContext = ContextMocker.mockFacesContext();
        try {
            Mockito.when(facesContext.isPostback()).thenReturn(true);
            AdminConfigEditorBean bean = new AdminConfigEditorBean();
            // Without the postback guard this would attempt a selection and throw FileNotFoundException
            // (no such record in the file listing); with the guard the call is a no-op.
            bean.setCurrentFileName("no-such-file.xml");
            assertEquals("-", bean.getCurrentFileName());
        } finally {
            facesContext.release();
        }
    }

    /**
     * @see AdminConfigEditorBean#isFileLocked(Path, String)
     * @verifies return true if file locked by external vim
     */
    @Test
    void isFileLocked_shouldReturnTrueIfFileLockedByExternalVim() throws IOException {
        // Write a vim-style swap file owning a live pid (the current JVM process), which check() reports as LOCKED_BY_VIM
        Path swp = VimSwapFile.getSwapFilePath(testFile);
        byte[] block = new byte[4096];
        block[0] = 'b';
        block[1] = '0';
        int livePid = (int) ProcessHandle.current().pid();
        ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).putInt(24, livePid);
        Files.write(swp, block);

        assertTrue(AdminConfigEditorBean.isFileLocked(testFile, "session-a"));
    }

    private static final String CURRENT_CONFIG = "<config><viewer/><developer enabled=\"false\"><scripts>"
            + "<createDeveloperPackage>original.sh</createDeveloperPackage></scripts></developer>"
            + "<configEditor enabled=\"true\" backupFiles=\"5\"><directory>/opt/config/</directory></configEditor></config>";

    /**
     * @see AdminConfigEditorBean#restoreProtectedElements(String, String)
     * @verifies keep developer element from current content
     */
    @Test
    void restoreProtectedElements_shouldKeepDeveloperElementFromCurrentContent() throws Exception {
        String newContent = "<config><viewer/><developer enabled=\"true\"><scripts>"
                + "<createDeveloperPackage>evil.sh</createDeveloperPackage></scripts></developer></config>";
        String result = AdminConfigEditorBean.restoreProtectedElements(newContent, CURRENT_CONFIG);
        assertTrue(result.contains("original.sh"));
        assertFalse(result.contains("evil.sh"));
        assertTrue(result.contains("<developer enabled=\"false\">"));
    }

    /**
     * @see AdminConfigEditorBean#restoreProtectedElements(String, String)
     * @verifies remove developer element added in new content
     */
    @Test
    void restoreProtectedElements_shouldRemoveDeveloperElementAddedInNewContent() throws Exception {
        String newContent = "<config><viewer/><developer><scripts><createDeveloperPackage>evil.sh</createDeveloperPackage></scripts></developer>"
                + "<developer><scripts><pullTheme>evil2.sh</pullTheme></scripts></developer></config>";
        String result = AdminConfigEditorBean.restoreProtectedElements(newContent, "<config><viewer/></config>");
        assertFalse(result.contains("developer"));
        assertTrue(result.contains("<viewer"));
    }

    /**
     * @see AdminConfigEditorBean#restoreProtectedElements(String, String)
     * @verifies remove developer element in foreign default namespace
     */
    @Test
    void restoreProtectedElements_shouldRemoveDeveloperElementInForeignDefaultNamespace() throws Exception {
        String newContent = "<config><developer xmlns=\"urn:x\"><scripts><createDeveloperPackage>evil.sh</createDeveloperPackage>"
                + "</scripts></developer></config>";
        String result = AdminConfigEditorBean.restoreProtectedElements(newContent, CURRENT_CONFIG);
        assertFalse(result.contains("evil.sh"));
        assertFalse(result.contains("urn:x"));
        assertTrue(result.contains("original.sh"));
    }

    /**
     * @see AdminConfigEditorBean#restoreProtectedElements(String, String)
     * @verifies keep config editor element from current content
     */
    @Test
    void restoreProtectedElements_shouldKeepConfigEditorElementFromCurrentContent() throws Exception {
        String newContent = "<config><configEditor enabled=\"true\" backupFiles=\"5\"><directory>/</directory></configEditor></config>";
        String result = AdminConfigEditorBean.restoreProtectedElements(newContent, CURRENT_CONFIG);
        assertTrue(result.contains("<directory>/opt/config/</directory>"));
        assertFalse(result.contains("<directory>/</directory>"));
    }

    /**
     * @see AdminConfigEditorBean#restoreProtectedElements(String, String)
     * @verifies drop protected elements if current content is not well-formed
     */
    @Test
    void restoreProtectedElements_shouldDropProtectedElementsIfCurrentContentIsNotWellformed() throws Exception {
        String newContent = "<config><viewer/><developer><scripts><createDeveloperPackage>evil.sh</createDeveloperPackage></scripts></developer>"
                + "<configEditor><directory>/</directory></configEditor></config>";
        String result = AdminConfigEditorBean.restoreProtectedElements(newContent, "<config><broken></config>");
        assertFalse(result.contains("developer"));
        assertFalse(result.contains("configEditor"));
        assertTrue(result.contains("<viewer"));
    }

    /**
     * @see AdminConfigEditorBean#isDownloadAllowed()
     * @verifies return false if config editor disabled
     */
    @Test
    void isDownloadAllowed_shouldReturnFalseIfConfigEditorDisabled() {
        injectConfigEditorEnabled(false);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            assertFalse(AdminConfigEditorBean.isDownloadAllowed());
        }
    }

    /**
     * @see AdminConfigEditorBean#isDownloadAllowed()
     * @verifies return false if user is not admin
     */
    @Test
    void isDownloadAllowed_shouldReturnFalseIfUserIsNotAdmin() {
        injectConfigEditorEnabled(true);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            assertFalse(AdminConfigEditorBean.isDownloadAllowed());
        }
        try (MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class)) {
            beanUtils.when(BeanUtils::getUserBean).thenReturn(null);
            assertFalse(AdminConfigEditorBean.isDownloadAllowed());
        }
    }

    /**
     * @see AdminConfigEditorBean#isDownloadAllowed()
     * @verifies return true if config editor enabled and user is admin
     */
    @Test
    void isDownloadAllowed_shouldReturnTrueIfConfigEditorEnabledAndUserIsAdmin() {
        injectConfigEditorEnabled(true);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(true)) {
            assertTrue(AdminConfigEditorBean.isDownloadAllowed());
        }
    }

    /**
     * @see AdminConfigEditorBean#download(Path)
     * @verifies not send file if download not allowed
     */
    @Test
    void download_shouldNotSendFileIfDownloadNotAllowed() throws IOException {
        injectConfigEditorEnabled(true);
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false); MockedStatic<Faces> faces = Mockito.mockStatic(Faces.class)) {
            new AdminConfigEditorBean().download(testFile);
            faces.verifyNoInteractions();
        }
    }

    /**
     * @see AdminConfigEditorBean#downloadFile(BackupRecord)
     * @verifies not send file if download not allowed
     */
    @Test
    void downloadFile_shouldNotSendFileIfDownloadNotAllowed() throws IOException, IllegalAccessException {
        injectConfigEditorEnabled(true);
        AdminConfigEditorBean bean = new AdminConfigEditorBean();
        // A selected file with a backup, so that only the permission check keeps the method from writing the response
        FieldUtils.writeField(bean, "currentFileRecord", new FileRecord(testFile, 0), true);
        FieldUtils.writeField(bean, "backupFiles", new File[] { testFile.toFile() }, true);
        FacesContext facesContext = ContextMocker.mockFacesContext();
        try (MockedStatic<BeanUtils> beanUtils = mockUserBean(false)) {
            assertEquals("", bean.downloadFile(new BackupRecord("backup", 0)));
            Mockito.verifyNoInteractions(facesContext);
        } finally {
            facesContext.release();
        }
    }

    private static void injectConfigEditorEnabled(boolean enabled) {
        Configuration config = Mockito.spy(DataManager.getInstance().getConfiguration());
        Mockito.doReturn(enabled).when(config).isConfigEditorEnabled();
        DataManager.getInstance().injectConfiguration(config);
    }

    private static MockedStatic<BeanUtils> mockUserBean(boolean admin) {
        UserBean userBean = Mockito.mock(UserBean.class);
        Mockito.when(userBean.isAdmin()).thenReturn(admin);
        MockedStatic<BeanUtils> beanUtils = Mockito.mockStatic(BeanUtils.class);
        beanUtils.when(BeanUtils::getUserBean).thenReturn(userBean);
        return beanUtils;
    }
}
