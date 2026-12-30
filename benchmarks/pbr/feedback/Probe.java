package bcnprobe;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.renderer.scope.ScopeLensRenderer;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.lwjgl.opengl.GL33C.*;

@Mod("bcnprobe")
public final class Probe {
    static final Path OUT = Path.of(System.getProperty("neoAimOut"));
    static final String WORLD = "NeoACOG_" + System.currentTimeMillis();
    static final ResourceLocation AK = ResourceLocation.fromNamespaceAndPath("tacz", "ak47");
    static final ResourceLocation ACOG = ResourceLocation.fromNamespaceAndPath("tacz", "scope_acog_ta31");
    static final float[] YAWS = {0, 12, -12};
    static final float[] PITCHES = {0, -3, 3};
    static final int[] VIEWS = {160, 235, 310};
    static final String[] COLORS = {"blue_wool", "light_blue_wool", "yellow_wool", "green_wool", "red_wool", "orange_wool"};
    static final String EXPECT_CROP = System.getProperty("neoAimExpectCrop");
    static final boolean REPLAY = Boolean.getBoolean("neoAimReplay");
    public static boolean replay;
    public static int replays;

    final Minecraft mc = Minecraft.getInstance();
    boolean hidden, loading, done;
    int titleTicks, ticks, view = -1, frames, hud;
    int capturesBefore;
    ByteBuffer pixels;
    Field[] cropFields;
    long[] before;

    public static int ends,draws,empty; public static long emptyNs; public static boolean inside;
    public static int gun, scope, calls, binds, loads, flushes, roots, hand, other, normal, spec, scopeN, scopeS;
    public static long inclusive;
    public static long nanos, batchNanos, pbrNanos, loadNanos;
    static int count;
    static final boolean TIMING = Boolean.getBoolean("geometryTiming");
    public static boolean inspect;
    static final boolean GPU_TIMER=Boolean.getBoolean("feedbackTimer");
    static final int[] queries=new int[64], samples=new int[32];
    static int issued,received,frameTick;
    static boolean started;

