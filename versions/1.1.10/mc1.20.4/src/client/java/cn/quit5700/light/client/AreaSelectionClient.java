package cn.quit5700.light.client;

import cn.quit5700.light.network.AreaSelectionNetworking;
import cn.quit5700.light.logic.LightBox;
import cn.quit5700.light.logic.AreaSelectionRules;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;

public final class AreaSelectionClient {
    private static boolean selecting,waiting,pinned;
    private static BlockPos first;
    private static LightBox preview;
    private static LightBox savedPreview;
    private static BlockPos wheelOffset=BlockPos.ZERO, lockedFirst, lockedSecond;
    private static BlockPos wheelBase;
    private static Vec3 wheelLook, wheelEye;
    private static void clearAim(){wheelOffset=BlockPos.ZERO;wheelBase=null;wheelLook=null;wheelEye=null;}
    private static void clearWheel(){clearAim();lockedFirst=null;lockedSecond=null;}
    private static int timeout;
    private static boolean wasAttack,wasUse,confirmWaiting;
    private static final cn.quit5700.light.logic.WandAreaGesture<BlockPos> GESTURE=new cn.quit5700.light.logic.WandAreaGesture<>();
    private static final java.util.concurrent.atomic.AtomicReference<AreaSelectionNetworking.Preview> PENDING=new java.util.concurrent.atomic.AtomicReference<>();
    private AreaSelectionClient() { }
    public static boolean isSelecting(){return selecting;}
    public static void cancelForDeletionWand(){
        if(!selecting)return;
        selecting=false;waiting=false;confirmWaiting=false;first=null;preview=null;savedPreview=null;timeout=0;
        GESTURE.clear();clearWheel();cn.quit5700.buildingwand.client.WandPreviewState.clear();
        sendPick(new AreaSelectionNetworking.Pick(BlockPos.ZERO,true));
    }
    public static boolean rangeShown(){return pinned;}
    public static void hideRange(){pinned=false;preview=null;}
    public static void requestRange(){pinned=true;}
    private static BlockPos defaultTarget(Minecraft client) {
        HitResult hit=client.hitResult;
        if(hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK) {
            return block.getBlockPos();
        }
        return cn.quit5700.buildingwand.client.ClientWandController.airPoint(client);
    }

