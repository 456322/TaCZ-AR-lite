package bcnprobe;

import com.mojang.blaze3d.platform.GlStateManager;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.input.AimKey;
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
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.lwjgl.opengl.GL33C.*;

@Mod("bcnprobe")
public final class Probe {
    static final Path OUT = Path.of(System.getProperty("neoAimOut"));
    static final String WORLD = "NeoACOG_" + System.currentTimeMillis();
    static final ResourceLocation AK = ResourceLocation.fromNamespaceAndPath("tacz", "ak47");
    static final ResourceLocation ACOG = ResourceLocation.fromNamespaceAndPath("tacz", "scope_acog_ta31");
    static final String[] COLORS = {"blue_wool", "light_blue_wool", "yellow_wool", "green_wool", "red_wool", "orange_wool"};
    final Minecraft mc=Minecraft.getInstance();
    boolean hidden,loading,done;
    int titleTicks,ticks;
    ByteBuffer pixels;
    static final boolean REVERSE=Boolean.getBoolean("route.reverse");
    static final boolean NO_LOADER=Boolean.getBoolean("route.noLoader");
    static final boolean DISABLED=Boolean.getBoolean("taczarlite.disabled");
    public static long ar;
    long lastAr, lastLite, lastCrop;
    int failures;
    static long metric(String owner,String name) throws Exception {
        return field(Class.forName("dev.taczarlite."+owner),name).getLong(null);
    }
    void test(int tick) throws Exception {
        int offset=(tick-90)%90, phase=(tick-90)/90;
        if(tick<90)return;
        boolean pack=REVERSE != (phase==1);
        if(offset==0){
            lastAr=ar;
            lastLite=metric("LiteRenderer","drawCalls");
            lastCrop=metric("LensCrop","cropped");
        }
        if(offset==35){
            boolean active=com.tacz.guns.compat.iris.IrisCompat.isUsingRenderPack();
            long arParts=ar-lastAr, lite=metric("LiteRenderer","drawCalls")-lastLite;
            long bulk=metric("GunPipeline","packParts"), gpu=metric("PackFeedback","draws");
            long crop=metric("LensCrop","cropped")-lastCrop;
            float zoom=gunOperator().getClientAimingProgress(0.5f);
            int err=glGetError();
            log("ROUTE phase="+phase+" shaders="+active+" zoom="+zoom+" arParts="+arParts+
                " liteDraws="+lite+" liteBulk="+bulk+" liteFeedback="+gpu+" cropped="+crop+" err="+err);
            capture(OUT.resolve("stage"+phase+".png"),"png");
            boolean expectAr=pack || DISABLED;
            if(active!=pack || zoom<.999f || bulk!=0 || gpu!=0 || err!=0 ||
                    (expectAr ? arParts==0 || lite!=0 || crop!=0 : arParts!=0 || lite==0 || crop==0))failures++;
            if(phase==2 || NO_LOADER){
                if(failures!=0)throw new AssertionError("incorrect renderer in "+failures+" phases");
                log("PASS");
                done=true;mc.stop();
            }
        }
        if(offset==42 && phase<2){
            log("TOGGLE "+!pack);
            Class.forName("net.irisshaders.iris.Iris").getMethod("toggleShaders",Minecraft.class,boolean.class)
                    .invoke(null,mc,!pack);
        }
    }
    public Probe() {
        NeoForge.EVENT_BUS.addListener(this::tick);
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

    IClientPlayerGunOperator gunOperator() { return IClientPlayerGunOperator.fromLocalPlayer(mc.player); }

    void gui(RenderGuiEvent.Pre e) {
        if (loading && mc.level != null) {
            e.setCanceled(true);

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
                check(ModList.get().isLoaded("acceleratedrendering") && ModList.get().isLoaded("tacz_ar_lite"),"coexistence required");
                log("INIT err="+glGetError());
            }
            if(ticks>=60){
                mc.setWindowActive(true);
                AimKey.AIM_KEY.setDown(true);
                AimKey.setControllerAimDown(true);
                if (!gunOperator().isAim()) gunOperator().aim(true);
            }
            test(ticks);
        }catch(Throwable ex){done=true;log("FAIL "+ticks);ex.printStackTrace();mc.stop();}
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

    void capture(Path file,String format)throws Exception{
        var rt=mc.getMainRenderTarget();int w=rt.width,h=rt.height;
        if(pixels==null)pixels=ByteBuffer.allocateDirect(w*h*4);
        int old=glGetInteger(GL_TEXTURE_BINDING_2D);
        GlStateManager._bindTexture(rt.getColorTextureId());
        glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        GlStateManager._bindTexture(old);
        var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        int[] dst=((java.awt.image.DataBufferInt)image.getRaster().getDataBuffer()).getData();
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int q=((h-1-y)*w+x)*4;
            dst[y*w+x]=((pixels.get(q)&255)<<16)|((pixels.get(q+1)&255)<<8)|(pixels.get(q+2)&255);
        }
        ImageIO.write(image,format,file.toFile());
    }
}
