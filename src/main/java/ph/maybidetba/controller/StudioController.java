package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.util.AlertUtil;

import java.io.File;
import java.sql.SQLException;
import java.util.List;

public class StudioController implements ViewController {

    @FXML private ComboBox<Restroom> cardRestroomCombo;
    @FXML private TextField cardQuoteField;
    @FXML private VBox socialCardPreview;
    @FXML private Label cardBadgeLabel;
    @FXML private Label cardVenueLabel;
    @FXML private Label cardLocationLabel;
    @FXML private Label cardScoreLabel;
    @FXML private Label cardBidetLabel;
    @FXML private Label cardMetricsLabel;
    @FXML private Label cardAmenitiesLabel;
    @FXML private Label cardQuoteLabel;

    @FXML private TextField pdfCityFilterField;
    @FXML private CheckBox pdfWorkingBidetCheck;
    @FXML private CheckBox pdfFreeOnlyCheck;
    @FXML private CheckBox pdfPwdOnlyCheck;
    @FXML private Label pdfMatchCountLabel;

    private AppContext context;
    private MainShellController shell;

    @Override
    public void init(AppContext context, MainShellController shell) {
        this.context = context;
        this.shell = shell;

        cardRestroomCombo.valueProperty().addListener((o, a, r) -> updateCardPreview(r));
        cardQuoteField.textProperty().addListener((o, a, q) -> {
            if (q == null || q.isBlank()) {
                cardQuoteLabel.setText("\"Check before you sit.\"");
            } else {
                cardQuoteLabel.setText("\"" + q.trim() + "\"");
            }
        });

        pdfCityFilterField.textProperty().addListener((o, a, b) -> updatePdfMatchCount());
        pdfWorkingBidetCheck.selectedProperty().addListener((o, a, b) -> updatePdfMatchCount());
        pdfFreeOnlyCheck.selectedProperty().addListener((o, a, b) -> updatePdfMatchCount());
        pdfPwdOnlyCheck.selectedProperty().addListener((o, a, b) -> updatePdfMatchCount());
    }

    @Override
    public void onShow() {
        try {
            List<Restroom> all = context.getRestroomService().findAll();
            cardRestroomCombo.getItems().setAll(all);
            if (!all.isEmpty()) {
                Long selectedId = context.getSessionContext().getSelectedRestroomId();
                Restroom target = selectedId == null ? all.get(0)
                        : all.stream().filter(r -> r.id() == selectedId).findFirst().orElse(all.get(0));
                cardRestroomCombo.getSelectionModel().select(target);
                updateCardPreview(target);
            }
            updatePdfMatchCount();
        } catch (SQLException e) {
            shell.setStatus("Failed to load studio data: " + e.getMessage());
        }
    }

    private void updateCardPreview(Restroom r) {
        if (r == null) {
            return;
        }
        cardBadgeLabel.setText(r.badge().toUpperCase());
        cardVenueLabel.setText(r.venueName());
        String wing = (r.buildingWing() != null && !r.buildingWing().isBlank()) ? r.buildingWing() + " • " : "";
        cardLocationLabel.setText(wing + r.floorLevel() + " (" + r.landmarkHint() + ") • " + r.venueCity() + ", " + r.venueProvince());
        cardScoreLabel.setText(String.format("%.2f", r.weightedScore()));
        cardBidetLabel.setText("Bidet: " + r.bidetStatus().getLabel());
        cardMetricsLabel.setText(String.format("Poop: %.1f  •  Clean: %.1f  •  Pressure: %.1f",
                r.avgPoopability(), r.avgCleanliness(), r.avgWaterPressure()));
        String fee = r.isFree() ? "Free" : String.format("PHP %.0f", r.accessFeePhp());
        cardAmenitiesLabel.setText(String.format("PWD: %s  •  Tissue: %s  •  Fee: %s",
                r.pwdAccessible() ? "Yes" : "No",
                r.hasTissue() ? "Yes" : "No",
                fee));
    }

    private List<Restroom> queryFilteredForPdf() throws SQLException {
        return context.getRestroomService().findEmergency(
                pdfWorkingBidetCheck.isSelected(),
                pdfFreeOnlyCheck.isSelected(),
                pdfPwdOnlyCheck.isSelected(),
                false,
                pdfCityFilterField.getText()
        );
    }

    private void updatePdfMatchCount() {
        try {
            int count = queryFilteredForPdf().size();
            pdfMatchCountLabel.setText("Matching entries: " + count);
        } catch (SQLException e) {
            pdfMatchCountLabel.setText("Matching entries: error");
        }
    }

    @FXML
    private void handleExportPng() {
        Restroom selected = cardRestroomCombo.getValue();
        if (selected == null) {
            AlertUtil.showWarning("No Restroom", "Select a restroom first.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Branded PNG Review Card");
        chooser.setInitialFileName("maybidetba_card_" + selected.id() + ".png");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG Image", "*.png"));
        File file = chooser.showSaveDialog(socialCardPreview.getScene().getWindow());
        if (file == null) {
            return;
        }
        if (!file.getName().toLowerCase().endsWith(".png")) {
            file = new File(file.getParentFile(), file.getName() + ".png");
        }
        try {
            context.getCardExportService().exportNodeAsPng(socialCardPreview, file.toPath());
            shell.setStatus("Exported PNG review card to " + file.getAbsolutePath());
            AlertUtil.showInfo("PNG Exported", "Saved branded review card to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.showError("PNG Export Error", e.getMessage());
        }
    }

    @FXML
    private void handleExportPdf() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Filtered PDF Field Guide");
        chooser.setInitialFileName("maybidetba_guide.pdf");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF Document", "*.pdf"));
        File file = chooser.showSaveDialog(socialCardPreview.getScene().getWindow());
        if (file == null) {
            return;
        }
        if (!file.getName().toLowerCase().endsWith(".pdf")) {
            file = new File(file.getParentFile(), file.getName() + ".pdf");
        }
        try {
            List<Restroom> filtered = queryFilteredForPdf();
            String summary = buildFilterSummary();
            context.getPdfGuideService().exportRestroomGuidePdf(filtered, summary, file.toPath());
            shell.setStatus("Exported PDF guide (" + filtered.size() + " entries) to " + file.getAbsolutePath());
            AlertUtil.showInfo("PDF Exported", "Saved PDF guide (" + filtered.size() + " entries) to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            AlertUtil.showError("PDF Export Error", e.getMessage());
        }
    }

    private String buildFilterSummary() {
        StringBuilder sb = new StringBuilder();
        if (pdfWorkingBidetCheck.isSelected()) sb.append("Working Bidet, ");
        if (pdfFreeOnlyCheck.isSelected()) sb.append("Free, ");
        if (pdfPwdOnlyCheck.isSelected()) sb.append("PWD, ");
        if (pdfCityFilterField.getText() != null && !pdfCityFilterField.getText().isBlank()) {
            sb.append("Query='").append(pdfCityFilterField.getText().trim()).append("', ");
        }
        if (sb.isEmpty()) return "All Active Restrooms";
        return sb.substring(0, sb.length() - 2);
    }
}
