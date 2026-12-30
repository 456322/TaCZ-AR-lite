package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(VertexBuffer.class)
public interface FeedbackBufferAccessor {
    @Accessor("mode") void lite$mode(VertexFormat.Mode mode);
    @Accessor("format") void lite$format(VertexFormat format);
    @Accessor("arrayObjectId") int lite$vao();
    @Accessor("vertexBufferId") int lite$vertices();
    @Accessor("indexBufferId") int lite$indices();
}
