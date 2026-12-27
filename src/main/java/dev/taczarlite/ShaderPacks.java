package dev.taczarlite;

/** TaCZ handles the API differences between Oculus releases and Iris. Never cache the active pack. */
final class ShaderPacks {
    enum Pass { PLAIN, PACK, SHADOW, UNKNOWN }

    private static boolean present, failed;
    private ShaderPacks() {}

    static void reload() {
        failed = false;
        present = Platform.shaderLoaderPresent();
    }

    static Pass pass() {
        if (!present) return Pass.PLAIN;
        if (failed) return Pass.UNKNOWN;
        try {
            if (Platform.shadowPass()) return Pass.SHADOW;
            return Platform.packActive() ? Pass.PACK : Pass.PLAIN;
        } catch (RuntimeException | LinkageError error) {
            failed = true;
            GunPipeline.LOG.warn("Cannot query shader state. Leaving rendering to TaCZ until reload", error);
            return Pass.UNKNOWN;
        }
    }
}
