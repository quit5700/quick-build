package cn.quit5700.pathfindingbeacon.network;

import cn.quit5700.pathfindingbeacon.PathfindingBeaconMod;
import cn.quit5700.pathfindingbeacon.route.RouteEdge;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import cn.quit5700.pathfindingbeacon.route.RoutePersistentState;
import cn.quit5700.pathfindingbeacon.route.RoutePosition;
import cn.quit5700.pathfindingbeacon.route.WorldRouteManager;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry;
import cn.quit5700.pathfindingbeacon.block.PathfindingBlock;
import cn.quit5700.buildingwand.block.WandSettingsStationBlock;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import java.util.HashMap;
import cn.quit5700.pathfindingbeacon.route.RouteGuideSettings;
import java.util.UUID;

public final class RouteNetworking {
    public static final ResourceLocation ROUTE_SNAPSHOT = PathfindingBeaconMod.id("route_snapshot");
    public static final ResourceLocation GUIDE_EDIT=PathfindingBeaconMod.id("guide_edit");
    private static final UUID SERVER_OWNER = new UUID(0L, 0L);

    private RouteNetworking() {}
    public static void registerServer() {
        ServerPlayNetworking.registerGlobalReceiver(GUIDE_EDIT,(server,player,handler,buf,response)->{
            GuideEdit request=GuideEdit.readValues(buf);
            server.execute(()->edit(player,request));
        });
    }

    public static void syncWorld(ServerLevel world) {
        for (ServerPlayer player : PlayerLookup.world(world)) syncPlayer(player);
    }

    public static void syncPlayer(ServerPlayer player) {
        RoutePersistentState state = WorldRouteManager.state((ServerLevel) player.level());
        FriendlyByteBuf buf = PacketByteBufs.create();
        new RouteSnapshotPayload(List.copyOf(state.data().nodes()), List.copyOf(state.data().allEdges()), state.data().guides()).write(buf);
        ServerPlayNetworking.send(player, ROUTE_SNAPSHOT, buf);
    }

    public record GuideEdit(BlockPos pos,int action,long value) {
        public void writeValues(FriendlyByteBuf b){b.writeBlockPos(pos);b.writeVarInt(action);b.writeVarLong(value);}
        public static GuideEdit readValues(FriendlyByteBuf b){return new GuideEdit(b.readBlockPos(),b.readVarInt(),b.readVarLong());}
    }

