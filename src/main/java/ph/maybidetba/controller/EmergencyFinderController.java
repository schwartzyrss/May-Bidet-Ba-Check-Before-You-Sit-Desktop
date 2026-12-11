package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.VerificationStatus;

import java.sql.SQLException;
import java.util.List;

public class EmergencyFinderController implements ViewController {

    @FXML private CheckBox workingBidetCheck;
    @FXML private CheckBox freeCheck;
    @FXML private CheckBox pwdCheck;
    @FXML private CheckBox tissueCheck;
    @FXML private TextField searchField;
    @FXML private Label resultCountLabel;
    @FXML private VBox cardsContainer;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        workingBidetCheck.selectedProperty().addListener((o, a, b) -> refresh());
        freeCheck.selectedProperty().addListener((o, a, b) -> refresh());
        pwdCheck.selectedProperty().addListener((o, a, b) -> refresh());
        tissueCheck.selectedProperty().addListener((o, a, b) -> refresh());
        searchField.textProperty().addListener((o, a, b) -> refresh());
    }

    @Override
    public void onShow() {
        refresh();
    }

    @FXML
    private void handleReset() {
        workingBidetCheck.setSelected(false);
        freeCheck.setSelected(false);
        pwdCheck.setSelected(false);
        tissueCheck.setSelected(false);
        searchField.clear();
        refresh();
    }

    private void refresh() {
        try {
            List<Restroom> results = context.getRestroomService().findEmergency(
                    workingBidetCheck.isSelected(),
                    freeCheck.isSelected(),
                    pwdCheck.isSelected(),
                    tissueCheck.isSelected(),
                    searchField.getText()
            );
            renderCards(results);
        } catch (SQLException e) {
            shell.setStatus("Failed to load emergency results: " + e.getMessage());
        }
    }

    private void renderCards(List<Restroom> results) {
        cardsContainer.getChildren().clear();
        resultCountLabel.setText(results.size() + " restroom" + (results.size() == 1 ? "" : "s") + " found");

        if (results.isEmpty()) {
            VBox emptyBox = new VBox(8);
            emptyBox.getStyleClass().add("card");
            Label title = new Label("No matching restrooms found.");
            title.getStyleClass().add("card-title");
            Label hint = new Label("Try unchecking a filter, clearing the city/venue search, or adding a new restroom.");
            hint.setStyle("-fx-text-fill: #64748B;");
            emptyBox.getChildren().addAll(title, hint);
            cardsContainer.getChildren().add(emptyBox);
            return;
        }

        for (Restroom r : results) {
            cardsContainer.getChildren().add(createCard(r));
        }
    }

    private VBox createCard(Restroom r) {
        VBox card = new VBox(8);
        card.getStyleClass().add("card");

        HBox topRow = new HBox(10);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label venueLabel = new Label(r.displayLabel());
        venueLabel.getStyleClass().add("card-title");

        Label bidetPill = new Label(r.bidetStatus().getLabel());
        bidetPill.getStyleClass().addAll("pill", pillClassForBidet(r.bidetStatus()));

        Label badgePill = new Label(String.format("%.2f • %s", r.weightedScore(), r.badge()));
        badgePill.getStyleClass().addAll("pill",
                "Emergency Only".equals(r.badge()) ? "pill-red" : "pill-green");

        Label statusPill = new Label(r.verificationStatus().getLabel());
        statusPill.getStyleClass().addAll("pill", pillClassForVerification(r.verificationStatus()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button inspectBtn = new Button("Inspect & Review");
        inspectBtn.getStyleClass().add("btn-primary");
        inspectBtn.setOnAction(e -> shell.openRestroomDetail(r.id()));

        topRow.getChildren().addAll(venueLabel, bidetPill, badgePill, statusPill, spacer, inspectBtn);

        String feeText = r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp());
        String amenities = String.format("%s, %s  |  %s  |  %s  |  %s  |  PWD: %s  |  Tissue: %s  |  Lock: %s  |  AC: %s  |  Reviews: %d",
                r.venueCity(), r.venueProvince(), r.venueCategory(), feeText,
                r.genderAccess().getLabel(),
                r.pwdAccessible() ? "Yes" : "No",
                r.hasTissue() ? "Yes" : "No",
                r.hasWorkingLock() ? "Yes" : "No",
                r.hasAircon() ? "Yes" : "No",
                r.reviewCount());
        Label metaLabel = new Label(amenities);
        metaLabel.setStyle("-fx-text-fill: #475569;");
        metaLabel.setWrapText(true);

        card.getChildren().addAll(topRow, metaLabel);
        return card;
    }

    private String pillClassForBidet(BidetStatus status) {
        return switch (status) {
            case WORKING -> "pill-green";
            case WEAK_PRESSURE, PAY_LOUNGE_ONLY -> "pill-amber";
            case BROKEN, NONE -> "pill-red";
        };
    }

    private String pillClassForVerification(VerificationStatus status) {
        return switch (status) {
            case VERIFIED -> "pill-green";
            case PENDING, NEEDS_RECHECK -> "pill-amber";
            case ARCHIVED -> "pill-red";
        };
    }
}
