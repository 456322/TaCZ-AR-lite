package dev.taczarlite;

import com.tacz.guns.client.resource.pojo.display.attachment.ScopeLensConfig;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class LensCrop {
    private static final boolean DISABLED = Boolean.getBoolean("taczarlite.disableLensCrop");
    private static boolean supported, stockContour, narrowEdges;
    private static Access access;
    private static long copies, cropped, fullPixels, copiedPixels;

    private LensCrop() {}

    static void reload(ResourceProvider resources) {
        supported = stockContour = narrowEdges = false;
        // Only the stock program has a known sampling bound. Check the resolved pack on reload.
        try {
            supported = matches(resources, ".json", "ad9c8cfabfaaec746d9e42488d73ce6bba74164d8a56581f9b725a6f3231bfc0")
                    && matches(resources, ".vsh", "aa2da3b1d62653d41a44c361b75c9ab3975848cdb2b7700792d14b8e12cd4d21")
                    && matches(resources, ".fsh", "73dd88a28491bcdd6d539023a8f5cd95fd3438c36c746cf540cd07d82e2a5af8");
            stockContour = supported
                    && matches(resources, "_distance.fsh", "bc629d31ed7b9a76a6e3ba568c4d83471bbc9bb3e3b08547a22e51fa66c6c188")
                    && matches(resources, "_distance.json", "246b7c3e1432f98c711d37437a3fd72be6157a58b85db100145f7568610d72f2")
                    && matches(resources, "_mask.fsh", "c93ca62afbf91e8f3be545c0791614ee9efab2b6f8185ae9cb14f60c5e4aefd7")
                    && matches(resources, "_mask.json", "365ef21d98034fb9d54ba864a2c36dc0bf5896efb86f249dc2169abc4c321956")
                    && matches(resources, "_quad.vsh", "26ce62d6e60d359b2ff1597b7312e8c85061b842d2e02ad188b23031d2179b8b")
                    && matches(resources, "_seed.fsh", "fd5ed7115b6edb3b69df9e2ce7725d37016f3600efe4a0fe2920ba8304e0815c")
                    && matches(resources, "_seed.json", "c4e53dcbf2d3c08b3b17b22b199647daba3529b3e63997076bea0ec3abb84978");
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError ignored) {
            // Older TaCZ builds can lack this optional pass.
        }
    }

    private static boolean matches(ResourceProvider resources, String suffix, String expected)
            throws IOException, NoSuchAlgorithmException {
        try (var in = resources.open(Platform.lensResource(suffix))) {
            byte[] bytes = in.readNBytes(32769);
            if (bytes.length > 32768) return false;
            String source = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            return expected.equals(HexFormat.of().formatHex(digest));
        }
    }

    // TaCZ renders one lens at a time on the render thread. Consume this hint only once.
    public static void nextContour(ScopeLensConfig config) {
        narrowEdges = stockContour && supported && config != null && LiteRenderer.ready()
                && ScopeContour.narrow(config.getEdgeWidth(), config.getVignetteWidth());
    }

    public static int firstJump(int original, int screenWidth, int screenHeight,
                                float minU, float minV, float maxU, float maxV) {
        boolean narrow = narrowEdges;
        narrowEdges = false;
        return narrow ? ScopeContour.firstJump(original, screenWidth, screenHeight, minU, minV, maxU, maxV)
                : original;
    }

    public static LensRegion region(Object lens, int width, int height) {
        LensRegion region = null;
        if (!DISABLED && supported && lens != null && LiteRenderer.ready()) {
            try {
                if (access == null) access = new Access(lens.getClass());
                region = access.read(lens, width, height);
            } catch (Throwable failure) {
                if (failure instanceof Error error && !(error instanceof LinkageError)) throw error;
                supported = false;
                GunPipeline.LOG.warn("Unrecognized TaCZ lens, keeping full snapshots until reload", failure);
            }
        }
        copies++;
        fullPixels += (long) width * height;
        if (region != null) cropped++;
        copiedPixels += region == null ? (long) width * height : (long) region.width() * region.height();
        return region;
    }

    static boolean safeSampling(int stencil, float distortion, float aberration) {
        // TaCZ assigns 1..128 before inversion. At the limit, 127 and 128 can alias another ocular.
        return stencil > 128 && stencil < 255 && distortion >= 0 && distortion <= 0.2f
                && aberration >= 0 && aberration <= 0.03f;
    }

    // Resolve the private TaCZ lens layout once. Missing fields must not prevent the mod from loading.
    private record Access(MethodHandle u, MethodHandle v, MethodHandle ru, MethodHandle rv,
                          MethodHandle config, MethodHandle stencil) {
        Access(Class<?> type) throws ReflectiveOperationException {
            this(getter(type, "centerU", float.class), getter(type, "centerV", float.class),
                    getter(type, "radiusU", float.class), getter(type, "radiusV", float.class),
                    getter(type, "config", ScopeLensConfig.class), getter(type, "stencil", int.class));
        }

        private static MethodHandle getter(Class<?> type, String name, Class<?> result)
                throws ReflectiveOperationException {
            var field = type.getDeclaredField(name);
            field.setAccessible(true);
            return MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(result, Object.class));
        }

        LensRegion read(Object lens, int width, int height) throws Throwable {
            ScopeLensConfig settings = (ScopeLensConfig) config.invokeExact(lens);
            if (!safeSampling((int) stencil.invokeExact(lens), settings.getDistortion(), settings.getAberration()))
                return null;
            return LensRegion.compute(width, height, (float) u.invokeExact(lens), (float) v.invokeExact(lens),
                    (float) ru.invokeExact(lens), (float) rv.invokeExact(lens));
        }
    }
}
