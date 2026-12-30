package dev.taczarlite;

import com.tacz.guns.client.model.bedrock.BedrockPart;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Immutable after bake. The same object may be compiled twice with two different poses. */
final class SlotLayout {
    private final ArrayList<Object> parts = new ArrayList<>();
    private final IdentityHashMap<Object, Integer> regular = new IdentityHashMap<>();
    private final IdentityHashMap<Object, Integer> glowing = new IdentityHashMap<>();
    private int[] duplicates;
    private long capacity;
    private int visited;

    int size() { return parts.size(); }
    Object part(int i) { return parts.get(i); }
    boolean unshaded(int i) {
        int first = slot(part(i), true);
        return first == i || duplicates != null && first >= 0 && follows(first, i);
    }

    private boolean follows(int first, int i) {
        for (int j = duplicates[first]; j > 0; j = duplicates[j]) if (j == i) return true;
        return false;
    }

    int nextSlot(int slot) { return duplicates == null ? 0 : duplicates[slot]; }
    int capacity() { return (int) capacity; }

    int slot(Object part, boolean unshaded) {
        Integer index = (unshaded ? glowing : regular).get(part);
        return index == null ? -1 : index;
    }

    private boolean include(Object part, boolean unshaded) {
        if (slot(part, unshaded) >= 0) return true;
        return append(part, unshaded, -1);
    }

    private boolean append(Object part, boolean unshaded, int after) {
        if (size() == Batch.MAX_PARTS) return false;
        long n = Mesh.vertexCapacity(part);
        if (n < 0 || n > Mesh.vertexLimit(part) - capacity) return false;
        capacity += n;
        if (after < 0) (unshaded ? glowing : regular).put(part, size());
        else {
            if (duplicates == null) duplicates = new int[Batch.MAX_PARTS];
            duplicates[after] = size();
        }
        parts.add(part);
        return true;
    }

    // Include initially hidden stock cubes, but never invoke an attachment or functional callback.
    // Unusual trees and oversized unions use only the known, actually submitted geometry.
    private boolean visit(BedrockPart part, boolean inherited, int depth) {
        if (++visited > 2048 || depth > Batch.MAX_PARTS) return false;
        boolean unshaded = inherited || part.illuminated;
        if (!part.cubes.isEmpty() && Batch.supported(part) && !include(part, unshaded)) return false;
        for (int i = 0; i < part.children.size(); i++) {
            if (!visit(part.children.get(i), unshaded, depth + 1)) return false;
        }
        return true;
    }

    static SlotLayout create(Object root, Batch batch, SlotLayout previous) {
        SlotLayout layout = new SlotLayout();
        if (root instanceof BedrockPart node && !layout.visit(node, false, 0)) layout = new SlotLayout();
        if (previous != null) {
            for (int i = 0; i < previous.size(); i++) {
                Object part = previous.part(i);
                if (part instanceof BedrockPart p && (p.cubes.isEmpty() || !Batch.supported(p))) continue;
                if (!layout.include(part, previous.unshaded(i))) {
                    layout = new SlotLayout();
                    break;
                }
            }
        }
        if (layout.complete(batch)) return layout;
        layout = new SlotLayout();
        return layout.complete(batch) ? layout : null;
    }

    // A single sorted EBO cannot switch pose tables between faces of a repeated bone.
    // Allocate a separate slot only for occurrences actually seen in a translucent draw.
    static SlotLayout translucent(Batch batch, SlotLayout previous) {
        SlotLayout layout = create(null, batch, previous);
        if (layout == null) return null;
        if (layout.expand(batch, previous)) return layout;
        layout = create(null, batch, null);
        return layout != null && layout.expand(batch, null) ? layout : null;
    }

    private boolean expand(Batch batch, SlotLayout previous) {
        int unique = size();
        for (int i = 0; i < unique; i++) {
            Object part = part(i);
            boolean glow = unshaded(i);
            int needed = 0;
            for (int j = 0; j < batch.size(); j++)
                if (batch.part(j) == part && batch.unshaded(j) == glow) needed++;
            if (previous != null) {
                int old = previous.slot(part, glow), copies = 0;
                if (old >= 0) do { copies++; } while ((old = previous.nextSlot(old)) != 0);
                needed = Math.max(needed, copies);
            }
            int last = i;
            while (--needed > 0) {
                if (!append(part, glow, last)) return false;
                last = size() - 1;
            }
        }
        return true;
    }

    private boolean complete(Batch batch) {
        for (int i = 0; i < batch.size(); i++)
            if (!include(batch.part(i), batch.unshaded(i))) return false;
        return size() != 0;
    }
}
