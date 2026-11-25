package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry;
import cn.quit5700.pathfindingbeacon.route.RouteGuideSettings;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

/** Keep temporary waypoints in Xaero's actual world-specific sets, backed by the route save. */
final class XaeroRouteWaypoints {
    private record Entry(RouteNode node, boolean circle) {}
    private static final Map<Object,List<Object>> owned = new HashMap<>();
    private static Api api;
    private static boolean failed;
    private static ClientLevel level;
    private static Object waypointWorld;
    private static Map<Integer,List<Entry>> desired = Map.of();
    private static Map<Integer,List<Entry>> applied = Map.of();

    static void accept(Minecraft client, List<RouteNode> nodes, Map<Integer,RouteGuideSettings> guides) {
        level=client.level;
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
                clear();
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
            if(world==waypointWorld && desired.equals(applied))return;
            clear();
            waypointWorld=world;
            for(var line:desired.entrySet()){
                String setName=Component.translatable("qb.route.xaero_line",line.getKey()).getString();
                Object set=api.findSet.invoke(world,setName);
                if(set==null){
                    api.addSet.invoke(world,setName);
                    set=api.findSet.invoke(world,setName);
                }
                if(set==null)continue;
                var existing=new java.util.HashSet<String>();
                for(Object item:(Iterable<?>)api.items.invoke(set))existing.add((String)api.name.invoke(item));
                boolean suffix=line.getValue().stream().filter(Entry::circle)
                        .noneMatch(entry->existing.contains(waypointName(entry.node(),true)));
                List<Object> added=new ArrayList<>();
                owned.put(set,added);
                for(Entry entry:line.getValue()){
                    var node=entry.node();
                    var position=node.position();
                    String name=waypointName(node,entry.circle()&&suffix);
                    if(existing.contains(name))continue;
                    Object item=api.waypoint.newInstance(position.x(),position.y(),position.z(),name,
                            Integer.toString(node.number()),15);
                    api.temporary.invoke(item,true);
                    added.add(item);
                }
                api.add.invoke(set,added);
            }
            Object waypoints=api.waypointSession.invoke(minimap);
            if(waypoints!=null)api.setChanged.invoke(waypoints,System.currentTimeMillis());
            applied=desired;
        } catch(ReflectiveOperationException | LinkageError | RuntimeException error) {
            try {
                clear();
            } catch(ReflectiveOperationException | LinkageError | RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            failed=true;
            LoggerFactory.getLogger("quick_build").warn("Xaero waypoint integration is unavailable",error);
        }
    }

    private static String waypointName(RouteNode node, boolean circle) {
        String name=node.number()+"-"+node.sequence();
        return circle ? Component.translatable("qb.route.xaero_circle_name",name).getString() : name;
    }

    private static void clear() throws ReflectiveOperationException {
        if(api!=null) for(var entry:owned.entrySet()){
            for(Object item:entry.getValue())api.remove.invoke(entry.getKey(),item);
        }
        owned.clear();
        waypointWorld=null;
        applied=Map.of();
    }

    private static final class Api {
        final Method session,processor,minimap,manager,autoWorld,dimension,findSet,addSet,items,name,temporary,add,remove,waypointSession,setChanged;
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
            temporary=waypointType.getMethod("setTemporary",boolean.class);
            add=setType.getMethod("addAll",java.util.Collection.class);
            waypointSession=minimap.getReturnType().getMethod("getWaypointSession");
            setChanged=waypointSession.getReturnType().getMethod("setSetChangedTime",long.class);
            remove=setType.getMethod("remove",waypointType);
            waypoint=waypointType.getConstructor(int.class,int.class,int.class,String.class,String.class,int.class);
        }
    }
}
