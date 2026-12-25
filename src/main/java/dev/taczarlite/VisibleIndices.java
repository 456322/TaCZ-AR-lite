package dev.taczarlite;

import java.nio.ByteBuffer;
import java.util.BitSet;

/** One contiguous vertex range per captured bone, in the original draw order. */
final class VisibleIndices {
    private static final int MAX_PARTS = Long.SIZE * 2;
    private final int[] ends;
    private final BitSet visible;
    private final BitSet uploaded;
    private final boolean compact;
    private long lowBits, highBits;

    VisibleIndices(int[] ends) {
        if (ends.length == 0 || ends.length > MAX_PARTS) {
            throw new IllegalArgumentException("A mesh must contain between 1 and 128 parts");
        }
        this.ends = ends;
        visible = new BitSet(ends.length);
        uploaded = new BitSet(ends.length);
        // A sparse draw still refers to the original VBO, including vertices after hidden bones.
        compact = ends[ends.length - 1] <= 65536;
    }

    int bytesPerIndex() { return compact ? 2 : 4; }
    int vertexCount() { return ends[ends.length - 1]; }
    int capacityBytes() { return ends[ends.length - 1] / 4 * 6 * bytesPerIndex(); }
    boolean empty() { return visible.isEmpty(); }
    boolean changed() { return !visible.equals(uploaded); }
    int indexCount() {
        int count = 0;
        for (int i = visible.nextSetBit(0); i >= 0; i = visible.nextSetBit(i + 1)) {
            count += (ends[i] - start(i)) / 4 * 6;
        }
        return count;
    }

    long visibleLow() {
        return lowBits;
    }

    long visibleHigh() {
        return highBits;
    }

    /** Restores a caller-saved union after checking another instance's pose. */
    void restoreVisible(long low, long high) {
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

    private int start(int bone) { return bone == 0 ? 0 : ends[bone - 1]; }

    int write(ByteBuffer dst) {
        dst.clear();
        for (int i = visible.nextSetBit(0); i >= 0; i = visible.nextSetBit(i + 1)) {
            for (int v = start(i); v < ends[i]; v += 4) {
                if (compact) {
                    dst.putShort((short) v).putShort((short) (v + 1)).putShort((short) (v + 2));
                    dst.putShort((short) (v + 2)).putShort((short) (v + 3)).putShort((short) v);
                } else {
                    dst.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
                }
            }
        }
        dst.flip();
        return dst.remaining() / bytesPerIndex();
    }

    void markUploaded() {
        uploaded.clear();
        uploaded.or(visible);
    }
}
