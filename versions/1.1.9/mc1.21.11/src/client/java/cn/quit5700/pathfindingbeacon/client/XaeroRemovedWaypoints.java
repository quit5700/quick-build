package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.pathfindingbeacon.PathfindingBeaconMod;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

/** Publishes archived records through Xaero's native restore menu where it is supported. */
final class XaeroRemovedWaypoints {
    private final Method findSet,addSet,items,addAll,removeAll,name,x,y,z,symbol,disable;
    private final Constructor<?> waypoint;
    private final Native nativeApi;
    private Object currentGroup;

    XaeroRemovedWaypoints() throws ReflectiveOperationException {
        var world=Class.forName("xaero.hud.minimap.world.MinimapWorld");
        var set=Class.forName("xaero.hud.minimap.waypoint.set.WaypointSet");
        var item=Class.forName("xaero.common.minimap.waypoints.Waypoint");
        findSet=world.getMethod("getWaypointSet",String.class);
        addSet=world.getMethod("addWaypointSet",String.class);
        items=set.getMethod("getWaypoints");
        addAll=set.getMethod("addAll",Collection.class);
        removeAll=set.getMethod("removeAll",Collection.class);
        name=item.getMethod("getName");
        x=item.getMethod("getX");
        y=item.getMethod("getY");
        z=item.getMethod("getZ");
        symbol=item.getMethod("getSymbol");
        disable=item.getMethod("setDisabled",boolean.class);
        waypoint=item.getConstructor(int.class,int.class,int.class,String.class,String.class,int.class);
        Native supported;
        try {
            supported=new Native(world,item);
        }catch (NoSuchMethodException | ClassNotFoundException incompatible) {
            supported=null;
        }
        nativeApi=supported;
    }

    boolean update(Object world,Object io,Path ownership,List<XaeroWaypointOwnership.Tracked> previous,
            List<XaeroWaypointOwnership.Tracked> current) throws ReflectiveOperationException {
        if(nativeApi==null)return updateDisabledSet(world,previous,current);
        Object container=nativeApi.container.invoke(world);
        Object manager=nativeApi.manager.invoke(container);
        var origin=PathfindingBeaconMod.id("removed_route_waypoints/"+ownership.getFileName().toString().replace(".json",""));
        Object group=nativeApi.group.invoke(manager,origin);
        if(group!=currentGroup){
            if(currentGroup!=null)nativeApi.clear.invoke(currentGroup);
            currentGroup=group;
        }
        @SuppressWarnings("unchecked")
        Map<String,Object> existing=(Map<String,Object>)nativeApi.existing.invoke(group);
        @SuppressWarnings("unchecked")
        Map<String,Object> overrides=(Map<String,Object>)nativeApi.overrides.invoke(group);
        var wanted=new HashSet<String>();
        boolean persist=false;
        for(var record:current){
            String key=key(record.id());
            wanted.add(key);
            if(existing.containsKey(key))continue;
            boolean first=!overrides.containsKey(key);
            Object marker=create(record.waypoint());
            nativeApi.add.invoke(group,key,marker);
            if(first){
                nativeApi.deleted.invoke(marker,true);
                persist=true;
            }
        }
        for(String key:new ArrayList<>(existing.keySet())){
            if(!wanted.contains(key))nativeApi.remove.invoke(group,key);
        }
        if(persist){
            Object config=nativeApi.rootConfig.invoke(io);
            nativeApi.save.invoke(config,nativeApi.root.invoke(container));
        }
        return false;
    }

    private boolean updateDisabledSet(Object world,List<XaeroWaypointOwnership.Tracked> previous,
            List<XaeroWaypointOwnership.Tracked> current) throws ReflectiveOperationException {
        String setName=Component.translatable("qb.route.xaero_removed_set").getString();
        Object set=findSet.invoke(world,setName);
        if(set==null){
            if(current.isEmpty())return false;
            addSet.invoke(world,setName);
            set=findSet.invoke(world,setName);
            if(set==null)return false;
        }
        Map<XaeroWaypointOwnership.Stamp,List<Object>> present=new HashMap<>();
        for(Object item:(Iterable<?>)items.invoke(set)){
            var stamp=new XaeroWaypointOwnership.Stamp(setName,(String)name.invoke(item),
                    (int)x.invoke(item),(int)y.invoke(item),(int)z.invoke(item),(String)symbol.invoke(item));
            present.computeIfAbsent(stamp,ignored->new ArrayList<>()).add(item);
        }
        var desired=new HashSet<XaeroWaypointOwnership.Stamp>();
        var added=new ArrayList<Object>();
        for(var record:current){
            var stamp=inSet(setName,record.waypoint());
            if(!desired.add(stamp) || present.containsKey(stamp))continue;
            var marker=create(stamp);
            disable.invoke(marker,true);
            added.add(marker);
        }
        var removed=new ArrayList<Object>();
        for(var record:previous){
            var stamp=inSet(setName,record.waypoint());
            var matches=present.getOrDefault(stamp,List.of());
            if(!desired.contains(stamp) && matches.size()==1)removed.add(matches.get(0));
        }
        if(!removed.isEmpty())removeAll.invoke(set,removed);
        if(!added.isEmpty())addAll.invoke(set,added);
        return !removed.isEmpty() || !added.isEmpty();
    }

    private Object create(XaeroWaypointOwnership.Stamp stamp) throws ReflectiveOperationException {
        return waypoint.newInstance(stamp.x(),stamp.y(),stamp.z(),stamp.name(),stamp.symbol(),15);
    }

    private static XaeroWaypointOwnership.Stamp inSet(String set,XaeroWaypointOwnership.Stamp stamp) {
        return new XaeroWaypointOwnership.Stamp(set,stamp.name(),stamp.x(),stamp.y(),stamp.z(),stamp.symbol());
    }

    private static String key(XaeroWaypointOwnership.NodeId id) {
        return id.number()+"-"+id.sequence();
    }

    void hide() {
        if(currentGroup==null)return;
        try{
            nativeApi.clear.invoke(currentGroup);
        }catch(ReflectiveOperationException error){
            LoggerFactory.getLogger("quick_build").warn("Could not detach removed route waypoints",error);
        }finally{
            currentGroup=null;
        }
    }

    private static final class Native {
        final Method container,manager,group,existing,overrides,add,remove,clear,deleted,root,rootConfig,save;

        Native(Class<?> world,Class<?> item) throws ReflectiveOperationException {
            container=world.getMethod("getContainer");
            var containerType=container.getReturnType();
            manager=containerType.getMethod("getThirdPartyWaypointManager");
            var originType=PathfindingBeaconMod.id("removed_route_waypoints").getClass();
            group=manager.getReturnType().getMethod("get",originType);
            var groupType=group.getReturnType();
            existing=groupType.getMethod("getWaypoints");
            overrides=groupType.getMethod("getRenderInfoOverrides");
            add=groupType.getMethod("add",String.class,item);
            remove=groupType.getMethod("remove",String.class);
            clear=groupType.getMethod("clear");
            deleted=item.getMethod("setThirdPartyDeleted",boolean.class);
            root=containerType.getMethod("getRoot");
            var io=Class.forName("xaero.hud.minimap.world.io.MinimapWorldManagerIO");
            rootConfig=io.getMethod("getRootConfigIO");
            save=rootConfig.getReturnType().getMethod("save",root.getReturnType());
        }
    }
}