    private static void edit(ServerPlayer player,GuideEdit request){
        if(!player.mayBuild() || player.isSpectator())return;
        ServerLevel world=(ServerLevel) player.level();
        var persistent=WorldRouteManager.state(world);
        var data=persistent.data();
        if(request.action()==7){
            if(request.value()<1 || request.value()>30 || !WandSettingsStationBlock.canEdit(player))return;
            int number=(int)request.value();
            int removed=WorldRouteManager.clearColor(world,number);
            player.sendSystemMessage(Component.translatable("message.quick_build.route_cancelled",number,removed));
            return;
        }
        BlockPos pos=request.pos();
        if(player.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)>64
                || !world.hasChunk(pos.getX()>>4,pos.getZ()>>4)
                || !(world.getBlockState(pos).getBlock() instanceof PathfindingBlock block))return;
        int number=block.number();
        var current=data.node(new RoutePosition(pos.getX(),pos.getY(),pos.getZ()));
        if(current==null || current.number()!=number)return;
        var old=data.guide(number);
        var next=old;
        switch(request.action()){
            case 0 -> {
                if(request.value()<0 || request.value()>3)return;
                next=old.withMode((int)request.value(),current.sequence());
            }
            case 1 -> {if(old.mode()==1 || old.mode()==2)next=old.toggleBaseline(pos.getY());}
            case 2 -> {if(old.mode()==2)next=old.toggleHorizontal();}
            case 3 -> {if(old.mode()==2)next=old.toggleVertical();}
            case 4 -> {
                if(old.mode()!=3 || request.value()==old.circleBase() || data.sequence(number,request.value())==null)return;
                next=old.withEnd(request.value());
            }
            case 5 -> {if(old.mode()==3)next=old.toggleTangents();}
            case 6 -> {if(old.mode()==3)generateMarkers(world,player,number,block,data,old);return;}
            default -> {return;}
        }
        data.setGuide(number,next);
        persistent.setDirty();
        syncWorld(world);
    }

    private static void generateMarkers(ServerLevel world,ServerPlayer player,int number,PathfindingBlock block,
            cn.quit5700.pathfindingbeacon.route.RouteData data,RouteGuideSettings guide){
        var base=data.sequence(number,guide.circleBase());
        var end=data.sequence(number,guide.circleEnd());
        if(base==null || end==null || base.equals(end))return;
        var circle=RouteGuideGeometry.diameter(base.position(),end.position());
        int added=0,blocked=0;
        for(var marker:circle.markers()){
            var point=marker.point();
            BlockPos target=BlockPos.containing(point.x(),point.y(),point.z());
            if(world.isOutsideBuildHeight(target)||!world.hasChunk(target.getX()>>4,target.getZ()>>4)){blocked++;continue;}
            if(world.getBlockState(target).is(block))continue;
            if(!world.getBlockState(target).isAir()||WorldRouteManager.hasNumberAtColumn(world,number,target.getX(),target.getZ())){
                blocked++;continue;
            }
            if(!world.setBlock(target,block.defaultBlockState(),Block.UPDATE_ALL)){blocked++;continue;}
            WorldRouteManager.place(world,number,player.getUUID(),target);
            added++;
        }
        player.sendSystemMessage(Component.translatable("qb.route.marker_result",added,blocked));
    }

    public record RouteSnapshotPayload(List<RouteNode> nodes, List<RouteEdge> edges, Map<Integer,RouteGuideSettings> guides) {
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(nodes.size());
            for (RouteNode node : nodes) {
                buf.writeVarInt(node.number());
                buf.writeBlockPos(WorldRouteManager.toBlockPos(node.position()));
                buf.writeBoolean(node.active());
                buf.writeVarLong(node.sequence());
            }
            buf.writeVarInt(edges.size());
            for (RouteEdge edge : edges) {
                buf.writeVarInt(edge.number());
                buf.writeBlockPos(WorldRouteManager.toBlockPos(edge.first()));
                buf.writeBlockPos(WorldRouteManager.toBlockPos(edge.second()));
                buf.writeLong(edge.createdOrder());
            }
            buf.writeVarInt(guides.size());
            guides.forEach((number,guide)->{buf.writeVarInt(number);guide.write(buf);});
        }

        public static RouteSnapshotPayload read(FriendlyByteBuf buf) {
            int nodeCount = buf.readVarInt();
            List<RouteNode> nodes = new ArrayList<>(nodeCount);
            for (int i = 0; i < nodeCount; i++) {
                int number = buf.readVarInt();
                BlockPos pos = buf.readBlockPos();
                nodes.add(new RouteNode(number, SERVER_OWNER, toRoutePosition(pos), buf.readBoolean(), buf.readVarLong()));
            }
            int edgeCount = buf.readVarInt();
            List<RouteEdge> edges = new ArrayList<>(edgeCount);
            for (int i = 0; i < edgeCount; i++) {
                int number = buf.readVarInt();
                RoutePosition first = toRoutePosition(buf.readBlockPos());
                RoutePosition second = toRoutePosition(buf.readBlockPos());
                edges.add(new RouteEdge(number, first, second, buf.readLong()));
            }
            Map<Integer,RouteGuideSettings> guides=new HashMap<>();
            int count=buf.readVarInt();
            for(int i=0;i<count;i++)guides.put(buf.readVarInt(),RouteGuideSettings.read(buf));
            return new RouteSnapshotPayload(nodes, edges, guides);
        }

        private static RoutePosition toRoutePosition(BlockPos pos) {
            return new RoutePosition(pos.getX(), pos.getY(), pos.getZ());
        }
    }
}
