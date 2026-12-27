package dev.taczarlite;

import com.tacz.guns.client.model.bedrock.BedrockPart;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Immutable after bake. The same object may be compiled twice with two different poses. */
final class SlotLayout {
    private final ArrayList<Object> parts = new ArrayList<>();
    private final IdentityHashMap<Object, Integer> regular = new IdentityHashMap<>();
    private final IdentityHashMap<Object, Integer> glowing = new IdentityHashMap<>();
    private long capacity;
    private int visited;

    int size() { return parts.size(); }
    Object part(int i) { return parts.get(i); }
    boolean unshaded(int i) { return slot(part(i), true) == i; }
    int capacity() { return (int) capacity; }

    int slot(Object part, boolean unshaded) {
        Integer index = (unshaded ? glowing : regular).get(part);
        return index == null ? -1 : index;
    }

    private boolean include(Object part, boolean unshaded) {
        if (slot(part, unshaded) >= 0) return true;
        if (size() == Batch.MAX_PARTS) return false;
        long n = Mesh.vertexCapacity(part);
        if (n < 0 || n > Mesh.vertexLimit(part) - capacity) return false;
        capacity += n;
        (unshaded ? glowing : regular).put(part, size());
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

    private boolean complete(Batch batch) {
        for (int i = 0; i < batch.size(); i++)
            if (!include(batch.part(i), batch.unshaded(i))) return false;
        return size() != 0;
    }
}
