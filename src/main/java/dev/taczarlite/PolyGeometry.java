package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/** Implemented by Mesh Loader's PolyMesh via an optional mixin. No loader classes in the ABI. */
public interface PolyGeometry {
    int getVertexCount();
    void compileForAcceleratedMesh(VertexConsumer output, int overlay);
    void compileConsumer(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                         float red, float green, float blue, float alpha);
}
