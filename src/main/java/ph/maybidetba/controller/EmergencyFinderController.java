package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.User;
import ph.maybidetba.util.UiIcons;
import ph.maybidetba.util.VerdictFormatter;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class EmergencyFinderController implements ViewController {

    private static final String ALL_CITIES = "All Cities";
    private static final String SORT_HIGHEST_RATED = "Highest Rated";
    private static final String SORT_MOST_REVIEWED = "Most Reviewed";
    private static final String SORT_LOWEST_FEE = "Lowest Fee";
    private static final String SORT_VENUE_AZ = "Venue A–Z";

    @FXML private HBox searchBox;
    @FXML private StackPane searchIconHolder;
    @FXML private TextField searchField;
    @FXML private Button clearSearchBtn;
    @FXML private ComboBox<String> cityCombo;
    @FXML private ComboBox<String> sortCombo;
    @FXML private Label resultCountLabel;

    @FXML private ToggleButton workingBidetToggle;
    @FXML private ToggleButton favoritesToggle;
    @FXML private ToggleButton freeToggle;
    @FXML private ToggleButton pwdToggle;
    @FXML private ToggleButton tissueToggle;
    @FXML private VBox cardsContainer;

    private AppContext context;
    private MainShellController shell;
    private boolean updatingCities = false;
    private Set<Long> favoriteIds = new HashSet<>();

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        searchIconHolder.getChildren().setAll(UiIcons.icon(UiIcons.SEARCH, 15, "search-icon"));
        workingBidetToggle.setGraphic(UiIcons.icon(UiIcons.DROPLET, 13, "chip-icon"));
        favoritesToggle.setGraphic(UiIcons.icon(UiIcons.STAR, 13, "chip-icon"));
        freeToggle.setGraphic(UiIcons.icon(UiIcons.FREE_TAG, 13, "chip-icon"));
        pwdToggle.setGraphic(UiIcons.icon(UiIcons.ACCESSIBLE, 13, "chip-icon"));
        tissueToggle.setGraphic(UiIcons.icon(UiIcons.TISSUE, 13, "chip-icon"));

        cityCombo.getItems().setAll(ALL_CITIES);
        cityCombo.getSelectionModel().select(ALL_CITIES);
        cityCombo.valueProperty().addListener((o, a, b) -> {
            if (!updatingCities) {
                refresh();
            }
        });

        sortCombo.getItems().setAll(SORT_HIGHEST_RATED, SORT_MOST_REVIEWED, SORT_LOWEST_FEE, SORT_VENUE_AZ);
        String savedSort = context.getAppPreferences().getEmergencySortMode();
        sortCombo.getSelectionModel().select(sortCombo.getItems().contains(savedSort) ? savedSort : SORT_HIGHEST_RATED);
        sortCombo.valueProperty().addListener((o, a, newSort) -> {
            if (newSort != null) {
                context.getAppPreferences().setEmergencySortMode(newSort);
            }
            refresh();
        });

        searchField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            searchBox.getStyleClass().remove("search-box-focused");
            if (isFocused) {
                searchBox.getStyleClass().add("search-box-focused");
            }
        });

        workingBidetToggle.selectedProperty().addListener((o, a, b) -> refresh());
        favoritesToggle.selectedProperty().addListener((o, a, b) -> refresh());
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
        boolean canContrib = context.getSessionContext().canContribute();
        favoritesToggle.setVisible(canContrib);
        favoritesToggle.setManaged(canContrib);
        if (!canContrib && favoritesToggle.isSelected()) {
            favoritesToggle.setSelected(false);
        }
        loadCities();
        loadFavorites();
        refresh();
    }

    @Override
    public void focusSearch() {
        searchField.requestFocus();
        searchField.selectAll();
    }

    @Override
    public boolean handleEscape() {
        if (searchField.isFocused() && !searchField.getText().isEmpty()) {
            searchField.clear();
            return true;
        }
        return false;
    }

    private void loadCities() {
        try {
            updatingCities = true;
            String previous = cityCombo.getValue();
            List<String> items = new ArrayList<>();
            items.add(ALL_CITIES);
            items.addAll(context.getRestroomService().findDistinctCities());
            cityCombo.getItems().setAll(items);
            if (previous != null && items.contains(previous)) {
                cityCombo.getSelectionModel().select(previous);
            } else {
                cityCombo.getSelectionModel().select(ALL_CITIES);
            }
        } catch (SQLException ignored) {
        } finally {
            updatingCities = false;
        }
    }

    private void loadFavorites() {
        User current = context.getSessionContext().getCurrentUser();
        if (current == null) {
            favoriteIds = new HashSet<>();
            return;
        }
        try {
            favoriteIds = context.getFavoriteDao().findFavoriteRestroomIds(current.id());
        } catch (SQLException ignored) {
            favoriteIds = new HashSet<>();
        }
    }

    @FXML
    private void handleClearSearch() {
        searchField.clear();
        searchField.requestFocus();
    }

    @FXML
    private void handleReset() {
        workingBidetToggle.setSelected(false);
        favoritesToggle.setSelected(false);
        freeToggle.setSelected(false);
        pwdToggle.setSelected(false);
        tissueToggle.setSelected(false);
        cityCombo.getSelectionModel().select(ALL_CITIES);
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

            String selectedCity = cityCombo.getValue();
            boolean filterCity = selectedCity != null && !ALL_CITIES.equals(selectedCity);
            boolean onlyFavorites = favoritesToggle.isSelected();

            List<Restroom> filtered = new ArrayList<>();
            for (Restroom r : raw) {
                if (filterCity && (r.venueCity() == null || !r.venueCity().equalsIgnoreCase(selectedCity))) {
                    continue;
                }
                if (onlyFavorites && !favoriteIds.contains(r.id())) {
                    continue;
                }
                filtered.add(r);
            }

            renderCards(applySort(filtered));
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
            Label hint = new Label(favoritesToggle.isSelected()
                    ? "You haven't starred any matching restrooms yet. Click ☆ on any restroom card to bookmark it."
                    : "Try toggling off a filter chip, selecting All Cities, or clearing your search query.");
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
        HBox card = new HBox(0);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("restroom-card");
        card.setOnMouseClicked(e -> shell.openRestroomDetail(r.id()));

        // ZONE 1 (Left): Flat Score Block (96px wide, 3px bidet-status left stripe + 1px right divider)
        VBox scoreBlock = new VBox(4);
        scoreBlock.setAlignment(Pos.CENTER);
        scoreBlock.getStyleClass().addAll("score-block", scoreStripeClassForBidet(r));

        Label scoreNumber = new Label(r.reviewCount() > 0 ? String.format("%.2f", r.weightedScore()) : "—");
        scoreNumber.getStyleClass().add("score-block-number");

        String tierText = r.reviewCount() > 0 && r.badge() != null ? r.badge() : "Unrated";
        Label tierLabel = new Label(tierText);
        tierLabel.setWrapText(true);
        tierLabel.getStyleClass().addAll("score-block-tier", scoreTierClass(r));

        scoreBlock.getChildren().addAll(scoreNumber, tierLabel);

        // ZONE 2 (Center): Structured 3-Line Content Stack
        VBox centerCol = new VBox(6);
        centerCol.getStyleClass().add("card-center-zone");
        HBox.setHgrow(centerCol, Priority.ALWAYS);

        // Line 1: Bold Venue Name + muted Wing / Floor / Landmark
        String venueTitle = (r.venueName() != null && !r.venueName().isBlank())
                ? r.venueName()
                : "Venue #" + r.venueId();
        String wingPart = (r.buildingWing() != null && !r.buildingWing().isBlank())
                ? r.buildingWing().trim() + " · "
                : "";
        String floorLandmark = wingPart + r.floorLevel() + " · " + r.landmarkHint();

        FlowPane line1 = new FlowPane(8, 2);
        line1.setAlignment(Pos.CENTER_LEFT);
        Label venueLabel = new Label(venueTitle);
        venueLabel.getStyleClass().add("card-title-lg");
        Label wingFloorLabel = new Label(floorLandmark);
        wingFloorLabel.getStyleClass().add("text-secondary");
        wingFloorLabel.setWrapText(true);
        line1.getChildren().addAll(venueLabel, wingFloorLabel);

        // Line 2: Flat Map Pin + City, Province · Uppercase Category Tag · Fee · Gender Access
        HBox line2 = new HBox(7);
        line2.setAlignment(Pos.CENTER_LEFT);
        Label cityProvLabel = new Label(r.venueCity() + ", " + r.venueProvince());
        cityProvLabel.getStyleClass().add("text-muted");
        cityProvLabel.setGraphic(UiIcons.icon(UiIcons.MAP_PIN, 12, "card-meta-icon"));
        cityProvLabel.setGraphicTextGap(4);

        Label categoryTag = new Label(formatCategoryUpper(r.venueCategory()));
        categoryTag.getStyleClass().add("card-category-tag");

        String feeGender = (r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp()))
                + "  ·  " + r.genderAccess().getLabel();
        Label feeGenderLabel = new Label(feeGender);
        feeGenderLabel.getStyleClass().add("text-muted");

        line2.getChildren().addAll(cityProvLabel, categoryTag, feeGenderLabel);

        // Line 3: Scannable Flat Micro-Tags (Bidet Status + Amenities + Review Count)
        FlowPane amenityBar = new FlowPane(6, 5);
        amenityBar.setAlignment(Pos.CENTER_LEFT);

        Label bidetTag = new Label(r.bidetStatus().getLabel());
        bidetTag.getStyleClass().addAll("pill", UiIcons.pillClassForBidet(r.bidetStatus()));
        amenityBar.getChildren().add(bidetTag);

        if (!r.isFree()) {
            Label paidTag = new Label(String.format("PHP %.0f", r.accessFeePhp()));
            paidTag.getStyleClass().addAll("amenity-chip", "amenity-chip-paid");
            amenityBar.getChildren().add(paidTag);
        }
        if (r.pwdAccessible()) amenityBar.getChildren().add(amenityChip("PWD"));
        if (r.hasTissue()) amenityBar.getChildren().add(amenityChip("Tissue"));
        if (r.hasSoap()) amenityBar.getChildren().add(amenityChip("Soap"));
        if (r.hasWorkingLock()) amenityBar.getChildren().add(amenityChip("Lock"));
        if (r.hasAircon()) amenityBar.getChildren().add(amenityChip("AC"));

        Label reviewChip = new Label(r.reviewCount() + (r.reviewCount() == 1 ? " review" : " reviews"));
        reviewChip.getStyleClass().addAll("amenity-chip", "amenity-chip-muted");
        amenityBar.getChildren().add(reviewChip);

        centerCol.getChildren().addAll(line1, line2, amenityBar);

        // ZONE 3 (Right): Aligned Semantic Status Tag + Calm Flat Outline Action Row
        VBox rightCol = new VBox(10);
        rightCol.getStyleClass().add("card-right-zone");
        rightCol.setAlignment(Pos.CENTER_RIGHT);
        rightCol.setMinWidth(Region.USE_PREF_SIZE);

        Label statusPill = new Label(r.verificationStatus().getLabel());
        statusPill.getStyleClass().addAll("pill", UiIcons.pillClassForVerification(r.verificationStatus()));

        HBox actionRow = new HBox(6);
        actionRow.setAlignment(Pos.CENTER_RIGHT);

        if (context.getSessionContext().canContribute()) {
            boolean isFav = favoriteIds.contains(r.id());
            Button starBtn = new Button(isFav ? "★" : "☆");
            starBtn.getStyleClass().add("btn-star");
            if (isFav) {
                starBtn.getStyleClass().add("btn-star-active");
            }
            starBtn.setTooltip(new Tooltip(isFav ? "Remove from Favorites" : "Save to Favorites"));
            starBtn.setOnAction(e -> {
                e.consume();
                handleToggleFavorite(r);
            });
            actionRow.getChildren().add(starBtn);
        }

        Button copyBtn = new Button("Copy");
        copyBtn.getStyleClass().add("btn-copy-subtle");
        copyBtn.setTooltip(new Tooltip("Copy shareable verdict to clipboard"));
        copyBtn.setOnAction(e -> {
            e.consume();
            shell.copyToClipboard(
                    VerdictFormatter.formatShareableVerdict(r),
                    "Copied verdict for " + r.venueName() + " to clipboard."
            );
        });

        Button inspectBtn = new Button("Inspect & Review →");
        inspectBtn.getStyleClass().add("btn-outline-accent");
        inspectBtn.setOnAction(e -> {
            e.consume();
            shell.openRestroomDetail(r.id());
        });

        actionRow.getChildren().addAll(copyBtn, inspectBtn);
        rightCol.getChildren().addAll(statusPill, actionRow);

        card.getChildren().addAll(scoreBlock, centerCol, rightCol);
        return card;
    }

    private String scoreStripeClassForBidet(Restroom r) {
        if (r.bidetStatus() == null) return "score-block-danger";
        return switch (r.bidetStatus()) {
            case WORKING -> "score-block-ok";
            case WEAK_PRESSURE, PAY_LOUNGE_ONLY -> "score-block-warn";
            case BROKEN, NONE -> "score-block-danger";
        };
    }

    private String scoreTierClass(Restroom r) {
        if (r.reviewCount() <= 0 || r.badge() == null || "Unrated".equalsIgnoreCase(r.badge())) {
            return "score-tier-neutral";
        }
        if ("Emergency Only".equalsIgnoreCase(r.badge()) || r.weightedScore() < 2.5) {
            return "score-tier-danger";
        }
        return "score-tier-indigo";
    }

    private String formatCategoryUpper(String raw) {
        if (raw == null || raw.isBlank()) {
            return "VENUE";
        }
        return raw.replace('_', ' ').toUpperCase();
    }

    private void handleToggleFavorite(Restroom r) {
        User current = context.getSessionContext().getCurrentUser();
        if (current == null) {
            return;
        }
        try {
            boolean nowFav = context.getFavoriteDao().toggle(current.id(), r.id());
            context.getSupabaseSyncService().autoSaveFavoriteAsync(current.username(), r.id(), nowFav);
            if (nowFav) {
                favoriteIds.add(r.id());
                shell.setStatus("Starred " + r.venueName() + " in Favorites.");
            } else {
                favoriteIds.remove(r.id());
                shell.setStatus("Removed " + r.venueName() + " from Favorites.");
            }
            refresh();
        } catch (SQLException e) {
            shell.setStatus("Failed to update favorite: " + e.getMessage());
        }
    }

    private Label amenityChip(String text) {
        Label lbl = new Label("✓ " + text);
        lbl.getStyleClass().add("amenity-chip");
        return lbl;
    }
}
