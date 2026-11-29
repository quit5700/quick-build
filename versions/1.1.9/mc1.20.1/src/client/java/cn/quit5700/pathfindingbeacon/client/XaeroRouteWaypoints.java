package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry;
import cn.quit5700.pathfindingbeacon.route.RouteGuideSettings;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.nio.file.Path;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

/** Reconcile saved Xaero waypoints with the current route snapshot. */
final class XaeroRouteWaypoints {
    private record Entry(RouteNode node, boolean circle) {}

    private static Api api;
    private static boolean failed;
    private static ClientLevel level;
    private static Object waypointWorld;
    private static Map<Integer,List<Entry>> desired = Map.of();
    private static Map<Integer,List<Entry>> applied = Map.of();
    private static java.util.Set<XaeroWaypointOwnership.NodeId> physical=java.util.Set.of();
    private static java.util.Set<XaeroWaypointOwnership.NodeId> appliedPhysical=java.util.Set.of();
    private static XaeroRemovedWaypoints recovery;

    static void accept(Minecraft client, List<RouteNode> nodes, Map<Integer,RouteGuideSettings> guides) {
        level=client.level;
        var placed=new java.util.HashSet<XaeroWaypointOwnership.NodeId>();
        for(var node:nodes)if(node.active() && node.sequence()>0)placed.add(id(node));
        physical=java.util.Set.copyOf(placed);
        Map<Integer,List<RouteNode>> groups = new TreeMap<>();
        for (RouteNode node : nodes) {
            if(node.active() || node.sequence()<0) {
                RouteNode waypoint = node.sequence()<0
                        ? new RouteNode(node.number(),node.placedBy(),node.position(),true,-node.sequence()) : node;
                groups.computeIfAbsent(node.number(), ignored -> new ArrayList<>()).add(waypoint);
            }
        }
        Map<Integer,List<Entry>> pending = new TreeMap<>();
        groups.forEach((number,group) -> {
            group.sort(Comparator.comparingLong(RouteNode::sequence));
            List<RouteNode> circle = orderedCircle(group,guides.get(number));
            List<Entry> entries = new ArrayList<>();
            circle.forEach(node -> entries.add(new Entry(node,circle.size()==4)));
            group.stream().filter(node->!circle.contains(node)).forEach(node -> entries.add(new Entry(node,false)));
            pending.put(number,List.copyOf(entries));
        });
        desired=pending;
    }

    private static List<RouteNode> orderedCircle(List<RouteNode> nodes, RouteGuideSettings guide) {
        if (guide == null || guide.mode() != RouteGuideSettings.CIRCLE) return List.of();
        var start = nodes.stream().filter(node -> node.sequence()==guide.circleEnd()).findFirst().orElse(null);
        var base = nodes.stream().filter(node -> node.sequence()==guide.circleBase()).findFirst().orElse(null);
        if (start==null || base==null) return List.of();
        var sides=RouteGuideGeometry.clockwiseSides(start.position(),base.position());
        if(sides.size()!=2) return List.of(start,base);
        var first=nodes.stream().filter(node->node.position().equals(sides.get(0))).findFirst().orElse(null);
        var last=nodes.stream().filter(node->node.position().equals(sides.get(1))).findFirst().orElse(null);
        if(first==null || last==null || first.equals(last) || first.equals(start)||first.equals(base)
                || last.equals(start)||last.equals(base)) return List.of(start,base);
        return List.of(start,first,base,last);
    }

    static void tick(Minecraft client) {
        if (failed || !FabricLoader.getInstance().isModLoaded("xaerominimap")) return;
        try {
            if (client.level==null || client.level!=level) {
                resetView();
                return;
            }
            if(api==null) api=new Api();
            Object session=api.session.invoke(null);
            if(session==null)return;
            Object processor=api.processor.invoke(session);
            if(processor==null)return;
            Object minimap=api.minimap.invoke(processor);
            if(minimap==null)return;
            Object world=api.autoWorld.invoke(api.manager.invoke(minimap));
            if(world==null || !client.level.dimension().equals(api.dimension.invoke(world)))return;
            if(world==waypointWorld && desired.equals(applied) && physical.equals(appliedPhysical))return;
            Object io=api.worldIO.invoke(minimap);
            Path worldFile=(Path)api.worldFile.invoke(io,world);
            if(worldFile==null)return;
            Path ownership=XaeroWaypointOwnership.file(FabricLoader.getInstance().getConfigDir(),worldFile);
            reconcile(world,io,ownership);
            waypointWorld=world;
            Object waypoints=api.waypointSession.invoke(minimap);
            if(waypoints!=null)api.setChanged.invoke(waypoints,System.currentTimeMillis());
            applied=desired;
            appliedPhysical=physical;
        } catch(ReflectiveOperationException | IOException | LinkageError | RuntimeException error) {
            resetView();
            failed=true;
            LoggerFactory.getLogger("quick_build").warn("Xaero waypoint integration is unavailable",error);
        }
    }

