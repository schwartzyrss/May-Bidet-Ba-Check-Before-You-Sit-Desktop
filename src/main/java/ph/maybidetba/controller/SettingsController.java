package ph.maybidetba.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.FileChooser;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.AuditLog;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.util.AlertUtil;
import ph.maybidetba.util.DateTimeUtil;

import java.io.File;
import java.sql.SQLException;
import java.util.List;

public class SettingsController implements ViewController {

    @FXML private Label dbPathLabel;
    @FXML private TableView<AuditLog> auditTable;
    @FXML private TableColumn<AuditLog, String> colAuditTime;
    @FXML private TableColumn<AuditLog, String> colAuditActor;
    @FXML private TableColumn<AuditLog, String> colAuditAction;
    @FXML private TableColumn<AuditLog, String> colAuditEntity;
    @FXML private TableColumn<AuditLog, String> colAuditDetails;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        dbPathLabel.setText("Database: " + context.getDatabaseManager().getDbFilePath().toAbsolutePath());

        colAuditTime.setCellValueFactory(d -> new SimpleStringProperty(DateTimeUtil.formatDisplay(d.getValue().createdAt())));
        colAuditActor.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().actorName()));
        colAuditAction.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().action()));
        colAuditEntity.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().targetTable() + " #" + d.getValue().targetId()));
        colAuditDetails.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().summary()));
    }

    @Override
    public void onShow() {
        loadAuditLogs();
    }

    private void loadAuditLogs() {
        try {
            auditTable.getItems().setAll(context.getAuditLogDao().findRecent(100));
        } catch (SQLException e) {
            shell.setStatus("Failed to load audit logs: " + e.getMessage());
        }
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
