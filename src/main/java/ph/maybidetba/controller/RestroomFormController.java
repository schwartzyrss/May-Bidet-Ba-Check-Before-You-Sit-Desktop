package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.BidetType;
import ph.maybidetba.model.GenderAccess;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.Venue;
import ph.maybidetba.util.AlertUtil;
import ph.maybidetba.util.MediaStorageUtil;
import ph.maybidetba.util.ValidationUtil;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class RestroomFormController implements ViewController {

    @FXML private Label formModeTitle;
    @FXML private RadioButton rbExistingVenue;
    @FXML private RadioButton rbNewVenue;
    @FXML private VBox existingVenueBox;
    @FXML private ComboBox<Venue> existingVenueCombo;
    @FXML private VBox newVenueBox;
    @FXML private TextField venueNameField;
    @FXML private ComboBox<String> venueCategoryCombo;
    @FXML private TextField venueCityField;
    @FXML private TextField venueProvinceField;
    @FXML private TextField venueAddressField;
    @FXML private Label duplicateWarningLabel;

    @FXML private ImageView photoPreview;
    @FXML private Label photoPathLabel;

    @FXML private TextField buildingWingField;
    @FXML private TextField floorField;
    @FXML private TextField landmarkField;
    @FXML private ComboBox<GenderAccess> genderAccessCombo;
    @FXML private ComboBox<BidetStatus> bidetStatusCombo;
    @FXML private ComboBox<BidetType> bidetTypeCombo;
    @FXML private CheckBox freeCheck;
    @FXML private TextField feeField;
    @FXML private CheckBox pwdCheck;
    @FXML private CheckBox tissueCheck;
    @FXML private CheckBox soapCheck;
    @FXML private CheckBox lockCheck;
    @FXML private CheckBox airconCheck;
    @FXML private Button saveButton;

    private AppContext context;
    private MainShellController shell;
    private Restroom editingRestroom;
    private String attachedPhotoPath;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        venueCategoryCombo.getItems().setAll("MALL", "CAFE", "EXPRESSWAY", "CAMPUS", "HOTEL", "TERMINAL", "PUBLIC");
        venueCategoryCombo.getSelectionModel().select("MALL");

        genderAccessCombo.getItems().setAll(GenderAccess.values());
        genderAccessCombo.getSelectionModel().select(GenderAccess.BOTH_SEPARATE);

        bidetStatusCombo.getItems().setAll(BidetStatus.values());
        bidetStatusCombo.getSelectionModel().select(BidetStatus.WORKING);

        bidetTypeCombo.getItems().setAll(BidetType.values());
        bidetTypeCombo.getSelectionModel().select(BidetType.STAINLESS_SPRAY);

        rbExistingVenue.selectedProperty().addListener((o, a, isExisting) -> toggleVenueMode(isExisting));
        freeCheck.selectedProperty().addListener((o, a, isFree) -> {
            feeField.setDisable(isFree);
            if (isFree) {
                feeField.setText("0");
            }
        });
    }

    @Override
    public void onShow() {
        loadVenues();
    }

    private void loadVenues() {
        try {
            List<Venue> venues = context.getRestroomService().findAllVenues();
            existingVenueCombo.getItems().setAll(venues);
            if (!venues.isEmpty() && existingVenueCombo.getSelectionModel().getSelectedItem() == null) {
                existingVenueCombo.getSelectionModel().selectFirst();
            }
            if (venues.isEmpty()) {
                rbNewVenue.setSelected(true);
            }
        } catch (SQLException e) {
            shell.setStatus("Failed to load venues: " + e.getMessage());
        }
    }

    private void toggleVenueMode(boolean isExisting) {
        existingVenueBox.setVisible(isExisting);
        existingVenueBox.setManaged(isExisting);
        newVenueBox.setVisible(!isExisting);
        newVenueBox.setManaged(!isExisting);
    }

    public void resetForNew() {
        editingRestroom = null;
        formModeTitle.setText("1. Venue Information (New Submission)");
        saveButton.setText("Submit Restroom");
        buildingWingField.clear();
        floorField.clear();
        landmarkField.clear();
        genderAccessCombo.getSelectionModel().select(GenderAccess.BOTH_SEPARATE);
        bidetStatusCombo.getSelectionModel().select(BidetStatus.WORKING);
        bidetTypeCombo.getSelectionModel().select(BidetType.STAINLESS_SPRAY);
        freeCheck.setSelected(true);
        feeField.setText("0");
        pwdCheck.setSelected(false);
        tissueCheck.setSelected(false);
        soapCheck.setSelected(true);
        lockCheck.setSelected(true);
        airconCheck.setSelected(false);
        duplicateWarningLabel.setText("");
        handleClearPhoto();
        loadVenues();
    }

    public void loadForEdit(long restroomId) {
        loadVenues();
        try {
            Optional<Restroom> opt = context.getRestroomService().findById(restroomId);
            if (opt.isEmpty()) {
                resetForNew();
                return;
            }
            editingRestroom = opt.get();
            formModeTitle.setText("1. Venue Information (Editing #" + editingRestroom.id() + ")");
            saveButton.setText("Save Changes");

            rbExistingVenue.setSelected(true);
            existingVenueCombo.getItems().stream()
                    .filter(v -> v.id() == editingRestroom.venueId())
                    .findFirst()
                    .ifPresent(v -> existingVenueCombo.getSelectionModel().select(v));

            buildingWingField.setText(editingRestroom.buildingWing() != null ? editingRestroom.buildingWing() : "");
            floorField.setText(editingRestroom.floorLevel());
            landmarkField.setText(editingRestroom.landmarkHint());
            genderAccessCombo.getSelectionModel().select(editingRestroom.genderAccess());
            bidetStatusCombo.getSelectionModel().select(editingRestroom.bidetStatus());
            bidetTypeCombo.getSelectionModel().select(editingRestroom.bidetType());
            freeCheck.setSelected(editingRestroom.isFree());
            feeField.setText(String.valueOf(editingRestroom.accessFeePhp()));
            pwdCheck.setSelected(editingRestroom.pwdAccessible());
            tissueCheck.setSelected(editingRestroom.hasTissue());
            soapCheck.setSelected(editingRestroom.hasSoap());
            lockCheck.setSelected(editingRestroom.hasWorkingLock());
            airconCheck.setSelected(editingRestroom.hasAircon());

            attachedPhotoPath = editingRestroom.photoPath();
            updatePhotoPreview();
        } catch (SQLException e) {
            AlertUtil.showError("Load Error", e.getMessage());
        }
    }

    @FXML
    private void handleCheckDuplicate() {
        try {
            List<Venue> matches = context.getRestroomService()
                    .findPotentialDuplicateVenues(venueNameField.getText(), venueCityField.getText());
            if (matches.isEmpty()) {
                duplicateWarningLabel.setStyle("-fx-text-fill: #0F766E; -fx-font-weight: bold;");
                duplicateWarningLabel.setText("No duplicate venue found.");
            } else {
                Venue first = matches.get(0);
                duplicateWarningLabel.setStyle("-fx-text-fill: #B45309; -fx-font-weight: bold;");
                duplicateWarningLabel.setText("Possible duplicate: " + first.name() + " (" + first.cityMunicipality() + ")");
            }
        } catch (SQLException e) {
            AlertUtil.showError("Duplicate Check Error", e.getMessage());
        }
    }

    @FXML
    private void handleAttachPhoto() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select Restroom Photo");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Image Files", "*.png", "*.jpg", "*.jpeg"));
        File file = chooser.showOpenDialog(photoPreview.getScene().getWindow());
        if (file != null) {
            try {
                attachedPhotoPath = MediaStorageUtil.storePhoto(file);
                updatePhotoPreview();
            } catch (IOException e) {
                AlertUtil.showError("Photo Error", "Could not copy photo: " + e.getMessage());
            }
        }
    }

    @FXML
    private void handleClearPhoto() {
        attachedPhotoPath = null;
        photoPreview.setImage(null);
        photoPathLabel.setText("No photo attached");
    }

    private void updatePhotoPreview() {
        File resolved = MediaStorageUtil.resolvePhoto(attachedPhotoPath);
        if (resolved != null) {
            photoPreview.setImage(new Image(resolved.toURI().toString()));
            photoPathLabel.setText(attachedPhotoPath);
            return;
        }
        photoPreview.setImage(null);
        photoPathLabel.setText("No photo attached");
    }

    @FXML
    private void handleReset() {
        resetForNew();
    }

    @FXML
    private void handleSave() {
        try {
            long venueId;
            if (rbExistingVenue.isSelected()) {
                Venue selected = existingVenueCombo.getValue();
                if (selected == null) {
                    AlertUtil.showWarning("Validation", "Please select an existing venue or switch to Register New Venue.");
                    return;
                }
                venueId = selected.id();
            } else {
                String vName = venueNameField.getText();
                String vCity = venueCityField.getText();
                String vProv = venueProvinceField.getText();
                if (ValidationUtil.isBlank(vName) || ValidationUtil.isBlank(vCity) || ValidationUtil.isBlank(vProv)) {
                    AlertUtil.showWarning("Validation", "Venue Name, City/Municipality, and Province/Region are required.");
                    return;
                }
                List<Venue> dupes = context.getRestroomService().findPotentialDuplicateVenues(vName, vCity);
                if (!dupes.isEmpty()) {
                    Venue dupe = dupes.get(0);
                    boolean reuse = AlertUtil.confirm("Possible Duplicate Venue Detected",
                            "Found existing venue: \"" + dupe.name() + "\" in " + dupe.cityMunicipality()
                                    + ".\n\nClick OK to reuse this existing venue, or Cancel to go back.");
                    if (reuse) {
                        venueId = dupe.id();
                    } else {
                        return;
                    }
                } else {
                    Venue created = context.getRestroomService().createVenue(
                            vName, venueCategoryCombo.getValue(), vCity, vProv, venueAddressField.getText());
                    venueId = created.id();
                }
            }

            double fee = freeCheck.isSelected() ? 0.0 : Double.parseDouble(feeField.getText().trim());
            Restroom saved;
            if (editingRestroom == null) {
                saved = context.getRestroomService().submitRestroom(
                        venueId, buildingWingField.getText(), floorField.getText(), landmarkField.getText(),
                        genderAccessCombo.getValue(), bidetStatusCombo.getValue(), bidetTypeCombo.getValue(),
                        fee, tissueCheck.isSelected(), soapCheck.isSelected(), lockCheck.isSelected(),
                        airconCheck.isSelected(), pwdCheck.isSelected(), attachedPhotoPath,
                        context.getSessionContext().getCurrentUser()
                );
                shell.setStatus("Submitted new restroom: " + saved.displayLabel()
                        + " [" + saved.verificationStatus().getLabel() + "]");
            } else {
                saved = context.getRestroomService().updateRestroom(
                        editingRestroom, venueId, buildingWingField.getText(), floorField.getText(), landmarkField.getText(),
                        genderAccessCombo.getValue(), bidetStatusCombo.getValue(), bidetTypeCombo.getValue(),
                        fee, tissueCheck.isSelected(), soapCheck.isSelected(), lockCheck.isSelected(),
                        airconCheck.isSelected(), pwdCheck.isSelected(), attachedPhotoPath,
                        context.getSessionContext().getCurrentUser()
                );
                shell.setStatus("Updated restroom: " + saved.displayLabel());
            }
            shell.openRestroomDetail(saved.id());
        } catch (NumberFormatException nfe) {
            AlertUtil.showWarning("Invalid Fee", "Please enter a valid numeric fee amount.");
        } catch (Exception e) {
            AlertUtil.showError("Save Error", e.getMessage());
        }
    }
}
