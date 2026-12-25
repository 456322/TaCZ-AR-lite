package dev.taczarlite;

import java.util.Arrays;

/** One 16 KiB pose upload. Merge consecutive compatible draws only, preserving depth ties. */
final class DrawList<M,T> {
    static final class Run<M,T> {
        M mesh;
        T type;
        int base, stride, instances;
        long low, high;
    }

    private final Run<M,T>[] runs;
    private int size, bones;

    @SuppressWarnings("unchecked")
    DrawList() {
        runs = new Run[Batch.MAX_PARTS];
        Arrays.setAll(runs, i -> new Run<>());
    }

    int size() { return size; }
    int bones() { return bones; }
    Run<M,T> get(int index) { return runs[index]; }
    boolean fits(int n) { return n > 0 && n <= Batch.MAX_PARTS - bones; }

    void append(M mesh, T type, int parts, long low, long high) {
        if (!fits(parts)) throw new IllegalArgumentException("pose block overflow");
        Run<M,T> prev = size == 0 ? null : runs[size - 1];
        if (prev != null && prev.mesh == mesh && prev.type == type && prev.low == low
                && prev.high == high && prev.stride == parts) {
            ++prev.instances;
        } else {
            Run<M,T> r = runs[size++];
            r.mesh = mesh;
            r.type = type;
            r.low = low;
            r.high = high;
            r.stride = parts;
            r.base = bones;
            r.instances = 1;
        }
        bones += parts;
    }

    void clear() {
        while (size > 0) {
            Run<M,T> r = runs[--size];
            r.mesh = null;
            r.type = null;
        }
        bones = 0;
    }
}

