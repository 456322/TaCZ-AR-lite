package dev.taczarlite;

import java.nio.ByteBuffer;

/**
 * Per-render scratch. A segment is a strictly increasing sequence of geometry slots.
 * Repeated or reordered geometry starts a new segment, preserving exact compile order.
 * Each segment contains a sparse translation table followed by one transform per visible slot.
 */
final class PosePlan {
    static final int LANE = 16, BASIS = 7;
    static final int LANES = Batch.BYTES / LANE;
    private static final int MAX = Batch.MAX_PARTS;
    private final int[] inputs = new int[MAX], slots = new int[MAX];
    private final int[] ends = new int[MAX], strides = new int[MAX];
    private final long[] lows = new long[MAX], highs = new long[MAX];
    private int count, segments, lanes, bases, repeats, tableStart;
    private long seenLow, seenHigh, tailLow, tailHigh;

    void reset() {
        count = repeats = lanes = bases = segments = 0;
        seenLow = seenHigh = tailLow = tailHigh = 0;
    }

    void add(int input, int slot) {
        long bit = 1L << (slot & 63);
        if (slot < 64) {
            if ((seenLow & bit) != 0) repeats++;
            seenLow |= bit;
        } else {
            if ((seenHigh & bit) != 0) repeats++;
            seenHigh |= bit;
        }
        inputs[count] = input;
        slots[count++] = slot;
    }

    int size() { return count; }
    int input(int i) { return inputs[i]; }
    int slot(int i) { return slots[i]; }

    // Sorted indices can address slots in any order. Keep a single sparse pose table.
    int writeTranslucent(Batch batch, ByteBuffer dst, int slotCount) {
        int address = slotCount;
        for (int i = 0; i < count; i++) {
            writeSlot(batch, dst, inputs[i], slots[i] * LANE, address);
            address += BASIS;
        }
        return address;
    }

    private static void writeSlot(Batch batch, ByteBuffer dst, int input, int offset, int address) {
        var pose = batch.pose(input);
        dst.putFloat(offset, pose.m30()).putFloat(offset + 4, pose.m31())
                .putFloat(offset + 8, pose.m32()).putFloat(offset + 12, address);
        batch.writeBasis(dst, address * LANE, input);
    }
    int bases() { return bases; }
    int repeats() { return repeats; }
    int lanes() { return lanes; }
    long tailLow() { return tailLow; }
    long tailHigh() { return tailHigh; }
    int segments() { return segments; }
    int stride(int s) { return strides[s]; }
    long low(int s) { return lows[s]; }
    long high(int s) { return highs[s]; }

    static int firstSlot(long low, long high) {
        return low != 0 ? Long.numberOfTrailingZeros(low) : 64 + Long.numberOfTrailingZeros(high);
    }

    void prepare() {
        tailLow = tailHigh = 0;
        tableStart = 0;
        partition(false);
        // Fragmented draw order can produce more holes than the minimum GL 4.0 block fits.
        // A dense segment always fits in at most eight vec4s per original compile call.
        if (lanes > LANES) partition(true);
    }

    // AK emits its second magazine last, M4 can emit it first. If either segment is an
    // exact subset of the other, keep both ordered index masks and share one pose table.
    void foldRepeat(Batch batch, VisibleIndices indices) {
        if (segments != 2) return;
        int main = ends[0] >= count - ends[0] ? 0 : 1;
        int extra = 1 - main;
        if ((lows[extra] & ~lows[main]) != 0 || (highs[extra] & ~highs[main]) != 0) return;
        int start = main == 0 ? 0 : ends[0];
        int j = start;
        for (int i = extra == 0 ? 0 : ends[0]; i < ends[extra]; i++) {
            while (slots[j] < slots[i]) j++;
            if (!batch.samePose(inputs[j], inputs[i])) return;
        }
        if (!indices.fits(lows[0], highs[0], lows[1], highs[1])) return;
        tailLow = lows[1];
        tailHigh = highs[1];
        tableStart = start;
        segments = 1;
        ends[0] = ends[main];
        lanes = strides[0] = strides[main];
        bases = ends[0] - start;
    }

    private void partition(boolean dense) {
        segments = bases = lanes = 0;
        for (int start = 0; start < count; ) {
            int i = start;
            long low = 0, high = 0;
            do {
                int slot = slots[i++];
                if (slot < 64) low |= 1L << slot;
                else high |= 1L << (slot - 64);
            } while (i < count && slots[i] > slots[i-1] && (!dense || slots[i] == slots[i-1] + 1));
            int stride = slots[i-1] - slots[start] + 1 + BASIS * (i - start);
            lows[segments] = low;
            highs[segments] = high;
            strides[segments] = stride;
            ends[segments++] = i;
            lanes += stride;
            bases += i - start;
            start = i;
        }
    }

    /** Write absolute lane addresses in a single linear pass, including for sparse slot masks. */
    void write(Batch batch, ByteBuffer dst, int base) {
        if (base < 0 || base > dst.limit() / LANE - lanes) throw new java.nio.BufferOverflowException();
        int start = tableStart;
        for (int s = 0; s < segments; s++) {
            int end = ends[s], first = slots[start];
            int data = base + slots[end - 1] - first + 1;
            for (int i = start; i < end; i++) {
                int input = inputs[i], address = data + (i - start) * BASIS;
                int offset = (base + slots[i] - first) * LANE;
                writeSlot(batch, dst, input, offset, address);
            }
            base += strides[s];
            start = end;
        }
    }
}
