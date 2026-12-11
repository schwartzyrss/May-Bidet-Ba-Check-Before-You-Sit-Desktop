package ph.maybidetba.controller;

import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.VerificationStatus;
import ph.maybidetba.util.DateTimeUtil;
import ph.maybidetba.util.UiIcons;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

public class RestroomDirectoryController implements ViewController {

    @FXML private Label kpiTotalLabel;
    @FXML private Label kpiCitiesLabel;
    @FXML private Label kpiWorkingPctLabel;
    @FXML private Label kpiWorkingCountLabel;
    @FXML private Label kpiVerifiedLabel;
    @FXML private Label kpiFreeLabel;
    @FXML private VBox kpiAttentionCard;
    @FXML private Label kpiAttentionLabel;

    @FXML private HBox filterBox;
    @FXML private StackPane filterIconHolder;
    @FXML private TextField filterField;
    @FXML private Button clearFilterBtn;
    @FXML private Button btnAddRestroom;

    @FXML private TableView<Restroom> directoryTable;
    @FXML private TableColumn<Restroom, String> colVenue;
    @FXML private TableColumn<Restroom, String> colCity;
    @FXML private TableColumn<Restroom, String> colRestroom;
    @FXML private TableColumn<Restroom, String> colBidet;
    @FXML private TableColumn<Restroom, Number> colScore;
    @FXML private TableColumn<Restroom, String> colBadge;
    @FXML private TableColumn<Restroom, String> colStatus;
    @FXML private TableColumn<Restroom, Number> colFlags;

    @FXML private Label drawerTitle;
    @FXML private Label drawerAddress;
    @FXML private FlowPane drawerBadgePane;
    @FXML private Label drawerBidet;
    @FXML private Label drawerFee;
    @FXML private FlowPane drawerAmenityPane;
    @FXML private Label drawerScores;
    @FXML private Label drawerVerified;
    @FXML private Label drawerNotes;
    @FXML private Button btnOpenDetail;
    @FXML private Button btnEditRestroom;

    private AppContext context;
    private MainShellController shell;
    private final ObservableList<Restroom> masterList = FXCollections.observableArrayList();
    private FilteredList<Restroom> filteredList;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        filterIconHolder.getChildren().setAll(UiIcons.icon(UiIcons.SEARCH, 15, "search-icon"));
        filterField.focusedProperty().addListener((obs, oldF, isF) -> {
            filterBox.getStyleClass().remove("search-box-focused");
            if (isF) {
                filterBox.getStyleClass().add("search-box-focused");
            }
        });

