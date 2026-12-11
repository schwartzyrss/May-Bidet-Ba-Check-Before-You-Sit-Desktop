package ph.maybidetba.controller;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.User;
import ph.maybidetba.model.UserRole;
import ph.maybidetba.service.SupabaseSyncService;
import ph.maybidetba.util.UiIcons;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

public class MainShellController {

    public enum ViewKey {
        EMERGENCY("/fxml/emergency_finder.fxml", "Emergency Finder", "Filter fast by Working Bidet, City, Favorites, Free, PWD, and Tissue"),
        DIRECTORY("/fxml/restroom_directory.fxml", "Restroom Directory", "Live overview metrics, sortable master table, and quick detail drawer"),
        DETAIL("/fxml/restroom_detail.fxml", "Restroom Detail & Field Reviews", "Weighted score breakdown, quick check-in, reviews, and issue flagging"),
        FORM("/fxml/restroom_form.fxml", "Add / Edit Restroom", "Submit new restrooms with duplicate venue check and photo attachment"),
        MODERATION("/fxml/moderation_queue.fxml", "Moderation Queue", "Role-gated approval of pending submissions and open status flags"),
        STUDIO("/fxml/studio.fxml", "Social Card & Guide Studio", "Export branded PNG review cards and filtered PDF field guides"),
        SETTINGS("/fxml/settings.fxml", "Settings & Data Manager", "SQLite backup/restore, Supabase sync, user roles, CSV export, and audit log");

        final String fxmlPath;
        final String title;
        final String subtitle;

