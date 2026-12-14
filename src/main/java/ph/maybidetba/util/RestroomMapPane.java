package ph.maybidetba.util;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import ph.maybidetba.model.BidetStatus;
import ph.maybidetba.model.Restroom;
import ph.maybidetba.model.Venue;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Lightweight, zero-dependency native JavaFX Slippy Map View for May Bidet Ba? Desktop.
 * Uses zero-API-key OpenStreetMap tiles (with Esri World Street Map fallback) fetched
 * asynchronously, in-memory dark-mode tile rendering, color-coded bidet pins, drag-to-pan,
 * scroll-to-zoom, and a floating compact preview card on pin click.
 */
public class RestroomMapPane extends StackPane {

    public record MappedRestroom(Restroom restroom, double lat, double lon, String tierKey) {}

    private static final double DEFAULT_LAT = 14.5847;
    private static final double DEFAULT_LON = 121.0404;
    private static final int DEFAULT_ZOOM = 11;
    private static final int MIN_ZOOM = 6;
    private static final int MAX_ZOOM = 17;
    private static final int TILE_SIZE = 256;
    private static final long FAILED_TILE_COOLDOWN_MS = 30_000L;
    private static final int MAX_CACHED_TILES = 400;

    static final String PRIMARY_TILE_URL = "https://tile.openstreetmap.org/%d/%d/%d.png";
    static final String FALLBACK_TILE_URL = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/%d/%d/%d";
    private static final String TILE_USER_AGENT = "MayBidetBaDesktop/1.1.4 (+https://maybidetba.ph)";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final ExecutorService TILE_EXEC = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "map-tile-loader");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, Image> lightTileCache = new ConcurrentHashMap<>();
    private final Map<String, Image> darkTileCache = new ConcurrentHashMap<>();
    private final Map<String, Long> failedTileCooldowns = new ConcurrentHashMap<>();
    private final Set<String> inFlightTiles = ConcurrentHashMap.newKeySet();
    private volatile boolean usedFallbackProvider = false;

    private final Canvas canvas = new Canvas(800, 480);
    private final Label pinStatsLabel = new Label("0 pinned");
    private final VBox previewCard = new VBox(8);

    private double centerLat = DEFAULT_LAT;
    private double centerLon = DEFAULT_LON;
    private int zoom = DEFAULT_ZOOM;
    private boolean darkTheme = true;

    private double dragStartX;
    private double dragStartY;
    private double dragStartWorldX;
    private double dragStartWorldY;
    private boolean dragged = false;

    private List<MappedRestroom> mappedItems = new ArrayList<>();
    private Long selectedRestroomId = null;
    private final Consumer<Restroom> onOpenDetail;

    public RestroomMapPane(Consumer<Restroom> onOpenDetail) {
        this.onOpenDetail = onOpenDetail;
        getStyleClass().add("map-container");
        setMinHeight(380);

        StackPane canvasHolder = new StackPane(canvas);
        canvasHolder.setMinSize(200, 200);
        canvas.widthProperty().bind(canvasHolder.widthProperty());
        canvas.heightProperty().bind(canvasHolder.heightProperty());
        canvas.widthProperty().addListener((o, a, b) -> redraw());
        canvas.heightProperty().addListener((o, a, b) -> redraw());

        // Top overlay toolbar (Legend + Pin count + Fit / Zoom buttons)
        HBox topBar = buildTopOverlayBar();
        StackPane.setAlignment(topBar, Pos.TOP_CENTER);
        StackPane.setMargin(topBar, new Insets(10, 12, 0, 12));

        // Bottom floating compact preview card (hidden until a pin is clicked)
        previewCard.getStyleClass().add("map-preview-card");
        previewCard.setMaxWidth(460);
        previewCard.setVisible(false);
        previewCard.setManaged(false);
        StackPane.setAlignment(previewCard, Pos.BOTTOM_CENTER);
        StackPane.setMargin(previewCard, new Insets(0, 14, 14, 14));

        getChildren().addAll(canvasHolder, topBar, previewCard);
        wireInteractions();
    }

    private HBox buildTopOverlayBar() {
        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("map-overlay-bar");
        bar.setMaxHeight(Region.USE_PREF_SIZE);

        HBox legend = new HBox(10);
        legend.setAlignment(Pos.CENTER_LEFT);
        legend.getChildren().addAll(
                legendDot("Elite", Color.web("#14B8A6"), Color.web("#FACC15")),
                legendDot("Working", Color.web("#0D9488"), null),
                legendDot("Weak/Pay", Color.web("#F59E0B"), null),
                legendDot("Broken/No", Color.web("#F43F5E"), null)
        );

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        pinStatsLabel.getStyleClass().add("text-muted");

        Button zoomOutBtn = new Button("−");
        zoomOutBtn.getStyleClass().add("btn-map-ctrl");
        zoomOutBtn.setOnAction(e -> {
            zoom = Math.max(MIN_ZOOM, zoom - 1);
            redraw();
        });

        Button zoomInBtn = new Button("+");
        zoomInBtn.getStyleClass().add("btn-map-ctrl");
        zoomInBtn.setOnAction(e -> {
            zoom = Math.min(MAX_ZOOM, zoom + 1);
            redraw();
        });

        Button fitBtn = new Button("Fit Pins");
        fitBtn.getStyleClass().add("btn-map-ctrl");
        fitBtn.setOnAction(e -> fitToPins());

        bar.getChildren().addAll(legend, spacer, pinStatsLabel, zoomOutBtn, zoomInBtn, fitBtn);
        return bar;
    }

    private HBox legendDot(String text, Color fill, Color ring) {
        Circle dot = new Circle(4.5, fill);
        if (ring != null) {
            dot.setStroke(ring);
            dot.setStrokeWidth(1.6);
        }
        Label lbl = new Label(text);
        lbl.getStyleClass().add("map-legend-text");
        HBox box = new HBox(5, dot, lbl);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void wireInteractions() {
        canvas.setOnMousePressed(e -> {
            dragStartX = e.getX();
            dragStartY = e.getY();
            dragStartWorldX = lonToWorldX(centerLon, zoom);
            dragStartWorldY = latToWorldY(centerLat, zoom);
            dragged = false;
        });

        canvas.setOnMouseDragged(e -> {
            double dx = e.getX() - dragStartX;
            double dy = e.getY() - dragStartY;
            if (Math.hypot(dx, dy) > 4) {
                dragged = true;
            }
            double worldSize = TILE_SIZE * Math.pow(2, zoom);
            double newWorldX = Math.max(0, Math.min(worldSize, dragStartWorldX - dx));
            double newWorldY = Math.max(0, Math.min(worldSize, dragStartWorldY - dy));
            centerLon = worldXToLon(newWorldX, zoom);
            centerLat = Math.max(-85, Math.min(85, worldYToLat(newWorldY, zoom)));
            redraw();
        });

        canvas.setOnMouseReleased(e -> {
            if (!dragged) {
                handleCanvasClick(e.getX(), e.getY());
            }
        });

        canvas.addEventHandler(ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() > 0 && zoom < MAX_ZOOM) {
                zoom++;
                redraw();
            } else if (e.getDeltaY() < 0 && zoom > MIN_ZOOM) {
                zoom--;
                redraw();
            }
            e.consume();
        });
    }

    public void setDarkTheme(boolean dark) {
        if (this.darkTheme != dark) {
            this.darkTheme = dark;
            redraw();
        }
    }

    public static String classifyPinTier(Restroom r) {
        if (r == null || r.bidetStatus() == null) return "alert";
        if (r.bidetStatus() == BidetStatus.WORKING) {
            boolean elite = (r.badge() != null && r.badge().equalsIgnoreCase("Elite Throne")) || r.weightedScore() >= 4.5;
            return elite ? "elite" : "working";
        }
        if (r.bidetStatus() == BidetStatus.WEAK_PRESSURE || r.bidetStatus() == BidetStatus.PAY_LOUNGE_ONLY) {
            return "caution";
        }
        return "alert";
    }

    public void updateRestrooms(List<Restroom> filtered, Map<Long, Venue> venueById, boolean autoFit) {
        List<MappedRestroom> list = new ArrayList<>();
        int unpinned = 0;
        for (Restroom r : filtered) {
            Venue v = venueById.get(r.venueId());
            if (v != null && v.latitude() != null && v.longitude() != null
                    && Double.isFinite(v.latitude()) && Double.isFinite(v.longitude())
                    && (v.latitude() != 0.0 || v.longitude() != 0.0)) {
                list.add(new MappedRestroom(r, v.latitude(), v.longitude(), classifyPinTier(r)));
            } else {
                unpinned++;
            }
        }
        // Paint lower-priority pins first so working/elite pins render on top
        list.sort(Comparator.comparingInt(item -> tierZOrder(item.tierKey())));
        this.mappedItems = list;

        pinStatsLabel.setText(unpinned > 0
                ? list.size() + " pinned · " + unpinned + " no GPS"
                : list.size() + " pinned");

        if (selectedRestroomId != null) {
            MappedRestroom stillVisible = list.stream()
                    .filter(m -> m.restroom().id() == selectedRestroomId)
                    .findFirst()
                    .orElse(null);
            if (stillVisible != null) {
                showPreview(stillVisible.restroom());
            } else {
                hidePreview();
            }
        }

        if (autoFit) {
            fitToPins();
        } else {
            redraw();
        }
    }

    public void fitToPins() {
        if (mappedItems.isEmpty()) {
            centerLat = DEFAULT_LAT;
            centerLon = DEFAULT_LON;
            zoom = DEFAULT_ZOOM;
            redraw();
            return;
        }
        if (mappedItems.size() == 1) {
            centerLat = mappedItems.get(0).lat();
            centerLon = mappedItems.get(0).lon();
            zoom = 15;
            redraw();
            return;
        }
        double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE;
        double minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
        for (MappedRestroom m : mappedItems) {
            minLat = Math.min(minLat, m.lat());
            maxLat = Math.max(maxLat, m.lat());
            minLon = Math.min(minLon, m.lon());
            maxLon = Math.max(maxLon, m.lon());
        }
        centerLat = (minLat + maxLat) / 2.0;
        centerLon = (minLon + maxLon) / 2.0;

        double w = Math.max(400, canvas.getWidth() - 90);
        double h = Math.max(280, canvas.getHeight() - 120);
        int bestZoom = MIN_ZOOM;
        for (int z = MAX_ZOOM - 2; z >= MIN_ZOOM; z--) {
            double spanX = Math.abs(lonToWorldX(maxLon, z) - lonToWorldX(minLon, z));
            double spanY = Math.abs(latToWorldY(minLat, z) - latToWorldY(maxLat, z));
            if (spanX <= w && spanY <= h) {
                bestZoom = z;
                break;
            }
        }
        zoom = bestZoom;
        redraw();
    }

    private void handleCanvasClick(double clickX, double clickY) {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        double centerWX = lonToWorldX(centerLon, zoom);
        double centerWY = latToWorldY(centerLat, zoom);

        MappedRestroom hit = null;
        double bestDist = 20.0;
        // Iterate reverse so topmost painted pin wins
        for (int i = mappedItems.size() - 1; i >= 0; i--) {
            MappedRestroom m = mappedItems.get(i);
            double sx = (lonToWorldX(m.lon(), zoom) - centerWX) + w / 2.0;
            double sy = (latToWorldY(m.lat(), zoom) - centerWY) + h / 2.0;
            double d = Math.hypot(clickX - sx, clickY - (sy - 8));
            if (d <= bestDist) {
                bestDist = d;
                hit = m;
                break;
            }
        }

        if (hit != null) {
            selectedRestroomId = hit.restroom().id();
            showPreview(hit.restroom());
        } else {
            hidePreview();
        }
        redraw();
    }

    private void showPreview(Restroom r) {
        previewCard.getChildren().clear();

        HBox head = new HBox(8);
        head.setAlignment(Pos.TOP_LEFT);
        VBox titleBox = new VBox(2);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Label venueLbl = new Label(r.venueName() != null ? r.venueName() : "Venue #" + r.venueId());
        venueLbl.getStyleClass().add("card-title-lg");
        String wing = (r.buildingWing() != null && !r.buildingWing().isBlank()) ? r.buildingWing().trim() + " · " : "";
        Label locLbl = new Label(wing + r.floorLevel() + " · " + r.landmarkHint() + " · " + r.venueCity());
        locLbl.getStyleClass().add("text-secondary");
        locLbl.setWrapText(true);
        titleBox.getChildren().addAll(venueLbl, locLbl);

        Button closeBtn = new Button("✕");
        closeBtn.getStyleClass().add("btn-icon-clear");
        closeBtn.setOnAction(e -> {
            hidePreview();
            redraw();
        });
        head.getChildren().addAll(titleBox, closeBtn);

        // Top 2 high-contrast badges: Working Bidet + Rating
        HBox badgeRow = new HBox(6);
        badgeRow.setAlignment(Pos.CENTER_LEFT);
        Label bidetPill = new Label(r.bidetStatus().getLabel());
        bidetPill.getStyleClass().addAll("pill", UiIcons.pillClassForBidet(r.bidetStatus()));
        String ratingText = r.reviewCount() > 0
                ? String.format("★ %.2f · %s", r.weightedScore(), r.badge())
                : "Unrated";
        Label ratingPill = new Label(ratingText);
        ratingPill.getStyleClass().addAll("pill", r.reviewCount() > 0 ? "pill-gold" : "pill-neutral");
        badgeRow.getChildren().addAll(bidetPill, ratingPill);

        // Lightweight middot amenity summary
        Label amenityMeta = new Label(formatAmenityMiddotSummary(r));
        amenityMeta.getStyleClass().add("amenity-meta-text");
        amenityMeta.setWrapText(true);

        HBox footer = new HBox(8);
        footer.setAlignment(Pos.CENTER_RIGHT);
        Button detailBtn = new Button("View Full Details →");
        detailBtn.getStyleClass().add("btn-primary");
        detailBtn.setOnAction(e -> {
            if (onOpenDetail != null) {
                onOpenDetail.accept(r);
            }
        });
        footer.getChildren().add(detailBtn);

        previewCard.getChildren().addAll(head, badgeRow, amenityMeta, footer);
        previewCard.setVisible(true);
        previewCard.setManaged(true);
    }

    public static String formatAmenityMiddotSummary(Restroom r) {
        List<String> parts = new ArrayList<>();
        parts.add(r.isFree() ? "Free" : String.format("₱%.0f", r.accessFeePhp()));
        if (r.pwdAccessible()) parts.add("PWD");
        if (r.hasTissue()) parts.add("Tissue");
        if (r.hasSoap()) parts.add("Soap");
        if (r.hasWorkingLock()) parts.add("Lock");
        if (r.hasAircon()) parts.add("AC");
        parts.add(r.reviewCount() + (r.reviewCount() == 1 ? " review" : " reviews"));
        if (r.verificationStatus() != null) {
            parts.add(r.verificationStatus().name().equals("VERIFIED")
                    ? "✓ Verified"
                    : r.verificationStatus().getLabel());
        }
        return String.join("  •  ", parts);
    }

    private void hidePreview() {
        selectedRestroomId = null;
        previewCard.setVisible(false);
        previewCard.setManaged(false);
    }

    private void redraw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) return;

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(darkTheme ? Color.web("#0B1120") : Color.web("#E2E8F0"));
        gc.fillRect(0, 0, w, h);

        double centerWX = lonToWorldX(centerLon, zoom);
        double centerWY = latToWorldY(centerLat, zoom);
        double topLeftWX = centerWX - w / 2.0;
        double topLeftWY = centerWY - h / 2.0;

        int maxTile = (1 << zoom) - 1;
        int minTx = Math.max(0, (int) Math.floor(topLeftWX / TILE_SIZE));
        int maxTx = Math.min(maxTile, (int) Math.floor((topLeftWX + w) / TILE_SIZE));
        int minTy = Math.max(0, (int) Math.floor(topLeftWY / TILE_SIZE));
        int maxTy = Math.min(maxTile, (int) Math.floor((topLeftWY + h) / TILE_SIZE));

        for (int tx = minTx; tx <= maxTx; tx++) {
            for (int ty = minTy; ty <= maxTy; ty++) {
                double drawX = tx * TILE_SIZE - topLeftWX;
                double drawY = ty * TILE_SIZE - topLeftWY;
                Image img = getOrFetchTile(zoom, tx, ty);
                if (img != null) {
                    gc.drawImage(img, drawX, drawY, TILE_SIZE, TILE_SIZE);
                } else {
                    gc.setStroke(darkTheme ? Color.web("#1E293B") : Color.web("#CBD5E1"));
                    gc.setLineWidth(0.5);
                    gc.strokeRect(drawX, drawY, TILE_SIZE, TILE_SIZE);
                }
            }
        }

        // Draw pins
        for (MappedRestroom m : mappedItems) {
            double sx = (lonToWorldX(m.lon(), zoom) - centerWX) + w / 2.0;
            double sy = (latToWorldY(m.lat(), zoom) - centerWY) + h / 2.0;
            if (sx < -24 || sx > w + 24 || sy < -24 || sy > h + 24) continue;
            boolean selected = selectedRestroomId != null && selectedRestroomId.equals(m.restroom().id());
            drawPin(gc, sx, sy, m.tierKey(), selected);
        }

        // Subtle attribution
        gc.setFont(Font.font("System", FontWeight.NORMAL, 10));
        gc.setFill(darkTheme ? Color.web("#94A3B8", 0.75) : Color.web("#475569", 0.8));
        String attribution = usedFallbackProvider
                ? "© OpenStreetMap contributors · © Esri"
                : "© OpenStreetMap contributors";
        gc.fillText(attribution, 10, h - 8);
    }

    private void drawPin(GraphicsContext gc, double x, double y, String tierKey, boolean selected) {
        Color fill;
        Color ring;
        boolean elite = "elite".equals(tierKey);
        switch (tierKey) {
            case "elite" -> { fill = Color.web("#14B8A6"); ring = Color.web("#FACC15"); }
            case "working" -> { fill = Color.web("#0D9488"); ring = Color.web("#5EEAD4"); }
            case "caution" -> { fill = Color.web("#F59E0B"); ring = Color.web("#FDE68A"); }
            default -> { fill = Color.web("#F43F5E"); ring = Color.web("#FECDD3"); }
        }
        double radius = selected ? 11.0 : (elite ? 9.5 : 7.5);
        double cy = y - radius - 4;

        // Pointer stem
        gc.setFill(fill);
        gc.fillPolygon(
                new double[]{x - radius * 0.65, x + radius * 0.65, x},
                new double[]{cy + radius * 0.4, cy + radius * 0.4, y},
                3
        );
        // Pin head
        gc.fillOval(x - radius, cy - radius, radius * 2, radius * 2);
        gc.setStroke(selected ? Color.WHITE : ring);
        gc.setLineWidth(selected ? 2.4 : (elite ? 2.0 : 1.3));
        gc.strokeOval(x - radius, cy - radius, radius * 2, radius * 2);

        // Inner dot / elite star mark
        gc.setFill(elite ? Color.web("#0F172A") : Color.WHITE);
        double inner = selected ? 3.5 : 2.8;
        gc.fillOval(x - inner, cy - inner, inner * 2, inner * 2);
    }

    private Image getOrFetchTile(int z, int x, int y) {
        String tileKey = z + "/" + x + "/" + y;
        Image lightCached = lightTileCache.get(tileKey);
        if (lightCached != null) {
            return darkTheme
                    ? darkTileCache.computeIfAbsent(tileKey, k -> createDarkModeTile(lightCached))
                    : lightCached;
        }

        Long failedAt = failedTileCooldowns.get(tileKey);
        if (failedAt != null && (System.currentTimeMillis() - failedAt) < FAILED_TILE_COOLDOWN_MS) {
            return null;
        }
        if (!inFlightTiles.add(tileKey)) return null;

        TILE_EXEC.submit(() -> {
            try {
                Image img = fetchTileImage(String.format(PRIMARY_TILE_URL, z, x, y));
                if (img == null) {
                    // Esri World Street Map uses /tile/{z}/{y}/{x} ordering
                    img = fetchTileImage(String.format(FALLBACK_TILE_URL, z, y, x));
                    if (img != null) {
                        usedFallbackProvider = true;
                    }
                }
                if (img != null) {
                    if (lightTileCache.size() >= MAX_CACHED_TILES) {
                        lightTileCache.clear();
                        darkTileCache.clear();
                    }
                    lightTileCache.put(tileKey, img);
                    if (darkTheme) {
                        darkTileCache.put(tileKey, createDarkModeTile(img));
                    }
                    failedTileCooldowns.remove(tileKey);
                    Platform.runLater(this::redraw);
                } else {
                    failedTileCooldowns.put(tileKey, System.currentTimeMillis());
                }
            } catch (Exception ignored) {
                failedTileCooldowns.put(tileKey, System.currentTimeMillis());
            } finally {
                inFlightTiles.remove(tileKey);
            }
        });
        return null;
    }

    private static Image fetchTileImage(String tileUrl) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(tileUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", TILE_USER_AGENT)
                    .header("Accept", "image/png,image/jpeg,image/*")
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 200 && resp.body().length > 0) {
                Image img = new Image(new ByteArrayInputStream(resp.body()));
                if (!img.isError() && img.getWidth() > 0 && img.getHeight() > 0) {
                    return img;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Converts a standard light street-map tile into a sleek dark-slate tile by inverting
     * perceptual lightness while preserving hue (equivalent to CSS invert(100%) hue-rotate(180deg))
     * and gently tinting toward the app's dark slate palette.
     */
    static Image createDarkModeTile(Image source) {
        int w = (int) Math.round(source.getWidth());
        int h = (int) Math.round(source.getHeight());
        if (w <= 0 || h <= 0) return source;
        PixelReader reader = source.getPixelReader();
        if (reader == null) return source;

        int[] pixels = new int[w * h];
        reader.getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = invertLightnessForDarkMap(pixels[i]);
        }

        WritableImage darkImg = new WritableImage(w, h);
        PixelWriter writer = darkImg.getPixelWriter();
        writer.setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
        return darkImg;
    }

    public static int invertLightnessForDarkMap(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;

        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        int sum = max + min;

        // Flip HSL lightness while preserving hue: channel' = 255 - (max + min) + channel
        int nr = 255 - sum + r;
        int ng = 255 - sum + g;
        int nb = 255 - sum + b;

        // Blend 12% toward #0F172A (15, 23, 42) so land matches dark slate UI and contrast stays comfortable
        int outR = Math.max(0, Math.min(255, (nr * 88 + 15 * 12) / 100));
        int outG = Math.max(0, Math.min(255, (ng * 88 + 23 * 12) / 100));
        int outB = Math.max(0, Math.min(255, (nb * 88 + 42 * 12) / 100));
        return (a << 24) | (outR << 16) | (outG << 8) | outB;
    }

    public static String getPrimaryTileUrlTemplate() {
        return PRIMARY_TILE_URL;
    }

    public static String getFallbackTileUrlTemplate() {
        return FALLBACK_TILE_URL;
    }

    private static int tierZOrder(String tierKey) {
        return switch (tierKey) {
            case "alert" -> 1;
            case "caution" -> 2;
            case "working" -> 3;
            case "elite" -> 4;
            default -> 0;
        };
    }

    private static double lonToWorldX(double lon, int z) {
        return ((lon + 180.0) / 360.0) * TILE_SIZE * Math.pow(2, z);
    }

    private static double latToWorldY(double lat, int z) {
        double rad = Math.toRadians(lat);
        double n = Math.log(Math.tan(rad) + 1.0 / Math.cos(rad));
        return (1.0 - n / Math.PI) / 2.0 * TILE_SIZE * Math.pow(2, z);
    }

    private static double worldXToLon(double wx, int z) {
        return (wx / (TILE_SIZE * Math.pow(2, z))) * 360.0 - 180.0;
    }

    private static double worldYToLat(double wy, int z) {
        double n = Math.PI - 2.0 * Math.PI * wy / (TILE_SIZE * Math.pow(2, z));
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }
}