    private static String waypointName(RouteNode node, boolean circle) {
        String name=node.number()+"-"+node.sequence();
        return circle ? Component.translatable("qb.route.xaero_circle_name",name).getString() : name;
    }

    private static XaeroWaypointOwnership.NodeId id(RouteNode node) {
        return new XaeroWaypointOwnership.NodeId(node.number(),node.sequence());
    }

    private static void resetView() {
        waypointWorld=null;
        applied=Map.of();
        appliedPhysical=java.util.Set.of();
        if(recovery!=null)recovery.hide();
    }

    private record SetUpdate(Object set,List<Object> remove,List<Object> add) {}

    private static void reconcile(Object world,Object io,Path ownership)
            throws ReflectiveOperationException,IOException {
        var previous=XaeroWaypointOwnership.read(ownership);
        Path historyPath=XaeroWaypointOwnership.historyFile(ownership);
        var beforeHistory=XaeroWaypointOwnership.readHistory(historyPath);
        var archived=XaeroWaypointOwnership.archived(beforeHistory,physical);
        var tracked=new ArrayList<XaeroWaypointOwnership.Tracked>();
        Map<String,List<Entry>> bySet=new TreeMap<>();
        previous.forEach(stamp->bySet.put(stamp.set(),List.of()));
        desired.forEach((number,entries)->bySet.put(
                Component.translatable("qb.route.xaero_line",number).getString(),entries));

        var next=new LinkedHashSet<XaeroWaypointOwnership.Stamp>();
        var updates=new ArrayList<SetUpdate>();
        for(var line:bySet.entrySet()){
            String setName=line.getKey();
            Object set=api.findSet.invoke(world,setName);
            if(set==null && !line.getValue().isEmpty()){
                api.addSet.invoke(world,setName);
                set=api.findSet.invoke(world,setName);
            }
            if(set==null)continue;
            Map<XaeroWaypointOwnership.Stamp,List<Object>> matches=new HashMap<>();
            List<Object> before=new ArrayList<>();
            for(Object item:(Iterable<?>)api.items.invoke(set)){
                before.add(item);
                matches.computeIfAbsent(stamp(setName,item),ignored->new ArrayList<>()).add(item);
            }
            Map<XaeroWaypointOwnership.Stamp,Object> managed=new HashMap<>();
            matches.forEach((key,items)->{
                if(XaeroWaypointOwnership.isOwned(previous,key,items.size()))managed.put(key,items.get(0));
            });
            var reservedNames=new java.util.HashSet<String>();
            matches.forEach((key,items)->{
                if(!managed.containsKey(key))reservedNames.add(key.name());
            });
            boolean suffix=line.getValue().stream().filter(Entry::circle)
                    .noneMatch(entry->archived.containsKey(id(entry.node()))
                            || reservedNames.contains(waypointName(entry.node(),true)));
            List<Object> additions=new ArrayList<>();
            for(Entry entry:line.getValue()){
                var node=entry.node();
                var id=id(node);
                if(archived.containsKey(id))continue;
                var position=node.position();
                String name=waypointName(node,entry.circle()&&suffix);
                if(!reservedNames.add(name))continue;
                String symbol=Integer.toString(node.number());
                var key=new XaeroWaypointOwnership.Stamp(setName,name,position.x(),position.y(),position.z(),symbol);
                Object item=managed.get(key);
                if(item==null){
                    item=api.waypoint.newInstance(position.x(),position.y(),position.z(),name,symbol,15);
                    api.temporary.invoke(item,false);
                }
                additions.add(item);
                next.add(key);
                if(physical.contains(id))tracked.add(new XaeroWaypointOwnership.Tracked(id,key));
            }
            List<Object> removing=before.stream().filter(item->managed.containsValue(item)).toList();
            List<Object> after=new ArrayList<>(before);
            after.removeAll(removing);
            after.addAll(additions);
            if(!before.equals(after))updates.add(new SetUpdate(set,removing,additions));
        }
        var history=new XaeroWaypointOwnership.History(List.copyOf(tracked), archived.entrySet().stream()
                .map(entry->new XaeroWaypointOwnership.Tracked(entry.getKey(),entry.getValue())).toList());
        boolean historyChanged=!history.equals(beforeHistory);
        if(recovery==null)recovery=new XaeroRemovedWaypoints();
        var fallback=recovery.update(world,io,ownership,beforeHistory.archived(),history.archived());
        if(updates.isEmpty() && !fallback){
            if(!previous.equals(next))XaeroWaypointOwnership.write(ownership,next);
            if(historyChanged)XaeroWaypointOwnership.writeHistory(historyPath,history);
            return;
        }

        // Record both generations until Xaero finishes saving, so a restart can reconcile either one.
        var journal=new LinkedHashSet<>(previous);
        journal.addAll(next);
        XaeroWaypointOwnership.write(ownership,journal);
        for(var update:updates){
            api.remove.invoke(update.set(),update.remove());
            api.add.invoke(update.set(),update.add());
        }
        api.saveWorld.invoke(io,world);
        XaeroWaypointOwnership.write(ownership,next);
        if(historyChanged)XaeroWaypointOwnership.writeHistory(historyPath,history);
    }

