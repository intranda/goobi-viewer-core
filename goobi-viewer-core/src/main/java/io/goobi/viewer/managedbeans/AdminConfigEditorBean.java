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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.net.URLDecoder;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.SessionScoped;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.DataModel;
import jakarta.faces.model.ListDataModel;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.omnifaces.util.Faces;
import org.xml.sax.SAXException;

import de.unigoettingen.sub.commons.contentlib.servlet.controller.GetAction;
import io.goobi.viewer.controller.Configuration;
import io.goobi.viewer.controller.DataManager;
import io.goobi.viewer.controller.DateTools;
import io.goobi.viewer.controller.FileTools;
import io.goobi.viewer.controller.NetTools;
import io.goobi.viewer.controller.XmlTools;
import io.goobi.viewer.managedbeans.utils.BeanUtils;
import io.goobi.viewer.messages.Messages;
import io.goobi.viewer.model.administration.configeditor.BackupRecord;
import io.goobi.viewer.model.administration.configeditor.FileLocks;
import io.goobi.viewer.model.administration.configeditor.FileRecord;
import io.goobi.viewer.model.administration.configeditor.FilesListing;
import io.goobi.viewer.model.administration.configeditor.VimSwapFile;
import io.goobi.viewer.model.files.upload.FileUploader;
import io.goobi.viewer.model.xml.XMLError;

/**
 * JSF backing bean for the admin configuration editor, allowing administrators to view and modify the viewer config file.
 *
 * <p>
 * <b>Symlink note:</b> the configuration directory ({@code /opt/digiverso/viewer/config/}) legitimately contains symbolic
 * links to files that live outside the viewer's own filesystem tree:
 * </p>
 * <ul>
 *   <li>{@code config_indexer.xml} &rarr; {@code /opt/digiverso/indexer/config_indexer.xml}</li>
 *   <li>{@code robots.txt} &rarr; {@code /var/www/robots.txt}</li>
 * </ul>
 * <p>
 * These symlinks are intentional and must keep working. Any future migration of this bean's {@link java.nio.file.Files}
 * calls to symlink-rejecting helpers (see {@code FileTools.copyRejectingSymlinks} / {@code openRejectingSymlinks} /
 * {@code moveRejectingSymlinks} / {@code newBufferedWriterRejectingSymlinks}) must therefore introduce a path-allowlist
 * for these two files (or the entire config directory) — applying strict-reject here unconditionally would break the
 * config editor's read/write of the indexer config and the robots file.
 * </p>
 */
@Named
@SessionScoped
public class AdminConfigEditorBean implements Serializable {

    private static final long serialVersionUID = -4120457702630667052L;

    private static final Logger logger = LogManager.getLogger(AdminConfigEditorBean.class);

    /** Root-level elements of config_viewer.xml that the editor must not change. */
    private static final Set<String> PROTECTED_CONFIG_VIEWER_ELEMENTS = Set.of("configEditor", "developer");

    /** Manual edit locks for files. */
    private static FileLocks fileLocks = new FileLocks();

    /** Object that handles the reading of listed files. */
    private final FilesListing filesListing = new FilesListing();

    // Fields for FileEdition
    private int fileInEditionNumber = -1;
    private transient FileRecord currentFileRecord;
    private String fileContent;
    private String unmodifiledFileContent = ""; // Used to check if the content of the textarea is modified

    // ReadOnly or editable
    private boolean editable = false;

    // Fields for Backups
    private List<BackupRecord> backupRecords = new ArrayList<>();
    private transient DataModel<BackupRecord> backupRecordsModel;
    private File[] backupFiles;
    private String[] backupNames;
    private String backupsPath; // to maintain the backup files

    // Fields for File-IO
    //    private transient FileOutputStream fileOutputStream = null;
    private transient FileLock inputLock = null;
    //    private transient FileLock outputLock = null;

    // Used to render the CodeMirror editor properly, values can be "properties" or "xml"
    private String fullCurrentConfigFileType; // "." + currentConfigFileType

    private boolean nightMode = false;

    private FileUploader fileUploader = new FileUploader();

    /**
     * Creates a new AdminConfigEditorBean instance.
     */
    public AdminConfigEditorBean() {
        //
    }

