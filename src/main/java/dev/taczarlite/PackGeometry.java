package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Local topology belongs to the TaCZ part. Only the render thread uses the shared scratch space. */
public final class PackGeometry {
    public interface Cube {
        BedrockPolygon[] lite$polygons();
    }

    static final int STRIDE = Platform.PACK_STRIDE;
    private static final int MAX_CUBES = 2048;
    private static final int CHUNK = 2048;
    private static final Vector4f[] transformed = new Vector4f[8];
    private static final Vector3f normal = new Vector3f();
    private static ByteBuffer scratch;
    private static boolean writing;

    static {
        for (int i = 0; i < transformed.length; i++) transformed[i] = new Vector4f();
    }

    private final BedrockCube[] cubes;
    private final Vector3f[] corners;
    private final byte[] indices;
    private final float[] uv;
    private final int[] ends;
    private final long[] centers;

    private PackGeometry(BedrockCube[] cubes, int count) {
        this.cubes = cubes;
        corners = new Vector3f[cubes.length * 8];
        ends = new int[cubes.length];
        indices = new byte[count];
        uv = new float[count * 2];
        centers = new long[count / 4];
    }

    public static PackGeometry bake(BedrockPart part) {
        if (part.cubes.size() > MAX_CUBES || !Batch.supported(part)) return null;
        BedrockCube[] cubes = part.cubes.toArray(new BedrockCube[0]);
        int vertices = 0;
        for (BedrockCube cube : cubes) {
            if (!(cube instanceof Cube access)) return null;
            var faces = access.lite$polygons();
            if (faces.length > 6) return null;
            vertices += faces.length * 4;
        }
        PackGeometry baked = new PackGeometry(cubes, vertices);
        for (int i = 0; i < cubes.length; ++i) {
            if (!baked.index(i, ((Cube) cubes[i]).lite$polygons())) return null;
        }
        return baked;
    }

    // BedrockVertex.remap shares a position across UV seams. Retain its reference, not a copy
    // of its coordinates, so local rotations, mirrors and updated positions remain visible.
    private boolean index(int cube, BedrockPolygon[] faces) {
        int base = cube * 8, unique = 0, pos = cube == 0 ? 0 : ends[cube - 1];
        for (BedrockPolygon face : faces) {
            if (face == null || face.vertices.length != 4) return false;
            for (var vertex : face.vertices) {
                int index = 0;
                while (index < unique && corners[base + index] != vertex.pos) index++;
                if (index == unique) {
                    if (unique == 8) return false;
                    corners[base + unique++] = vertex.pos;
                }
                indices[pos] = (byte) index;
                uv[pos * 2] = vertex.u;
                uv[pos * 2 + 1] = vertex.v;
                ++pos;
            }
            centers[(pos >> 2) - 1] = center(uv, pos * 2 - 8);
        }
        ends[cube] = pos;
        return true;
    }

    static long center(float[] uv, int i) {
        float u = (uv[i] + uv[i+2] + uv[i+4] + uv[i+6]) * .25f;
        float v = (uv[i+1] + uv[i+3] + uv[i+5] + uv[i+7]) * .25f;
        return Integer.toUnsignedLong(Float.floatToRawIntBits(u)) | ((long) Float.floatToRawIntBits(v) << 32);
    }

    public boolean matches(BedrockPart part) {
        if (part.cubes.size() != cubes.length) return false;
        for (int i = 0; i < cubes.length; i++) if (part.cubes.get(i) != cubes[i]) return false;
        return true;
    }

    int faces() { return centers.length; }

    // One record per quad, in the same order as the CPU consumer. Keep the four original
    // positions (including mirrored winding) so the GPU can derive the world-space normal.
    void writeFaces(ByteBuffer buffer, int slot) {
        int vertex = 0;
        for (int cube = 0; cube < cubes.length; cube++) {
            while (vertex < ends[cube]) {
                for (int k = 0; k < 4; k++) {
                    Vector3f v = corners[cube * 8 + indices[vertex + k]];
                    buffer.putFloat(v.x / 16f).putFloat(v.y / 16f).putFloat(v.z / 16f);
                }
                for (int k = 0; k < 8; k++) buffer.putFloat(uv[vertex * 2 + k]);
                buffer.putInt(slot);
                vertex += 4;
            }
        }
    }

