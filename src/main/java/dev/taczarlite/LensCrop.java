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
    private static boolean supported;
    private static Access access;
    private static long copies, cropped, fullPixels, copiedPixels;

    private LensCrop() {}

    static void reload(ResourceProvider resources) {
        supported = false;
        if (DISABLED) return;
        // Only the stock program has a known sampling bound. Check the resolved pack on reload.
        try {
            supported = matches(resources, "json", "ad9c8cfabfaaec746d9e42488d73ce6bba74164d8a56581f9b725a6f3231bfc0")
                    && matches(resources, "vsh", "aa2da3b1d62653d41a44c361b75c9ab3975848cdb2b7700792d14b8e12cd4d21")
                    && matches(resources, "fsh", "73dd88a28491bcdd6d539023a8f5cd95fd3438c36c746cf540cd07d82e2a5af8");
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError ignored) {
            // Older TaCZ builds can lack this optional pass.
        }
    }

    private static boolean matches(ResourceProvider resources, String extension, String expected)
            throws IOException, NoSuchAlgorithmException {
        try (var in = resources.open(Platform.lensResource(extension))) {
            byte[] bytes = in.readNBytes(32769);
            if (bytes.length > 32768) return false;
            String source = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            return expected.equals(HexFormat.of().formatHex(digest));
        }
    }

    public static LensRegion region(Object lens, int width, int height) {
        LensRegion region = null;
        if (supported && lens != null && LiteRenderer.ready()) {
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
