package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL40;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

final class Mesh implements AutoCloseable {
    private static final int MAX_VERTICES = 262144;
    private static final int VERTICES_PER_QUAD = 4;
    private static final int MAX_VERTICES_PER_CUBE = 6 * VERTICES_PER_QUAD;
    static final int FLOATS_PER_VERTEX = 9;
    private static final int STRIDE = FLOATS_PER_VERTEX * Float.BYTES;
    private static final int COMMAND_INTS = 5;

    private static final boolean CULL = !Boolean.getBoolean("taczarlite.disableCulling");
    private static final boolean STATS = Boolean.getBoolean("taczarlite.cullStats");
    // One render-thread staging buffer, shared by all meshes. Never read back GPU data.
    private static ByteBuffer staging;
    private final VisibleIndices indices;
    private final Matrix4f clipFromLocal = new Matrix4f();
    private final Matrix4f clipFromView = new Matrix4f();
    long lastUse;
    private PartGeometry[] parts;
    private int vertexArray;
    private int vertexBuffer;
    private int indexBuffer;
    private int indirectBuffer;
    private int lastInstanceCount = -1;

    private Mesh(PartGeometry[] parts, int[] ends) {
        this.parts = parts;
        this.indices = new VisibleIndices(ends);
    }

    /** Returns null when the batch cannot be baked. The caller restores GL bindings. */
    static Mesh bake(Batch batch) {
        int partCount = batch.size();
        int cubeCount = 0;
        for (int i = 0; i < partCount; i++) {
            int count = batch.part(i).cubes.size();
            if (count > MAX_VERTICES / MAX_VERTICES_PER_CUBE - cubeCount) {
                return null;
            }
            cubeCount += count;
        }
        if (cubeCount == 0) {
            return null;
        }

        PartGeometry[] parts = new PartGeometry[partCount];
        int[] ends = new int[partCount];
        FloatBuffer vertices = MemoryUtil.memAllocFloat(cubeCount * MAX_VERTICES_PER_CUBE * FLOATS_PER_VERTEX);
        try {
            PoseStack.Pose identityPose = new PoseStack().last();
            VertexWriter writer = new VertexWriter(vertices);
            for (int i = 0; i < partCount; i++) {
                BedrockPart part = batch.part(i);
                boolean unshaded = batch.unshaded(i);
                BedrockCube[] cubes = part.cubes.toArray(new BedrockCube[part.cubes.size()]);
                int first = vertices.position() / FLOATS_PER_VERTEX;
                writer.setBone(i, unshaded);
                for (BedrockCube cube : cubes) {
                    int start = writer.emitted;
                    cube.compile(identityPose, writer, 0, 0, 1, 1, 1, 1);
                    int emitted = writer.emitted - start;
                    // Face compaction can omit some or all of the six quads.
                    if (emitted > MAX_VERTICES_PER_CUBE || emitted % VERTICES_PER_QUAD != 0) {
                        return null;
                    }
                }
                ends[i] = vertices.position() / FLOATS_PER_VERTEX;
                parts[i] = new PartGeometry(part, unshaded, cubes,
                        PartBounds.from(vertices, first, ends[i] - first));
            }

            vertices.flip();
            Mesh mesh = new Mesh(parts, ends);
            if (STATS) GunPipeline.LOG.info("TaCZ-AR-lite bake: {} -> {} vertices, {} -> {} indices, {}-bit",
                    writer.emitted, ends[partCount - 1], writer.emitted / 4 * 6,
                    ends[partCount - 1] / 4 * 6, mesh.indices.bytesPerIndex() * 8);
            // Cache the layout even if the entire model was made of empty faces.
            if (!vertices.hasRemaining()) return mesh;
            boolean uploaded = false;
            try {
                uploaded = mesh.upload(vertices);
                return uploaded ? mesh : null;
            } finally {
                if (!uploaded) mesh.close();
            }
        } catch (BufferOverflowException overflow) {
            return null;
        } finally {
            MemoryUtil.memFree(vertices);
        }
    }

