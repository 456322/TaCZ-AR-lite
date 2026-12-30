package dev.taczarlite;

/** TaCZ handles the API differences between Oculus releases and Iris. Never cache the active pack. */
final class ShaderPacks {
    enum Pass { PLAIN, PACK, SHADOW, UNKNOWN }

    private static boolean present, failed, fullAr;
    private ShaderPacks() {}

    static void reload() {
        failed = false;
        present = Platform.shaderLoaderPresent();
        fullAr = Platform.arPresent();
    }

    static boolean fullAr() { return fullAr; }

    static boolean allowLitePack(Pass pass, boolean arInstalled) {
        return pass == Pass.PACK && !arInstalled;
    }

    static boolean allowAr(boolean liteReady, Pass pass) {
        // Fail open to TaCZ's original AR bridge on reload, unknown passes and shader failure.
        return !liteReady || pass != Pass.PLAIN;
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
