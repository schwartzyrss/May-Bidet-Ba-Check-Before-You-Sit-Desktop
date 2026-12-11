package ph.maybidetba;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import ph.maybidetba.config.DatabaseManager;
import ph.maybidetba.controller.MainShellController;
import ph.maybidetba.model.User;

import java.util.List;

public class App extends Application {

    @Override
    public void start(Stage primaryStage) throws Exception {
        DatabaseManager dbManager = new DatabaseManager();
        dbManager.initialize();

        AppContext context = new AppContext(dbManager);
        context.getUserDao().ensureDefaultUsers();

        List<User> users = context.getUserDao().findAll();
        String preferredUser = context.getAppPreferences().getLastUsername();
        User selectedUser = context.getUserDao().findByUsername(preferredUser).orElse(null);
        if (selectedUser == null) {
            selectedUser = context.getUserDao().findByUsername("contributor")
                    .or(() -> users.stream().findFirst())
                    .orElse(null);
        }
        if (selectedUser != null) {
            context.getSessionContext().setCurrentUser(selectedUser);
        }

        boolean preferDark = context.getAppPreferences().isDarkTheme();
        context.getSessionContext().setDarkTheme(preferDark);

        boolean seedDemo = getParameters().getRaw().contains("--seed-demo");
        if (seedDemo) {
            context.getDemoSeedService().seedIfEmpty();
        }

        int staleCount = context.getRestroomService().runFreshnessSweep();

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/main_shell.fxml"));
        Parent root = loader.load();
        MainShellController shellController = loader.getController();

        Scene scene = new Scene(root, 1280, 820);
        String themeCss = preferDark ? "/css/dark.css" : "/css/light.css";
        scene.getStylesheets().addAll(
                getClass().getResource(themeCss).toExternalForm(),
                getClass().getResource("/css/base.css").toExternalForm()
        );
        shellController.init(context, scene, staleCount, seedDemo);

        primaryStage.setTitle("May Bidet Ba? : Check Before You Sit Desktop");
        primaryStage.setMinWidth(1040);
        primaryStage.setMinHeight(700);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
