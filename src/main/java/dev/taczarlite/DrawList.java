package dev.taczarlite;

import java.util.Arrays;

/** One 16 KiB pose upload. Merge consecutive compatible draws only, preserving depth ties. */
final class DrawList<M,T> {
    static final class Run<M,T> {
        M mesh;
        T type;
        int base, stride, instances;
        long low, high, tailLow, tailHigh;

        int firstSlot() { return PosePlan.firstSlot(low | tailLow, high | tailHigh); }
    }

    private final Run<M,T>[] runs;
    private int size, lanes;

    @SuppressWarnings("unchecked")
    DrawList() {
        runs = new Run[Batch.MAX_PARTS];
        Arrays.setAll(runs, i -> new Run<>());
    }

    int size() { return size; }
    int lanes() { return lanes; }
    Run<M,T> get(int index) { return runs[index]; }
    /** Exclusive end of adjacent runs sharing exactly the same render state. */
    int materialEnd(int first) {
        int end = first + 1;
        while (end < size && runs[end].type == runs[first].type) ++end;
        return end;
    }

    boolean fits(int n) { return n > 0 && n <= PosePlan.LANES - lanes; }

    void append(M mesh, T type, int stride, long low, long high) {
        append(mesh, type, stride, low, high, 0, 0);
    }

    void append(M mesh, T type, int stride, long low, long high, long tailLow, long tailHigh) {
        if (!fits(stride) || stride < 8) throw new IllegalArgumentException("pose block overflow");
        Run<M,T> prev = size == 0 ? null : runs[size - 1];
        if (prev != null && prev.mesh == mesh && prev.type == type && prev.low == low
                && prev.high == high && prev.stride == stride && prev.tailLow == tailLow && prev.tailHigh == tailHigh) {
            ++prev.instances;
        } else {
            Run<M,T> r = runs[size++];
            r.mesh = mesh;
            r.type = type;
            r.low = low;
            r.high = high;
            r.tailLow = tailLow;
            r.tailHigh = tailHigh;
            r.stride = stride;
            r.base = lanes;
            r.instances = 1;
        }
        lanes += stride;
    }

    void clear() {
        while (size > 0) {
            Run<M,T> r = runs[--size];
            r.mesh = null;
            r.type = null;
        }
        lanes = 0;
    }
}