        colVenue.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().venueName()));
        colCity.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().venueCity()));
        colRestroom.setCellValueFactory(d -> new SimpleStringProperty(
                (d.getValue().buildingWing() != null && !d.getValue().buildingWing().isBlank()
                        ? d.getValue().buildingWing() + " " : "")
                        + d.getValue().floorLevel() + " (" + d.getValue().landmarkHint() + ")"));
        colBidet.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().bidetStatus().getLabel()));
        colScore.setCellValueFactory(d -> new SimpleDoubleProperty(d.getValue().weightedScore()));
        colBadge.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().badge()));
        colStatus.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().verificationStatus().getLabel()));
        colFlags.setCellValueFactory(d -> new SimpleIntegerProperty(d.getValue().openFlagCount()));

        // Semantic badge cells for rapid scanning in directory rows
        colBidet.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Restroom r = getTableRow().getItem();
                Label pill = new Label(item);
                pill.getStyleClass().addAll("pill", UiIcons.pillClassForBidet(r.bidetStatus()));
                setText(null);
                setGraphic(pill);
            }
        });

        colStatus.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Restroom r = getTableRow().getItem();
                Label pill = new Label(item);
                pill.getStyleClass().addAll("pill", UiIcons.pillClassForVerification(r.verificationStatus()));
                setText(null);
                setGraphic(pill);
            }
        });

        colScore.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Number item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                setText(item.doubleValue() > 0 ? String.format("%.2f", item.doubleValue()) : "—");
            }
        });

        filteredList = new FilteredList<>(masterList, p -> true);
        filterField.textProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasText = newVal != null && !newVal.isEmpty();
            clearFilterBtn.setVisible(hasText);
            clearFilterBtn.setManaged(hasText);

            String q = newVal == null ? "" : newVal.trim().toLowerCase();
            filteredList.setPredicate(r -> q.isEmpty()
                    || contains(r.venueName(), q)
                    || contains(r.venueCity(), q)
                    || contains(r.venueProvince(), q)
                    || contains(r.buildingWing(), q)
                    || contains(r.landmarkHint(), q)
                    || contains(r.badge(), q)
                    || contains(r.floorLevel(), q));
        });

        SortedList<Restroom> sorted = new SortedList<>(filteredList);
        sorted.comparatorProperty().bind(directoryTable.comparatorProperty());
        directoryTable.setItems(sorted);

        directoryTable.getSelectionModel().selectedItemProperty().addListener((obs, o, selected) -> updateDrawer(selected));
    }

    @Override
    public void onShow() {
        boolean canContrib = context.getSessionContext().canContribute();
        btnAddRestroom.setVisible(canContrib);
        btnAddRestroom.setManaged(canContrib);
        btnEditRestroom.setVisible(canContrib);
        btnEditRestroom.setManaged(canContrib);

        try {
            List<Restroom> all = context.getRestroomService().findAll();
            masterList.setAll(all);
            updateKpiStrip(all);
            if (!all.isEmpty() && directoryTable.getSelectionModel().getSelectedItem() == null) {
                directoryTable.getSelectionModel().selectFirst();
            }
        } catch (SQLException e) {
            shell.setStatus("Failed to load directory: " + e.getMessage());
        }
    }

    @Override
    public void focusSearch() {
        filterField.requestFocus();
        filterField.selectAll();
    }

    @Override
    public boolean handleEscape() {
        if (filterField.isFocused() && !filterField.getText().isEmpty()) {
            filterField.clear();
            return true;
        }
        return false;
    }

    private void updateKpiStrip(List<Restroom> all) throws SQLException {
        List<Restroom> active = all.stream()
                .filter(r -> r.verificationStatus() != VerificationStatus.ARCHIVED)
                .toList();
        int total = active.size();
        long cities = active.stream()
                .map(Restroom::venueCity)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toLowerCase)
                .distinct()
                .count();
        long working = active.stream().filter(r -> r.bidetStatus() == BidetStatus.WORKING).count();
        long verified = active.stream().filter(r -> r.verificationStatus() == VerificationStatus.VERIFIED).count();
        long free = active.stream().filter(Restroom::isFree).count();
        int workingPct = total == 0 ? 0 : (int) Math.round((working * 100.0) / total);
        int attention = context.getModerationService().getTotalActionableQueueCount();

        kpiTotalLabel.setText(String.valueOf(total));
        kpiCitiesLabel.setText(cities + (cities == 1 ? " city covered" : " cities covered"));
        kpiWorkingPctLabel.setText(workingPct + "%");
        kpiWorkingCountLabel.setText(working + " of " + total + " working");
        kpiVerifiedLabel.setText(String.valueOf(verified));
        kpiFreeLabel.setText(free + " free entry");
        kpiAttentionLabel.setText(String.valueOf(attention));
    }

    @FXML
    private void handleOpenModeration() {
        if (context.getSessionContext().canModerate()) {
            shell.navigateTo(MainShellController.ViewKey.MODERATION);
        } else {
            shell.setStatus("Moderation Queue requires Moderator or Admin role.");
        }
    }

    private void updateDrawer(Restroom r) {
        drawerBadgePane.getChildren().clear();
        drawerAmenityPane.getChildren().clear();

        if (r == null) {
            drawerTitle.setText("Select a restroom");
            drawerAddress.setText("Click any row in the directory to inspect details.");
            drawerBidet.setText("Bidet: —");
            drawerFee.setText("Fee: —");
            drawerScores.setText("Score Breakdown: —");
            drawerVerified.setText("Last Verified: —");
            drawerNotes.setText("");
            btnOpenDetail.setDisable(true);
            btnEditRestroom.setDisable(true);
            return;
        }
        drawerTitle.setText(r.displayLabel());
        drawerAddress.setText(r.venueAddress() + " (" + r.venueCity() + ", " + r.venueProvince() + ")");

        Label bidetPill = new Label(r.bidetStatus().getLabel());
        bidetPill.getStyleClass().addAll("pill", UiIcons.pillClassForBidet(r.bidetStatus()));
        Label statusPill = new Label(r.verificationStatus().getLabel());
        statusPill.getStyleClass().addAll("pill", UiIcons.pillClassForVerification(r.verificationStatus()));
        Label scorePill = new Label(r.reviewCount() > 0 ? String.format("★ %.2f · %s", r.weightedScore(), r.badge()) : "Unrated");
        scorePill.getStyleClass().addAll("pill", UiIcons.pillClassForScore(r.weightedScore(), r.badge()));
        drawerBadgePane.getChildren().addAll(bidetPill, scorePill, statusPill);

        drawerBidet.setText("Type: " + (r.bidetType() != null ? r.bidetType().getLabel() : "Unspecified"));
        drawerFee.setText("Access: " + (r.isFree() ? "Free" : String.format("PHP %.2f", r.accessFeePhp()))
                + " · " + r.genderAccess().getLabel());

        if (r.pwdAccessible()) drawerAmenityPane.getChildren().add(chip("✓ PWD"));
        if (r.hasTissue()) drawerAmenityPane.getChildren().add(chip("✓ Tissue"));
        if (r.hasSoap()) drawerAmenityPane.getChildren().add(chip("✓ Soap"));
        if (r.hasWorkingLock()) drawerAmenityPane.getChildren().add(chip("✓ Lock"));
        if (r.hasAircon()) drawerAmenityPane.getChildren().add(chip("✓ Aircon"));

        drawerScores.setText(String.format("Poopability %.1f · Cleanliness %.1f · Pressure %.1f (%d reviews)",
                r.avgPoopability(), r.avgCleanliness(), r.avgWaterPressure(), r.reviewCount()));
        drawerVerified.setText("Last Verified: " + DateTimeUtil.formatDateOnly(r.lastVerifiedAt()));
        drawerNotes.setText("Landmark: " + r.landmarkHint());
        btnOpenDetail.setDisable(false);
        btnEditRestroom.setDisable(false);
    }

    private Label chip(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("amenity-chip");
        return l;
    }

    @FXML
    private void handleClearFilter() {
        filterField.clear();
        filterField.requestFocus();
    }

    @FXML
    private void handleOpenDetail() {
        Restroom selected = directoryTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            shell.openRestroomDetail(selected.id());
        }
    }

    @FXML
    private void handleEdit() {
        Restroom selected = directoryTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            shell.openEditRestroom(selected.id());
        }
    }

    @FXML
    private void handleAddNew() {
        shell.openNewRestroomForm();
    }

    private boolean contains(String source, String query) {
        return source != null && source.toLowerCase().contains(query);
    }
}
