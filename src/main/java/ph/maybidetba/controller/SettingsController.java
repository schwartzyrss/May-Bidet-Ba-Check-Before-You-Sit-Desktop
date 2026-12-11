package ph.maybidetba.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.service.SupabaseSyncService;
import ph.maybidetba.util.AlertUtil;
import ph.maybidetba.util.DateTimeUtil;

import java.io.File;
import java.sql.SQLException;
import java.util.List;

public class SettingsController implements ViewController {

    @FXML private Label dbPathLabel;
    @FXML private Label autoSavePill;
    @FXML private TextField supabaseUrlField;
    @FXML private TextField supabasePubKeyField;
    @FXML private Button btnSyncSupabase;
    @FXML private Label syncStatusLabel;

    @FXML private TabPane settingsTabPane;
    @FXML private Tab adminUsersTab;

    @FXML private TableView<AuditLog> auditTable;
    @FXML private TableColumn<AuditLog, String> colAuditTime;
    @FXML private TableColumn<AuditLog, String> colAuditActor;
    @FXML private TableColumn<AuditLog, String> colAuditAction;
    @FXML private TableColumn<AuditLog, String> colAuditEntity;
    @FXML private TableColumn<AuditLog, String> colAuditDetails;

    @FXML private TableView<User> usersTable;
    @FXML private TableColumn<User, String> colUserUsername;
    @FXML private TableColumn<User, String> colUserDisplay;
    @FXML private TableColumn<User, String> colUserRole;
    @FXML private TableColumn<User, String> colUserCreated;
    @FXML private ComboBox<UserRole> roleAssignCombo;
    @FXML private Button btnUpdateUserRole;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        dbPathLabel.setText("Database: " + context.getDatabaseManager().getDbFilePath().toAbsolutePath());
        supabaseUrlField.setText(context.getAppPreferences().getSupabaseUrl());
        supabasePubKeyField.setText(context.getAppPreferences().getSupabasePublishableKey());
        refreshAutoSaveBadge();

