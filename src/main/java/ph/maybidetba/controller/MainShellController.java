package ph.maybidetba.controller;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.User;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainShellController {

    public enum ViewKey {
        EMERGENCY("/fxml/emergency_finder.fxml", "Emergency Finder", "Filter fast by Working Bidet, Free, PWD, Tissue, and City/Venue"),
        DIRECTORY("/fxml/restroom_directory.fxml", "Restroom Directory", "Sortable master directory with quick detail drawer"),
        DETAIL("/fxml/restroom_detail.fxml", "Restroom Detail & Field Reviews", "Weighted score breakdown, citizen reviews, and issue flagging"),
        FORM("/fxml/restroom_form.fxml", "Add / Edit Restroom", "Submit new restrooms with duplicate venue check and photo attachment"),
        MODERATION("/fxml/moderation_queue.fxml", "Moderation Queue", "Role-gated approval of pending submissions and open status flags"),
        STUDIO("/fxml/studio.fxml", "Social Card & Guide Studio", "Export branded PNG review cards and filtered PDF field guides"),
        SETTINGS("/fxml/settings.fxml", "Settings & Data Manager", "SQLite backup/restore, CSV export, and audit log");

        final String fxmlPath;
        final String title;
        final String subtitle;

        ViewKey(String fxmlPath, String title, String subtitle) {
            this.fxmlPath = fxmlPath;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    @FXML private Button navEmergency;
    @FXML private Button navDirectory;
    @FXML private Button navDetail;
    @FXML private Button navForm;
    @FXML private Button navModeration;
    @FXML private Button navStudio;
    @FXML private Button navSettings;

    @FXML private Label headerTitleLabel;
    @FXML private Label headerSubtitleLabel;
    @FXML private Button themeToggleButton;
    @FXML private ComboBox<User> userSwitcherCombo;
    @FXML private StackPane contentContainer;
    @FXML private Label statusLabel;
    @FXML private Label freshnessBannerLabel;
    @FXML private Label sidebarDbLabel;

    private AppContext context;
    private Scene scene;
    private final Map<ViewKey, Node> viewCache = new HashMap<>();
    private final Map<ViewKey, ViewController> controllerCache = new HashMap<>();
    private Map<ViewKey, Button> navButtons;
    private ViewKey currentViewKey;

    public void init(AppContext context, Scene scene, int staleCount, boolean seededDemo) {
        this.context = context;
        this.scene = scene;
        this.navButtons = Map.of(
                ViewKey.EMERGENCY, navEmergency,
                ViewKey.DIRECTORY, navDirectory,
                ViewKey.DETAIL, navDetail,
                ViewKey.FORM, navForm,
                ViewKey.MODERATION, navModeration,
                ViewKey.STUDIO, navStudio,
                ViewKey.SETTINGS, navSettings
        );

        sidebarDbLabel.setText("SQLite: " + context.getDatabaseManager().getDbFilePath().toString());
        loadUsersIntoSwitcher();
        userSwitcherCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                context.getSessionContext().setCurrentUser(newVal);
                setStatus("Switched active account to " + newVal.displayName() + " [" + newVal.role().getLabel() + "]");
                ViewController active = getActiveController();
                if (active != null) {
                    active.onShow();
                }
            }
        });

        if (staleCount > 0) {
            freshnessBannerLabel.setText("Freshness Sweep: " + staleCount + " restroom(s) marked NEEDS_RECHECK (>180d)");
        }
        if (seededDemo) {
            setStatus("Demo Philippine mall & expressway entries loaded (--seed-demo).");
        }

        navigateTo(ViewKey.EMERGENCY);
    }

    @FXML
    private void handleToggleTheme() {
        boolean nextDark = !context.getSessionContext().isDarkTheme();
        context.getSessionContext().setDarkTheme(nextDark);
        String cssPath = nextDark ? "/css/dark.css" : "/css/light.css";
        scene.getStylesheets().setAll(getClass().getResource(cssPath).toExternalForm());
        themeToggleButton.setText(nextDark ? "Light Theme" : "Dark Theme");
    }

    private void loadUsersIntoSwitcher() {
        try {
            List<User> users = context.getUserDao().findAll();
            userSwitcherCombo.getItems().setAll(users);
            User current = context.getSessionContext().getCurrentUser();
            if (current != null) {
                userSwitcherCombo.getSelectionModel().select(current);
            } else if (!users.isEmpty()) {
                userSwitcherCombo.getSelectionModel().selectFirst();
            }
        } catch (SQLException e) {
            setStatus("Error loading user accounts: " + e.getMessage());
        }
    }

    private ViewController getActiveController() {
        return currentViewKey == null ? null : controllerCache.get(currentViewKey);
    }

    public void navigateTo(ViewKey key) {
        try {
            if (!viewCache.containsKey(key)) {
                FXMLLoader loader = new FXMLLoader(getClass().getResource(key.fxmlPath));
                Node node = loader.load();
                ViewController ctrl = loader.getController();
                ctrl.init(context, this);
                viewCache.put(key, node);
                controllerCache.put(key, ctrl);
            }
            currentViewKey = key;
            contentContainer.getChildren().setAll(viewCache.get(key));
            headerTitleLabel.setText(key.title);
            headerSubtitleLabel.setText(key.subtitle);
            updateNavStyles(key);
            controllerCache.get(key).onShow();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load view: " + key.fxmlPath, e);
        }
    }

    public void openRestroomDetail(long restroomId) {
        context.getSessionContext().setSelectedRestroomId(restroomId);
        navigateTo(ViewKey.DETAIL);
    }

    public void openEditRestroom(long restroomId) {
        context.getSessionContext().setSelectedRestroomId(restroomId);
        navigateTo(ViewKey.FORM);
        ViewController ctrl = controllerCache.get(ViewKey.FORM);
        if (ctrl instanceof RestroomFormController formCtrl) {
            formCtrl.loadForEdit(restroomId);
        }
    }

    public void openNewRestroomForm() {
        context.getSessionContext().setSelectedRestroomId(null);
        navigateTo(ViewKey.FORM);
        ViewController ctrl = controllerCache.get(ViewKey.FORM);
        if (ctrl instanceof RestroomFormController formCtrl) {
            formCtrl.resetForNew();
        }
    }

    public void setStatus(String message) {
        statusLabel.setText(message);
    }

    private void updateNavStyles(ViewKey activeKey) {
        navButtons.forEach((k, btn) -> {
            btn.getStyleClass().remove("nav-button-active");
            if (k == activeKey) {
                btn.getStyleClass().add("nav-button-active");
            }
        });
    }

    @FXML private void showEmergencyFinder() { navigateTo(ViewKey.EMERGENCY); }
    @FXML private void showDirectory() { navigateTo(ViewKey.DIRECTORY); }
    @FXML private void showDetail() { navigateTo(ViewKey.DETAIL); }
    @FXML private void showAddForm() { openNewRestroomForm(); }
    @FXML private void showModeration() { navigateTo(ViewKey.MODERATION); }
    @FXML private void showStudio() { navigateTo(ViewKey.STUDIO); }
    @FXML private void showSettings() { navigateTo(ViewKey.SETTINGS); }
}
