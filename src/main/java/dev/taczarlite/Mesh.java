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
import java.util.BitSet;

final class Mesh implements AutoCloseable {
    private static final int MAX_VERTICES = 262144;
    private static final int VERTICES_PER_QUAD = 4;
    private static final int MAX_VERTICES_PER_CUBE = 6 * VERTICES_PER_QUAD;
    static final int FLOATS_PER_VERTEX = 9;
    private static final int STRIDE = FLOATS_PER_VERTEX * Float.BYTES;
    private static final int COMMAND_INTS = 5;
    // Mesh Loader emits triangles padded to quads. Bound dense meshes by the existing
    // resident budget, including the worst case of six 32-bit indices per quad.
    static final int MAX_POLY_VERTICES = (int) ((LiteRenderer.MAX_BYTES - COMMAND_INTS * Integer.BYTES)
            / (4 * STRIDE + 6 * Integer.BYTES)) * 4;

    private static final boolean CULL = !Boolean.getBoolean("taczarlite.disableCulling");
    private static final boolean COMPACT_TRIANGLES = !Boolean.getBoolean("taczarlite.disableTriangleCompaction");
    private static final boolean STATS = Boolean.getBoolean("taczarlite.cullStats");
    // One render-thread staging buffer, shared by all meshes. Never read back GPU data.
    private static ByteBuffer staging;
    private final VisibleIndices indices;
    private final SlotLayout layout;
    private static final QuadSort SORT = new QuadSort();
    private final float[] centers;
    private final Matrix4f clipFromLocal = new Matrix4f();
    private final Matrix4f clipFromView = new Matrix4f();
    long lastUse;
    private PartGeometry[] parts;
    private int vertexArray;
    private int vertexBuffer;
    private int indexBuffer;
    private int indirectBuffer;
    private int lastInstanceCount = -1, lastFirstIndex, lastIndexCount;

    private Mesh(SlotLayout layout, PartGeometry[] parts, VisibleIndices indices, float[] centers) {
        this.centers = centers;
        this.layout = layout;
        this.parts = parts;
        this.indices = indices;
    }

    /** Build once on first use. Do not also replay the same model while waiting for a second copy. */
    static Prepared prepare(SlotLayout layout) { return prepare(layout, false); }

    static Prepared prepare(SlotLayout layout, boolean translucent) {
        int n = layout.size();
        PartGeometry[] parts = new PartGeometry[n];
        int[] ends = new int[n];
        FloatBuffer vertices = MemoryUtil.memAllocFloat(layout.capacity() * FLOATS_PER_VERTEX);
        boolean transferred = false;
        try {
            PoseStack.Pose identity = new PoseStack().last();
            VertexWriter writer = new VertexWriter(vertices);
            for (int i = 0; i < n; i++) {
                Object part = layout.part(i);
                boolean unshaded = layout.unshaded(i);
                BedrockCube[] cubes = null;
                int first = vertices.position() / FLOATS_PER_VERTEX;
                int before = writer.emitted;
                writer.setBone(i, unshaded, part instanceof PolyGeometry);
                if (part instanceof PolyGeometry poly) {
                    poly.compileForAcceleratedMesh(writer, 0);
                    if (writer.emitted - before != poly.getVertexCount()) return null;
                } else {
                    cubes = ((BedrockPart) part).cubes.toArray(new BedrockCube[0]);
                    for (BedrockCube cube : cubes) {
                        int start = writer.emitted;
                        cube.compile(identity, writer, 0, 0, 1, 1, 1, 1);
                        int emitted = writer.emitted - start;
                        if (emitted > MAX_VERTICES_PER_CUBE || emitted % VERTICES_PER_QUAD != 0) return null;
                    }
                }
                ends[i] = vertices.position() / FLOATS_PER_VERTEX;
                parts[i] = new PartGeometry(part, unshaded, cubes, writer.emitted - before,
                        PartBounds.from(vertices, first, ends[i] - first));
            }
            vertices.flip();
            Mesh mesh = new Mesh(layout, parts, writer.indices(ends), translucent ? QuadSort.centers(vertices) : null);
            if (STATS) GunPipeline.LOG.info("TaCZ-AR-lite bake: {} -> {} vertices, {} -> {} indices, {}-bit",
                    writer.emitted, ends[n - 1], writer.emitted / 4 * 6,
                    mesh.indices.capacityBytes() / mesh.indices.bytesPerIndex(), mesh.indices.bytesPerIndex() * 8);
            Prepared result = new Prepared(mesh, vertices);
            transferred = true;
            return result;
        } catch (BufferOverflowException overflow) {
            return null;
        } finally {
            if (!transferred) MemoryUtil.memFree(vertices);
        }
    }