    /**
     * init.
     */
    @PostConstruct
    public void init() {
        if (!DataManager.getInstance().getConfiguration().isConfigEditorEnabled()) {
            // Give a message that the config-editor is not activated.
            logger.warn("The ConfigEditor is not activated!");
            return;
        }

        // Create the folder "backups" if necessary.
        backupsPath = FileTools.adaptPathForWindows(DataManager.getInstance().getConfiguration().getConfigLocalPath() + "backups/");
        File backups = new File(backupsPath);
        if (!backups.exists()) {
            backups.mkdir();
        }

        // Initialize Backup List 
        backupFiles = null;
        backupNames = null;
        backupRecords = new ArrayList<>();
        backupRecordsModel = new ListDataModel<>(backupRecords);
    }

    /**
     * isRenderBackend.
     *
     * @return true if the admin backend is rendered for the current user, false otherwise
     */
    public boolean isRenderBackend() {
        return DataManager.getInstance().getConfiguration().isConfigEditorEnabled();
    }

    /**
     * refresh.
     */
    public void refresh() {
        filesListing.refresh();
    }

    public void selectBackup(int backupNumber) throws IOException {
        if (backupNumber > -1 && backupNumber < backupFiles.length) {
            Path path = backupFiles[backupNumber].toPath();
            fileContent = Files.readString(path);
        }
    }