    private static XaeroWaypointOwnership.Stamp stamp(String set,Object item)
            throws ReflectiveOperationException {
        return new XaeroWaypointOwnership.Stamp(set,(String)api.name.invoke(item),
                (int)api.x.invoke(item),(int)api.y.invoke(item),(int)api.z.invoke(item),
                (String)api.symbol.invoke(item));
    }

    private static final class Api {
        final Method session,processor,minimap,manager,autoWorld,dimension,findSet,addSet,items,name,x,y,z,symbol,temporary,add,remove,waypointSession,setChanged,worldIO,worldFile,saveWorld;
        final Constructor<?> waypoint;

        Api() throws ReflectiveOperationException {
            var sessionType=Class.forName("xaero.common.XaeroMinimapSession");
            var managerType=Class.forName("xaero.hud.minimap.world.MinimapWorldManager");
            var worldType=Class.forName("xaero.hud.minimap.world.MinimapWorld");
            var setType=Class.forName("xaero.hud.minimap.waypoint.set.WaypointSet");
            var waypointType=Class.forName("xaero.common.minimap.waypoints.Waypoint");
            session=sessionType.getMethod("getCurrentSession");
            processor=sessionType.getMethod("getMinimapProcessor");
            minimap=processor.getReturnType().getMethod("getSession");
            manager=minimap.getReturnType().getMethod("getWorldManager");
            autoWorld=managerType.getMethod("getAutoWorld");
            dimension=worldType.getMethod("getDimId");
            findSet=worldType.getMethod("getWaypointSet",String.class);
            addSet=worldType.getMethod("addWaypointSet",String.class);
            items=setType.getMethod("getWaypoints");
            name=waypointType.getMethod("getName");
            x=waypointType.getMethod("getX");
            y=waypointType.getMethod("getY");
            z=waypointType.getMethod("getZ");
            symbol=waypointType.getMethod("getSymbol");
            temporary=waypointType.getMethod("setTemporary",boolean.class);
            add=setType.getMethod("addAll",java.util.Collection.class);
            waypointSession=minimap.getReturnType().getMethod("getWaypointSession");
            setChanged=waypointSession.getReturnType().getMethod("setSetChangedTime",long.class);
            remove=setType.getMethod("removeAll",java.util.Collection.class);
            worldIO=minimap.getReturnType().getMethod("getWorldManagerIO");
            worldFile=worldIO.getReturnType().getMethod("getWorldFile",worldType);
            saveWorld=worldIO.getReturnType().getMethod("saveWorld",worldType);
            waypoint=waypointType.getConstructor(int.class,int.class,int.class,String.class,String.class,int.class);
        }
    }
}