    // Delayed query results only. The interval can include GPU idle time waiting for CPU submission.
    public static void timerStart() {
        if(!GPU_TIMER || frameTick<140 || frameTick>=365 || issued-received==32)return;
        int slot=issued%32;
        if(queries[slot*2]==0) {
            queries[slot*2]=glGenQueries();
            queries[slot*2+1]=glGenQueries();
        }
        samples[slot]=frameTick;
        glQueryCounter(queries[slot*2],GL_TIMESTAMP);
        started=true;
    }
    public static void timerEnd() {
        if(!started)return;
        glQueryCounter(queries[issued%32*2+1],GL_TIMESTAMP);
        issued++;
        started=false;
    }
    static void pollTimers() {
        while(received<issued) {
            int slot=received%32;
            if(glGetQueryObjecti(queries[slot*2+1],GL_QUERY_RESULT_AVAILABLE)==0)return;
            long end=glGetQueryObjecti64(queries[slot*2+1],GL_QUERY_RESULT);
            long start=glGetQueryObjecti64(queries[slot*2],GL_QUERY_RESULT);
            System.out.println("INTERVAL "+samples[slot]+" "+(end-start));
            received++;
        }
    }
    public static int checkedMeshes,checkedVertices,bad,normalDelta,tangentDelta,handedness;
    public static float positionError;
    public static void verifyFeedback() {
        if(!inspect)return;
        try {
            Class<?> pipe=Class.forName("dev.taczarlite.PackFeedback");
            Object[] parts=(Object[])field(pipe,"parts").get(null);
            int size=field(pipe,"size").getInt(null),faces=field(pipe,"faces").getInt(null);
            int[] lights=(int[])field(pipe,"lights").get(null),overlays=(int[])field(pipe,"overlays").get(null);
            var matrices=(org.joml.Matrix4f[])field(pipe,"matrices").get(null);
            var gpu=field(pipe,"gpu").get(null);
            var access=Class.forName("dev.taczarlite.mixin.FeedbackBufferAccessor");
            int buffer=(Integer)access.getMethod("lite$vertices").invoke(gpu);
            var actual=org.lwjgl.BufferUtils.createByteBuffer(faces*224);
            int prev=glGetInteger(GL_COPY_READ_BUFFER);
            glBindBuffer(GL_COPY_READ_BUFFER,buffer);
            try{glGetBufferSubData(GL_COPY_READ_BUFFER,0L,actual);}
            finally{glBindBuffer(GL_COPY_READ_BUFFER,prev);}
            var pose=new com.mojang.blaze3d.vertex.PoseStack().last();
            var cubes=field(parts[0].getClass(),"cubes");
            try(var ref=new com.mojang.blaze3d.vertex.ByteBufferBuilder(65536)) {
            var consumer=new com.mojang.blaze3d.vertex.BufferBuilder(ref,com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY);
            for(int i=0;i<size;i++){
                pose.pose().set(matrices[i]);
                for(var cube:(com.tacz.guns.client.model.bedrock.BedrockCube[])cubes.get(parts[i]))
                    cube.compile(pose,consumer,lights[i],overlays[i],1,1,1,1);
            }
            try(var finished=consumer.buildOrThrow()){var expected=finished.vertexBuffer();
            if(expected.remaining()!=faces*4*54)throw new AssertionError("invalid vertex count");
            for(int v=0;v<faces*4;v++){
                int x=v*54,y=v*56;
                for(int k=0;k<12;k+=4) {
                    float delta=Math.abs(expected.getFloat(x+k)-actual.getFloat(y+k));
                    positionError=Math.max(delta,positionError);
                    if(!(delta<=0.00001f))bad++;
                }
                for(int k=12;k<54;k++) {
                    if(k==35)continue;
                    int delta=Math.abs(expected.get(x+k)-actual.get(y+k));
                    if(k>=32 && k<35) normalDelta=Math.max(delta,normalDelta);
                    else if(k>=50 && k<53)tangentDelta=Math.max(delta,tangentDelta);
                    else if(k==53 && delta!=0)handedness++;
                    else if(delta!=0 && bad++<4)System.out.println("BAD "+v+" offset="+k+" expected="+expected.get(x+k)+" actual="+actual.get(y+k));
                }
            }
            }}
            checkedMeshes++;checkedVertices+=faces*4;
            System.out.println("FEEDBACK "+size+" "+faces+" checked="+checkedMeshes+" vertices="+checkedVertices+" other="+bad+" maxPosition="+positionError+" maxNormal="+normalDelta+" maxTangent="+tangentDelta+" flipped="+handedness);
        }catch(Exception ex){throw new AssertionError(ex);}
    }
    public static int parts, eligible, cubes;
    public Probe() {
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::framePre);
        NeoForge.EVENT_BUS.addListener(this::frame);
        NeoForge.EVENT_BUS.addListener(this::gui);
    }

    static void log(String s) { System.out.println("NEO_AIM " + s); }

    static void check(boolean ok, String msg) {
        if (!ok) throw new IllegalStateException(msg);
    }

    static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static List<?> captures() throws ReflectiveOperationException {
        return (List<?>) field(ScopeLensRenderer.class, "CAPTURES").get(null);
    }

    IClientPlayerGunOperator gunOperator() { return IClientPlayerGunOperator.fromLocalPlayer(mc.player); }

    void gui(RenderGuiEvent.Pre e) {
        if (loading && mc.level != null) {
            e.setCanceled(true);
            hud++;
        }
    }

    void tick(ClientTickEvent.Post e) {
        if (done) return;
        try {
            if (!hidden) {
                GLFW.glfwHideWindow(mc.getWindow().getWindow());
                mc.options.pauseOnLostFocus = false;
                hidden = true;
            }
            if (!loading) {
                if (mc.screen instanceof TitleScreen && ++titleTicks == 8) {
                    loading = true;
                    openWorld();
                }
                return;
            }
            var player = mc.player;
            var server = mc.getSingleplayerServer();
            if (player == null || mc.level == null || server == null || mc.screen != null) return;
            if (++ticks == 2) {
                var id = player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(id);
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                    var level = sp.serverLevel();
                    var rules = level.getGameRules();
                    rules.getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                    rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
                    rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
                    level.setDayTime(6000);
                    level.setWeatherParameters(1000000, 0, false, false);
                    sp.teleportTo(level,8.5,120,8.5,0,0);
                    var commands = server.getCommands();
                    var source = server.createCommandSourceStack().withSuppressedOutput();
                    for (int i = 0; i < 12; i++) {
                        int x = i * 4 - 15;
                        // Thick, asymmetric stripes remain distinct inside the scope.
                        commands.performPrefixedCommand(source,"fill " + x + " 110 27 " + (x+3) + " 133 27 minecraft:" + COLORS[i % COLORS.length]);
                    }
                    commands.performPrefixedCommand(source,"fill -15 121 26 32 121 26 minecraft:white_wool");
                    commands.performPrefixedCommand(source,"fill 8 110 25 8 133 25 minecraft:black_wool");
                    var stack = GunItemBuilder.create().setId(AK).setFireMode(FireMode.SEMI).setAmmoCount(30)
                        .setAmmoInBarrel(true).putAttachment(AttachmentType.SCOPE,ACOG).build(level.registryAccess());
                    sp.setItemInHand(InteractionHand.MAIN_HAND,stack);
                });
            }
            if (ticks < 55) return;
            check(player.isAlive() && !player.isInWall() && player.getAbilities().flying && Math.abs(player.getY()-120)<.02,
                  "invalid player position " + player.position());
            if (ticks == 55) {
                mc.setWindowActive(true);
                field(MouseHandler.class, "mouseGrabbed").setBoolean(mc.mouseHandler,true);
                var item = player.getMainHandItem();
                var gun = IGun.getIGunOrNull(item);
                check(gun != null && AK.equals(gun.getGunId(item)), "wrong gun " + item);
                check(ACOG.equals(gun.getAttachmentId(item, AttachmentType.SCOPE)), "wrong scope " + gun.getAttachmentId(item, AttachmentType.SCOPE));
                check(TimelessAPI.getGunDisplay(item).isPresent(), "missing display");
                check(RenderConfig.EXPERIMENTAL_SCOPE_LENS.get(), "experimental lens disabled");
                check(com.tacz.guns.compat.iris.IrisCompat.isUsingRenderPack(), "pack missing");
                check(ModList.get().isLoaded("acceleratedrendering") != ModList.get().isLoaded("tacz_ar_lite"),"expected one mod");
                capturesBefore = captures().size();
                if (EXPECT_CROP != null) {
                    var crop = Class.forName("dev.taczarlite.LensCrop");
                    cropFields = new Field[]{field(crop,"copies"),field(crop,"cropped"),field(crop,"fullPixels"),field(crop,"copiedPixels")};
                }
                log("READY gun=" + AK + " scope=" + ACOG + " lens=true grabbed=" + mc.mouseHandler.isMouseGrabbed() + " active=" + mc.isWindowActive() +
                        " position=" + player.position() + " mod=" + ModList.get().getModContainerById(ModList.get().isLoaded("acceleratedrendering") ? "acceleratedrendering" : "tacz_ar_lite").orElseThrow().getModInfo().getVersion() +
                        " gpu=" + glGetString(GL_RENDERER) + " gl=" + glGetString(GL_VERSION) + " preAdsCaptures=" + capturesBefore);
            }
            if (ticks==95) {
                gun=mc.getTextureManager().getTexture(ResourceLocation.parse("tacz:textures/gun/uv/ak47.png"),null).getId();
                scope=mc.getTextureManager().getTexture(ResourceLocation.parse("tacz:textures/attachment/uv/scope_acog_ta31.png"),null).getId();
                log("IDS "+gun+" "+scope+" format="+net.irisshaders.iris.pbr.format.TextureFormatLoader.getFormat());
            }
            if (ticks >= 110) {
                // TaCZ's hold-to-aim listener cancels manually requested ADS if it sees a released key.
                mc.setWindowActive(true);
                AimKey.AIM_KEY.setDown(true);
                AimKey.setControllerAimDown(true);
                if (!gunOperator().isAim()) gunOperator().aim(true);
            }
            for (int i=0;i<VIEWS.length;i++) {
                if (ticks == VIEWS[i]) {
                    view=i;
                    frames=0;
                    player.setYRot(YAWS[i]);
                    player.setXRot(PITCHES[i]);
                    player.yRotO=YAWS[i];
                    player.xRotO=PITCHES[i];
                }
            }
            if (ticks == VIEWS[VIEWS.length-1] + 55) {
                check(view == VIEWS.length-1 && frames == 3 && hud > 0, "samples missing frames=" + frames + " hud=" + hud);
                if (cropFields != null) log("TOTAL " + Arrays.toString(counts()));
                if (REPLAY) {
                    check(replays==VIEWS.length*3,"replayed " + replays + " draws");
                    log("REPLAYS " + replays + " identical RGBA");
                }
                done = true;
                try {
                    Class<?> path=Class.forName("dev.taczarlite.PackFeedback");
                    check(field(path,"draws").getLong(null)>100, "feedback not active");
                    log("GPU draws="+field(path,"draws").getLong(null)+" uploads="+field(path,"uploads").getLong(null)+" replays="+field(path,"replays").getLong(null));
                } catch(ClassNotFoundException baseline) { log("BASELINE"); }
                if (TIMING) {
                    if(GPU_TIMER)check(received>100,"missing timer results");
                    log("TIMING frames="+count+" intervals="+received);
                    check(count>30, "no samples");
                } else {
                    log("FEEDBACK checked="+checkedMeshes+" vertices="+checkedVertices+" other="+bad+" maxPosition="+positionError+" maxNormal="+normalDelta+" maxTangent="+tangentDelta+" flipped="+handedness);
                    check(checkedMeshes>0 && checkedVertices>0 && bad==0 && normalDelta<=1 && tangentDelta<=1 && handedness==0, "invalid feedback");
                }
                log("PASS");
                mc.stop();
            }
        } catch (Throwable x) { fail(x); }
    }

    long[] counts() throws ReflectiveOperationException {
        var values = new long[cropFields.length];
        for (int i=0; i<values.length; i++) values[i]=cropFields[i].getLong(null);
        return values;
    }

    void framePre(RenderFrameEvent.Pre e) {
        frameTick=ticks;
        if(GPU_TIMER)pollTimers();
        inspect=!TIMING && (ticks==150 || ticks==245 || ticks==100 || ticks==115);
        parts=eligible=cubes=0;ends=draws=empty=0;emptyNs=0;calls=binds=loads=flushes=roots=hand=other=0;
        inclusive=nanos=batchNanos=pbrNanos=loadNanos=0;
        if (done || cropFields == null || view < 0 || ticks < VIEWS[view] + 14 || frames == 3) return;
        try {
            before = counts();
            replay = REPLAY;
            mc.getToasts().clear();
        } catch (Throwable x) { fail(x); }
    }

    void openWorld() {
        mc.options.framerateLimit().set(120);
        mc.options.enableVsync().set(false);
        mc.options.cloudStatus().set(CloudStatus.OFF);
        mc.options.bobView().set(false);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.getTutorial().setStep(TutorialSteps.NONE);
        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                                         new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(716202612L, false, false), access -> {
            var biome = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.THE_VOID);
            var flat = new FlatLevelGeneratorSettings(Optional.empty(),biome,List.of());
            flat.getLayersInfo().add(new FlatLayerInfo(1,Blocks.AIR));
            flat.updateLayers();
            return WorldPresets.createNormalWorldDimensions(access).replaceOverworldGenerator(access,new FlatLevelSource(flat));
        },mc.screen);
    }

    void frame(RenderFrameEvent.Post e) {
        if (!done && ticks>=3 && (loads!=0 || ticks>=55)) {
            System.out.println("PBR "+ticks+" "+roots+" "+flushes+" "+calls+" "+binds+" "+loads+" "+nanos+" "+batchNanos+" "+pbrNanos+" "+loadNanos+" "+normal+" "+spec+" "+scopeN+" "+scopeS+" "+hand+" "+other+" "+ends+" "+draws+" "+empty+" "+emptyNs+" "+parts+" "+eligible+" "+cubes+" "+inclusive);
            if(ticks>=140 && roots>0) count++;
        }
        if (done || view < 0 || ticks < VIEWS[view] + 14 || frames == 3) return;
        replay=false;
        try {
            check(mc.screen == null && mc.getOverlay() == null, "render interrupted");
            float progress = gunOperator().getClientAimingProgress(e.getPartialTick().getGameTimeDeltaPartialTick(false));
            check(gunOperator().isAim() && progress >= .999f, "ADS incomplete: " + progress);
            var activeCaptures = captures();
            check(activeCaptures.size() > capturesBefore, "TaCZ capture target not created");
            var first = activeCaptures.getFirst();
            var capture = (RenderTarget)field(first.getClass(),"target").get(first);
            var target = mc.getMainRenderTarget();
            var base = "v" + view + "_" + frames;
            String copy = "";
            if (cropFields != null) {
                var after = counts();
                for (int i=0;i<after.length;i++) after[i] -= before[i];
                copy = " counters=" + Arrays.toString(after);
                check(after[0] > 0 && after[2] == after[0] * target.width * target.height * 1L,"uncounted TaCZ color copy: " + copy);
                if (Boolean.parseBoolean(EXPECT_CROP)) {
                    check(after[1] > 0 && after[3] < after[2] && after[3] > 0,"did not crop: " + copy);
                } else {
                    check(after[1] == 0 && after[3] == after[2],"disabled run cropped: " + copy);
                }
            }
            check(glGetError() == 0, "GL error before frame capture");
            String rgba = snapshot(target, OUT.resolve(base + ".png"));
            if (frames == 0 && !REPLAY) snapshot(capture, OUT.resolve("copy" + view + ".png"));
            check(glGetError() == 0, "GL error after frame capture");
            log("FRAME " + base + " aim=" + progress + " yaw=" + mc.player.getYRot() + " pitch=" + mc.player.getXRot() +
                    " screen=" + target.width + "x" + target.height + " copyTarget=" + capture.width + "x" + capture.height +
                    " captures=" + activeCaptures.size() + " hud=" + hud + " glerr=0 rgba=" + rgba + copy);
            frames++;
        } catch (Throwable x) { fail(x); }
    }

    String snapshot(RenderTarget target, Path out) throws Exception {
        int w=target.width,h=target.height,len=Math.multiplyExact(Math.multiplyExact(w,h),4);
        if (pixels == null || pixels.capacity() != len) pixels=BufferUtils.createByteBuffer(len);
        int old=glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(target.getColorTextureId());
            glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        } finally { GlStateManager._bindTexture(old); }
        var hash=MessageDigest.getInstance("SHA-256");
        hash.update(pixels.duplicate());
        var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        int[] dst=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        var colors=new HashSet<Integer>();
        for(int y=0,q=(h-1)*w*4;y<h;y++,q-=w*8) for(int x=0;x<w;x++,q+=4) {
            int rgba = Byte.toUnsignedInt(pixels.get(q+3)) << 24 | Byte.toUnsignedInt(pixels.get(q)) << 16 |
                Byte.toUnsignedInt(pixels.get(q+1)) << 8 | Byte.toUnsignedInt(pixels.get(q+2));
            dst[y*w+x]=rgba;
            if (colors.size()<128) colors.add(rgba & 0xffffff);
        }
        check(colors.size() >= 4,"unrendered picture " + out.getFileName());
        check(ImageIO.write(image,"png",out.toFile()), "no PNG writer");
        return HexFormat.of().formatHex(hash.digest());
    }

    void fail(Throwable x) {
        done=true;
        log("FAIL ticks=" + ticks + " view=" + view + " " + x);
        x.printStackTrace();
        mc.stop();
    }
}
