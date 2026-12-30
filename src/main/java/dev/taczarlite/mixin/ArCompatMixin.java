package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.tacz.guns.compat.ar.ARCompat;
import dev.taczarlite.GunPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Filter TaCZ's request only. An AR decision of false must always remain false. */
@Mixin(value = ARCompat.class, remap = false)
abstract class ArCompatMixin {
    @ModifyReturnValue(method = "shouldAccelerate()Z", at = @At("RETURN"))
    private static boolean lite$routeAr(boolean original) {
        return original && GunPipeline.allowTaCZAr();
    }
}
