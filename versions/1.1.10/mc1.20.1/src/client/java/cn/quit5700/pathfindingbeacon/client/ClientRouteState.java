package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.pathfindingbeacon.network.RouteNetworking;
import cn.quit5700.pathfindingbeacon.route.BeamColumnResolver;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.List;
import java.util.Map;
import cn.quit5700.pathfindingbeacon.route.*;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import cn.quit5700.pathfindingbeacon.block.PathfindingBlock;

public final class ClientRouteState {
    private static volatile BeamColumnResolver resolver = BeamColumnResolver.resolve(List.of(), List.of());

    private ClientRouteState() {
    }

    public static BeamColumnResolver resolver() {
        return resolver;
    }

    private static List<RouteNode> nodes=List.of();
    private static Map<Integer,RouteGuideSettings> guides=Map.of();
    private static List<RouteGuideRenderData.Stroke> strokes=List.of();
    private static Map<cn.quit5700.pathfindingbeacon.route.Column,List<Integer>> nodeColumns=Map.of();
    public static Map<cn.quit5700.pathfindingbeacon.route.Column,List<Integer>> nodeColumns(){return nodeColumns;}
    public static List<RouteGuideRenderData.Stroke> strokes(){return strokes;}
    public static RouteGuideSettings guide(int number){return guides.getOrDefault(number,RouteGuideSettings.DEFAULT);}
    public static RouteNode sequence(int number,long index){
        for(var node:nodes)if(node.number()==number && node.sequence()==index)return node;
        return null;
    }
    public static RouteNode node(BlockPos pos){
        var location=new RoutePosition(pos.getX(),pos.getY(),pos.getZ());
        for(var node:nodes)if(node.position().equals(location))return node;
        return null;
    }
    private static void apply(RouteNetworking.RouteSnapshotPayload snapshot) {
        nodes=snapshot.nodes().stream().filter(node->node.sequence()>=0).toList();guides=snapshot.guides();
        var original=snapshot.edges().stream().filter(edge->guide(edge.number()).mode()==RouteGuideSettings.PILLARS).toList();
        resolver=BeamColumnResolver.resolve(nodes,original);
        var columns=new java.util.HashMap<cn.quit5700.pathfindingbeacon.route.Column,List<Integer>>();
        for(var node:nodes)if(node.active()){
            var column=new cn.quit5700.pathfindingbeacon.route.Column(node.position().x(),node.position().z());
            if(!resolver.columns().contains(column))columns.computeIfAbsent(column,unused->new java.util.ArrayList<>()).add(node.number());
        }
        nodeColumns=Map.copyOf(columns);
        strokes=RouteGuideRenderData.build(nodes,snapshot.edges(),guides);
        var mc=Minecraft.getInstance();
        XaeroRouteWaypoints.accept(mc,snapshot.nodes(),guides);
        if(mc.screen instanceof RouteGuideScreen screen)screen.refresh();
    }
    public static void action(BlockPos pos,int action,long value) {
        var packet=new RouteNetworking.GuideEdit(pos,action,value);
        var buffer=net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();packet.writeValues(buffer);ClientPlayNetworking.send(RouteNetworking.GUIDE_EDIT,buffer);
    }
    public static void deleteNumber(int number){action(BlockPos.ZERO,7,number);}
    public static void registerReceiver() {
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(XaeroRouteWaypoints::tick);
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player,world,hand,hit)->{
            if(!(world.isClientSide()) || hand!=InteractionHand.MAIN_HAND || player.isSpectator() || !player.isShiftKeyDown()
                    || !(world.getBlockState(hit.getBlockPos()).getBlock() instanceof PathfindingBlock))return InteractionResult.PASS;
            RouteNode node=node(hit.getBlockPos());
            if(node==null)return InteractionResult.PASS;
            Minecraft.getInstance().setScreen(new RouteGuideScreen(node));
            return InteractionResult.FAIL;
        });
        ClientPlayNetworking.registerGlobalReceiver(RouteNetworking.ROUTE_SNAPSHOT,
                (client, handler, buf, response) -> {
                    var payload = RouteNetworking.RouteSnapshotPayload.read(buf);
                    client.execute(() -> apply(payload));
                });
    }
}