    private boolean upload(FloatBuffer vertices) {
        vertexArray = GL40.glGenVertexArrays();
        vertexBuffer = GL40.glGenBuffers();
        indexBuffer = GL40.glGenBuffers();
        indirectBuffer = GL40.glGenBuffers();
        if (vertexArray == 0 || vertexBuffer == 0 || indexBuffer == 0 || indirectBuffer == 0) {
            return false;
        }

        GL40.glBindVertexArray(vertexArray);
        GL40.glBindBuffer(GL40.GL_ARRAY_BUFFER, vertexBuffer);
        GL40.glBufferData(GL40.GL_ARRAY_BUFFER, vertices, GL40.GL_STATIC_DRAW);
        if (!hasStorage(GL40.GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES)) {
            return false;
        }
        floatAttribute(0, 3, 0);  // Position
        floatAttribute(2, 2, 3);  // UV0
        floatAttribute(5, 3, 5);  // Normal
        floatAttribute(3, 1, 8);  // UV1 holds a bone index in this shader.

        GL40.glBindBuffer(GL40.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        GL40.glBufferData(GL40.GL_ELEMENT_ARRAY_BUFFER, indices.capacityBytes(), GL40.GL_DYNAMIC_DRAW);
        if (!hasStorage(GL40.GL_ELEMENT_ARRAY_BUFFER, indices.capacityBytes())) return false;
        GL40.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, indirectBuffer);
        GL40.glBufferData(GL40.GL_DRAW_INDIRECT_BUFFER, COMMAND_INTS * Integer.BYTES, GL40.GL_DYNAMIC_DRAW);
        return hasStorage(GL40.GL_DRAW_INDIRECT_BUFFER, COMMAND_INTS * Integer.BYTES);
    }

    private static boolean hasStorage(int target, int size) {
        return GL40.glGetBufferParameteri(target, GL40.GL_BUFFER_SIZE) == size;
    }

    private static void floatAttribute(int index, int size, int offset) {
        GL40.glVertexAttribPointer(index, size, GL40.GL_FLOAT, false, STRIDE, offset * (long) Float.BYTES);
        GL40.glEnableVertexAttribArray(index);
    }

    static void writeIndirectCommand(IntBuffer command, int indexCount) {
        writeIndirectCommand(command, indexCount, 1);
    }

    static void writeIndirectCommand(IntBuffer command, int indexCount, int instanceCount) {
        // count, instanceCount, firstIndex, baseVertex, reserved (GL 4.0).
        command.put(indexCount).put(instanceCount).put(0).put(0).put(0).flip();
    }

