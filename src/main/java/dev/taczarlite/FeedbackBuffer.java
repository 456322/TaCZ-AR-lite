package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.taczarlite.mixin.FeedbackBufferAccessor;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL40C.*;

/** One input record and one vertex shader invocation per quad. The output buffer
 * belongs to a normal Minecraft VertexBuffer so the pack keeps its shader setup. */
final class FeedbackBuffer extends VertexBuffer {
    static final int FACE_BYTES = 84;
    static final int STRIDE = 56;
    private final FeedbackBufferAccessor output = (FeedbackBufferAccessor) (Object) this;
    private int program, feedback, input, vao, capacity, indexCount;
    boolean submitted;

    private FeedbackBuffer() {
        super(Usage.DYNAMIC);
    }

    static boolean available() {
        return !glGetBoolean(GL_TRANSFORM_FEEDBACK_BUFFER_ACTIVE) && !glIsEnabled(GL_RASTERIZER_DISCARD);
    }

    static FeedbackBuffer create() {
        FeedbackBuffer result = new FeedbackBuffer();
        try {
            result.init();
            return result;
        } catch (RuntimeException | LinkageError ex) {
            result.close();
            throw ex;
        }
    }

    private void init() {
        program = glCreateProgram();
        int vertex = glCreateShader(GL_VERTEX_SHADER);
        try {
            glShaderSource(vertex, FeedbackShader.SOURCE);
            glCompileShader(vertex);
            if (glGetShaderi(vertex, GL_COMPILE_STATUS) == GL_FALSE)
                throw new IllegalStateException(glGetShaderInfoLog(vertex));
            glAttachShader(program, vertex);
            glTransformFeedbackVaryings(program, new String[]{"streamData"}, GL_INTERLEAVED_ATTRIBS);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE)
                throw new IllegalStateException(glGetProgramInfoLog(program));
        } finally {
            glDeleteShader(vertex);
        }
        int block = glGetUniformBlockIndex(program, "Poses");
        if (block == GL_INVALID_INDEX || glGetActiveUniformBlocki(program, block, GL_UNIFORM_BLOCK_DATA_SIZE)
                != Batch.MAX_PARTS * PackFeedback.POSE_BYTES)
            throw new IllegalStateException("Unexpected feedback pose block");
        glUniformBlockBinding(program, block, 0);
        output.lite$mode(VertexFormat.Mode.QUADS);
        output.lite$format(PackWriter.entityFormat());
        feedback = glGenTransformFeedbacks();
        input = glGenBuffers();
        vao = glGenVertexArrays();
        if (feedback == 0 || input == 0 || vao == 0 || output.lite$vao() <= 0
                || output.lite$vertices() <= 0 || output.lite$indices() <= 0)
            throw new IllegalStateException("Cannot allocate feedback buffers");
        int previous = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, input);
            for (int i = 0; i < 7; i++) {
                glEnableVertexAttribArray(i);
                if (i < 4) glVertexAttribPointer(i, 3, GL_FLOAT, false, FACE_BYTES, i * 12L);
                else if (i < 6) glVertexAttribPointer(i, 4, GL_FLOAT, false, FACE_BYTES, 48 + (i - 4) * 16L);
                else glVertexAttribIPointer(i, 1, GL_UNSIGNED_INT, FACE_BYTES, 80L);
            }
            glBindVertexArray(output.lite$vao());
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, output.lite$indices());
            glBindBuffer(GL_ARRAY_BUFFER, output.lite$vertices());
            PackWriter.entityFormat().setupBufferState();
            // Transform feedback is word-aligned. Preserve the loader's own binding
            // locations and conversions, changing only the stride on 54-byte Iris.
            if (PackGeometry.STRIDE != STRIDE) padAttributes();
        } finally {
            glBindVertexArray(previous);
            glBindBuffer(GL_ARRAY_BUFFER, array);
        }
    }

    private static void padAttributes() {
        int enabled = 0;
        int max = glGetInteger(GL_MAX_VERTEX_ATTRIBS);
        for (int i = 0; i < max; i++) {
            if (glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_ENABLED) == 0) continue;
            if (glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_STRIDE) != PackGeometry.STRIDE)
                throw new IllegalStateException("Unknown Iris attribute stride");
            int count = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_SIZE);
            int type = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_TYPE);
            long offset = glGetVertexAttribPointer(i, GL_VERTEX_ATTRIB_ARRAY_POINTER);
            if (glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_INTEGER) != 0)
                glVertexAttribIPointer(i, count, type, STRIDE, offset);
            else glVertexAttribPointer(i, count, type,
                    glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_NORMALIZED) != 0, STRIDE, offset);
            enabled++;
        }
        if (enabled != 9) throw new IllegalStateException("Unexpected Iris attribute count " + enabled);
    }

    private void bake(PackGeometry[] parts, int size, int faces) {
        ByteBuffer data = MemoryUtil.memAlloc(faces * FACE_BYTES);
        int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            for (int i = 0; i < size; i++) parts[i].writeFaces(data, i);
            if (data.hasRemaining()) throw new IllegalStateException("Incomplete hand mesh");
            glBindBuffer(GL_ARRAY_BUFFER, input);
            glBufferData(GL_ARRAY_BUFFER, data.flip(), GL_STATIC_DRAW);
            checkSize(GL_ARRAY_BUFFER, data.limit());
            if (faces > capacity) {
                int next = Integer.highestOneBit(faces - 1) << 1;
                glBindVertexArray(output.lite$vao());
                IntBuffer indices = MemoryUtil.memAllocInt(next * 6);
                try {
                    for (int i = 0; i < next * 4; i += 4)
                        indices.put(i).put(i+1).put(i+2).put(i+2).put(i+3).put(i);
                    glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.flip(), GL_STATIC_DRAW);
                    checkSize(GL_ELEMENT_ARRAY_BUFFER, next * 24);
                } finally {
                    MemoryUtil.memFree(indices);
                }
                glBindBuffer(GL_ARRAY_BUFFER, output.lite$vertices());
                glBufferData(GL_ARRAY_BUFFER, next * 4L * STRIDE, GL_STREAM_COPY);
                checkSize(GL_ARRAY_BUFFER, next * 4 * STRIDE);
                glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, output.lite$vertices());
                capacity = next;
            }
            indexCount = faces * 6;
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, array);
            MemoryUtil.memFree(data);
        }
    }

    private static void checkSize(int target, int bytes) {
        if (glGetBufferParameteri(target, GL_BUFFER_SIZE) != bytes)
            throw new IllegalStateException("Could not allocate " + bytes + " bytes");
    }

    void transform(PackGeometry[] parts, int size, int faces, ByteBuffer poses, boolean upload) {
        int previous = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int shader = glGetInteger(GL_CURRENT_PROGRAM);
        int tf = glGetInteger(GL_TRANSFORM_FEEDBACK_BINDING);
        int tfBuffer = upload ? glGetInteger(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING) : 0;
        int uniform = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        int slot = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
        long start = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_START, 0);
        long length = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0);
        try {
            glBindTransformFeedback(GL_TRANSFORM_FEEDBACK, feedback);
            if (upload) bake(parts, size, faces);
            glBindVertexArray(vao);
            LiteRenderer.bindNextPoseBuffer();
            glBufferSubData(GL_UNIFORM_BUFFER, 0, poses);
            glUseProgram(program);
            glEnable(GL_RASTERIZER_DISCARD);
            try {
                glBeginTransformFeedback(GL_POINTS);
                try {
                    glDrawArrays(GL_POINTS, 0, faces);
                } finally {
                    glEndTransformFeedback();
                }
            } finally {
                glDisable(GL_RASTERIZER_DISCARD);
            }
        } finally {
            glUseProgram(shader);
            glBindTransformFeedback(GL_TRANSFORM_FEEDBACK, tf);
            if (upload) glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, tfBuffer);
            if (length > 0) glBindBufferRange(GL_UNIFORM_BUFFER, 0, slot, start, length);
            else glBindBufferBase(GL_UNIFORM_BUFFER, 0, slot);
            if (uniform != slot) glBindBuffer(GL_UNIFORM_BUFFER, uniform);
            glBindVertexArray(previous);
        }
    }

    boolean render(RenderType type) {
        type.setupRenderState();
        try {
            var shader = RenderSystem.getShader();
            if (shader == null || !shader.getClass().getName().startsWith("net.irisshaders.iris.")) return false;
            int previous = glGetInteger(GL_VERTEX_ARRAY_BINDING);
            try {
                glBindVertexArray(output.lite$vao());
                drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), shader);
                return submitted;
            } finally {
                glBindVertexArray(previous);
            }
        } finally {
            type.clearRenderState();
        }
    }

    @Override public void draw() {
        glDrawElementsBaseVertex(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L, 0);
        submitted = true;
    }

    @Override public void close() {
        super.close();
        glDeleteTransformFeedbacks(feedback);
        glDeleteBuffers(input);
        glDeleteVertexArrays(vao);
        if (program != 0) glDeleteProgram(program);
    }
}