    static final class Prepared implements AutoCloseable {
        final Mesh mesh;
        final FloatBuffer vertices;

        private Prepared(Mesh mesh, FloatBuffer vertices) {
            this.mesh = mesh;
            this.vertices = vertices;
        }

        boolean upload() {
            boolean uploaded = false;
            try {
                uploaded = mesh.upload(vertices);
                return uploaded;
            } finally {
                if (!uploaded) mesh.close();
            }
        }

        @Override public void close() {
            MemoryUtil.memFree(vertices);
        }
    }

    static Mesh bake(Batch batch) {
        SlotLayout layout = SlotLayout.create(null, batch, null);
        if (layout == null || layout.capacity() == 0) return null;
        try (Prepared data = prepare(layout)) {
            if (data == null) return null;
            return !data.vertices.hasRemaining() || data.upload() ? data.mesh : null;
        }
    }

    static int vertexLimit(Object part) {
        return part instanceof PolyGeometry ? MAX_POLY_VERTICES : MAX_VERTICES;
    }

    static long vertexCapacity(Object part) {
        long n = part instanceof PolyGeometry poly ? poly.getVertexCount()
                : (long) ((BedrockPart) part).cubes.size() * MAX_VERTICES_PER_CUBE;
        return n < 0 || n % VERTICES_PER_QUAD != 0 ? -1 : n;
    }

    static int vertexCapacity(Batch batch) {
        long total = 0;
        int limit = batch.size() > 0 && batch.part(0) instanceof PolyGeometry ? MAX_POLY_VERTICES : MAX_VERTICES;
        for (int i = 0; i < batch.size(); i++) {
            Object part = batch.part(i);
            long vertices = vertexCapacity(part);
            if (vertices < 0 || vertices % VERTICES_PER_QUAD != 0 || vertices > limit - total) return -1;
            total += vertices;
        }
        return (int) total;
    }

    boolean poly() { return parts[0].part instanceof PolyGeometry; }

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

    SlotLayout layout() { return layout; }

    /** Validate only referenced slots. A hidden part is checked again the first time it reappears. */
    boolean match(Batch batch, int[] slots) {
        long low = 0, high = 0;
        for (int i = 0; i < batch.size(); i++) {
            Object part = batch.part(i);
            int slot = layout.slot(part, batch.unshaded(i));
            if (slot < 0) return false;
            if (centers != null) {
                while (((slot < 64 ? low : high) & (1L << slot)) != 0) {
                    slot = layout.nextSlot(slot);
                    if (slot == 0) return false;
                }
                if (slot < 64) low |= 1L << slot;
                else high |= 1L << slot;
            }
            PartGeometry saved = parts[slot];
            if (part instanceof PolyGeometry poly) {
                if (saved.emitted != poly.getVertexCount()) return false;
            } else {
                var cubes = ((BedrockPart) part).cubes;
                if (saved.cubes.length != cubes.size()) return false;
                for (int j = 0; j < saved.cubes.length; j++) {
                    if (saved.cubes[j] != cubes.get(j)) return false;
                }
            }
            slots[i] = slot;
        }
        return true;
    }