    private static BlockPos target(Minecraft client) {
        if(client.player==null)return null;
        if(wheelBase!=null && (wheelLook.dot(client.player.getLookAngle())<0.9994
                || wheelEye.distanceToSqr(client.player.getEyePosition())>0.0625)) {
            clearAim();
        }
        return wheelBase==null ? defaultTarget(client) : wheelBase.offset(wheelOffset);
    }
    public static boolean scrollSelection(double amount){
        var client=Minecraft.getInstance();
        if(!selecting || amount==0 || client.player==null || !client.mouseHandler.isMouseGrabbed())return false;
        if(waiting)return true;
        Vec3 look=client.player.getLookAngle(),eye=client.player.getEyePosition();
        double[] direction={look.x,look.y,look.z};
        int steps=(int)Math.min(64,Math.max(1,Math.round(Math.abs(amount))));
        steps*=amount>0?1:-1;
        if(lockedSecond==null){
            target(client);
            if(wheelBase==null){wheelBase=defaultTarget(client);wheelLook=look;wheelEye=eye;}
            int axis=cn.quit5700.buildingwand.logic.SelectionWheel.axis(look.x,look.y,look.z);
            int delta=direction[axis]>=0?steps:-steps;
            wheelOffset=wheelOffset.offset(axis==0?delta:0,axis==1?delta:0,axis==2?delta:0);
            return true;
        }
        int[] a={lockedFirst.getX(),lockedFirst.getY(),lockedFirst.getZ()};
        int[] b={lockedSecond.getX(),lockedSecond.getY(),lockedSecond.getZ()};
        int[] low=new int[3],high=new int[3];
        for(int i=0;i<3;i++){low[i]=Math.min(a[i],b[i]);high[i]=Math.max(a[i],b[i]);}
        int face=cn.quit5700.buildingwand.logic.SelectionWheel.face(new double[]{eye.x,eye.y,eye.z},direction,low,high);
        if(face<0)return true;
        int axis=face/2,delta=direction[axis]>=0?steps:-steps;
        boolean lower=face%2==0,forward=a[axis]<=b[axis];
        if(lower)low[axis]=Math.max(high[axis]-LightBox.MAX_SIDE+1,Math.min(high[axis],low[axis]+delta));
        else high[axis]=Math.min(low[axis]+LightBox.MAX_SIDE-1,Math.max(low[axis],high[axis]+delta));
        a[axis]=forward?low[axis]:high[axis];b[axis]=forward?high[axis]:low[axis];
        lockedFirst=new BlockPos(a[0],a[1],a[2]);lockedSecond=new BlockPos(b[0],b[1],b[2]);
        return true;
    }

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(AreaSelectionNetworking.Preview.ID,(client,handler,buffer,response)->PENDING.set(AreaSelectionNetworking.Preview.read(buffer)));
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->PENDING.set(new AreaSelectionNetworking.Preview(false,null,null)));
        ClientPreAttackCallback.EVENT.register((client,player,clicks)->selecting);
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player,world,hand,hit)->
                world.isClientSide() && selecting ? net.minecraft.world.InteractionResult.FAIL:net.minecraft.world.InteractionResult.PASS);
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player,world,hand)->
                world.isClientSide() && selecting ? net.minecraft.world.InteractionResultHolder.fail(player.getItemInHand(hand)):net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand)));
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            var payload=PENDING.getAndSet(null);
            if(payload!=null){
                boolean beginning=payload.selecting() && !selecting;
                if(beginning) savedPreview=payload.first()!=null && payload.second()!=null
                        ? box(payload.first(),payload.second()) : null;
                if(!payload.selecting())savedPreview=null;
                boolean firstRejected = payload.selecting() && payload.first() == null && payload.second() == null;
                if (beginning || !payload.selecting() || firstRejected) {
                    GESTURE.clear();
                    clearWheel();
                }
                else if(confirmWaiting)GESTURE.reject();
                confirmWaiting=false;
                selecting=payload.selecting();pinned=AreaSelectionRules.pinPreview(selecting,payload.pinned(),payload.first()!=null && payload.second()!=null);waiting=false;timeout=selecting?12000:0;
                first=selecting && payload.second()==null?payload.first():null;
                preview=payload.first()!=null && payload.second()!=null ? box(payload.first(),payload.second()) : first==null?null:box(first,first);
            }
            if(client.level==null){selecting=false;pinned=false;preview=null;savedPreview=null;GESTURE.clear();clearWheel();cn.quit5700.buildingwand.client.WandPreviewState.clear();return;}
            boolean attack=client.options.keyAttack.isDown(),use=client.options.keyUse.isDown();
            boolean pressed=attack && !wasAttack;
            boolean cancel=use && !wasUse;
            wasAttack=attack;wasUse=use;
            if(timeout>0)timeout--;
            if(selecting && (cancel || org.lwjgl.glfw.GLFW.glfwGetKey(client.getWindow().getWindow(),org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE)==org.lwjgl.glfw.GLFW.GLFW_PRESS || timeout==0)) {
                selecting=false;waiting=false;first=null;preview=null;savedPreview=null;
                GESTURE.clear();clearWheel();cn.quit5700.buildingwand.client.WandPreviewState.clear();
                sendPick(new AreaSelectionNetworking.Pick(BlockPos.ZERO,true));
            }
            if(!AreaSelectionRules.showPreview(selecting,pinned))preview=null;
            BlockPos point=target(client);
            if(selecting && point!=null) {
                cn.quit5700.buildingwand.client.WandPreviewState.set(java.util.List.of(point),cn.quit5700.buildingwand.client.WandPreviewState.PreviewColor.WHITE);
                if(pressed && !waiting) {
                    if(GESTURE.first()==null) {
                        GESTURE.press(point);
                        waiting=true;clearAim();
                        sendPick(new AreaSelectionNetworking.Pick(point,false));
                    } else if(lockedSecond==null) {
                        lockedFirst=GESTURE.first();lockedSecond=point;clearAim();
                    } else {
                        waiting=true;confirmWaiting=true;
                        sendPick(new AreaSelectionNetworking.Pick(lockedSecond,false,lockedFirst));
                    }
                }
                BlockPos start=lockedFirst==null?GESTURE.first():lockedFirst;
                if(start!=null) {
                    BlockPos end=lockedSecond==null?point:lockedSecond;
                    try {preview=box(start,end);}catch(IllegalArgumentException ignored){preview=box(start,start);}
                }
            } else if(payload!=null) {
                cn.quit5700.buildingwand.client.WandPreviewState.clear();
            }
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(context->{
            LightBox box=preview;
            LightBox previous=savedPreview;
            var client=Minecraft.getInstance();
            if((box==null && previous==null) || context.matrixStack()==null)return;
            Vec3 camera=camera(client);
            var pose=context.matrixStack();pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
            var buffer=context.consumers().getBuffer(RenderType.debugQuads());
            var p=pose.last();
            {
                if(previous!=null)drawBox(buffer,p.pose(),previous,0xDCE8B356);
                if(box!=null && !box.equals(previous))drawBox(buffer,p.pose(),box,0xDCFFFFFF);
            }pose.popPose();
        });
    }
    private static void sendPick(AreaSelectionNetworking.Pick pick){var buffer=net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();pick.write(buffer);ClientPlayNetworking.send(AreaSelectionNetworking.Pick.ID,buffer);}
    private static LightBox box(BlockPos a,BlockPos b){return LightBox.of(a.getX(),a.getY(),a.getZ(),b.getX(),b.getY(),b.getZ());}
    private static Vec3 camera(Minecraft client){
        try{return ((Camera)client.gameRenderer.getClass().getMethod("mainCamera").invoke(client.gameRenderer)).getPosition();}
        catch(ReflectiveOperationException ignored){
            try{return ((Camera)client.gameRenderer.getClass().getMethod("getMainCamera").invoke(client.gameRenderer)).getPosition();}
            catch(ReflectiveOperationException fallback){return client.getCameraEntity()==null?Vec3.ZERO:client.getCameraEntity().position();}
        }
    }
    private static void drawBox(VertexConsumer buffer, Matrix4f matrix, LightBox box, int color) {
        float a=box.minX(),b=box.minY(),c=box.minZ(),d=box.maxX()+1,e=box.maxY()+1,f=box.maxZ()+1,t=.025f;
        for(float y:new float[]{b,e})for(float z:new float[]{c,f})cuboid(buffer,matrix,a,y-t,z-t,d,y+t,z+t,color);
        for(float x:new float[]{a,d})for(float z:new float[]{c,f})cuboid(buffer,matrix,x-t,b,z-t,x+t,e,z+t,color);
        for(float x:new float[]{a,d})for(float y:new float[]{b,e})cuboid(buffer,matrix,x-t,y-t,c,x+t,y+t,f,color);
    }
    private static void cuboid(VertexConsumer v,Matrix4f m,float a,float b,float c,float d,float e,float f,int color){
        quad(v,m,color,a,b,c,d,b,c,d,e,c,a,e,c);quad(v,m,color,d,b,f,a,b,f,a,e,f,d,e,f);
        quad(v,m,color,a,b,f,a,b,c,a,e,c,a,e,f);quad(v,m,color,d,b,c,d,b,f,d,e,f,d,e,c);
        quad(v,m,color,a,e,c,d,e,c,d,e,f,a,e,f);quad(v,m,color,a,b,f,d,b,f,d,b,c,a,b,c);
    }
    private static void quad(VertexConsumer v,Matrix4f m,int color,float... p){for(int i=0;i<12;i+=3)v.vertex(m,p[i],p[i+1],p[i+2]).color((color>>16)&255,(color>>8)&255,color&255,(color>>>24)).endVertex();}
}
