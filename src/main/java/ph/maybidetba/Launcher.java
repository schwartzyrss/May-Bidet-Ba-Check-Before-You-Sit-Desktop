package ph.maybidetba;

/**
 * Non-Application entry point required so JavaFX 21 runs cleanly from
 * packaged desktop bundles (jpackage) and executable JARs without extra
 * --module-path flags.
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        App.main(args);
    }
}
