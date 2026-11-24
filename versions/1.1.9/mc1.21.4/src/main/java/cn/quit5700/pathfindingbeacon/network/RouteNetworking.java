package cn.quit5700.pathfindingbeacon.network;

import cn.quit5700.pathfindingbeacon.PathfindingBeaconMod;
import cn.quit5700.pathfindingbeacon.route.RouteEdge;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import cn.quit5700.pathfindingbeacon.route.RoutePosition;
import cn.quit5700.pathfindingbeacon.route.RoutePersistentState;
import cn.quit5700.pathfindingbeacon.route.WorldRouteManager;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;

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

    private RouteNetworking() {
    }

    public static void registerServer() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server->{
            if(server.getTickCount()%20!=0)return;
            for(ServerLevel world:server.getAllLevels()) {
                var state=WorldRouteManager.state(world);
                state.circlePlans().forEach((number,plan)->processMarkers(world,state,number,plan));
            }
        });
        PayloadTypeRegistry.playS2C().register(RouteSnapshotPayload.ID, RouteSnapshotPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(GuideEdit.ID,GuideEdit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(GuideEdit.ID,(request,context)->
                context.server().execute(()->edit(context.player(),request)));
    }

    public static void syncWorld(ServerLevel world) {
        for (ServerPlayer player : PlayerLookup.world(world)) {
            syncPlayer(player);
        }
    }

    public static void syncPlayer(ServerPlayer player) {
        RoutePersistentState state = WorldRouteManager.state(player.serverLevel());
        ServerPlayNetworking.send(player, new RouteSnapshotPayload(
                List.copyOf(state.data().nodes()),
                List.copyOf(state.data().allEdges()), state.data().guides()
        ));
    }

    public record GuideEdit(BlockPos pos,int action,long value) implements CustomPacketPayload {
        public static final Type<GuideEdit> ID=new Type<>(GUIDE_EDIT);
        public static final StreamCodec<RegistryFriendlyByteBuf,GuideEdit> CODEC=
                CustomPacketPayload.codec(GuideEdit::write,GuideEdit::read);
        @Override public Type<GuideEdit> type(){return ID;}
        private void write(RegistryFriendlyByteBuf b){writeValues(b);}
        private static GuideEdit read(RegistryFriendlyByteBuf b){return readValues(b);}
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
            case 6 -> {if(old.mode()==3)generateMarkers(world,player,number,persistent,old);return;}
            default -> {return;}
        }
        if(old.mode()!=next.mode() || old.circleBase()!=next.circleBase() || old.circleEnd()!=next.circleEnd())
            persistent.setCirclePlan(number,null);
        data.setGuide(number,next);
        persistent.setDirty();
        syncWorld(world);
    }

    private static void generateMarkers(ServerLevel world,ServerPlayer player,int number,
            RoutePersistentState state,RouteGuideSettings guide) {
        var data=state.data();
        var base=data.sequence(number,guide.circleBase());
        var start=data.sequence(number,guide.circleEnd());
        if(start==null || base==null) return;
        var targets=RouteGuideGeometry.clockwiseSides(start.position(),base.position());
        if(targets.size()!=2)return;
        var plan=state.circlePlan(number);
        if(plan==null || !plan.start().equals(start.position()) || !plan.base().equals(base.position())) {
            long firstSequence=sequenceForTarget(data,number,targets.get(0),start,base);
            long lastSequence=sequenceForTarget(data,number,targets.get(1),start,base);
            plan=new RoutePersistentState.CirclePlan(start.position(),base.position(),firstSequence,lastSequence);
            state.setCirclePlan(number,plan);
        }
        var counts=processMarkers(world,state,number,plan);
        player.sendSystemMessage(Component.translatable("qb.route.marker_status",counts[0]+2,counts[1],counts[2],counts[3]));
    }

    private static long sequenceForTarget(cn.quit5700.pathfindingbeacon.route.RouteData data,
            int number,RoutePosition target,RouteNode start,RouteNode base) {
        if(target.equals(start.position())) return start.sequence();
        if(target.equals(base.position())) return base.sequence();
        var existing=data.node(target);
        return existing!=null && existing.number()==number ? existing.sequence() : data.allocateNodeSequence(number);
    }

    private static int[] processMarkers(ServerLevel world,RoutePersistentState state,int number,
            RoutePersistentState.CirclePlan plan) {
        var guide=state.data().guide(number);
        var start=state.data().sequence(number,guide.circleEnd());
        var base=state.data().sequence(number,guide.circleBase());
        int[] counts=new int[4];
        if(guide.mode()!=RouteGuideSettings.CIRCLE || start==null || base==null
                || !start.position().equals(plan.start()) || !base.position().equals(plan.base())){
            state.setCirclePlan(number,null);
            return counts;
        }
        var targets=RouteGuideGeometry.clockwiseSides(start.position(),base.position());
        // A remote endpoint may be unloaded. Get the registered block by route number.
        var routeBlock=cn.quit5700.pathfindingbeacon.registry.ModBlocks.ROUTE_BLOCKS.get(number-1);
        boolean changed=false;
        for(int i=0;i<targets.size();i++){
            RoutePosition coordinate=targets.get(i);
            if(coordinate.equals(start.position()) || coordinate.equals(base.position()))continue;
            var existing=state.data().node(coordinate);
            if(existing!=null && existing.number()==number){counts[0]++;continue;}
            BlockPos pos=WorldRouteManager.toBlockPos(coordinate);
            if(world.isOutsideBuildHeight(pos)){counts[3]++;continue;}
            if(!world.hasChunk(pos.getX()>>4,pos.getZ()>>4)){counts[2]++;continue;}
            if(!world.getBlockState(pos).isAir() || WorldRouteManager.hasNumberAtColumn(world,number,pos.getX(),pos.getZ())){
                counts[3]++;
                continue;
            }
            if(!world.setBlock(pos,routeBlock.defaultBlockState(),Block.UPDATE_ALL)){counts[3]++;continue;}
            state.service().place(number,start.placedBy(),coordinate,i==0?plan.next():plan.last());
            counts[1]++;
            changed=true;
        }
        if(counts[2]==0)state.setCirclePlan(number,null);
        if(changed){state.setDirty();syncWorld(world);}
        return counts;
    }

    public record RouteSnapshotPayload(List<RouteNode> nodes, List<RouteEdge> edges, Map<Integer,RouteGuideSettings> guides) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RouteSnapshotPayload> ID = new CustomPacketPayload.Type<>(ROUTE_SNAPSHOT);
        public static final StreamCodec<RegistryFriendlyByteBuf, RouteSnapshotPayload> CODEC = CustomPacketPayload.codec(
                RouteSnapshotPayload::write,
                RouteSnapshotPayload::read
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return ID;
        }

        private void write(RegistryFriendlyByteBuf buf) {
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

        private static RouteSnapshotPayload read(RegistryFriendlyByteBuf buf) {
            int nodeCount = buf.readVarInt();
            List<RouteNode> nodes = new ArrayList<>(nodeCount);
            for (int i = 0; i < nodeCount; i++) {
                int number = buf.readVarInt();
                BlockPos pos = buf.readBlockPos();
                boolean active = buf.readBoolean();
                nodes.add(new RouteNode(number, SERVER_OWNER, toRoutePosition(pos), active, buf.readVarLong()));
            }
            int edgeCount = buf.readVarInt();
            List<RouteEdge> edges = new ArrayList<>(edgeCount);
            for (int i = 0; i < edgeCount; i++) {
                int number = buf.readVarInt();
                RoutePosition first = toRoutePosition(buf.readBlockPos());
                RoutePosition second = toRoutePosition(buf.readBlockPos());
                long createdOrder = buf.readLong();
                edges.add(new RouteEdge(number, first, second, createdOrder));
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