    public void upload(Path file) {
        if (this.fileUploader.isReadoForUpload()) {
            this.fileUploader.upload();
            if (this.fileUploader.isUploaded()) {
                try {
                    byte[] contents = this.fileUploader.getFileContents();
                    if (Configuration.CONFIG_FILE_NAME.equals(file.getFileName().toString())) {
                        contents = restoreProtectedElements(new String(contents, StandardCharsets.UTF_8), readFileIfExists(file))
                                .getBytes(StandardCharsets.UTF_8);
                    }
                    Files.write(file, contents, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                    FileRecord uploadedRecord = getRecord(file.getFileName().toString());
                    if (uploadedRecord != null) {
                        this.createBackup(uploadedRecord);
                        if (uploadedRecord.equals(currentFileRecord)) {
                            this.selectFileAndShowBackups(uploadedRecord.isWritable());
                        }

                    }
                } catch (IOException e) {
                    logger.error("Error uploading file {}: {}", file, e);
                    Messages.error("Error uploading file");
                } catch (JDOMException e) {
                    logger.error("Rejected upload of {}, XML not well-formed: {}", file, e.getMessage());
                    Messages.error("admin__config_editor__error_save_xml_invalid");
                } finally {
                    this.fileUploader = new FileUploader();
                }
            }
        }
    }

    /**
     * Sends a configuration file of the editor's file list to the client, if the current user may download it.
     *
     * @param file file of the file list
     * @throws IOException if the file cannot be sent
     * @should not send file if download not allowed
     */
    public void download(Path file) throws IOException {
        if (!isDownloadAllowed()) {
            logger.warn("Config editor download refused: config editor disabled or user is not an administrator");
            return;
        }
        Faces.sendFile(file, file.getFileName().toString(), true);
    }

    /**
     * Checks whether the current user may download files of the config editor: the editor must be enabled and the user an administrator.
     *
     * @return true if downloads are allowed
     * @should return false if config editor disabled
     * @should return false if user is not admin
     * @should return true if config editor enabled and user is admin
     */
    static boolean isDownloadAllowed() {
        if (!DataManager.getInstance().getConfiguration().isConfigEditorEnabled()) {
            return false;
        }
        UserBean userBean = BeanUtils.getUserBean();
        return userBean != null && userBean.isAdmin();
    }

    /**
     * getFileRecordsModel.
     *
     * @return the data model wrapping the current list of config file records
     */
    public DataModel<FileRecord> getFileRecordsModel() {
        return filesListing.getFileRecordsModel();
    }

    /**
     * Getter for the field <code>fileInEditionNumber</code>.
     *
     * @return a int
     */
    public int getFileInEditionNumber() {
        return fileInEditionNumber;
    }

    /**
     * Setter for the field <code>fileInEditionNumber</code>.
     *
     * @param fileInEditionNumber zero-based index of the file in the file list
     */
    public void setFileInEditionNumber(int fileInEditionNumber) {
        this.fileInEditionNumber = fileInEditionNumber;
    }

    /**
     * Getter for the field <code>currentFileRecord</code>.
     *
     * @return the {@link io.goobi.viewer.model.administration.configeditor.FileRecord} currently open in the config editor, or null if none selected
     */
    public FileRecord getCurrentFileRecord() {
        return currentFileRecord;
    }

    /**
     * Getter for the field <code>fileContent</code>.
     *
     * @return the text content of the currently open configuration file
     */
    public String getFileContent() {
        return fileContent;
    }

    /**
     * Setter for the field <code>fileContent</code>.
     *
     * @param fileContent text content of the currently open config file
     */
    public void setFileContent(String fileContent) {
        this.fileContent = fileContent;
    }

    /**
     * Getter for the field <code>backupRecords</code>.
     *
     * @return a list of backup file records for configuration files
     */
    public List<BackupRecord> getBackupRecords() {
        return backupRecords;
    }

    /**
     * Getter for the field <code>backupRecordsModel</code>.
     *
     * @return the data model wrapping the list of backup file records
     */
    public DataModel<BackupRecord> getBackupRecordsModel() {
        return backupRecordsModel;
    }

    /**
     * isEditable.
     *
     * @return true if the currently open config file is in write mode, false if it is read-only
     */
    public boolean isEditable() {
        return editable;
    }

    /**
     * Setter for the field <code>editable</code>.
     *
     * @param editable true to open the file in write mode; false for read-only
     */
    public void setEditable(boolean editable) {
        this.editable = editable;
    }

    /**
     * isBackupsAvailable.
     *
     * @return true if at least one backup record exists for the current config file, false otherwise
     */
    public boolean isBackupsAvailable() {
        return !backupRecords.isEmpty();
    }

    /**
     * getCurrentConfigFileType.
     *
     * @return the file type of the currently open config file, or an empty string if none is selected
     */
    public String getCurrentConfigFileType() {
        if (currentFileRecord != null) {
            return currentFileRecord.getFileType();
        }

        return "";
    }

    /**
     * Determines whether the given fileRecord is locked, either by a different user session holding the
     * in-memory edit lock or by an external vim process holding a swap-file lock on the file.
     *
     * @param fileRecord file record whose lock status is to be checked
     * @return true if locked by another session or by an external vim process; false otherwise
     */
    public boolean isFileLocked(FileRecord fileRecord) {
        if (fileRecord == null) {
            return false;
        }

        // Delegate to the session-id-parameterized variant so the lock logic stays unit-testable without a FacesContext.
        // getSession() returns null outside an HTTP request; without our session id we cannot detect a foreign lock (java:S2259)
        HttpSession session = BeanUtils.getSession();
        if (session == null) {
            return false;
        }
        return isFileLocked(fileRecord.getFile(), session.getId());
    }

    /**
     * Determines whether the given file is locked, either by another HTTP session (in-memory edit lock) or by an
     * external vim process holding a swap-file lock. Both cases are surfaced with the identical lock icon in the
     * sidebar; no visual distinction is made. This variant takes the session id as a parameter so the lock logic
     * can be unit-tested without a FacesContext.
     *
     * @param file file whose lock status is to be checked
     * @param sessionId current HTTP session id to compare against the in-memory lock holder
     * @return true if locked by another session or by an external vim process; false otherwise
     * @should return true if file locked by other session id
     * @should return true if file locked by external vim
     * @should return false if file locked by own session id
     * @should return false if file not locked
     */
    static boolean isFileLocked(Path file, String sessionId) {
        if (file == null) {
            return false;
        }

        // Web-UI edit lock held by a different session
        if (fileLocks.isFileLockedByOthers(file, sessionId)) {
            return true;
        }

        // External vim process holding a swap-file lock; stale or web-UI-owned swap files do not count as locked
        return VimSwapFile.check(file) == VimSwapFile.Status.LOCKED_BY_VIM;
    }

    /**
     * isNightMode.
     *
     * @return true if the editor is in night mode, false otherwise
     */
    public boolean isNightMode() {
        return nightMode;
    }

    /**
     * changeNightMode.
     */
    public void changeNightMode() {
        nightMode = !nightMode;
    }

    /**
     * openFile.
     *
     * @throws java.io.IOException if an I/O error occurs
     */
    public synchronized void openFile() throws IOException {
        if (fileInEditionNumber < 0) {
            return;
        }

        currentFileRecord = filesListing.getFileRecords().get(fileInEditionNumber);

        Path filePath = currentFileRecord.getFile();

        try (FileInputStream fis = new FileInputStream(filePath.toFile())) {
            FileChannel inputChannel = fis.getChannel();

            // get an exclusive lock if the file is editable, otherwise a shared lock
            if (editable) {
                String sessionId = BeanUtils.getSession().getId();
                // vim-Lock-Check
                VimSwapFile.Status vimStatus = VimSwapFile.check(filePath);
                if (vimStatus == VimSwapFile.Status.LOCKED_BY_VIM) {
                    Messages.error("admin__config_editor__file_locked_by_vim");
                    return;
                }
                if (vimStatus == VimSwapFile.Status.STALE_VIM) {
                    logger.warn("Stale vim swap file found for {}, ignoring", filePath);
                }
                // File already locked by someone else
                if (fileLocks.isFileLockedByOthers(filePath, sessionId)) {
                    Messages.error("admin__config_editor__file_locked_msg");
                    return;
                }
                // bean lockFile also creates the owner-tagged swap file
                lockFile(filePath, sessionId);
                logger.trace("{} locked for session ID {}", filePath.toAbsolutePath(), sessionId);
                fileContent = Files.readString(filePath);
            } else { // READ_ONLY
                inputLock = inputChannel.tryLock(0, Long.MAX_VALUE, true);
                if (inputLock == null) {
                    throw new OverlappingFileLockException();
                }
                fileContent = Files.readString(filePath);
            }
            unmodifiledFileContent = fileContent;
        } catch (OverlappingFileLockException oe) {
            logger.trace("The region specified is already locked by another process.", oe);

        } catch (IOException e) {
            logger.trace("IOException caught in the method openFile()", e);
        } finally {
            if (inputLock != null && inputLock.isValid()) {
                inputLock.release();
            }
        }
    }

    /**
     * closeCurrentFileAction.
     *
     * @return Navigation outcome
     */
    public String closeCurrentFileAction() {
        if (currentFileRecord == null) {
            return "";
        }

        // Explicitly release the lock on close: an intentional action, so there is no false-release risk and the
        // file becomes available to others immediately. unlockFile is owner-checked, so this only releases our lock.
        // getSession() returns null outside an HTTP request; without our session id there is no lock of ours to release (java:S2259)
        HttpSession session = BeanUtils.getSession();
        if (session != null) {
            unlockFile(currentFileRecord.getFile(), session.getId());
        }

        fileInEditionNumber = -1;
        currentFileRecord = null;

        refresh();

        return "pretty:adminConfigEditor";
    }

    /**
     * Locks the given file for the given session id and creates its owner-tagged vim swap file.
     *
     * @param file path of the config file to lock
     * @param sessionId HTTP session ID acquiring the lock
     * @return true if the lock was acquired; false if held by another session
     * @should create owner-tagged swap file on lock
     */
    public static boolean lockFile(Path file, String sessionId) {
        // Couple the vim swap file to the lease so re-acquire (reconnect) recreates it and the SwapFileWatcher pushes
        if (file != null && fileLocks.lockFile(file, sessionId)) {
            try {
                VimSwapFile.create(file, null, sessionId);
            } catch (IOException e) {
                logger.warn("Could not create swap file for {}: {}", file, e.getMessage());
            }
            return true;
        }
        return false;
    }

    /**
     * Unlocks the given file for the given session id and deletes its owner-tagged swap file.
     *
     * @param file path of the config file to unlock
     * @param sessionId HTTP session ID that holds the lock to release
     * @should delete only own swap file
     */
    public static void unlockFile(Path file, String sessionId) {
        logger.trace("Unlocking file {} for session {}", file, sessionId);
        if (file != null && fileLocks.unlockFile(file, sessionId)) {
            VimSwapFile.delete(file, sessionId);
        }
    }

    /**
     * Renews the lease for the given file and session id (heartbeat) in the static (global) fileLocks object.
     *
     * @param file path of the config file whose lease should be renewed
     * @param sessionId HTTP session ID that must hold the lease
     * @return true if the lease was renewed; false otherwise
     * @should renew lock held by same session
     * @should return false for foreign or absent lock
     */
    public static boolean renewLock(Path file, String sessionId) {
        return file != null && fileLocks.renewLock(file, sessionId);
    }

    /**
     * Removes all expired leases and deletes each one's owner-tagged vim swap file. Deleting the swap file lets the
     * existing {@link io.goobi.viewer.model.administration.configeditor.SwapFileWatcher} push a lock-status refresh
     * to clients. Invoked periodically by
     * {@link io.goobi.viewer.model.administration.configeditor.FileLockReaper}.
     *
     * @should not throw when no locks present
     */
    public static void removeExpiredLocks() {
        for (Map.Entry<Path, String> e : fileLocks.removeExpiredLocks().entrySet()) {
            // Re-check under the lock: if the same session re-acquired the lease between the reap and now, its swap
            // file is fresh and must not be deleted. Owner-tagged delete additionally protects against other sessions.
            if (!fileLocks.isLocked(e.getKey())) {
                VimSwapFile.delete(e.getKey(), e.getValue());
            }
        }
    }

    /**
     * Selects the given file record for editing and navigates to its edit view. The record is passed explicitly
     * (instead of resolving it via the DataModel's row index) so the correct, clicked file is selected even inside
     * the {@code ui:repeat}; this is a POST command (not a prefetchable GET link), avoiding speculative requests
     * that would mutate the shared session selection.
     *
     * @param record the file record that was clicked
     * @return the navigation outcome redirecting to the config editor file view
     */
    public String editFile(FileRecord record) {
        selectFileAndShowBackups(record);
        return "pretty:adminConfigEditorFilename";
    }

    /**
     * Saves the currently open file.
     *
     * @return Navigation outcome
     */
    public synchronized String saveCurrentFileAction() {
        logger.trace("saveCurrentFileAction");
        if (currentFileRecord == null) {
            logger.error("No record selected");
            return "";
        }

        // No need to duplicate if no modification is done.
        //        if (temp.equals(fileContent)) {
        //            return "";
        //        }
        //        if (fileOutputStream == null) {
        //            logger.error("No FileOutputStream");
        //            return "";
        //        }

        // Save the latest modification to the original path.
        Path originalPath = currentFileRecord.getFile();

        // Abort if file locked by someone else
        if (fileLocks.isFileLockedByOthers(originalPath, BeanUtils.getSession().getId())) {
            Messages.error("admin__config_editor__file_locked_msg");
            return "";
        }

        try {
            // Check XML validity
            if ("xml".equals(currentFileRecord.getFileType()) || "xsl".equals(currentFileRecord.getFileType())) {
                List<XMLError> errors = XmlTools.checkXMLWellformed(fileContent);
                if (!errors.isEmpty()) {
                    boolean abort = false;
                    for (XMLError error : errors) {
                        Messages.error(String.format("%s: Line %d column %d: %s", error.getSeverity(), error.getLine(), error.getColumn(),
                                error.getMessage()));
                        if (error.getSeverity().equals("ERROR") || error.getSeverity().equals("FATAL")) {
                            abort = true;
                        }
                    }
                    if (abort) {
                        Messages.error("admin__config_editor__error_save_xml_invalid");
                        return "";
                    }
                }
            }

            if (isConfigViewer()) {
                logger.debug("Saving {}, changes to protected settings will be reverted...", Configuration.CONFIG_FILE_NAME);
                fileContent = restoreProtectedElements(fileContent, readFileIfExists(originalPath));
            }

            if (unmodifiledFileContent.equals(fileContent)) {
                return "";
            }

            Files.writeString(originalPath, fileContent, StandardCharsets.UTF_8);
            // In Windows, the exact same stream/channel that holds the outputLock must be used to write to avoid IOException
            //            IOUtils.write(fileContent, fileOutputStream, StandardCharsets.UTF_8);

            // Use the filename without extension to create a folder for its backup_copies.
            String newBackupFolderPath = backupsPath + currentFileRecord.getFileName().replaceFirst("[.][^.]+$", "");
            File newBackupFolder = new File(newBackupFolderPath);
            if (!newBackupFolder.exists()) {
                newBackupFolder.mkdir();
            }
            createBackup(newBackupFolderPath, currentFileRecord.getFileName(), unmodifiledFileContent);
            refreshBackups(newBackupFolder);
        } catch (IOException | JDOMException | ParserConfigurationException | SAXException e) {
            logger.error(e.getMessage(), e);
        }

        unmodifiledFileContent = fileContent;

        Messages.info("updatedSuccessfully");
        return "";
    }

    public void createBackup(FileRecord rec) throws IOException {
        String newBackupFolderPath = backupsPath + rec.getFileName().replaceFirst("[.][^.]+$", "");
        File newBackupFolder = new File(newBackupFolderPath);
        if (!newBackupFolder.exists()) {
            newBackupFolder.mkdir();
        }
        createBackup(newBackupFolderPath, rec.getFileName(), Files.readString(rec.getFile()));
        refreshBackups(newBackupFolder);
    }

    /**
     * Creates a timestamped backup of the given file name and content.
     *
     * @param backupFolderPath Backup folder path
     * @param fileName File name
     * @param content File content
     * @throws java.io.IOException if an I/O error occurs
     */
    public static void createBackup(String backupFolderPath, String fileName, String content) throws IOException {
        if (backupFolderPath == null) {
            throw new IllegalAccessError("backupFolderPath may not be null");
        }
        if (fileName == null) {
            throw new IllegalAccessError("fileName may not be null");
        }
        if (content == null) {
            throw new IllegalAccessError("content may not be null");
        }

        // Use a time stamp to distinguish the backups.
        String timeStamp = DateTools.format(DateTools.now(), DateTools.FORMATTERFILENAME, false);
        Path newBackupPath = Path.of(backupFolderPath, fileName + "." + timeStamp);
        // save the original content to backup files
        Files.writeString(newBackupPath, content, StandardCharsets.UTF_8);
    }

    /**
     * refreshBackups.
     *
     * @param backupFolder directory containing timestamped backup files to list
     */
    public void refreshBackups(File backupFolder) {
        backupRecords.clear();
        if (backupFolder == null || !Files.isDirectory(backupFolder.toPath())) {
            backupFiles = null;
            backupNames = null;
            return;
        }

        // refresh the backup metadata
        backupFiles = listFiles(backupFolder);
        int length = backupFiles.length;
        if (length > 0) {
            // Sort by date (descending)
            if (length > 1) {
                sortFilesByDateModified(backupFiles);
            }

            // Trim old backup files, if so configured
            if (DataManager.getInstance().getConfiguration().getConfigEditorBackupFiles() > 0) {
                while (length > DataManager.getInstance().getConfiguration().getConfigEditorBackupFiles()) {
                    try {
                        Files.delete(backupFiles[--length].toPath());
                        logger.trace("Rotated away backup: {}", backupFiles[length].toPath().getFileName());
                    } catch (IOException e) {
                        logger.error(e.getMessage(), e);
                    }
                }
                backupFiles = listFiles(backupFolder);
                if (backupFiles.length > 1) {
                    sortFilesByDateModified(backupFiles);
                }
            }

            backupNames = new String[backupFiles.length];
            for (int i = 0; i < length; ++i) {
                backupNames[i] = backupFiles[i].getName().replaceFirst(".+?(?=([0-9]+))", "").replaceFirst(fullCurrentConfigFileType, "");
                backupRecords.add(new BackupRecord(backupNames[i], i));
                logger.trace("Backup file: {}", backupFiles[i].getName());
            }
        } else {
            backupFiles = null;
            backupNames = null;
        }

        backupRecordsModel = new ListDataModel<>(backupRecords);
    }

    /**
     * Returns the files in the given folder.
     *
     * @param folder directory to list
     * @return the files in the folder; an empty array if the folder cannot be read
     */
    private static File[] listFiles(File folder) {
        File[] files = folder.listFiles();
        return files != null ? files : new File[0];
    }

    /**
     * 
     * @param backupFiles array of backup files to sort by last modification date
     */
    static void sortFilesByDateModified(File[] backupFiles) {
        if (backupFiles == null || backupFiles.length == 0) {
            return;
        }

        Arrays.sort(backupFiles, (a, b) -> {
            try {
                return Files.getLastModifiedTime(b.toPath()).compareTo(Files.getLastModifiedTime(a.toPath()));
            } catch (IOException e) {
                logger.error(e.getMessage(), e);
                return 0;
            }
        }); // last modified comes on top
    }

    /**
     * isConfigViewer.
     *
     * @return true if currently editing config_viewer.xml; false otherwise
     */
    public boolean isConfigViewer() {
        return currentFileRecord != null && currentFileRecord.getFileName().equals(Configuration.CONFIG_FILE_NAME);
    }

    /**
     * Replaces the protected root-level elements of the given new config_viewer.xml content with those of the current content.
     *
     * <p>Protected are {@code <configEditor>} (what the editor may access) and {@code <developer>} (shell commands run by the developer
     * page and the theme pull); neither may be changed through the web UI. Elements are matched by local name in any namespace, as the
     * configuration reader resolves keys by tag name. If the current content cannot be parsed, the protected elements are dropped, so
     * the defaults of the bundled configuration apply.
     *
     * @param newContent XML content about to be written
     * @param currentContent XML content currently on disk; may be null or empty
     * @return newContent with the protected elements taken from currentContent
     * @throws JDOMException if newContent is not well-formed
     * @throws IOException if an I/O error occurs
     * @should keep developer element from current content
     * @should remove developer element added in new content
     * @should remove developer element in foreign default namespace
     * @should keep config editor element from current content
     * @should drop protected elements if current content is not well-formed
     */
    static String restoreProtectedElements(String newContent, String currentContent) throws JDOMException, IOException {
        Document newDoc = XmlTools.getDocumentFromString(newContent, StandardCharsets.UTF_8.name());
        Element newRoot = newDoc.getRootElement();

        List<Element> originals = new ArrayList<>();
        if (StringUtils.isNotBlank(currentContent)) {
            try {
                for (Element ele : XmlTools.getDocumentFromString(currentContent, StandardCharsets.UTF_8.name()).getRootElement().getChildren()) {
                    if (PROTECTED_CONFIG_VIEWER_ELEMENTS.contains(ele.getName())) {
                        originals.add(ele.clone());
                    }
                }
            } catch (JDOMException e) {
                logger.warn("Current {} is not well-formed, protected settings fall back to the defaults: {}", Configuration.CONFIG_FILE_NAME,
                        e.getMessage());
            }
        }

        int insertAt = -1;
        for (Element ele : new ArrayList<>(newRoot.getChildren())) {
            if (PROTECTED_CONFIG_VIEWER_ELEMENTS.contains(ele.getName())) {
                if (insertAt < 0) {
                    insertAt = newRoot.indexOf(ele);
                }
                newRoot.removeContent(ele);
            }
        }
        if (insertAt < 0) {
            newRoot.addContent(originals);
        } else {
            newRoot.addContent(insertAt, originals);
        }

        return XmlTools.getXMLOutputter().outputString(newDoc);
    }

    private static String readFileIfExists(Path file) throws IOException {
        return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    }

    /**
     * selectFileAndShowBackups.
     *
     * @param writable true to open the file for editing; false for read-only view
     */
    public void selectFileAndShowBackups(boolean writable) {
        // Resolves the record via the DataModel row index; used by callers that set the index explicitly beforehand
        // (setCurrentFileName) or where it is already positioned (upload, showBackups).
        selectFile(filesListing.getFileRecordsModel().getRowData(), writable);
    }

    /**
     * Selects the given file record explicitly (not via the DataModel row index), so the clicked file inside the
     * {@code ui:repeat} is selected reliably. Editability follows the record's own writable flag.
     *
     * @param record the file record to select
     */
    public void selectFileAndShowBackups(FileRecord record) {
        selectFile(record, record.isWritable());
    }

    private void selectFile(FileRecord record, boolean writable) {
        currentFileRecord = record;
        fullCurrentConfigFileType = ".".concat(record.getFileType());

        fileInEditionNumber = record.getNumber();
        editable = writable;

        logger.info("fileInEditionNumber: {}; fileName: {}", fileInEditionNumber, record.getFileName());
        refreshBackups(new File(backupsPath + record.getFileName().replaceFirst("[.][^.]+$", "")));

        try {
            openFile();
        } catch (IOException e) {
            logger.trace("IOException caught in the method selectFile(FileRecord, boolean)", e);
        }
    }

    /**
     * showBackups.
     */
    public void showBackups() {
        selectFileAndShowBackups(false);
    }

    /**
     * downloadFile.
     *
     * @param rec {@link io.goobi.viewer.model.administration.configeditor.BackupRecord} for which to download the file
     * @return Navigation outcome
     * @throws java.io.IOException if an I/O error occurs
     * @should not send file if download not allowed
     */
    public String downloadFile(BackupRecord rec) throws IOException {
        logger.trace("downloadFile: {}", rec != null ? rec.getName() : "null");
        if (!isDownloadAllowed()) {
            logger.warn("Config editor backup download refused: config editor disabled or user is not an administrator");
            return "";
        }
        if (rec == null) {
            throw new IllegalArgumentException("rec may not be null");
        }
        if (currentFileRecord == null) {
            return "";
        }

        File backupFile = new File(backupFiles[rec.getNumber()].getAbsolutePath());
        String fileName = currentFileRecord.getFileName().concat(".").concat(rec.getName());

        FacesContext facesContext = FacesContext.getCurrentInstance();
        ExternalContext ec = facesContext.getExternalContext();
        ec.responseReset();
        ec.setResponseContentType("text/".concat(currentFileRecord.getFileType()));
        ec.setResponseHeader("Content-Length", String.valueOf(Files.size(backupFile.toPath())));
        ec.setResponseHeader(NetTools.HTTP_HEADER_CONTENT_DISPOSITION, NetTools.HTTP_HEADER_VALUE_ATTACHMENT_FILENAME + fileName + "\"");
        try (OutputStream outputStream = ec.getResponseOutputStream(); FileInputStream fileInputStream = new FileInputStream(backupFile)) {
            byte[] buffer = new byte[1024];
            int bytesRead = 0;
            while ((bytesRead = fileInputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
        } catch (IOException e) {
            if (GetAction.isClientAbort(e)) {
                logger.trace("Download of '{}' aborted: {}", fileName, e.getMessage()); // Stack trace intentionally omitted - client abort
                return "";
            }
            throw e;
        }
        facesContext.responseComplete();
        return "";
    }

    /**
     * Removes file locks for the given session id.
     *
     * @param sessionId HTTP session ID whose locks are to be released
     */
    public static void clearLocksForSessionId(String sessionId) {
        Set<Path> pathsToUnlock = fileLocks.getAndClearLocksForSessionId(sessionId);
        for (Path p : pathsToUnlock) {
            VimSwapFile.delete(p, sessionId);
        }
    }

    /**
     * getCurrentFileName.
     *
     * @return File name of the currently selected file record row
     */
    public String getCurrentFileName() {
        if (currentFileRecord == null) {
            return "-";
        }

        return currentFileRecord.getFileName();
    }

    /**
     * @return true if the current request is a speculative browser load (prefetch/prerender), which must not be
     *         allowed to mutate the session-scoped file selection
     */
    private static boolean isSpeculativeRequest() {
        HttpServletRequest request = BeanUtils.getRequest();
        if (request == null) {
            return false;
        }
        // Chromium prefetch/prerender; prerender sends "prefetch;prerender", so a substring match covers both
        String secPurpose = request.getHeader("Sec-Purpose");
        if (secPurpose != null && secPurpose.toLowerCase().contains("prefetch")) {
            return true;
        }
        // Older/non-Chromium prefetch hints
        return "prefetch".equalsIgnoreCase(request.getHeader("Purpose"))
                || "prefetch".equalsIgnoreCase(request.getHeader("X-Moz"))
                || "preload".equalsIgnoreCase(request.getHeader("X-Moz"));
    }

    /**
     * Getter for the URL pattern.
     *
     * @param fileName decoded URL-encoded filename to select from the file list
     * @throws java.io.FileNotFoundException if the file cannot be found
     * @should not change selection on postback
     */
    public void setCurrentFileName(String fileName) throws FileNotFoundException {
        logger.trace("setCurrentFileName: {}", fileName);

        // URL-driven selection is only meaningful on the initial GET navigation. PrettyFaces injects the path
        // parameter on every request to the edit URL, including ajax postbacks (e.g. the WebSocket-triggered
        // fileList refresh), which would revert a selection change that is concurrently in flight. Path parameter
        // injection has no onPostback switch (unlike <action>), so the postback guard lives here in the setter.
        FacesContext facesContext = FacesContext.getCurrentInstance();
        if (facesContext != null && facesContext.isPostback()) {
            return;
        }

        // The edit URL is a stateful GET (it mutates the session-scoped selection). Browsers load such URLs
        // speculatively in the background (Chrome prefetch/prerender, history-/omnibox-driven), which would
        // corrupt the displayed file. Skip the selection for speculative requests; only real navigations select.
        if (isSpeculativeRequest()) {
            return;
        }

        if ("-".equals(fileName)) {
            closeCurrentFileAction();
            return;
        }

        String decodedFileName = URLDecoder.decode(fileName, StandardCharsets.UTF_8);

        if (currentFileRecord != null && currentFileRecord.getFileName().equals(decodedFileName)) {
            return;
        }

        refresh();

        int row = 0;
        for (FileRecord fileRecord : filesListing.getFileRecords()) {
            if (fileRecord.getFileName().equals(decodedFileName)) {
                filesListing.getFileRecordsModel().setRowIndex(row);
                selectFileAndShowBackups(fileRecord.isWritable());
                return;
            }
            row++;
        }

        throw new FileNotFoundException(decodedFileName);
    }

    public FileRecord getRecord(String filename) {
        String decodedFileName = URLDecoder.decode(filename, StandardCharsets.UTF_8);
        return filesListing.getFileRecords()
                .stream()
                .filter(rec -> rec.getFileName().equals(decodedFileName))
                .findAny()
                .orElse(null);
    }

    /**
     * getCurrentFilePath.
     *
     * @return the file system path of the currently open config file, or null if none is selected
     */
    public Path getCurrentFilePath() {
        return Optional.ofNullable(currentFileRecord).map(FileRecord::getFile).orElse(null);
    }

    public FileUploader getFileUploader() {
        return fileUploader;
    }
}
