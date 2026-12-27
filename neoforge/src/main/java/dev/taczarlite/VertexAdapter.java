package dev.taczarlite;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Bridge Mojang's 1.21 vertex calls to the small writer contract shared with Forge. */
abstract class VertexAdapter implements VertexConsumer {
    public abstract VertexConsumer vertex(double x, double y, double z);
    public abstract VertexConsumer uv(float u, float v);
    public abstract VertexConsumer normal(float x, float y, float z);
    public abstract void endVertex();

    public void vertex(double x, double y, double z, float red, float green, float blue, float alpha,
                       float u, float v, int overlayU, int overlayV, float nx, float ny, float nz) {
        vertex(x, y, z);
        uv(u, v);
        normal(nx, ny, nz);
        endVertex();
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        return vertex(x, y, z);
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return uv(u, v);
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float nx, float ny, float nz) {
        normal(nx, ny, nz);
        endVertex();
        return this;
    }
}
