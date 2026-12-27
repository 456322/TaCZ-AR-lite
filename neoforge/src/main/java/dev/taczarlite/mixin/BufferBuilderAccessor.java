package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
    @Accessor("building")
    boolean taczArLite$isBuilding();

    @Accessor("vertices")
    int taczArLite$getVertices();
}
