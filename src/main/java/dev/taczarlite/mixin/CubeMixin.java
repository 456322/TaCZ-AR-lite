package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import dev.taczarlite.GunPipeline;
import dev.taczarlite.PackFaces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = {BedrockCubeBox.class, BedrockCubePerFace.class}, remap = false)
abstract class CubeMixin {
    @Unique private BedrockPolygon[] lite$faces;

    @ModifyExpressionValue(method = "compile", require = 0, at = {
            @At(value = "FIELD", target = "Lcom/tacz/guns/client/model/bedrock/BedrockCubeBox;polygons:[Lcom/tacz/guns/client/model/bedrock/BedrockPolygon;"),
            @At(value = "FIELD", target = "Lcom/tacz/guns/client/model/bedrock/BedrockCubePerFace;polygons:[Lcom/tacz/guns/client/model/bedrock/BedrockPolygon;")
    })
    private BedrockPolygon[] lite$filter(BedrockPolygon[] original) {
        if (!GunPipeline.packFaces()) return original;
        if (lite$faces == null) lite$faces = PackFaces.filter(original);
        return lite$faces;
    }
}