        ViewKey(String fxmlPath, String title, String subtitle) {
            this.fxmlPath = fxmlPath;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    @FXML private StackPane brandBadgeHolder;
    @FXML private Button navEmergency;
    @FXML private Button navDirectory;
    @FXML private Button navDetail;
    @FXML private Label navContributeSection;
    @FXML private Button navForm;
    @FXML private Button navModeration;
    @FXML private StackPane navModIconHolder;
    @FXML private Label navModBadge;
    @FXML private Button navStudio;
    @FXML private Button navSettings;

    @FXML private HBox sidebarDbPill;
    @FXML private Label sidebarDbTitleLabel;
    @FXML private Label sidebarDbLabel;

    @FXML private Label headerTitleLabel;
    @FXML private Label headerSubtitleLabel;
    @FXML private Button themeToggleButton;
    @FXML private Label currentUserNameLabel;
    @FXML private Label currentUserRolePill;
    @FXML private Button authActionButton;

    @FXML private HBox freshnessBannerBox;
    @FXML private Label freshnessBannerLabel;

    @FXML private StackPane contentContainer;
    @FXML private HBox toastBanner;
    @FXML private Label statusLabel;

    private AppContext context;
    private Scene scene;
    private Runnable onSignOut;
    private final Map<ViewKey, Node> viewCache = new HashMap<>();
    private final Map<ViewKey, ViewController> controllerCache = new HashMap<>();
    private Map<ViewKey, Button> navButtons;
    private ViewKey currentViewKey;
    private SequentialTransition activeToastAnim;
    private EventHandler<KeyEvent> shortcutHandler;

    public void init(AppContext context, Scene scene, int staleCount, boolean seededDemo, Runnable onSignOut) {
        this.context = context;
        this.scene = scene;
        this.onSignOut = onSignOut;
        this.navButtons = Map.of(
                ViewKey.EMERGENCY, navEmergency,
                ViewKey.DIRECTORY, navDirectory,
                ViewKey.DETAIL, navDetail,
                ViewKey.FORM, navForm,
                ViewKey.MODERATION, navModeration,
                ViewKey.STUDIO, navStudio,
                ViewKey.SETTINGS, navSettings
        );

        setupSidebarIconsAndTooltips();
        updateThemeToggleButton(context.getSessionContext().isDarkTheme());
        applyRoleBasedAccess();
        installKeyboardShortcuts();

        Path dbPath = context.getDatabaseManager().getDbFilePath();
        sidebarDbLabel.setText(dbPath.getFileName() != null ? dbPath.getFileName().toString() : dbPath.toString());
        Tooltip.install(sidebarDbPill, new Tooltip(
                "Local SQLite: " + dbPath.toAbsolutePath() + "\nSupabase: " + context.getAppPreferences().getSupabaseUrl()));
        refreshCloudStatusIndicator();
        context.getSupabaseSyncService().setSyncStatusListener(msg ->
                Platform.runLater(() -> sidebarDbLabel.setText(msg)));

        if (staleCount > 0 && context.getSessionContext().canModerate()) {
            freshnessBannerLabel.setText("Freshness Sweep: " + staleCount + " restroom(s) marked NEEDS_RECHECK (>180 days since verification)");
            freshnessBannerBox.setVisible(true);
            freshnessBannerBox.setManaged(true);
        }

        refreshQueueBadge();
        navigateTo(ViewKey.EMERGENCY);

        if (seededDemo) {
            setStatus("Demo Philippine mall & expressway entries loaded.");
        } else {
            User u = context.getSessionContext().getCurrentUser();
            if (u != null) {
                setStatus(context.getSessionContext().isGuest()
                        ? "Browsing as Guest (read-only). Sign in anytime to review or contribute."
                        : "Welcome, " + u.displayName() + " (" + u.role().getLabel() + ")");
            }
        }

        triggerStartupCloudSync();
    }

    private void applyRoleBasedAccess() {
        User current = context.getSessionContext().getCurrentUser();
        UserRole role = current != null && current.role() != null ? current.role() : UserRole.VIEWER;

        currentUserNameLabel.setText(current != null ? current.displayName() : "Guest Viewer");
        currentUserRolePill.setText(role.getLabel());
        currentUserRolePill.getStyleClass().setAll("pill", pillClassForRole(role));

        boolean isGuest = role == UserRole.VIEWER;
        boolean canContribute = role.canContribute();
        boolean canModerate = role.canModerate();

        authActionButton.setText(isGuest ? "Sign In" : "Sign Out");
        authActionButton.getStyleClass().setAll(isGuest ? "btn-primary" : "btn-secondary");

        // Role-based adaptive sidebar visibility
        setNodeVisible(navContributeSection, canContribute);
        navContributeSection.setText(canModerate ? "CONTRIBUTE & MANAGE" : "CONTRIBUTE");
        setNodeVisible(navForm, canContribute);
        setNodeVisible(navModeration, canModerate);
        setNodeVisible(navSettings, canModerate);
    }

    private void setNodeVisible(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private String pillClassForRole(UserRole role) {
        return switch (role) {
            case ADMIN -> "pill-gold";
            case MODERATOR -> "pill-verified";
            case CONTRIBUTOR -> "pill-bidet-ok";
            case VIEWER -> "pill-slate";
        };
    }

    private boolean isAuthorizedFor(ViewKey key) {
        return switch (key) {
            case EMERGENCY, DIRECTORY, DETAIL, STUDIO -> true;
            case FORM -> context.getSessionContext().canContribute();
            case MODERATION, SETTINGS -> context.getSessionContext().canModerate();
        };
    }

    public void refreshCloudStatusIndicator() {
        if (context.getSupabaseSyncService().isConfigured()) {
            sidebarDbTitleLabel.setText("Supabase + SQLite");
            sidebarDbLabel.setText("Auto-save ON");
        } else {
            sidebarDbTitleLabel.setText("Local SQLite Ready");
            Path dbPath = context.getDatabaseManager().getDbFilePath();
            sidebarDbLabel.setText(dbPath.getFileName() != null ? dbPath.getFileName().toString() : dbPath.toString());
        }
    }

    private void triggerStartupCloudSync() {
        if (!context.getSupabaseSyncService().isConfigured()) {
            return;
        }
        String url = context.getAppPreferences().getSupabaseUrl();
        String pubKey = context.getAppPreferences().getSupabasePublishableKey();
        sidebarDbLabel.setText("Syncing cloud...");

        Task<SupabaseSyncService.FullSyncResult> syncTask = new Task<>() {
            @Override
            protected SupabaseSyncService.FullSyncResult call() throws Exception {
                return context.getSupabaseSyncService().fullSync(
                        url, pubKey, context.getSessionContext().getCurrentUser());
            }
        };
        syncTask.setOnSucceeded(ev -> {
            SupabaseSyncService.FullSyncResult res = syncTask.getValue();
            sidebarDbTitleLabel.setText("Supabase + SQLite");
            sidebarDbLabel.setText("Synced · Auto-save ON");
            refreshQueueBadge();
            ViewController active = getActiveController();
            if (active != null) {
                active.onShow();
            }
            if (res.pulledRestrooms() > 0 || res.pushedRestrooms() > 0) {
                setStatus("Cloud sync ready: " + res.toSummary());
            }
        });
        syncTask.setOnFailed(ev -> {
            sidebarDbTitleLabel.setText("Local SQLite Ready");
            sidebarDbLabel.setText("Cloud offline");
        });
        Thread t = new Thread(syncTask, "supabase-startup-sync");
        t.setDaemon(true);
        t.start();
    }

    private void setupSidebarIconsAndTooltips() {
        brandBadgeHolder.getChildren().setAll(UiIcons.icon(UiIcons.DROPLET, 18, "brand-icon-svg"));
        navEmergency.setGraphic(UiIcons.icon(UiIcons.BOLT, 15, "nav-icon"));
        navDirectory.setGraphic(UiIcons.icon(UiIcons.LIST_GRID, 15, "nav-icon"));
        navDetail.setGraphic(UiIcons.icon(UiIcons.STAR, 15, "nav-icon"));
        navForm.setGraphic(UiIcons.icon(UiIcons.PLUS_CIRCLE, 15, "nav-icon"));
        navModIconHolder.getChildren().setAll(UiIcons.icon(UiIcons.SHIELD_CHECK, 15, "nav-icon"));
        navStudio.setGraphic(UiIcons.icon(UiIcons.SPARKLES, 15, "nav-icon"));
        navSettings.setGraphic(UiIcons.icon(UiIcons.SLIDERS, 15, "nav-icon"));

        navEmergency.setTooltip(new Tooltip("Emergency Finder (Ctrl+1)"));
        navDirectory.setTooltip(new Tooltip("Restroom Directory (Ctrl+2)"));
        navDetail.setTooltip(new Tooltip("Detail & Field Reviews (Ctrl+3)"));
        navForm.setTooltip(new Tooltip("Add / Edit Restroom (Ctrl+4 or Ctrl+N)"));
        navModeration.setTooltip(new Tooltip("Moderation Queue (Ctrl+5)"));
        navStudio.setTooltip(new Tooltip("Social Card & PDF Studio (Ctrl+6)"));
        navSettings.setTooltip(new Tooltip("Settings & Data Manager (Ctrl+7)"));
        themeToggleButton.setTooltip(new Tooltip("Toggle Light / Dark Theme (Ctrl+Shift+T)"));
    }

    private void installKeyboardShortcuts() {
        shortcutHandler = event -> {
            if (event.isControlDown() && event.isShiftDown() && event.getCode() == KeyCode.T) {
                handleToggleTheme();
                event.consume();
                return;
            }
            if (event.isControlDown() && !event.isShiftDown() && !event.isAltDown()) {
                switch (event.getCode()) {
                    case DIGIT1 -> { navigateTo(ViewKey.EMERGENCY); event.consume(); }
                    case DIGIT2 -> { navigateTo(ViewKey.DIRECTORY); event.consume(); }
                    case DIGIT3 -> { navigateTo(ViewKey.DETAIL); event.consume(); }
                    case DIGIT4, N -> {
                        if (context.getSessionContext().canContribute()) {
                            openNewRestroomForm();
                        }
                        event.consume();
                    }
                    case DIGIT5 -> {
                        if (context.getSessionContext().canModerate()) {
                            navigateTo(ViewKey.MODERATION);
                        }
                        event.consume();
                    }
                    case DIGIT6 -> { navigateTo(ViewKey.STUDIO); event.consume(); }
                    case DIGIT7 -> {
                        if (context.getSessionContext().canModerate()) {
                            navigateTo(ViewKey.SETTINGS);
                        }
                        event.consume();
                    }
                    case F -> {
                        ViewController active = getActiveController();
                        if (active != null) active.focusSearch();
                        event.consume();
                    }
                    default -> {}
                }
                return;
            }
            if (event.getCode() == KeyCode.SLASH && !(scene.getFocusOwner() instanceof TextInputControl)) {
                ViewController active = getActiveController();
                if (active != null) {
                    active.focusSearch();
                    event.consume();
                }
                return;
            }
            if (event.getCode() == KeyCode.ESCAPE) {
                ViewController active = getActiveController();
                if (active != null && active.handleEscape()) {
                    event.consume();
                } else if (toastBanner.isVisible()) {
                    handleDismissToast();
                    event.consume();
                }
            }
        };
        scene.addEventFilter(KeyEvent.KEY_PRESSED, shortcutHandler);
    }

    public void refreshQueueBadge() {
        if (!context.getSessionContext().canModerate()) {
            navModBadge.setVisible(false);
            navModBadge.setManaged(false);
            return;
        }
        try {
            int count = context.getModerationService().getTotalActionableQueueCount();
            if (count > 0) {
                navModBadge.setText(count > 99 ? "99+" : String.valueOf(count));
                navModBadge.setVisible(true);
                navModBadge.setManaged(true);
            } else {
                navModBadge.setVisible(false);
                navModBadge.setManaged(false);
            }
        } catch (SQLException ignored) {
        }
    }

    public void copyToClipboard(String text, String toastMessage) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        setStatus(toastMessage);
    }

    public void requestSignInOrOut() {
        handleSignOut();
    }

    @FXML
    private void handleSignOut() {
        if (shortcutHandler != null) {
            scene.removeEventFilter(KeyEvent.KEY_PRESSED, shortcutHandler);
        }
        context.getSupabaseSyncService().setSyncStatusListener(null);
        if (onSignOut != null) {
            onSignOut.run();
        }
    }

    private void updateThemeToggleButton(boolean isDark) {
        if (isDark) {
            themeToggleButton.setText("Light");
            themeToggleButton.setGraphic(UiIcons.icon(UiIcons.SUN_FILLED, 14, "btn-icon"));
        } else {
            themeToggleButton.setText("Dark");
            themeToggleButton.setGraphic(UiIcons.icon(UiIcons.MOON, 14, "btn-icon"));
        }
    }

    @FXML
    private void handleToggleTheme() {
        boolean nextDark = !context.getSessionContext().isDarkTheme();
        context.getSessionContext().setDarkTheme(nextDark);
        context.getAppPreferences().setDarkTheme(nextDark);
        String themeCss = nextDark ? "/css/dark.css" : "/css/light.css";
        scene.getStylesheets().setAll(
                getClass().getResource(themeCss).toExternalForm(),
                getClass().getResource("/css/base.css").toExternalForm()
        );
        updateThemeToggleButton(nextDark);
    }

    @FXML
    private void handleDismissFreshnessBanner() {
        freshnessBannerBox.setVisible(false);
        freshnessBannerBox.setManaged(false);
    }

    @FXML
    private void handleDismissToast() {
        if (activeToastAnim != null) {
            activeToastAnim.stop();
        }
        toastBanner.setVisible(false);
        toastBanner.setManaged(false);
    }

    private ViewController getActiveController() {
        return currentViewKey == null ? null : controllerCache.get(currentViewKey);
    }

    public void navigateTo(ViewKey key) {
        if (!isAuthorizedFor(key)) {
            setStatus("Sign in with an authorized account to access " + key.title + ".");
            return;
        }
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
            refreshQueueBadge();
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
        if (!context.getSessionContext().canContribute()) {
            setStatus("Sign in as a Contributor to edit restrooms.");
            return;
        }
        context.getSessionContext().setSelectedRestroomId(restroomId);
        navigateTo(ViewKey.FORM);
        ViewController ctrl = controllerCache.get(ViewKey.FORM);
        if (ctrl instanceof RestroomFormController formCtrl) {
            formCtrl.loadForEdit(restroomId);
        }
    }

    public void openNewRestroomForm() {
        if (!context.getSessionContext().canContribute()) {
            setStatus("Sign in as a Contributor to add restrooms.");
            return;
        }
        context.getSessionContext().setSelectedRestroomId(null);
        navigateTo(ViewKey.FORM);
        ViewController ctrl = controllerCache.get(ViewKey.FORM);
        if (ctrl instanceof RestroomFormController formCtrl) {
            formCtrl.resetForNew();
        }
    }

    public void setStatus(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        statusLabel.setText(message);
        if (activeToastAnim != null) {
            activeToastAnim.stop();
        }
        toastBanner.setOpacity(0.0);
        toastBanner.setVisible(true);
        toastBanner.setManaged(true);

        FadeTransition fadeIn = new FadeTransition(Duration.millis(180), toastBanner);
        fadeIn.setFromValue(0.0);
        fadeIn.setToValue(1.0);

        PauseTransition hold = new PauseTransition(Duration.seconds(4.0));

        FadeTransition fadeOut = new FadeTransition(Duration.millis(280), toastBanner);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setOnFinished(e -> {
            toastBanner.setVisible(false);
            toastBanner.setManaged(false);
        });

        activeToastAnim = new SequentialTransition(fadeIn, hold, fadeOut);
        activeToastAnim.play();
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
