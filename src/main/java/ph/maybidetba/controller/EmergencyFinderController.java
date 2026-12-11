package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.util.UiIcons;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class EmergencyFinderController implements ViewController {

    private static final String SORT_HIGHEST_RATED = "Highest Rated";
    private static final String SORT_MOST_REVIEWED = "Most Reviewed";
    private static final String SORT_LOWEST_FEE = "Lowest Fee";
    private static final String SORT_VENUE_AZ = "Venue A–Z";

    @FXML private HBox searchBox;
    @FXML private StackPane searchIconHolder;
    @FXML private TextField searchField;
    @FXML private Button clearSearchBtn;
    @FXML private ComboBox<String> sortCombo;
    @FXML private Label resultCountLabel;

    @FXML private ToggleButton workingBidetToggle;
    @FXML private ToggleButton freeToggle;
    @FXML private ToggleButton pwdToggle;
    @FXML private ToggleButton tissueToggle;
    @FXML private VBox cardsContainer;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        searchIconHolder.getChildren().setAll(UiIcons.icon(UiIcons.SEARCH, 15, "search-icon"));
        workingBidetToggle.setGraphic(UiIcons.icon(UiIcons.DROPLET, 13, "chip-icon"));
        freeToggle.setGraphic(UiIcons.icon(UiIcons.FREE_TAG, 13, "chip-icon"));
        pwdToggle.setGraphic(UiIcons.icon(UiIcons.ACCESSIBLE, 13, "chip-icon"));
        tissueToggle.setGraphic(UiIcons.icon(UiIcons.TISSUE, 13, "chip-icon"));

        sortCombo.getItems().setAll(SORT_HIGHEST_RATED, SORT_MOST_REVIEWED, SORT_LOWEST_FEE, SORT_VENUE_AZ);
        sortCombo.getSelectionModel().select(SORT_HIGHEST_RATED);
        sortCombo.valueProperty().addListener((o, a, b) -> refresh());

        searchField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            searchBox.getStyleClass().remove("search-box-focused");
            if (isFocused) {
                searchBox.getStyleClass().add("search-box-focused");
            }
        });

        workingBidetToggle.selectedProperty().addListener((o, a, b) -> refresh());
        freeToggle.selectedProperty().addListener((o, a, b) -> refresh());
        pwdToggle.selectedProperty().addListener((o, a, b) -> refresh());
        tissueToggle.selectedProperty().addListener((o, a, b) -> refresh());
        searchField.textProperty().addListener((o, a, newVal) -> {
            boolean hasText = newVal != null && !newVal.isEmpty();
            clearSearchBtn.setVisible(hasText);
            clearSearchBtn.setManaged(hasText);
            refresh();
        });
    }

    @Override
    public void onShow() {
        refresh();
    }

    @FXML
    private void handleClearSearch() {
        searchField.clear();
        searchField.requestFocus();
    }

    @FXML
    private void handleReset() {
        workingBidetToggle.setSelected(false);
        freeToggle.setSelected(false);
        pwdToggle.setSelected(false);
        tissueToggle.setSelected(false);
        sortCombo.getSelectionModel().select(SORT_HIGHEST_RATED);
        searchField.clear();
        refresh();
    }

    private void refresh() {
        try {
            List<Restroom> raw = context.getRestroomService().findEmergency(
                    workingBidetToggle.isSelected(),
                    freeToggle.isSelected(),
                    pwdToggle.isSelected(),
                    tissueToggle.isSelected(),
                    searchField.getText()
            );
            List<Restroom> sorted = applySort(raw);
            renderCards(sorted);
        } catch (SQLException e) {
            shell.setStatus("Failed to load emergency results: " + e.getMessage());
        }
    }

    private List<Restroom> applySort(List<Restroom> input) {
        List<Restroom> list = new ArrayList<>(input);
        String mode = sortCombo.getValue();
        if (SORT_MOST_REVIEWED.equals(mode)) {
            list.sort(Comparator.comparingInt(Restroom::reviewCount).reversed()
                    .thenComparing(Comparator.comparingDouble(Restroom::weightedScore).reversed()));
        } else if (SORT_LOWEST_FEE.equals(mode)) {
            list.sort(Comparator.comparingDouble(Restroom::accessFeePhp)
                    .thenComparing(Comparator.comparingDouble(Restroom::weightedScore).reversed()));
        } else if (SORT_VENUE_AZ.equals(mode)) {
            list.sort(Comparator.comparing(r -> r.venueName() != null ? r.venueName().toLowerCase() : ""));
        } else {
            list.sort(Comparator.comparingDouble(Restroom::weightedScore).reversed()
                    .thenComparing(Comparator.comparingInt(Restroom::reviewCount).reversed()));
        }
        return list;
    }

    private void renderCards(List<Restroom> results) {
        cardsContainer.getChildren().clear();
        resultCountLabel.setText(results.size() + " restroom" + (results.size() == 1 ? "" : "s"));

        if (results.isEmpty()) {
            VBox emptyBox = new VBox(8);
            emptyBox.getStyleClass().add("card");
            Label title = new Label("No matching restrooms found");
            title.getStyleClass().add("card-title");
            Label hint = new Label("Try toggling off a filter chip, clearing your search query, or submitting a new restroom.");
            hint.getStyleClass().add("text-muted");
            hint.setWrapText(true);
            emptyBox.getChildren().addAll(title, hint);
            cardsContainer.getChildren().add(emptyBox);
            return;
        }

        for (Restroom r : results) {
            cardsContainer.getChildren().add(createCard(r));
        }
    }

    private HBox createCard(Restroom r) {
        HBox card = new HBox(18);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("restroom-card");
        card.setOnMouseClicked(e -> shell.openRestroomDetail(r.id()));

        // Left Zone: Venue Title, Location Subtitle, Quick-Glance Amenity Micro-Chips
        VBox leftCol = new VBox(6);
        HBox.setHgrow(leftCol, Priority.ALWAYS);

        Label venueLabel = new Label(r.displayLabel());
        venueLabel.getStyleClass().add("card-title-lg");
        venueLabel.setWrapText(true);

        String subtitle = String.format("%s, %s · %s · %s",
                r.venueCity(),
                r.venueProvince(),
                formatCategory(r.venueCategory()),
                r.genderAccess().getLabel());
        Label locationLabel = new Label(subtitle);
        locationLabel.getStyleClass().add("text-muted");
        locationLabel.setWrapText(true);

        FlowPane amenityBar = new FlowPane(6, 6);
        amenityBar.setAlignment(Pos.CENTER_LEFT);

        // Fee chip (distinct accent for Free vs amber for Paid)
        Label feeChip = new Label(r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp()));
        feeChip.getStyleClass().addAll("amenity-chip", r.isFree() ? "amenity-chip-free" : "amenity-chip-paid");
        amenityBar.getChildren().add(feeChip);

        if (r.pwdAccessible()) {
            amenityBar.getChildren().add(amenityChip("PWD"));
        }
        if (r.hasTissue()) {
            amenityBar.getChildren().add(amenityChip("Tissue"));
        }
        if (r.hasSoap()) {
            amenityBar.getChildren().add(amenityChip("Soap"));
        }
        if (r.hasWorkingLock()) {
            amenityBar.getChildren().add(amenityChip("Lock"));
        }
        if (r.hasAircon()) {
            amenityBar.getChildren().add(amenityChip("Aircon"));
        }

        Label reviewChip = new Label(r.reviewCount() + (r.reviewCount() == 1 ? " review" : " reviews"));
        reviewChip.getStyleClass().addAll("amenity-chip", "amenity-chip-muted");
        amenityBar.getChildren().add(reviewChip);

        leftCol.getChildren().addAll(venueLabel, locationLabel, amenityBar);

        // Right Zone: Consistently Aligned Semantic Status Badges + Low-Noise Action
        VBox rightCol = new VBox(8);
        rightCol.setAlignment(Pos.CENTER_RIGHT);
        rightCol.setMinWidth(Region.USE_PREF_SIZE);

        HBox badgeCluster = new HBox(7);
        badgeCluster.setAlignment(Pos.CENTER_RIGHT);

        Label bidetPill = new Label(r.bidetStatus().getLabel());
        bidetPill.getStyleClass().addAll("pill", UiIcons.pillClassForBidet(r.bidetStatus()));

        String scoreText = r.reviewCount() > 0
                ? String.format("★ %.2f · %s", r.weightedScore(), r.badge())
                : "Unrated";
        Label scorePill = new Label(scoreText);
        scorePill.getStyleClass().addAll("pill", UiIcons.pillClassForScore(r.weightedScore(), r.badge()));

        Label statusPill = new Label(r.verificationStatus().getLabel());
        statusPill.getStyleClass().addAll("pill", UiIcons.pillClassForVerification(r.verificationStatus()));

        badgeCluster.getChildren().addAll(bidetPill, scorePill, statusPill);

        Button inspectBtn = new Button("Inspect →");
        inspectBtn.getStyleClass().add("btn-ghost-accent");
        inspectBtn.setOnAction(e -> {
            e.consume();
            shell.openRestroomDetail(r.id());
        });

        rightCol.getChildren().addAll(badgeCluster, inspectBtn);

        card.getChildren().addAll(leftCol, rightCol);
        return card;
    }

    private Label amenityChip(String text) {
        Label lbl = new Label("✓ " + text);
        lbl.getStyleClass().add("amenity-chip");
        return lbl;
    }

    private String formatCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Venue";
        }
        String lower = raw.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
