package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
    @Invoker("endLastVertex")
    void taczArLite$finishVertex();

    @Accessor("format")
    VertexFormat taczArLite$format();

    @Accessor("mode")
    VertexFormat.Mode taczArLite$mode();

    @Accessor("elementsToFill")
    int taczArLite$pending();

    @Accessor("building")
    boolean taczArLite$isBuilding();

    @Accessor("vertices")
    int taczArLite$getVertices();
}
