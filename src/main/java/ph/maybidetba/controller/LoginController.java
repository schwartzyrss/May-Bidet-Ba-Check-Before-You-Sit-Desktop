package ph.maybidetba.controller;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ph.maybidetba.AppContext;
import ph.maybidetba.model.User;
import ph.maybidetba.service.AuthService;
import ph.maybidetba.service.SupabaseAuthService;
import ph.maybidetba.util.UiIcons;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class LoginController {

    @FXML private StackPane heroBadgeHolder;
    @FXML private Button themeToggleButton;
    @FXML private Label authHeadingLabel;
    @FXML private Label authSubheadingLabel;
    @FXML private ToggleButton tabSignIn;
    @FXML private ToggleButton tabRegister;
    @FXML private Label errorBanner;

    @FXML private VBox signInForm;
    @FXML private TextField loginUsernameField;
    @FXML private HBox loginPasswordBox;
    @FXML private PasswordField loginPasswordField;
    @FXML private TextField loginPasswordVisibleField;
    @FXML private ToggleButton toggleLoginPassBtn;

    @FXML private VBox registerForm;
    @FXML private TextField regDisplayNameField;
    @FXML private TextField regUsernameField;
    @FXML private HBox regPasswordBox;
    @FXML private PasswordField regPasswordField;
    @FXML private TextField regPasswordVisibleField;
    @FXML private ToggleButton toggleRegPassBtn;
    @FXML private HBox regConfirmBox;
    @FXML private PasswordField regConfirmField;
    @FXML private TextField regConfirmVisibleField;
    @FXML private ToggleButton toggleRegConfirmBtn;

    private AppContext context;
    private Scene scene;
    private Consumer<User> onAuthenticated;

    public void init(AppContext context, Scene scene, Consumer<User> onAuthenticated) {
        this.context = context;
        this.scene = scene;
        this.onAuthenticated = onAuthenticated;

        heroBadgeHolder.getChildren().setAll(UiIcons.icon(UiIcons.DROPLET, 20, "brand-icon-svg"));
        updateThemeToggleButton(context.getSessionContext().isDarkTheme());

        wirePasswordToggle(loginPasswordBox, loginPasswordField, loginPasswordVisibleField, toggleLoginPassBtn);
        wirePasswordToggle(regPasswordBox, regPasswordField, regPasswordVisibleField, toggleRegPassBtn);
        wirePasswordToggle(regConfirmBox, regConfirmField, regConfirmVisibleField, toggleRegConfirmBtn);

        String lastUser = context.getAppPreferences().getLastUsername();
        if (lastUser != null && !lastUser.isBlank() && !"viewer".equalsIgnoreCase(lastUser)) {
            loginUsernameField.setText(lastUser);
        }

        tabSignIn.selectedProperty().addListener((obs, oldV, selected) -> {
            if (selected) {
                switchMode(true);
            } else if (!tabRegister.isSelected()) {
                tabSignIn.setSelected(true);
            }
        });
        tabRegister.selectedProperty().addListener((obs, oldV, selected) -> {
            if (selected) {
                switchMode(false);
            } else if (!tabSignIn.isSelected()) {
                tabRegister.setSelected(true);
            }
        });
    }

    private void wirePasswordToggle(HBox container, PasswordField hiddenField,
                                    TextField visibleField, ToggleButton toggleBtn) {
        visibleField.textProperty().bindBidirectional(hiddenField.textProperty());
        updateEyeButton(toggleBtn, false);

        Runnable syncFocusRing = () -> {
            boolean focused = hiddenField.isFocused() || visibleField.isFocused();
            container.getStyleClass().remove("search-box-focused");
            if (focused) {
                container.getStyleClass().add("search-box-focused");
            }
        };
        hiddenField.focusedProperty().addListener((o, a, b) -> syncFocusRing.run());
        visibleField.focusedProperty().addListener((o, a, b) -> syncFocusRing.run());

        toggleBtn.selectedProperty().addListener((obs, wasShown, showPlain) -> {
            visibleField.setVisible(showPlain);
            visibleField.setManaged(showPlain);
            hiddenField.setVisible(!showPlain);
            hiddenField.setManaged(!showPlain);
            updateEyeButton(toggleBtn, showPlain);

            TextField active = showPlain ? visibleField : hiddenField;
            active.requestFocus();
            active.positionCaret(active.getText() != null ? active.getText().length() : 0);
        });
    }

    private void updateEyeButton(ToggleButton btn, boolean showingPlain) {
        btn.setGraphic(UiIcons.icon(showingPlain ? UiIcons.EYE_OFF : UiIcons.EYE, 15, "search-icon"));
        btn.setTooltip(new Tooltip(showingPlain ? "Hide password" : "Show password"));
    }

    private void switchMode(boolean signIn) {
        hideError();
        signInForm.setVisible(signIn);
        signInForm.setManaged(signIn);
        registerForm.setVisible(!signIn);
        registerForm.setManaged(!signIn);
        if (signIn) {
            authHeadingLabel.setText("Member Sign In");
            authSubheadingLabel.setText("Sign in to add restrooms, submit field reviews, save favorites, and sync cloud progress.");
        } else {
            authHeadingLabel.setText("Create an account");
            authSubheadingLabel.setText("Optional free Member account — add restrooms, rate bidets, and save favorites.");
        }
    }

    @FXML
    private void handleSignIn() {
        hideError();
        String identifier = loginUsernameField.getText();
        String password = loginPasswordField.getText();
        if (SupabaseAuthService.isEmailIdentifier(identifier)) {
            signInForm.setDisable(true);
            CompletableFuture.supplyAsync(() -> {
                try {
                    return context.getAuthService().authenticateUnified(identifier, password);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).whenComplete((outcome, err) -> Platform.runLater(() -> {
                signInForm.setDisable(false);
                if (err != null) {
                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                    showError(cause.getMessage());
                } else {
                    completeAuthOutcome(outcome, identifier);
                }
            }));
            return;
        }
        try {
            AuthService.AuthOutcome outcome = context.getAuthService().authenticateUnified(identifier, password);
            completeAuthOutcome(outcome, identifier);
        } catch (Exception e) {
            showError(e.getMessage());
        }
    }

    @FXML
    private void handleRegister() {
        hideError();
        String identifier = regUsernameField.getText();
        String displayName = regDisplayNameField.getText();
        String password = regPasswordField.getText();
        String confirm = regConfirmField.getText();
        if (SupabaseAuthService.isEmailIdentifier(identifier)) {
            registerForm.setDisable(true);
            CompletableFuture.supplyAsync(() -> {
                try {
                    return context.getAuthService().registerUnified(identifier, displayName, password, confirm);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).whenComplete((outcome, err) -> Platform.runLater(() -> {
                registerForm.setDisable(false);
                if (err != null) {
                    Throwable cause = err.getCause() != null ? err.getCause() : err;
                    showError(cause.getMessage());
                } else {
                    completeAuthOutcome(outcome, identifier);
                }
            }));
            return;
        }
        try {
            AuthService.AuthOutcome outcome = context.getAuthService().registerUnified(identifier, displayName, password, confirm);
            completeAuthOutcome(outcome, identifier);
        } catch (Exception e) {
            showError(e.getMessage());
        }
    }

    private void completeAuthOutcome(AuthService.AuthOutcome outcome, String rawIdentifier) {
        if (outcome.emailConfirmationRequired()) {
            loginUsernameField.setText(rawIdentifier != null ? rawIdentifier.trim() : "");
            tabSignIn.setSelected(true);
            showError(outcome.infoMessage() != null
                    ? outcome.infoMessage()
                    : "Account created! Please check your email to confirm, then sign in.");
            return;
        }
        if (outcome.cloudSession() != null) {
            SupabaseAuthService.AuthSession cs = outcome.cloudSession();
            context.getSessionContext().setCloudSession(
                    cs.userId(), cs.email(), cs.accessToken(), cs.refreshToken());
            context.getAppPreferences().setLastUsername(cs.email() != null ? cs.email() : outcome.user().username());
        } else {
            context.getSessionContext().clearCloudSession();
            context.getAppPreferences().setLastUsername(outcome.user().username());
        }
        onAuthenticated.accept(outcome.user());
    }

    @FXML
    private void handleContinueAsGuest() {
        hideError();
        try {
            User guest = context.getAuthService().continueAsGuest();
            onAuthenticated.accept(guest);
        } catch (Exception e) {
            showError("Could not start Guest session: " + e.getMessage());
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

    private void updateThemeToggleButton(boolean isDark) {
        if (isDark) {
            themeToggleButton.setText("Light");
            themeToggleButton.setGraphic(UiIcons.icon(UiIcons.SUN_FILLED, 14, "btn-icon"));
        } else {
            themeToggleButton.setText("Dark");
            themeToggleButton.setGraphic(UiIcons.icon(UiIcons.MOON, 14, "btn-icon"));
        }
    }

    private void showError(String msg) {
        errorBanner.setText(msg != null ? msg : "Authentication error.");
        errorBanner.setVisible(true);
        errorBanner.setManaged(true);
    }

    private void hideError() {
        errorBanner.setText("");
        errorBanner.setVisible(false);
        errorBanner.setManaged(false);
    }
}
