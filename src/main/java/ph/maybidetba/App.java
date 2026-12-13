package ph.maybidetba;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.controller.LoginController;
import ph.maybidetba.controller.MainShellController;
import ph.maybidetba.model.User;

import java.io.IOException;

public class App extends Application {

    private AppContext context;
    private Scene scene;
    private int staleCount;
    private boolean seedDemo;

    @Override
    public void start(Stage primaryStage) throws Exception {
        DatabaseManager dbManager = new DatabaseManager();
        dbManager.initialize();

        this.context = new AppContext(dbManager);
        context.getUserDao().ensureDefaultUsers();

        boolean preferDark = context.getAppPreferences().isDarkTheme();
        context.getSessionContext().setDarkTheme(preferDark);

        this.seedDemo = getParameters().getRaw().contains("--seed-demo");
        if (seedDemo) {
            context.getDemoSeedService().seedIfEmpty();
        }

        this.staleCount = context.getRestroomService().runFreshnessSweep();

        // Launch straight into Emergency Finder as Guest (account login is strictly optional)
        User guest = context.getAuthService().continueAsGuest();
        context.getSessionContext().setCurrentUser(guest);

        FXMLLoader shellLoader = new FXMLLoader(getClass().getResource("/fxml/main_shell.fxml"));
        Parent shellRoot = shellLoader.load();

        this.scene = new Scene(shellRoot, 1280, 820);
        String themeCss = preferDark ? "/css/dark.css" : "/css/light.css";
        scene.getStylesheets().addAll(
                getClass().getResource(themeCss).toExternalForm(),
                getClass().getResource("/css/base.css").toExternalForm()
        );

        MainShellController shellController = shellLoader.getController();
        shellController.init(context, scene, staleCount, seedDemo, this::openOptionalLogin, this::signOutToGuest);
        this.seedDemo = false;

        primaryStage.setTitle("May Bidet Ba? : Check Before You Sit Desktop");
        try (var iconStream = getClass().getResourceAsStream("/icons/app_icon.png")) {
            if (iconStream != null) {
                primaryStage.getIcons().add(new javafx.scene.image.Image(iconStream));
            }
        } catch (Exception ignored) {
        }
        primaryStage.setMinWidth(1040);
        primaryStage.setMinHeight(700);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    private void openOptionalLogin() {
        try {
            FXMLLoader loginLoader = new FXMLLoader(getClass().getResource("/fxml/login.fxml"));
            Parent loginRoot = loginLoader.load();
            LoginController loginController = loginLoader.getController();
            scene.setRoot(loginRoot);
            loginController.init(context, scene, this::openMainShellForUser);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load login view", e);
        }
    }

    private void signOutToGuest() {
        try {
            String token = context.getSessionContext().getCloudAccessToken();
            context.getSessionContext().clearCloudSession();
            context.getAppPreferences().clearCloudSession();
            context.getSupabaseSyncService().setAuthAccessToken(null);
            context.getSupabaseSyncService().setAuthUserId(null);
            if (token != null && !token.isBlank()) {
                java.util.concurrent.CompletableFuture.runAsync(() -> context.getAuthService().signOutCloudSession(token));
            }
            User guest = context.getAuthService().continueAsGuest();
            openMainShellForUser(guest);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to switch back to Guest mode", e);
        }
    }

    private void openMainShellForUser(User user) {
        try {
            context.getSessionContext().setCurrentUser(user);
            FXMLLoader shellLoader = new FXMLLoader(getClass().getResource("/fxml/main_shell.fxml"));
            Parent shellRoot = shellLoader.load();
            MainShellController shellController = shellLoader.getController();
            scene.setRoot(shellRoot);
            shellController.init(context, scene, staleCount, false, this::openOptionalLogin, this::signOutToGuest);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load main shell", e);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
