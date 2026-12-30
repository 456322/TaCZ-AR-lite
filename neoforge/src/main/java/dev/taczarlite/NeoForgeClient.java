package dev.taczarlite;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

@Mod(value = NeoForgeClient.ID, dist = Dist.CLIENT)
public final class NeoForgeClient {
    static final String ID = "tacz_ar_lite";

    public NeoForgeClient(IEventBus modBus) {
        modBus.addListener((RegisterShadersEvent event) -> LiteRenderer.register(
                event.getResourceProvider(), event::registerShader));
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) LiteRenderer.endEntities();
        });
        NeoForge.EVENT_BUS.addListener((GameShuttingDownEvent event) -> {
            ScopeCostProfiler.close();
            LiteRenderer.release();
        });
    }
}
