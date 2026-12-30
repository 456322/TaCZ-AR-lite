package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.taczarlite.HudText;
import java.text.DecimalFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** No GUI or GL hooks. Missing or replaced format calls simply skip this optimization. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.overlay.GunHudOverlay", remap = false)
abstract class HudTextMixin {
    @Unique private final HudText lite$hud = HudText.create();

    @WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/text/DecimalFormat;format(J)Ljava/lang/String;"))
    private String lite$ammo(DecimalFormat fmt, long value, Operation<String> original) {
        if (lite$hud == null) return original.call(fmt, value);
        String hit = lite$hud.integer(fmt, value);
        if (hit != null) return hit;
        String result = original.call(fmt, value);
        lite$hud.rememberInteger(fmt, value, result);
        return result;
    }

    @WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/text/DecimalFormat;format(D)Ljava/lang/String;"))
    private String lite$percent(DecimalFormat fmt, double value, Operation<String> original) {
        if (lite$hud == null) return original.call(fmt, value);
        String hit = lite$hud.percent(fmt, value);
        if (hit != null) return hit;
        String result = original.call(fmt, value);
        lite$hud.rememberPercent(fmt, value, result);
        return result;
    }

    @WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;"))
    private String lite$version(String pattern, Object[] args, Operation<String> original) {
        if (lite$hud == null) return original.call(pattern, args);
        String hit = lite$hud.version(pattern, args);
        if (hit != null) return hit;
        String result = original.call(pattern, args);
        lite$hud.rememberVersion(pattern, args, result);
        return result;
    }
}
