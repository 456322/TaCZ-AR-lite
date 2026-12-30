package dev.taczarlite.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Install optional hooks only for the requested experiments. */
public final class LiteMixinPlugin implements IMixinConfigPlugin {
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith(".ScopeCostMixin") || mixin.endsWith(".ScopeLensForgeMixin")
                || mixin.endsWith(".ScopeLensNeoMixin")) {
            return Boolean.getBoolean("taczarlite.scopeCost") && !Boolean.getBoolean("taczarlite.disabled");
        }
        return !mixin.equals("dev.taczarlite.mixin.HudTextMixin")
                || (Boolean.getBoolean("taczarlite.hudText") && !Boolean.getBoolean("taczarlite.disabled"));
    }

    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> other) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
