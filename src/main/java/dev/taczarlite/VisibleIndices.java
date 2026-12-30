package dev.taczarlite;

import java.nio.ByteBuffer;
import java.util.BitSet;

/** One contiguous vertex range per captured bone, in the original draw order. */
final class VisibleIndices {
    private static final int MAX_PARTS = Long.SIZE * 2;
    private final int[] ends;
    private final int[] indexEnds;
    private final BitSet triangleStarts;
    private final BitSet visible;
    private final BitSet uploaded;
    private final boolean compact;
    private long lowBits, highBits;
    private long tailLow, tailHigh, uploadedTailLow, uploadedTailHigh;

    VisibleIndices(int[] ends) {
        this(ends, null);
    }

    VisibleIndices(int[] ends, BitSet triangleStarts) {
        if (ends.length == 0 || ends.length > MAX_PARTS) {
            throw new IllegalArgumentException("A mesh must contain between 1 and 128 parts");
        }
        this.ends = ends;
        this.triangleStarts = triangleStarts;
        if (triangleStarts == null) {
            indexEnds = null;
        } else {
            indexEnds = new int[ends.length];
            int triangles = 0;
            int next = triangleStarts.nextSetBit(0);
            for (int i = 0; i < ends.length; ++i) {
                while (next >= 0 && next < ends[i]) {
                    ++triangles;
                    next = triangleStarts.nextSetBit(next + 1);
                }
                indexEnds[i] = (ends[i] - triangles * 3) / 4 * 6 + triangles * 3;
            }
        }
        visible = new BitSet(ends.length);
        uploaded = new BitSet(ends.length);
        // A sparse draw still refers to the original VBO, including vertices after hidden bones.
        compact = ends[ends.length - 1] <= 65536;
    }

    int bytesPerIndex() { return compact ? 2 : 4; }
    int vertexCount() { return ends[ends.length - 1]; }
    int capacityBytes() { return indexEnd(ends.length - 1) * bytesPerIndex(); }
    boolean empty() { return visible.isEmpty(); }
    boolean changed() {
        return tailLow != uploadedTailLow || tailHigh != uploadedTailHigh || !visible.equals(uploaded);
    }

    private int count(long low, long high) {
        int result = 0;
        for (long mask = low; mask != 0; mask &= mask - 1)
            result += length(Long.numberOfTrailingZeros(mask));
        for (long mask = high; mask != 0; mask &= mask - 1)
            result += length(64 + Long.numberOfTrailingZeros(mask));
        return result;
    }

    private int length(int i) { return indexEnd(i) - (i == 0 ? 0 : indexEnd(i - 1)); }

    boolean fits(long low, long high, long extraLow, long extraHigh) {
        return count(low, high) + count(extraLow, extraHigh) <= indexEnd(ends.length - 1);
    }

    int indexCount() {
        return count(lowBits, highBits) + count(tailLow, tailHigh);
    }

    // A moving second magazine often needs a contiguous subset of the main draw.
    // Reuse its uploaded index range without invalidating the larger draw for the next frame.
    int uploadedSlice() {
        if ((tailLow | tailHigh) != 0 || empty()) return -1;
        int first = visible.nextSetBit(0), last = visible.length() - 1, offset = 0;
        for (int i = uploaded.nextSetBit(0); i >= 0 && i < first; i = uploaded.nextSetBit(i + 1))
            offset += length(i);
        for (int i = first; i <= last; i++)
            if (visible.get(i) != uploaded.get(i)) return -1;
        return offset;
    }

    long visibleLow() {
        return lowBits;
    }

    long visibleHigh() {
        return highBits;
    }

    /** Restores a caller-saved union after checking another instance's pose. */
    void restoreVisible(long low, long high) {
        restoreVisible(low, high, 0, 0);
    }

    void restoreVisible(long low, long high, long extraLow, long extraHigh) {
        tailLow = extraLow;
        tailHigh = extraHigh;
        if (low == lowBits && high == highBits) return;
        for (int i = 0; i < ends.length; ++i) {
            long bits = i < Long.SIZE ? low : high;
            set(i, (bits & (1L << (i & 63))) != 0);
        }
    }

    void set(int bone, boolean show) {
        boolean enabled = show && ends[bone] > start(bone);
        visible.set(bone, enabled);
        long mask = 1L << (bone & 63);
        if (bone < 64) lowBits = enabled ? lowBits | mask : lowBits & ~mask;
        else highBits = enabled ? highBits | mask : highBits & ~mask;
    }

    boolean hasGeometry(int bone) { return ends[bone] > start(bone); }
    int end(int bone) { return ends[bone]; }
    int start(int bone) { return bone == 0 ? 0 : ends[bone - 1]; }
    private int indexEnd(int bone) { return indexEnds == null ? ends[bone] / 4 * 6 : indexEnds[bone]; }

    int write(ByteBuffer dst) {
        dst.clear();
        writeMask(dst, lowBits, 0);
        writeMask(dst, highBits, 64);
        writeMask(dst, tailLow, 0);
        writeMask(dst, tailHigh, 64);
        dst.flip();
        return dst.remaining() / bytesPerIndex();
    }

    private void writeMask(ByteBuffer dst, long mask, int base) {
        for (; mask != 0; mask &= mask - 1) {
            int i = base + Long.numberOfTrailingZeros(mask);
            for (int v = start(i); v < ends[i]; ) {
                boolean triangle = triangleStarts != null && triangleStarts.get(v);
                if (compact) {
                    dst.putShort((short) v).putShort((short) (v + 1)).putShort((short) (v + 2));
                    if (!triangle) dst.putShort((short) (v + 2)).putShort((short) (v + 3)).putShort((short) v);
                } else {
                    dst.putInt(v).putInt(v + 1).putInt(v + 2);
                    if (!triangle) dst.putInt(v + 2).putInt(v + 3).putInt(v);
                }
                v += triangle ? 3 : 4;
            }
        }
    }

    void markUploaded() {
        uploadedTailLow = tailLow;
        uploadedTailHigh = tailHigh;
        uploaded.clear();
        uploaded.or(visible);
    }
}