    boolean matches(Batch batch) {
        if (parts == null || parts.length != batch.size()) {
            return false;
        }
        for (int i = 0; i < parts.length; i++) {
            PartGeometry saved = parts[i];
            BedrockPart part = batch.part(i);
            if (saved.part != part || saved.unshaded != batch.unshaded(i) || saved.cubes.length != part.cubes.size()) {
                return false;
            }
            for (int j = 0; j < saved.cubes.length; j++) {
                if (saved.cubes[j] != part.cubes.get(j)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Re-evaluate pose-dependent visibility without changing the mesh cache key. */
    boolean visible(Batch batch, Matrix4fc projection, Matrix4fc modelView) {
        if (vertexArray == 0) return false;
        clipFromView.set(projection).mul(modelView);
        double bound = PartBounds.rowNorm(projection) * PartBounds.rowNorm(modelView);
        for (int i = 0; i < parts.length; ++i) {
            Matrix4fc pose = batch.pose(i);
            boolean hidden = CULL && parts[i].bounds.outside(clipFromView.mul(pose, clipFromLocal),
                    bound * PartBounds.rowNorm(pose));
            indices.set(i, !hidden);
        }
        return !indices.empty();
    }

    void draw() {
        draw(1);
    }

    void draw(int instances) {
        if (instances <= 0) return;
        GL40.glBindVertexArray(vertexArray);
        GL40.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, indirectBuffer);
        boolean changed = indices.changed();
        if (changed) {
            int bytes = indices.capacityBytes();
            if (staging == null || staging.capacity() < bytes) {
                staging = BufferUtils.createByteBuffer(Integer.highestOneBit(bytes - 1) << 1);
            }
            indices.write(staging);
            GL40.glBufferSubData(GL40.GL_ELEMENT_ARRAY_BUFFER, 0, staging);
            indices.markUploaded();
            if (STATS) GunPipeline.LOG.info("TaCZ-AR-lite visible indices: {} / {}", indices.indexCount(),
                    bytes / indices.bytesPerIndex());
        }
        if (changed || instances != lastInstanceCount) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer command = stack.mallocInt(COMMAND_INTS);
                writeIndirectCommand(command, indices.indexCount(), instances);
                GL40.glBufferSubData(GL40.GL_DRAW_INDIRECT_BUFFER, 0, command);
            }
            lastInstanceCount = instances;
        }
        int type = indices.bytesPerIndex() == 2 ? GL40.GL_UNSIGNED_SHORT : GL40.GL_UNSIGNED_INT;
        GL40.glDrawElementsIndirect(GL40.GL_TRIANGLES, type, 0L);
    }

    long visibleLow() { return indices.visibleLow(); }
    long visibleHigh() { return indices.visibleHigh(); }
    void restoreVisible(long low, long high) { indices.restoreVisible(low, high); }

    // Rare late failure: rebuild vanilla output from the CPU pose block, never read the GPU.
    void replay(ByteBuffer poses, int base, int count, VertexConsumer output) {
        var pose = new PoseStack().last();
        for (int n = 0; n < count; ++n) {
            for (int i = 0; i < parts.length; ++i) {
                int offset = (base + n * parts.length + i) * Batch.STRIDE;
                pose.pose().set(offset, poses);
                pose.normal().set(
                        poses.getFloat(offset + 64), poses.getFloat(offset + 68), poses.getFloat(offset + 72),
                        poses.getFloat(offset + 80), poses.getFloat(offset + 84), poses.getFloat(offset + 88),
                        poses.getFloat(offset + 96), poses.getFloat(offset + 100), poses.getFloat(offset + 104));
                int overlay = poses.getInt(offset + 112) | (poses.getInt(offset + 116) << 16);
                int light = poses.getInt(offset + 120) | (poses.getInt(offset + 124) << 16);
                VertexConsumer consumer = parts[i].unshaded
                        ? com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer.wrap(output) : output;
                parts[i].part.compile(pose, consumer, light, overlay, 1, 1, 1, 1);
            }
        }
    }

    long storageBytes() {
        if (vertexBuffer == 0) return 0;
        return (long) indices.vertexCount() * STRIDE + indices.capacityBytes()
                + COMMAND_INTS * (long) Integer.BYTES;
    }

    @Override
    public void close() {
        if (vertexArray != 0) {
            GL40.glDeleteVertexArrays(vertexArray);
            vertexArray = 0;
        }
        if (vertexBuffer != 0) {
            GL40.glDeleteBuffers(vertexBuffer);
            vertexBuffer = 0;
        }
        if (indexBuffer != 0) {
            GL40.glDeleteBuffers(indexBuffer);
            indexBuffer = 0;
        }
        if (indirectBuffer != 0) {
            GL40.glDeleteBuffers(indirectBuffer);
            indirectBuffer = 0;
        }
        parts = null;
    }

    private record PartGeometry(BedrockPart part, boolean unshaded, BedrockCube[] cubes, PartBounds bounds) {
    }

    static final class VertexWriter implements VertexConsumer {
        private final FloatBuffer vertices;
        private int bone;
        private int emitted;
        private boolean unshaded;
        private float x, y, z, u, v, nx, ny, nz;

        VertexWriter(FloatBuffer vertices) {
            this.vertices = vertices;
        }

        void setBone(int bone, boolean unshaded) {
            this.bone = bone;
            this.unshaded = unshaded;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float) x;
            this.y = (float) y;
            this.z = (float) z;
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer normal(float nx, float ny, float nz) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            return this;
        }

        @Override
        public void endVertex() {
            vertices.put(x).put(y).put(z).put(u).put(v);
            if (unshaded) {
                vertices.put(0.0F).put(1.0F).put(0.0F);
            } else {
                vertices.put(nx).put(ny).put(nz);
            }
            vertices.put(bone);
            if (++emitted % VERTICES_PER_QUAD == 0 && CULL) {
                int first = vertices.position() - VERTICES_PER_QUAD * FLOATS_PER_VERTEX;
                if (FaceCull.degenerate(vertices, first)) vertices.position(first);
            }
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }
}
