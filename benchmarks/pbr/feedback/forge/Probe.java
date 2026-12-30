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
    private static boolean inspect;
    static boolean lite;
    static final org.lwjgl.opengl.GLDebugMessageCallback diag = org.lwjgl.opengl.GLDebugMessageCallback.create(
        (source,type,id,severity,length,message,user)-> {
            if(type==org.lwjgl.opengl.GL43C.GL_DEBUG_TYPE_ERROR)
                new Throwable("GL error " + org.lwjgl.opengl.GLDebugMessageCallback.getMessage(length,message)).printStackTrace();
        });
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
            var ref=new BufferBuilder(65536);
            ref.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
            var delegate=(VertexConsumer)BufferBuilder.class.getMethod("sodium$getDelegate").invoke(ref);
            VertexConsumer consumer=delegate==null?ref:delegate;
            for(int i=0;i<size;i++){
                pose.pose().set(matrices[i]);
                for(var cube:(com.tacz.guns.client.model.bedrock.BedrockCube[])cubes.get(parts[i]))
                    cube.compile(pose,consumer,lights[i],overlays[i],1,1,1,1);
            }
            var finished=ref.end();var expected=finished.vertexBuffer();
            if(expected.remaining()!=faces*4*56)throw new AssertionError("invalid vertex count");
            for(int v=0;v<faces*4;v++){
                int x=v*56,y=v*56;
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
            finished.release();
            checkedMeshes++;checkedVertices+=faces*4;
            System.out.println("FEEDBACK "+size+" "+faces+" checked="+checkedMeshes+" vertices="+checkedVertices+" other="+bad+" maxPosition="+positionError+" maxNormal="+normalDelta+" maxTangent="+tangentDelta+" flipped="+handedness);
        }catch(Exception ex){throw new AssertionError(ex);}
    }
    static java.lang.reflect.Field field(Class<?> c,String name)throws Exception {
        var f=c.getDeclaredField(name);f.setAccessible(true);return f;
    }
    static final String MODE=System.getProperty("inspect.mode","plain");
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
                    lite=ModList.get().isLoaded("tacz_ar_lite");
                    log("LITE "+lite);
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
            inspect=lite && (tick==60 || tick==79 || tick==100 || tick==125);
            if(tick<56)return;
            if(tick==56){
                mc.setWindowActive(true);
                var f=mc.mouseHandler.getClass().getDeclaredField("f_91520_");f.setAccessible(true);f.setBoolean(mc.mouseHandler,true);
            }
            if(tick==56)log("INIT GL="+glGetError());
            if(tick==56)log("READY "+status()+" grabbed="+mc.mouseHandler.isMouseGrabbed()+" active="+mc.isWindowActive()+" "+glGetString(GL_RENDERER)+" "+glGetString(GL_VERSION));
            if(!p.isAlive()||p.isInWall()||!p.getAbilities().flying||Math.abs(p.getY()-120)>.02)throw new IllegalStateException("bad position "+p.position());
            if(tick==75)aim(true);
            if(!lite) {
                if(tick==150) {
                    log("STOCK zoom="+progress()+" err="+glGetError());
                    if(progress()<.999f || !com.tacz.guns.compat.oculus.OculusCompat.isUsingRenderPack())throw new AssertionError("control");
                    log("PASS "+MODE);
                    done=true;mc.stop();
                }
                return;
            }
            if(tick==110 || tick==150){
                float zoom=progress();
                if (zoom<.999f || !com.tacz.guns.config.client.RenderConfig.EXPERIMENTAL_SCOPE_LENS.get()) throw new IllegalStateException("lens disabled or zoom incomplete");
                var rt=mc.getMainRenderTarget();
                log("SAMPLE tick="+tick+" size="+rt.width+"x"+rt.height+" progress="+zoom+" "+status()+" "+stats());
                if(tick==110){a=metric("copies");b=metric("cropped");c=metric("fullPixels");d=metric("copiedPixels");}
                if(tick==150){
                    long copies=metric("copies")-a,cropped=metric("cropped")-b,full=metric("fullPixels")-c,actual=metric("copiedPixels")-d;
                    capture(OUT.resolve("acog.png"),"png");
                    int err=glGetError();
                    log("RESULT copies="+copies+" cropped="+cropped+" fullPixels="+full+" copiedPixels="+actual+" err="+err);
                    if(copies==0 || err!=0 || full!=copies*rt.width*rt.height || cropped!=0 || actual!=full)
                        throw new IllegalStateException("unexpected result");
                    var f=Class.forName("dev.taczarlite.GunPipeline");
                    try {
                        var parts=f.getDeclaredField("packParts"); parts.setAccessible(true);
                        log("BULK "+parts.getLong(null)+" pack="+com.tacz.guns.compat.oculus.OculusCompat.isUsingRenderPack());
                    }catch(NoSuchFieldException control){log("BASELINE");}
                    if(!com.tacz.guns.compat.oculus.OculusCompat.isUsingRenderPack())throw new AssertionError("pack disabled");
                    var path=Class.forName("dev.taczarlite.PackFeedback");
                    long draws=field(path,"draws").getLong(null);
                    log("GPU draws="+draws+" uploads="+field(path,"uploads").getLong(null)+" replays="+field(path,"replays").getLong(null));
                    if(draws<100)throw new AssertionError("feedback not active");
                    log("FEEDBACK checked="+checkedMeshes+" vertices="+checkedVertices+" other="+bad+" maxPosition="+positionError+" maxNormal="+normalDelta+" maxTangent="+tangentDelta+" flipped="+handedness);
                    if(checkedMeshes==0 || checkedVertices==0 || bad!=0 || normalDelta>1 || tangentDelta>1 || handedness!=0)throw new AssertionError("geometry");
                    log("PASS "+MODE);
                    done=true;mc.stop();
                }
            }
        }catch(Throwable ex){fail(ex);}
    }
    long a,b,c,d;
    long metric(String name)throws Exception{
        var f=Class.forName("dev.taczarlite.LensCrop").getDeclaredField(name);f.setAccessible(true);return f.getLong(null);
    }
    String stats()throws Exception{
        return "copies="+metric("copies")+" cropped="+metric("cropped")+" fullPixels="+metric("fullPixels")+" copiedPixels="+metric("copiedPixels");
    }
    ItemStack make(String gun,String optic){
        var b=GunItemBuilder.create().setId(new ResourceLocation("tacz",gun)).setFireMode(FireMode.SEMI).setAmmoCount(30);
        if(optic!=null)b.putAttachment(AttachmentType.SCOPE,new ResourceLocation("tacz",optic));
        return b.build();
    }
    void aim(boolean aim){IClientPlayerGunOperator.fromLocalPlayer(mc.player).aim(aim);}
    float progress(){return IClientPlayerGunOperator.fromLocalPlayer(mc.player).getClientAimingProgress(mc.getFrameTime());}
    long count(String name)throws Exception{
        if(!lite || MODE.equals("plain"))return 0;
        var f=Class.forName("dev.taczarlite.LiteRenderer").getDeclaredField(name);f.setAccessible(true);return f.getLong(null);
    }
    String status()throws Exception{
        var item=mc.player.getMainHandItem();
        var d=TimelessAPI.getGunDisplay(item).orElseThrow();
        return "draws="+count("drawCalls")+" instances="+count("instances")+" lens="+com.tacz.guns.config.client.RenderConfig.EXPERIMENTAL_SCOPE_LENS.get()+" scope="+IGun.getIGunOrNull(item).getAttachmentId(item,AttachmentType.SCOPE);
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
    void fail(Throwable x){done=true;log("FAIL tick="+tick);x.printStackTrace();mc.stop();}
}
