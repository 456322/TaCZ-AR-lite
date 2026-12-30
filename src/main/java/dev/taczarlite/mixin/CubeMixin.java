package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import dev.taczarlite.GunPipeline;
import dev.taczarlite.PackFaces;
import dev.taczarlite.PackGeometry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = {BedrockCubeBox.class, BedrockCubePerFace.class}, remap = false)
abstract class CubeMixin implements PackGeometry.Cube {
    @Shadow(remap = false) @Final private BedrockPolygon[] polygons;

    @Override public BedrockPolygon[] lite$polygons() {
        return lite$filtered(polygons);
    }

    @Unique private BedrockPolygon[] lite$faces;

    @ModifyExpressionValue(method = "compile", require = 0, at = {
            @At(value = "FIELD", target = "Lcom/tacz/guns/client/model/bedrock/BedrockCubeBox;polygons:[Lcom/tacz/guns/client/model/bedrock/BedrockPolygon;"),
            @At(value = "FIELD", target = "Lcom/tacz/guns/client/model/bedrock/BedrockCubePerFace;polygons:[Lcom/tacz/guns/client/model/bedrock/BedrockPolygon;")
    })
    private BedrockPolygon[] lite$filter(BedrockPolygon[] original) {
        if (!GunPipeline.packFaces()) return original;
        return lite$filtered(original);
    }

    @Unique private BedrockPolygon[] lite$filtered(BedrockPolygon[] original) {
        if (lite$faces == null) lite$faces = PackFaces.filter(original);
        return lite$faces;
    }
}
