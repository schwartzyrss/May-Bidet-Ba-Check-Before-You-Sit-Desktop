package ph.maybidetba.service;

import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.WritableImage;
import javafx.scene.transform.Transform;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class CardExportService {

    public void exportNodeAsPng(Node cardNode, Path outputPath) throws IOException {
        if (cardNode == null) {
            throw new IllegalArgumentException("Card preview node cannot be null.");
        }
        if (outputPath.getParent() != null) {
            Files.createDirectories(outputPath.getParent());
        }
        SnapshotParameters params = new SnapshotParameters();
        params.setTransform(Transform.scale(2.0, 2.0));
        WritableImage image = cardNode.snapshot(params, null);
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", outputPath.toFile());
    }
}
