package ph.maybidetba.controller;

import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.FlagStatus;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.StatusReport;
import ph.maybidetba.util.AlertUtil;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class ModerationQueueController implements ViewController {

    @FXML private HBox roleGateBanner;
    @FXML private Label roleGateLabel;

    @FXML private TableView<Restroom> pendingTable;
    @FXML private TableColumn<Restroom, String> colPendVenue;
    @FXML private TableColumn<Restroom, String> colPendCity;
    @FXML private TableColumn<Restroom, String> colPendRestroom;
    @FXML private TableColumn<Restroom, String> colPendBidet;
    @FXML private TableColumn<Restroom, String> colPendStatus;
    @FXML private TableColumn<Restroom, Number> colPendFlags;
    @FXML private TextField rejectReasonField;
    @FXML private Button btnInspectPending;
    @FXML private Button btnApprovePending;
    @FXML private Button btnRejectPending;

    @FXML private TableView<StatusReport> flagsTable;
    @FXML private TableColumn<StatusReport, String> colFlagRestroom;
    @FXML private TableColumn<StatusReport, String> colFlagType;
    @FXML private TableColumn<StatusReport, String> colFlagReporter;
    @FXML private TableColumn<StatusReport, String> colFlagDesc;
    @FXML private TableColumn<StatusReport, String> colFlagDate;
    @FXML private ComboBox<BidetStatus> flagBidetCombo;
    @FXML private TextField resolutionNoteField;
    @FXML private Button btnResolveFlag;
    @FXML private Button btnDismissFlag;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        colPendVenue.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().venueName()));
        colPendCity.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().venueCity()));
        colPendRestroom.setCellValueFactory(d -> new SimpleStringProperty(
                (d.getValue().buildingWing() != null && !d.getValue().buildingWing().isBlank()
                        ? d.getValue().buildingWing() + " • " : "")
                        + d.getValue().floorLevel() + " (" + d.getValue().landmarkHint() + ")"));
        colPendBidet.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().bidetStatus().getLabel()));
        colPendStatus.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().verificationStatus().getLabel()));
        colPendFlags.setCellValueFactory(d -> new SimpleIntegerProperty(d.getValue().openFlagCount()));

        colFlagRestroom.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().restroomLabel()));
        colFlagType.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().issueType().getLabel()));
        colFlagReporter.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().reporterName()));
        colFlagDesc.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().details()));
        colFlagDate.setCellValueFactory(d -> new SimpleStringProperty(DateTimeUtil.formatDisplay(d.getValue().createdAt())));

        flagBidetCombo.getItems().setAll(BidetStatus.values());
        flagBidetCombo.getSelectionModel().select(BidetStatus.WORKING);
    }

    @Override
    public void onShow() {
        boolean canMod = context.getSessionContext().canModerate();
        roleGateBanner.setVisible(!canMod);
        roleGateBanner.setManaged(!canMod);

        btnApprovePending.setDisable(!canMod);
        btnRejectPending.setDisable(!canMod);
        btnResolveFlag.setDisable(!canMod);
        btnDismissFlag.setDisable(!canMod);

        refreshQueues();
    }

    private void refreshQueues() {
        try {
            List<Restroom> queue = new ArrayList<>();
            queue.addAll(context.getModerationService().getPendingSubmissions());
            queue.addAll(context.getModerationService().getRecheckRestrooms());
            pendingTable.getItems().setAll(queue);

            flagsTable.getItems().setAll(context.getModerationService().getOpenFlags());
        } catch (SQLException e) {
            shell.setStatus("Failed to load moderation queue: " + e.getMessage());
        }
    }

    @FXML
    private void handleInspectPending() {
        Restroom selected = pendingTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            shell.openRestroomDetail(selected.id());
        }
    }

    @FXML
    private void handleApprovePending() {
        Restroom selected = pendingTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        try {
            context.getModerationService().approveRestroom(selected.id(), context.getSessionContext().getCurrentUser());
            refreshQueues();
            shell.refreshQueueBadge();
            shell.setStatus("Approved and verified: " + selected.displayLabel());
        } catch (Exception e) {
            AlertUtil.showError("Moderation Error", e.getMessage());
        }
    }

    @FXML
    private void handleRejectPending() {
        Restroom selected = pendingTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        try {
            context.getModerationService().archiveRestroom(
                    selected.id(), context.getSessionContext().getCurrentUser(), rejectReasonField.getText());
            rejectReasonField.clear();
            refreshQueues();
            shell.refreshQueueBadge();
            shell.setStatus("Archived submission: " + selected.displayLabel());
        } catch (Exception e) {
            AlertUtil.showError("Moderation Error", e.getMessage());
        }
    }

    @FXML
    private void handleResolveFlag() {
        moderateSelectedFlag(FlagStatus.RESOLVED);
    }

    @FXML
    private void handleDismissFlag() {
        moderateSelectedFlag(FlagStatus.DISMISSED);
    }

    private void moderateSelectedFlag(FlagStatus status) {
        StatusReport report = flagsTable.getSelectionModel().getSelectedItem();
        if (report == null) {
            return;
        }
        try {
            BidetStatus newBidet = status == FlagStatus.RESOLVED ? flagBidetCombo.getValue() : null;
            context.getModerationService().resolveFlag(
                    report.id(),
                    report.restroomId(),
                    status,
                    newBidet,
                    resolutionNoteField.getText(),
                    context.getSessionContext().getCurrentUser()
            );
            resolutionNoteField.clear();
            refreshQueues();
            shell.refreshQueueBadge();
            shell.setStatus("Flag #" + report.id() + " marked " + status.getLabel());
        } catch (Exception e) {
            AlertUtil.showError("Flag Moderation Error", e.getMessage());
        }
    }
}