        colAuditTime.setCellValueFactory(d -> new SimpleStringProperty(DateTimeUtil.formatDisplay(d.getValue().createdAt())));
        colAuditActor.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().actorName()));
        colAuditAction.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().action()));
        colAuditEntity.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().targetTable() + " #" + d.getValue().targetId()));
        colAuditDetails.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().summary()));

        colUserUsername.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().username()));
        colUserDisplay.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().displayName()));
        colUserRole.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().role().getLabel()));
        colUserCreated.setCellValueFactory(d -> new SimpleStringProperty(DateTimeUtil.formatDisplay(d.getValue().createdAt())));

        roleAssignCombo.getItems().setAll(UserRole.values());
        roleAssignCombo.getSelectionModel().select(UserRole.CONTRIBUTOR);
        usersTable.getSelectionModel().selectedItemProperty().addListener((obs, o, selected) -> {
            if (selected != null) {
                roleAssignCombo.getSelectionModel().select(selected.role());
            }
        });
    }

    @Override
    public void onShow() {
        loadAuditLogs();
        refreshAutoSaveBadge();

        boolean isAdmin = context.getSessionContext().isAdmin();
        if (isAdmin) {
            if (!settingsTabPane.getTabs().contains(adminUsersTab)) {
                settingsTabPane.getTabs().add(adminUsersTab);
            }
            loadUsers();
        } else {
            settingsTabPane.getTabs().remove(adminUsersTab);
        }
    }

    private void refreshAutoSaveBadge() {
        if (context.getSupabaseSyncService().isConfigured()) {
            autoSavePill.setText("Auto-Save ON");
            autoSavePill.getStyleClass().setAll("pill", "pill-bidet-ok");
            if (syncStatusLabel.getText().startsWith("Set SUPABASE")) {
                syncStatusLabel.setText("Connected to " + context.getAppPreferences().getSupabaseUrl());
            }
        } else {
            autoSavePill.setText("Auto-Save: Needs Key");
            autoSavePill.getStyleClass().setAll("pill", "pill-amber");
        }
    }

    private void loadAuditLogs() {
        try {
            auditTable.getItems().setAll(context.getAuditLogDao().findRecent(100));
        } catch (SQLException e) {
            shell.setStatus("Failed to load audit logs: " + e.getMessage());
        }
    }

    private void loadUsers() {
        try {
            usersTable.getItems().setAll(context.getUserDao().findAll());
        } catch (SQLException e) {
            shell.setStatus("Failed to load users: " + e.getMessage());
        }
    }

    @FXML
    private void handleUpdateUserRole() {
        User selected = usersTable.getSelectionModel().getSelectedItem();
        UserRole newRole = roleAssignCombo.getValue();
        if (selected == null || newRole == null) {
            return;
        }
        try {
            context.getAuthService().updateUserRole(
                    selected.id(), newRole, context.getSessionContext().getCurrentUser());
            loadUsers();
            loadAuditLogs();
            shell.setStatus("Updated role of " + selected.username() + " to " + newRole.getLabel() + ".");
        } catch (Exception e) {
            AlertUtil.showError("Role Update Error", e.getMessage());
        }
    }

    @FXML
    private void handleSyncSupabase() {
        String url = supabaseUrlField.getText();
        String pubKey = supabasePubKeyField.getText();
        try {
            context.getSupabaseSyncService().validateReadOnlyCredentials(url, pubKey);
            context.getAppPreferences().setSupabaseUrl(url);
            context.getAppPreferences().setSupabasePublishableKey(pubKey);
            refreshAutoSaveBadge();
            shell.refreshCloudStatusIndicator();
        } catch (Exception ex) {
            AlertUtil.showError("Supabase Configuration Error", ex.getMessage());
            return;
        }

        btnSyncSupabase.setDisable(true);
        syncStatusLabel.setText("Running full two-way sync (Pull + Push)...");

        Task<SupabaseSyncService.FullSyncResult> task = new Task<>() {
            @Override
            protected SupabaseSyncService.FullSyncResult call() throws Exception {
                return context.getSupabaseSyncService().fullSync(
                        url, pubKey, context.getSessionContext().getCurrentUser());
            }
        };

        task.setOnSucceeded(ev -> {
            btnSyncSupabase.setDisable(false);
            SupabaseSyncService.FullSyncResult res = task.getValue();
            String msg = res.toSummary();
            syncStatusLabel.setText(msg);
            loadAuditLogs();
            shell.refreshQueueBadge();
            shell.refreshCloudStatusIndicator();
            shell.setStatus("Full Supabase sync complete: " + msg);
        });

        task.setOnFailed(ev -> {
            btnSyncSupabase.setDisable(false);
            Throwable err = task.getException();
            String msg = err != null ? err.getMessage() : "Unknown sync error";
            syncStatusLabel.setText("Sync failed");
            AlertUtil.showError("Supabase Sync Error", msg);
        });

        Thread worker = new Thread(task, "supabase-sync-worker");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    private void handleBackupDb() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Backup SQLite Database");
        chooser.setInitialFileName("maybidetba_backup.db");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite Database", "*.db"));
        File file = chooser.showSaveDialog(auditTable.getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            context.getDataManagerService().backupDatabase(file.toPath());
            shell.setStatus("SQLite backup saved to " + file.getAbsolutePath());
            AlertUtil.showInfo("Backup Complete", "Database backed up to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.showError("Backup Error", e.getMessage());
        }
    }

    @FXML
    private void handleRestoreDb() {
        boolean confirmed = AlertUtil.confirm("Restore Database",
                "Restoring from a backup will replace the current SQLite database. Continue?");
        if (!confirmed) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select SQLite Backup File");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite Database", "*.db"));
        File file = chooser.showOpenDialog(auditTable.getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            context.getDataManagerService().restoreDatabase(file.toPath());
            loadAuditLogs();
            shell.refreshQueueBadge();
            shell.setStatus("Database restored from " + file.getAbsolutePath());
            AlertUtil.showInfo("Restore Complete", "Database restored successfully.");
        } catch (Exception e) {
            AlertUtil.showError("Restore Error", e.getMessage());
        }
    }

    @FXML
    private void handleExportCsv() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Restrooms to CSV");
        chooser.setInitialFileName("maybidetba_restrooms.csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV File", "*.csv"));
        File file = chooser.showSaveDialog(auditTable.getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            List<Restroom> all = context.getRestroomService().findAll();
            context.getDataManagerService().exportRestroomsCsv(all, file.toPath());
            shell.setStatus("Exported " + all.size() + " restrooms to CSV: " + file.getAbsolutePath());
            AlertUtil.showInfo("CSV Exported", "Exported " + all.size() + " restrooms to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.showError("CSV Export Error", e.getMessage());
        }
    }

    @FXML
    private void handleRunFreshness() {
        try {
            int updated = context.getRestroomService().runFreshnessSweep();
            loadAuditLogs();
            shell.refreshQueueBadge();
            shell.setStatus("Freshness sweep complete: " + updated + " restroom(s) marked NEEDS_RECHECK.");
            AlertUtil.showInfo("Freshness Sweep", updated + " verified restroom(s) older than 180 days were marked NEEDS_RECHECK.");
        } catch (SQLException e) {
            AlertUtil.showError("Freshness Sweep Error", e.getMessage());
        }
    }

    @FXML
    private void handleRefreshLogs() {
        loadAuditLogs();
    }
}
