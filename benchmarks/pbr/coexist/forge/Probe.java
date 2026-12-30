package inspect;
import com.mojang.blaze3d.platform.GlStateManager;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.bedrock.*;

import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.vertex.*;
import static org.lwjgl.opengl.GL33C.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.flat.*;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;

import java.util.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

@Mod("arliteprobe")
public final class Probe {
    static final boolean REVERSE=Boolean.getBoolean("route.reverse");
    static final boolean NO_LOADER=Boolean.getBoolean("route.noLoader");
    static final boolean DISABLED=Boolean.getBoolean("taczarlite.disabled");
    public static long ar;
    long lastAr, lastLite, lastCrop;
    int failures;
    static long metric(String owner,String name) throws Exception {
        return field(Class.forName("dev.taczarlite."+owner),name).getLong(null);
    }
    void halfAlpha() {
        var tex=mc.getTextureManager().getTexture(new ResourceLocation("tacz:textures/gun/uv/ak47.png"),null);
        int previous=glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            glBindTexture(GL_TEXTURE_2D,tex.getId());
            int w=glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH),h=glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_HEIGHT);
            if(w!=256 || h!=256 || glGetInteger(GL_UNPACK_ROW_LENGTH)!=0 || glGetInteger(GL_PACK_ROW_LENGTH)!=0)throw new AssertionError("texture dimensions");
            var bytes=ByteBuffer.allocateDirect(w*h*4);
            glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,bytes);
            int changed=0;
            for(int k=3;k<w*h*4;k+=4)if(bytes.get(k)!=0){bytes.put(k,(byte)128);changed++;}
            glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,bytes);
            log("ALPHA128 nonzero="+changed);
        } finally {glBindTexture(GL_TEXTURE_2D,previous);}
    }
    void test(int tick) throws Exception {
        int offset=(tick-90)%90, phase=(tick-90)/90;
        if(tick<90)return;
        boolean pack=REVERSE != (phase==1);
        if(offset==0 && Boolean.getBoolean("probe.translucent")){
            var display=TimelessAPI.getGunDisplay(mc.player.getMainHandItem()).orElseThrow();
            field(display.getClass(),"enableTransparency").setBoolean(display,true);
            halfAlpha();
            if(!display.enablesTransparency())throw new AssertionError("transparency not enabled");
        }
        if(offset==(Boolean.getBoolean("probe.translucent") ? 8 : 0)){
            lastAr=ar;
            lastLite=metric("LiteRenderer","drawCalls");
            lastCrop=metric("LensCrop","cropped");
        }
        if(offset==35){
            boolean active=com.tacz.guns.compat.oculus.OculusCompat.isUsingRenderPack();
            long arParts=ar-lastAr, lite=metric("LiteRenderer","drawCalls")-lastLite;
            long bulk=metric("GunPipeline","packParts"), gpu=metric("PackFeedback","draws");
            long crop=metric("LensCrop","cropped")-lastCrop;
            float zoom=progress();
            int err=glGetError();
            log("ROUTE phase="+phase+" shaders="+active+" zoom="+zoom+" arParts="+arParts+
                " liteDraws="+lite+" liteBulk="+bulk+" liteFeedback="+gpu+" cropped="+crop+" err="+err);
            capture(OUT.resolve("stage"+phase+".png"),"png");
            boolean expectAr=pack || DISABLED;
            if(active!=pack || zoom<.999f || bulk!=0 || gpu!=0 || err!=0 ||
                    (expectAr ? arParts==0 || lite!=0 || crop!=0 : arParts!=0 || (lite==0)!=Boolean.getBoolean("probe.baseline") || crop==0))failures++;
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
    static final org.lwjgl.opengl.GLDebugMessageCallback diag = org.lwjgl.opengl.GLDebugMessageCallback.create(
        (source,type,id,severity,length,message,user)-> {
            if(type==org.lwjgl.opengl.GL43C.GL_DEBUG_TYPE_ERROR)
                new Throwable("GL error " + org.lwjgl.opengl.GLDebugMessageCallback.getMessage(length,message)).printStackTrace();
        });
    static java.lang.reflect.Field field(Class<?> c,String name)throws Exception {
        var f=c.getDeclaredField(name);f.setAccessible(true);return f;
    }
    static final Path OUT=Path.of(System.getProperty("inspect.out","../inspect-output"));
    static final String WORLD="Inspections_"+System.currentTimeMillis();
    final Minecraft mc=Minecraft.getInstance();
    int menu, tick;
    boolean done,loading,hidden;
    ByteBuffer pixels;
    public Probe(){
        MinecraftForge.EVENT_BUS.addListener(this::client);

        MinecraftForge.EVENT_BUS.addListener(this::gui);
    }
    void gui(net.minecraftforge.client.event.RenderGuiEvent.Pre e){
        if(loading && mc.level!=null){e.setCanceled(true);}
    }
    static void log(String msg){System.out.println("VS "+msg);}
    void client(TickEvent.ClientTickEvent e){
        if(done || e.phase!=TickEvent.Phase.END)return;
        try{
            if(!hidden){GLFW.glfwHideWindow(mc.getWindow().getWindow());mc.options.pauseOnLostFocus=false;hidden=true;}
            if(!loading){
                if(mc.screen instanceof TitleScreen && ++menu==20){
                    if(!ModList.get().isLoaded("tacz_ar_lite") || !ModList.get().isLoaded("acceleratedrendering")) throw new AssertionError("coexistence required");
                    loading=true;
                    glEnable(org.lwjgl.opengl.GL43C.GL_DEBUG_OUTPUT_SYNCHRONOUS);
                    org.lwjgl.opengl.GL43C.glDebugMessageCallback(diag,0L);
                    mc.options.framerateLimit().set(260);
                    mc.options.enableVsync().set(false);
                    mc.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
                    mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                    var settings=new LevelSettings(WORLD,GameType.CREATIVE,false,Difficulty.PEACEFUL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel(WORLD,settings,new WorldOptions(716202612L,false,false),r->{
                        var biome=r.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.THE_VOID);
                        var flat=new FlatLevelGeneratorSettings(Optional.empty(),biome,List.of());
                        flat.getLayersInfo().add(new FlatLayerInfo(1,Blocks.AIR));
                        flat.updateLayers();
                        return WorldPresets.createNormalWorldDimensions(r).replaceOverworldGenerator(r,new FlatLevelSource(flat));
                    });
                }
                return;
            }
            var p=mc.player;
            var server=mc.getSingleplayerServer();
            if(p==null||mc.level==null||server==null||mc.screen!=null)return;
            if(++tick==2){
                var id=p.getUUID();
                server.execute(()->{
                    var sp=server.getPlayerList().getPlayer(id);
                    sp.getAbilities().flying=true;
                    sp.onUpdateAbilities();
                    for(String cmd:List.of("gamerule doDaylightCycle false","gamerule doMobSpawning false",
                        "gamerule doWeatherCycle false","weather clear","time set 6000","tp @a 8.5 120 8.5 0 0"))
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),cmd);
                    sp.setItemInHand(InteractionHand.MAIN_HAND,make("ak47","scope_acog_ta31"));
                });
            }
            if(tick<56)return;
            if(tick==56){
                mc.setWindowActive(true);
                var f=mc.mouseHandler.getClass().getDeclaredField("f_91520_");f.setAccessible(true);f.setBoolean(mc.mouseHandler,true);
            }
            if(tick==56)log("INIT GL="+glGetError());

            if(!p.isAlive()||p.isInWall()||!p.getAbilities().flying||Math.abs(p.getY()-120)>.02)throw new IllegalStateException("bad position "+p.position());
            if(tick>=60 && progress()<.999f)aim(true);
            test(tick);
        }catch(Throwable ex){fail(ex);}
    }
    ItemStack make(String gun,String optic){
        var b=GunItemBuilder.create().setId(new ResourceLocation("tacz",gun)).setFireMode(FireMode.SEMI).setAmmoCount(30);
        if(optic!=null)b.putAttachment(AttachmentType.SCOPE,new ResourceLocation("tacz",optic));
        return b.build();
    }
    void aim(boolean aim){IClientPlayerGunOperator.fromLocalPlayer(mc.player).aim(aim);}
    float progress(){return IClientPlayerGunOperator.fromLocalPlayer(mc.player).getClientAimingProgress(mc.getFrameTime());}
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
    void fail(Throwable x){done=true;log("FAIL tick="+tick);x.printStackTrace();mc.stop();}
}
