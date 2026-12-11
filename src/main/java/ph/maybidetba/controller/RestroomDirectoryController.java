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
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.util.DateTimeUtil;

import java.sql.SQLException;
import java.util.List;

public class RestroomDirectoryController implements ViewController {

    @FXML private TextField filterField;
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
    @FXML private Label drawerBidet;
    @FXML private Label drawerFee;
    @FXML private Label drawerAmenities;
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

        filteredList = new FilteredList<>(masterList, p -> true);
        filterField.textProperty().addListener((obs, oldVal, newVal) -> {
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
        try {
            List<Restroom> all = context.getRestroomService().findAll();
            masterList.setAll(all);
            if (!all.isEmpty() && directoryTable.getSelectionModel().getSelectedItem() == null) {
                directoryTable.getSelectionModel().selectFirst();
            }
        } catch (SQLException e) {
            shell.setStatus("Failed to load directory: " + e.getMessage());
        }
    }

    private void updateDrawer(Restroom r) {
        if (r == null) {
            drawerTitle.setText("Select a restroom");
            drawerAddress.setText("Click any row in the directory to inspect details.");
            btnOpenDetail.setDisable(true);
            btnEditRestroom.setDisable(true);
            return;
        }
        drawerTitle.setText(r.displayLabel());
        drawerAddress.setText(r.venueAddress() + " (" + r.venueCity() + ", " + r.venueProvince() + ")");
        drawerBidet.setText("Bidet: " + r.bidetStatus().getLabel()
                + (r.bidetType() != null ? " [" + r.bidetType().getLabel() + "]" : ""));
        drawerFee.setText("Fee: " + (r.isFree() ? "Free" : String.format("PHP %.2f", r.accessFeePhp()))
                + " • " + r.genderAccess().getLabel());
        drawerAmenities.setText(String.format("Amenities: PWD=%s, Tissue=%s, Soap=%s, Lock=%s, Aircon=%s",
                r.pwdAccessible() ? "Yes" : "No",
                r.hasTissue() ? "Yes" : "No",
                r.hasSoap() ? "Yes" : "No",
                r.hasWorkingLock() ? "Yes" : "No",
                r.hasAircon() ? "Yes" : "No"));
        drawerScores.setText(String.format("Weighted: %.2f (%s) | Poop: %.1f | Clean: %.1f | Pressure: %.1f (%d reviews)",
                r.weightedScore(), r.badge(), r.avgPoopability(),
                r.avgCleanliness(), r.avgWaterPressure(), r.reviewCount()));
        drawerVerified.setText("Verification: " + r.verificationStatus().getLabel()
                + " (Last Verified: " + DateTimeUtil.formatDateOnly(r.lastVerifiedAt()) + ")");
        drawerNotes.setText("Landmark: " + r.landmarkHint());
        btnOpenDetail.setDisable(false);
        btnEditRestroom.setDisable(false);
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