    void collect(Batch batch, int[] slots, PosePlan plan, Matrix4fc projection, Matrix4fc modelView) {
        plan.reset();
        if (vertexArray == 0) return;
        clipFromView.set(projection).mul(modelView);
        double bound = PartBounds.rowNorm(projection) * PartBounds.rowNorm(modelView);
        for (int i = 0; i < batch.size(); ++i) {
            int slot = slots[i];
            if (!indices.hasGeometry(slot)) continue;
            Matrix4fc pose = batch.pose(i);
            if (CULL && parts[slot].bounds.outside(clipFromView.mul(pose, clipFromLocal),
                    bound * PartBounds.rowNorm(pose))) continue;
            plan.add(i, slot);
        }
    }

    // Translucent meshes are keyed by model, cutouts by root. Their VAOs and EBOs never alias.
    int sort(Batch batch, PosePlan plan, com.mojang.blaze3d.vertex.VertexSorting sorting) {
        ensureStaging();
        return SORT.write(centers, indices, plan, batch, sorting, staging);
    }

    void drawSorted(int count) {
        GL40.glBindVertexArray(vertexArray);
        GL40.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, indirectBuffer);
        GL40.glBufferSubData(GL40.GL_ELEMENT_ARRAY_BUFFER, 0, staging);
        submit(1, 0, count);
    }

    private void ensureStaging() {
        int bytes = indices.capacityBytes();
        if (staging == null || staging.capacity() < bytes)
            staging = BufferUtils.createByteBuffer(Integer.highestOneBit(bytes - 1) << 1);
    }

    void draw() {
        draw(1);
    }

    void draw(int instances) {
        draw(instances, true);
    }

    void draw(int instances, boolean bind) {
        if (instances <= 0) return;
        if (bind) {
            GL40.glBindVertexArray(vertexArray);
            GL40.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, indirectBuffer);
        }
        int firstIndex = indices.changed() ? indices.uploadedSlice() : 0;
        if (firstIndex < 0) {
            firstIndex = 0;
            int bytes = indices.capacityBytes();
            ensureStaging();
            indices.write(staging);
            GL40.glBufferSubData(GL40.GL_ELEMENT_ARRAY_BUFFER, 0, staging);
            indices.markUploaded();
            if (STATS) GunPipeline.LOG.info("TaCZ-AR-lite visible indices: {} / {}", indices.indexCount(),
                    bytes / indices.bytesPerIndex());
        }
        submit(instances, firstIndex, indices.indexCount());
    }

    private void submit(int instances, int firstIndex, int count) {
        if (firstIndex != lastFirstIndex || count != lastIndexCount || instances != lastInstanceCount) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer command = stack.mallocInt(COMMAND_INTS);
                writeIndirectCommand(command, count, instances);
                command.put(2, firstIndex);
                GL40.glBufferSubData(GL40.GL_DRAW_INDIRECT_BUFFER, 0, command);
            }
            lastInstanceCount = instances;
            lastFirstIndex = firstIndex;
            lastIndexCount = count;
        }
        int type = indices.bytesPerIndex() == 2 ? GL40.GL_UNSIGNED_SHORT : GL40.GL_UNSIGNED_INT;
        GL40.glDrawElementsIndirect(GL40.GL_TRIANGLES, type, 0L);
    }

    void foldRepeat(Batch batch, PosePlan plan) { plan.foldRepeat(batch, indices); }

    void restoreVisible(long low, long high, long tailLow, long tailHigh) {
        indices.restoreVisible(low, high, tailLow, tailHigh);
    }

    // Rare late failure: rebuild vanilla output from the CPU pose block, never read the GPU.
    void replay(ByteBuffer poses, DrawList.Run<Mesh, ?> run, VertexConsumer output) {
        var pose = new PoseStack().last();
        int first = run.firstSlot();
        for (int n = 0; n < run.instances; ++n) {
            int passes = (run.tailLow | run.tailHigh) == 0 ? 1 : 2;
            for (int pass = 0; pass < passes; pass++) {
                long low = pass == 0 ? run.low : run.tailLow;
                long high = pass == 0 ? run.high : run.tailHigh;
                for (int i = first; i < parts.length; ++i) {
                    if (((i < 64 ? low : high) & (1L << (i & 63))) == 0) continue;
                    int slot = (run.base + n * run.stride + i - first) * PosePlan.LANE;
                    int address = (int) poses.getFloat(slot + 12) * PosePlan.LANE;
                    pose.pose().set(address, poses);
                    pose.pose().setColumn(3, new org.joml.Vector4f(poses.getFloat(slot), poses.getFloat(slot + 4),
                            poses.getFloat(slot + 8), poses.getFloat(address + 60)));
                    pose.normal().set(
                            poses.getFloat(address + 48), poses.getFloat(address + 52), poses.getFloat(address + 56),
                            poses.getFloat(address + 64), poses.getFloat(address + 68), poses.getFloat(address + 72),
                            poses.getFloat(address + 80), poses.getFloat(address + 84), poses.getFloat(address + 88));
                    int overlay = (int) poses.getFloat(address + 96) | (int) poses.getFloat(address + 100) << 16;
                    int light = (int) poses.getFloat(address + 104) | (int) poses.getFloat(address + 108) << 16;
                    VertexConsumer consumer = parts[i].unshaded
                            ? com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer.wrap(output) : output;
                    Batch.replayPart(parts[i].part, pose, consumer, light, overlay, 1);
                }
            }
        }
    }

    long storageBytes() {
        if (indices.vertexCount() == 0) return 0;
        return (long) indices.vertexCount() * STRIDE + indices.capacityBytes()
                + COMMAND_INTS * (long) Integer.BYTES + (centers == null ? 0 : (long) centers.length * Float.BYTES);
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

    private record PartGeometry(Object part, boolean unshaded, BedrockCube[] cubes, int emitted, PartBounds bounds) {
    }

    static final class VertexWriter extends VertexAdapter {
        private final FloatBuffer vertices;
        private int bone;
        private int emitted;
        private boolean unshaded;
        private boolean compactTriangles;
        private BitSet triangleStarts;
        private float x, y, z, u, v, nx, ny, nz;

        VertexWriter(FloatBuffer vertices) {
            this.vertices = vertices;
        }

        void setBone(int bone, boolean unshaded) {
            setBone(bone, unshaded, false);
        }

        void setBone(int bone, boolean unshaded, boolean poly) {
            this.bone = bone;
            this.unshaded = unshaded;
            compactTriangles = COMPACT_TRIANGLES && poly;
        }

        VisibleIndices indices(int[] ends) {
            return new VisibleIndices(ends, triangleStarts);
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
            if (++emitted % VERTICES_PER_QUAD != 0 || !CULL) return;
            int first = vertices.position() - VERTICES_PER_QUAD * FLOATS_PER_VERTEX;
            if (FaceCull.degenerate(vertices, first)) {
                vertices.position(first);
                return;
            }
            if (!compactTriangles) return;
            int triangle = FaceCull.paddedTriangle(vertices, first);
            if (triangle == 0) return;
            if (triangle == FaceCull.KEEP_SECOND) {
                // Preserve the original C, D, A order, including each vertex's UV and normal.
                for (int i = 0; i < FLOATS_PER_VERTEX; ++i) {
                    int a = first + i, b = a + FLOATS_PER_VERTEX, c = b + FLOATS_PER_VERTEX;
                    float saved = vertices.get(a);
                    vertices.put(a, vertices.get(c)).put(b, vertices.get(c + FLOATS_PER_VERTEX)).put(c, saved);
                }
            }
            vertices.position(first + 3 * FLOATS_PER_VERTEX);
            if (triangleStarts == null) triangleStarts = new BitSet();
            triangleStarts.set(first / FLOATS_PER_VERTEX);
        }
    }
}