    public boolean submit(PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        return submit(pose.pose(), out, light, overlay, PackWriter.ids());
    }

    boolean submit(Matrix4fc pose, VertexConsumer out, int light, int overlay, long ids) {
        if (writing || indices.length == 0 || !PackWriter.aligned(out)) return false;
        writing = true;
        try {
            if (scratch == null) scratch = BufferUtils.createByteBuffer(CHUNK * STRIDE);
            int vertex = 0, count = 0;
            for (int i = 0; i < cubes.length; ++i) {
                if (count + ends[i] - vertex > CHUNK) {
                    PackWriter.push(out, MemoryUtil.memAddress(scratch), count);
                    count = 0;
                }
                transform(pose, corners, i * 8, transformed);
                while (vertex < ends[i]) {
                    quad(scratch, count * STRIDE, transformed[indices[vertex]], transformed[indices[vertex+1]],
                            transformed[indices[vertex+2]], transformed[indices[vertex+3]], uv, vertex * 2, light, overlay, ids, centers[vertex >> 2]);
                    vertex += 4;
                    count += 4;
                }
            }
            if (count > 0) PackWriter.push(out, MemoryUtil.memAddress(scratch), count);
            GunPipeline.submitted();
            return true;
        } finally {
            writing = false;
        }
    }

    static void transform(Matrix4fc matrix, Vector3f[] positions, int start, Vector4f[] result) {
        for (int k = 0; k < 8; k++) {
            Vector3f v = positions[start + k];
            if (v == null) break;
            result[k].set(v.x / 16f, v.y / 16f, v.z / 16f, 1).mul(matrix);
        }
    }

    // Iris and Oculus replace the normal with the normalized cross of the two transformed
    // diagonals in the world quad path.
    static void quad(ByteBuffer dst, int pos, Vector4f a, Vector4f b, Vector4f c, Vector4f d,
                     float[] uv, int offset, int light, int overlay, long ids, long center) {
        float x = c.x-a.x, y = c.y-a.y, z = c.z-a.z;
        float u = d.x-b.x, v = d.y-b.y, w = d.z-b.z;
        Platform.normalizeFace(normal.set(y*w-z*v, z*u-x*w, x*v-y*u));
        int packed = ((int)(normal.x*127f) & 255) | (((int)(normal.y*127f) & 255) << 8)
                | (((int)(normal.z*127f) & 255) << 16);
        int tangent = quadTangent(PackWriter.tangent(normal, a, b, c, uv, offset));
        vertex(dst, pos, a, uv, offset, light, overlay, packed, ids, center, tangent);
        vertex(dst, pos+STRIDE, b, uv, offset+2, light, overlay, packed, ids, center, tangent);
        vertex(dst, pos+2*STRIDE, c, uv, offset+4, light, overlay, packed, ids, center, tangent);
        vertex(dst, pos+3*STRIDE, d, uv, offset+6, light, overlay, packed, ids, center, tangent);
    }

    static int quadTangent(int tangent) {
        // Iris's float overload signals a zero tangent with -1. Its quad path stores (0,0,0,+1).
        return tangent == -1 ? 0x7f000000 : tangent;
    }

    static void vertex(ByteBuffer dst, int p, Vector4f v, float[] uv, int i,
                       int light, int overlay, int packed, long ids, long center, int tangent) {
        dst.putFloat(p, v.x).putFloat(p+4, v.y).putFloat(p+8, v.z).putInt(p+12, -1)
                .putFloat(p+16, uv[i]).putFloat(p+20, uv[i+1])
                .putInt(p+24, overlay).putInt(p+28, light).putInt(p+32, packed)
                .putInt(p+36, (int) ids).putShort(p+40, (short)(ids >>> 32))
                .putLong(p+42, center).putInt(p+50, tangent);
    }
}
