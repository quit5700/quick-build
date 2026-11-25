package cn.quit5700.pathfindingbeacon.route;

import cn.quit5700.pathfindingbeacon.PathfindingBeaconMod;
import com.mojang.serialization.Codec;
import com.mojang.serialization.Dynamic;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import cn.quit5700.persistence.SavedDataFileName;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RoutePersistentState extends SavedData {
    public static final String ID = "pathfinding_beacon_routes";
    public static final Codec<RoutePersistentState> CODEC = Codec.PASSTHROUGH.xmap(
            RoutePersistentState::fromDynamic,
            RoutePersistentState::toDynamic
    );
    public static final SavedDataType<RoutePersistentState> TYPE = new SavedDataType<>(
            SavedDataFileName.requireSafe(ID),
            RoutePersistentState::new,
            CODEC,
            null
    );

    public record CirclePlan(RoutePosition start, RoutePosition base, long next, long last, boolean armed) {
        public CirclePlan withArmed(boolean value) {
            return new CirclePlan(start,base,next,last,value);
        }
    }
    private final Map<Integer,CirclePlan> circlePlans=new HashMap<>();

    public CirclePlan circlePlan(int number) { return circlePlans.get(number); }
    public Map<Integer,CirclePlan> circlePlans() { return Map.copyOf(circlePlans); }
    public void setCirclePlan(int number,CirclePlan plan) {
        if(plan==null) circlePlans.remove(number); else circlePlans.put(number,plan);
        setDirty();
    }

    public CirclePlan prepareCirclePlan(int number) {
        var guide=data.guide(number);
        RouteNode start=data.sequence(number,guide.circleEnd());
        RouteNode base=data.sequence(number,guide.circleBase());
        if(guide.mode()!=RouteGuideSettings.CIRCLE || start==null || base==null) return null;
        var targets=RouteGuideGeometry.clockwiseSides(start.position(),base.position());
        if(targets.size()!=2)return null;

        CirclePlan plan=circlePlan(number);
        if(plan==null || !plan.start().equals(start.position()) || !plan.base().equals(base.position())) {
            long next=sequenceForTarget(number,targets.get(0));
            long last=targets.get(0).equals(targets.get(1)) ? next : sequenceForTarget(number,targets.get(1));
            plan=new CirclePlan(start.position(),base.position(),next,last,false);
            setCirclePlan(number,plan);
        } else {
            long next=refreshReservedSequence(number,targets.get(0),plan.next());
            long last=targets.get(0).equals(targets.get(1)) ? next
                    : refreshReservedSequence(number,targets.get(1),plan.last());
            if(next!=plan.next() || last!=plan.last()) {
                plan=new CirclePlan(plan.start(),plan.base(),next,last,plan.armed());
                setCirclePlan(number,plan);
            }
        }
        return plan;
    }

    private long sequenceForTarget(int number,RoutePosition position) {
        var existing=data.node(position);
        return existing!=null && existing.number()==number ? existing.sequence() : data.allocateNodeSequence(number);
    }

    private long refreshReservedSequence(int number,RoutePosition position,long reserved) {
        var placed=data.node(position);
        if(placed!=null && placed.number()==number)return placed.sequence();
        return reserved<=0 || data.sequence(number,reserved)!=null ? data.allocateNodeSequence(number) : reserved;
    }

    public long reservedSequenceAt(int number,RoutePosition position) {
        var plan=prepareCirclePlan(number);
        if(plan==null)return 0L;
        var targets=RouteGuideGeometry.clockwiseSides(plan.start(),plan.base());
        if(targets.get(0).equals(position))return plan.next();
        return targets.get(1).equals(position) ? plan.last() : 0L;
    }

    public List<RouteNode> nodesForClient() {
        List<RouteNode> result=new ArrayList<>(data.nodes());
        data.guides().forEach((number,guide)->{
            var plan=prepareCirclePlan(number);
            if(plan==null)return;
            var owner=data.sequence(number,guide.circleEnd()).placedBy();
            var positions=RouteGuideGeometry.clockwiseSides(plan.start(),plan.base());
            for(int i=0;i<positions.size();i++){
                var pos=positions.get(i);
                if(i>0&&pos.equals(positions.get(0)))continue;
                var placed=data.node(pos);
                if(placed!=null && placed.number()==number)continue;
                // Negative IDs mark map-only positions without changing the existing snapshot codec.
                result.add(new RouteNode(number,owner,pos,false,-(i==0?plan.next():plan.last())));
            }
        });
        return List.copyOf(result);
    }

    private final RouteData data;
    private final RouteService service;

    public RoutePersistentState() {
        this(new RouteData());
    }

    private RoutePersistentState(RouteData data) {
        this.data = data;
        this.service = new RouteService(data);
        if (service.removeOwnershipRestrictions()) {
            setDirty();
        }
    }

    public RouteData data() {
        return data;
    }

    public RouteService service() {
        return service;
    }

    private static RoutePersistentState fromDynamic(Dynamic<?> dynamic) {
        return fromNbt((CompoundTag) dynamic.convert(NbtOps.INSTANCE).getValue());
    }

    private Dynamic<?> toDynamic() {
        return new Dynamic<>(NbtOps.INSTANCE, writeNbt(new CompoundTag()));
    }

    public CompoundTag writeNbt(CompoundTag nbt) {
        RouteSnapshot snapshot = data.snapshot();
        ListTag owners = new ListTag();
        snapshot.owners().forEach((number, owner) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Number", number);
            entry.putIntArray("Owner", UUIDUtil.uuidToIntArray(owner));
            owners.add(entry);
        });
        nbt.put("Owners", owners);

        ListTag nodes = new ListTag();
        snapshot.nodes().forEach(node -> {
            CompoundTag entry = writePosition(node.position());
            entry.putInt("Number", node.number());
            entry.putIntArray("PlacedBy", UUIDUtil.uuidToIntArray(node.placedBy()));
            entry.putBoolean("Active", node.active());
            entry.putLong("Sequence", node.sequence());
            nodes.add(entry);
        });
        nbt.put("Nodes", nodes);

        ListTag orders = new ListTag();
        snapshot.orders().forEach((number, positions) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Number", number);
            ListTag values = new ListTag();
            positions.forEach(position -> values.add(writePosition(position)));
            entry.put("Positions", values);
            orders.add(entry);
        });
        nbt.put("Orders", orders);

        ListTag edges = new ListTag();
        snapshot.edges().forEach(edge -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("Number", edge.number());
            entry.put("First", writePosition(edge.first()));
            entry.put("Second", writePosition(edge.second()));
            entry.putLong("CreatedOrder", edge.createdOrder());
            edges.add(entry);
        });
        nbt.put("Edges", edges);
        nbt.putLong("NextEdgeOrder", snapshot.nextEdgeOrder());
        snapshot.nextNodeSequences().forEach((number, sequence) -> nbt.putLong("NextSequence"+number, sequence));
        ListTag guideList=new ListTag();
        snapshot.guides().forEach((number,guide)->{
            CompoundTag entry=new CompoundTag();
            entry.putInt("Number",number);entry.putInt("Mode",guide.mode());
            if(guide.baseline()!=null)entry.putInt("Baseline",guide.baseline());
            entry.putBoolean("Horizontal",guide.horizontal());entry.putBoolean("Vertical",guide.vertical());
            entry.putLong("CircleBase",guide.circleBase());entry.putLong("CircleEnd",guide.circleEnd());
            entry.putBoolean("Tangents",guide.tangents());guideList.add(entry);
        });
        nbt.put("Guides",guideList);
        ListTag plans=new ListTag();
        circlePlans.forEach((number,plan)->{
            CompoundTag entry=new CompoundTag();
            entry.putInt("Number",number);
            entry.putIntArray("Start",new int[]{plan.start().x(),plan.start().y(),plan.start().z()});
            entry.putIntArray("Base",new int[]{plan.base().x(),plan.base().y(),plan.base().z()});
            entry.putLong("Next",plan.next());
            entry.putLong("Last",plan.last());
            entry.putBoolean("Armed",plan.armed());
            plans.add(entry);
        });
        nbt.put("CircleMarkerPlans",plans);
        return nbt;
    }

    public static RoutePersistentState fromNbt(CompoundTag nbt) {
        Map<Integer, UUID> owners = new HashMap<>();
        ListTag ownerList = nbt.getListOrEmpty("Owners");
        for (int i = 0; i < ownerList.size(); i++) {
            CompoundTag entry = ownerList.getCompoundOrEmpty(i);
            owners.put(entry.getIntOr("Number", 0), readUuid(entry, "Owner"));
        }

        List<RouteNode> nodes = new ArrayList<>();
        ListTag nodeList = nbt.getListOrEmpty("Nodes");
        for (int i = 0; i < nodeList.size(); i++) {
            CompoundTag entry = nodeList.getCompoundOrEmpty(i);
            nodes.add(new RouteNode(
                    entry.getIntOr("Number", 0),
                    readUuid(entry, "PlacedBy"),
                    readPosition(entry),
                    entry.getBooleanOr("Active", false), entry.getLongOr("Sequence", 0L)
            ));
        }

        Map<Integer, List<RoutePosition>> orders = new HashMap<>();
        ListTag orderList = nbt.getListOrEmpty("Orders");
        for (int i = 0; i < orderList.size(); i++) {
            CompoundTag entry = orderList.getCompoundOrEmpty(i);
            ListTag values = entry.getListOrEmpty("Positions");
            List<RoutePosition> positions = new ArrayList<>();
            for (int j = 0; j < values.size(); j++) {
                positions.add(readPosition(values.getCompoundOrEmpty(j)));
            }
            orders.put(entry.getIntOr("Number", 0), positions);
        }

        List<RouteEdge> edges = new ArrayList<>();
        ListTag edgeList = nbt.getListOrEmpty("Edges");
        for (int i = 0; i < edgeList.size(); i++) {
            CompoundTag entry = edgeList.getCompoundOrEmpty(i);
            edges.add(new RouteEdge(
                    entry.getIntOr("Number", 0),
                    readPosition(entry.getCompoundOrEmpty("First")),
                    readPosition(entry.getCompoundOrEmpty("Second")),
                    entry.getLongOr("CreatedOrder", 0L)
            ));
        }

        Map<Integer, Long> nextSequences = new HashMap<>();
        for (int number=1; number<=30; number++) {
            long next = nbt.getLongOr("NextSequence"+number, 0L);
            if (next > 0) nextSequences.put(number, next);
        }
        Map<Integer,RouteGuideSettings> guides=new HashMap<>();
        ListTag guideList=nbt.getListOrEmpty("Guides");
        for(int i=0;i<guideList.size();i++){
            var entry=guideList.getCompoundOrEmpty(i);
            int number=entry.getIntOr("Number",0);
            if(number>=1 && number<=30)guides.put(number,new RouteGuideSettings(entry.getIntOr("Mode",0),entry.contains("Baseline")?entry.getIntOr("Baseline",0):null,entry.getBooleanOr("Horizontal",false),entry.getBooleanOr("Vertical",false),entry.getLongOr("CircleBase",0L),entry.getLongOr("CircleEnd",0L),entry.getBooleanOr("Tangents",false)));
        }
        RouteSnapshot snapshot = new RouteSnapshot(
                owners,
                nodes,
                orders,
                edges,
                Math.max(1L, nbt.getLongOr("NextEdgeOrder", 1L)), nextSequences, guides
        );
        var state=new RoutePersistentState(RouteData.fromSnapshot(snapshot));
        ListTag pending=nbt.getListOrEmpty("CircleMarkerPlans");
        for(int i=0;i<pending.size();i++){
            var entry=pending.getCompoundOrEmpty(i);
            int number=entry.getIntOr("Number",0);
            int[] a=entry.getIntArray("Start").orElseGet(()->new int[0]), b=entry.getIntArray("Base").orElseGet(()->new int[0]);
            if(number>=1 && number<=30 && a.length==3 && b.length==3) {
                state.circlePlans.put(number,new CirclePlan(new RoutePosition(a[0],a[1],a[2]),
                        new RoutePosition(b[0],b[1],b[2]),entry.getLongOr("Next",0),entry.getLongOr("Last",0),entry.getBooleanOr("Armed",true)));
            }
        }
        return state;
    }

    private static CompoundTag writePosition(RoutePosition position) {
        CompoundTag nbt = new CompoundTag();
        nbt.putInt("X", position.x());
        nbt.putInt("Y", position.y());
        nbt.putInt("Z", position.z());
        return nbt;
    }

    private static RoutePosition readPosition(CompoundTag nbt) {
        return new RoutePosition(nbt.getIntOr("X", 0), nbt.getIntOr("Y", 0), nbt.getIntOr("Z", 0));
    }

    private static UUID readUuid(CompoundTag nbt, String key) {
        return nbt.getIntArray(key)
                .map(UUIDUtil::uuidFromIntArray)
                .orElse(new UUID(0L, 0L));
    }
}
