package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.CrowdLevel;
import ph.maybidetba.model.FlagIssueType;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.Review;
import ph.maybidetba.model.StatusReport;
import ph.maybidetba.util.AlertUtil;
import ph.maybidetba.util.DateTimeUtil;
import ph.maybidetba.util.MediaStorageUtil;

import java.io.File;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public class RestroomDetailController implements ViewController {

    @FXML private ComboBox<Restroom> restroomSelector;
    @FXML private Button btnEditThis;
    @FXML private Button btnFlagIssue;
    @FXML private Label detailTitle;
    @FXML private Label detailMeta;
    @FXML private Label scorePill;
    @FXML private Label bidetPill;
    @FXML private Label statusPill;
    @FXML private Label breakdownLabel;
    @FXML private ImageView photoPreview;
    @FXML private VBox reviewsContainer;

    @FXML private Label poopLabel;
    @FXML private Slider poopSlider;
    @FXML private Label cleanLabel;
    @FXML private Slider cleanSlider;
    @FXML private Label pressureLabel;
    @FXML private Slider pressureSlider;
    @FXML private ComboBox<CrowdLevel> crowdLevelCombo;
    @FXML private TextField visitedDateField;
    @FXML private TextArea fieldNotesArea;

    private AppContext context;
    private MainShellController shell;
    private Restroom currentRestroom;
    private boolean updatingSelector = false;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        crowdLevelCombo.getItems().setAll(CrowdLevel.values());
        crowdLevelCombo.getSelectionModel().select(CrowdLevel.MODERATE);
        visitedDateField.setText(LocalDate.now().toString());

        poopSlider.valueProperty().addListener((o, a, b) ->
                poopLabel.setText("Poopability (40%): " + b.intValue() + " / 5"));
        cleanSlider.valueProperty().addListener((o, a, b) ->
                cleanLabel.setText("Cleanliness (30%): " + b.intValue() + " / 5"));
        pressureSlider.valueProperty().addListener((o, a, b) ->
                pressureLabel.setText("Water Pressure (30%): " + b.intValue() + " / 5 (0 if no bidet)"));

        restroomSelector.valueProperty().addListener((obs, o, selected) -> {
            if (!updatingSelector && selected != null) {
                context.getSessionContext().setSelectedRestroomId(selected.id());
                loadRestroomDetails(selected.id());
            }
        });
    }

    @Override
    public void onShow() {
        try {
            updatingSelector = true;
            List<Restroom> all = context.getRestroomService().findAll();
            restroomSelector.getItems().setAll(all);
            Long selectedId = context.getSessionContext().getSelectedRestroomId();
            Restroom target = null;
            if (selectedId != null) {
                target = all.stream().filter(r -> r.id() == selectedId).findFirst().orElse(null);
            }
            if (target == null && !all.isEmpty()) {
                target = all.get(0);
            }
            if (target != null) {
                restroomSelector.getSelectionModel().select(target);
                updatingSelector = false;
                loadRestroomDetails(target.id());
            } else {
                updatingSelector = false;
                clearView();
            }
        } catch (SQLException e) {
            updatingSelector = false;
            shell.setStatus("Failed to load restrooms: " + e.getMessage());
        }
    }

    private void loadRestroomDetails(long restroomId) {
        try {
            Optional<Restroom> opt = context.getRestroomService().findById(restroomId);
            if (opt.isEmpty()) {
                clearView();
                return;
            }
            currentRestroom = opt.get();
            detailTitle.setText(currentRestroom.displayLabel());
            String fee = currentRestroom.isFree() ? "Free" : String.format("PHP %.0f", currentRestroom.accessFeePhp());
            detailMeta.setText(String.format("%s, %s • %s • %s • PWD: %s • Tissue: %s • Soap: %s • Lock: %s • AC: %s",
                    currentRestroom.venueCity(), currentRestroom.venueProvince(), fee,
                    currentRestroom.genderAccess().getLabel(),
                    currentRestroom.pwdAccessible() ? "Yes" : "No",
                    currentRestroom.hasTissue() ? "Yes" : "No",
                    currentRestroom.hasSoap() ? "Yes" : "No",
                    currentRestroom.hasWorkingLock() ? "Yes" : "No",
                    currentRestroom.hasAircon() ? "Yes" : "No"));

            scorePill.setText(String.format("%.2f • %s", currentRestroom.weightedScore(), currentRestroom.badge()));
            bidetPill.setText("Bidet: " + currentRestroom.bidetStatus().getLabel());
            statusPill.setText("Status: " + currentRestroom.verificationStatus().getLabel()
                    + " (Open Flags: " + currentRestroom.openFlagCount() + ")");

            breakdownLabel.setText(String.format("Poopability: %.2f  |  Cleanliness: %.2f  |  Water Pressure: %.2f  (%d reviews)",
                    currentRestroom.avgPoopability(), currentRestroom.avgCleanliness(),
                    currentRestroom.avgWaterPressure(), currentRestroom.reviewCount()));

            File photoFile = MediaStorageUtil.resolvePhoto(currentRestroom.photoPath());
            photoPreview.setImage(photoFile != null ? new Image(photoFile.toURI().toString()) : null);

            btnEditThis.setDisable(false);
            btnFlagIssue.setDisable(false);
            loadReviewsAndFlags(restroomId);
        } catch (SQLException e) {
            shell.setStatus("Failed to load restroom detail: " + e.getMessage());
        }
    }

    private void loadReviewsAndFlags(long restroomId) throws SQLException {
        reviewsContainer.getChildren().clear();
        List<StatusReport> reports = context.getModerationService().getReportsForRestroom(restroomId);
        for (StatusReport sr : reports) {
            VBox box = new VBox(4);
            box.setStyle("-fx-background-color: #FEF2F2; -fx-border-color: #FECACA; -fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 10;");
            Label lbl = new Label("[FLAG: " + sr.issueType().getLabel() + " • " + sr.status().getLabel() + "] by "
                    + sr.reporterName() + " on " + DateTimeUtil.formatDisplay(sr.createdAt()));
            lbl.setStyle("-fx-font-weight: bold; -fx-text-fill: #991B1B;");
            Label desc = new Label(sr.details() != null ? sr.details() : "");
            desc.setStyle("-fx-text-fill: #7F1D1D;");
            desc.setWrapText(true);
            box.getChildren().addAll(lbl, desc);
            reviewsContainer.getChildren().add(box);
        }

        List<Review> reviews = context.getRestroomService().findReviews(restroomId);
        if (reviews.isEmpty() && reports.isEmpty()) {
            Label empty = new Label("No field reviews yet. Be the first to rate this restroom!");
            empty.setStyle("-fx-text-fill: #64748B;");
            reviewsContainer.getChildren().add(empty);
            return;
        }
        for (Review r : reviews) {
            VBox card = new VBox(4);
            card.getStyleClass().add("card");
            Label head = new Label(r.reviewerName() + " • Visited " + r.visitedDate()
                    + " • Crowd: " + r.crowdLevel().getLabel());
            head.setStyle("-fx-font-weight: bold;");
            Label scores = new Label(String.format("Poopability: %d/5  |  Cleanliness: %d/5  |  Water Pressure: %d/5",
                    r.poopabilityRating(), r.cleanlinessRating(), r.waterPressureRating()));
            scores.setStyle("-fx-text-fill: #0F766E; -fx-font-weight: bold;");
            card.getChildren().addAll(head, scores);
            if (r.fieldNotes() != null && !r.fieldNotes().isBlank()) {
                Label comment = new Label(r.fieldNotes());
                comment.setWrapText(true);
                card.getChildren().add(comment);
            }
            reviewsContainer.getChildren().add(card);
        }
    }

    private void clearView() {
        currentRestroom = null;
        detailTitle.setText("No restrooms in database yet");
        detailMeta.setText("Add a restroom or launch with --seed-demo.");
        btnEditThis.setDisable(true);
        btnFlagIssue.setDisable(true);
        reviewsContainer.getChildren().clear();
    }

    @FXML
    private void handleSubmitReview() {
        if (currentRestroom == null) {
            return;
        }
        try {
            context.getRestroomService().submitReview(
                    currentRestroom.id(),
                    context.getSessionContext().getCurrentUser(),
                    (int) pressureSlider.getValue(),
                    (int) cleanSlider.getValue(),
                    (int) poopSlider.getValue(),
                    crowdLevelCombo.getValue(),
                    fieldNotesArea.getText(),
                    visitedDateField.getText()
            );
            fieldNotesArea.clear();
            loadRestroomDetails(currentRestroom.id());
            shell.setStatus("Review submitted and weighted score updated.");
        } catch (Exception e) {
            AlertUtil.showError("Review Error", e.getMessage());
        }
    }

    @FXML
    private void handleFlagIssue() {
        if (currentRestroom == null) {
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Flag Restroom Issue");
        dialog.setHeaderText("Report a live issue for " + currentRestroom.displayLabel());

        ButtonType submitType = new ButtonType("Submit Flag", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(submitType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));

        ComboBox<FlagIssueType> typeCombo = new ComboBox<>();
        typeCombo.getItems().setAll(FlagIssueType.values());
        typeCombo.getSelectionModel().select(FlagIssueType.BIDET_BROKEN);

        TextArea descArea = new TextArea();
        descArea.setPrefRowCount(3);
        descArea.setPromptText("Describe what happened (e.g., bidet hose detached, no water in wing)...");

        grid.add(new Label("Issue Type:"), 0, 0);
        grid.add(typeCombo, 1, 0);
        grid.add(new Label("Details:"), 0, 1);
        grid.add(descArea, 1, 1);
        dialog.getDialogPane().setContent(grid);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isPresent() && result.get() == submitType) {
            try {
                context.getModerationService().flagIssue(
                        currentRestroom.id(),
                        context.getSessionContext().getCurrentUser(),
                        typeCombo.getValue(),
                        descArea.getText()
                );
                loadRestroomDetails(currentRestroom.id());
                shell.setStatus("Issue flagged. 2+ BIDET_BROKEN/NO_WATER flags in 14 days auto-escalate to NEEDS_RECHECK.");
            } catch (SQLException e) {
                AlertUtil.showError("Flag Error", e.getMessage());
            }
        }
    }

    @FXML
    private void handleEdit() {
        if (currentRestroom != null) {
            shell.openEditRestroom(currentRestroom.id());
        }
    }
}
