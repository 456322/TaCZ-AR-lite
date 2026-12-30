package dev.taczarlite;

import org.lwjgl.opengl.GL;

import static org.lwjgl.opengl.GL33C.*;

/** Diagnostic only. The render thread owns the queue and never waits for a result. */
public final class ScopeCostProfiler {
    public static final boolean ENABLED = Boolean.getBoolean("taczarlite.scopeCost")
            && !Boolean.getBoolean("taczarlite.disabled");
    public enum Kind { BLIT, CONTOUR, COPY, SHADER }

    private static final int CAPACITY = 96;
    private static final int REPORT = Math.max(16, Math.min(4096,
            Integer.getInteger("taczarlite.scopeCostReportSamples", 128)));
    private static final int[] queries = new int[CAPACITY];
    private static final Kind[] kinds = new Kind[CAPACITY];
    private static final long[] numbers = new long[CAPACITY], pixels = new long[CAPACITY];
    private static final long[] counts = new long[Kind.values().length];
    private static final StringBuilder rows = new StringBuilder();
    private static int head, size, active, buffered;
    private static long skipped;
    private static boolean checked, available, closed;

    private ScopeCostProfiler() {}

    public static int begin(Kind kind) {
        return begin(kind, 0);
    }

    public static int begin(Kind kind, long area) {
        if (closed) return 0;
        long number = ++counts[kind.ordinal()];
        if (!checked) {
            checked = true;
            available = GL.getCapabilities().OpenGL33 && glGetQueryi(GL_TIME_ELAPSED, GL_QUERY_COUNTER_BITS) > 0;
            if (!available) GunPipeline.LOG.warn("Scope GPU timers unavailable");
        }
        if (!available || active != 0 || size == CAPACITY || glGetQueryi(GL_TIME_ELAPSED, GL_CURRENT_QUERY) != 0) {
            skipped++;
            return 0;
        }
        int tail = (head + size) % CAPACITY;
        if (queries[tail] == 0) queries[tail] = glGenQueries();
        if (queries[tail] == 0) {
            skipped++;
            return 0;
        }
        kinds[tail] = kind;
        numbers[tail] = number;
        pixels[tail] = area;
        active = queries[tail];
        glBeginQuery(GL_TIME_ELAPSED, active);
        return active;
    }

    public static void end(int timer) {
        if (timer == 0 || timer != active) return;
        glEndQuery(GL_TIME_ELAPSED);
        active = 0;
        ++size;
    }

    // TaCZ also calls beginFrame during cleanup. Never use it as a frame counter.
    public static void frameStart() {
        if (closed) return;
        // TaCZ calls beginFrame from its finally block even when contour preparation throws.
        if (active != 0) {
            glEndQuery(GL_TIME_ELAPSED);
            active = 0;
            skipped++;
        }
        while (size > 0 && glGetQueryObjecti(queries[head], GL_QUERY_RESULT_AVAILABLE) != GL_FALSE) {
            long ns = glGetQueryObjectui64(queries[head], GL_QUERY_RESULT);
            rows.append(' ').append(kinds[head]).append(',').append(numbers[head])
                    .append(',').append(ns).append(',').append(pixels[head]);
            head = (head + 1) % CAPACITY;
            --size;
            if (++buffered >= REPORT) report();
        }
    }

    private static void report() {
        GunPipeline.LOG.info("scope-cost skipped={} pending={} kind,index,gpuNs,pixels{}", skipped, size, rows);
        rows.setLength(0);
        buffered = 0;
    }

    public static void close() {
        if (!ENABLED || closed) return;
        frameStart();
        // Both loaders may render one last world frame after GameShuttingDownEvent.
        closed = true;
        if (buffered > 0 || skipped != 0 || size > 0) report();
        for (int id : queries) if (id != 0) glDeleteQueries(id);
    }
}
