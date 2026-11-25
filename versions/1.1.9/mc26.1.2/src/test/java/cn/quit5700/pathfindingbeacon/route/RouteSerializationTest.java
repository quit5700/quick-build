package cn.quit5700.pathfindingbeacon.route;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RouteSerializationTest {
    @Test
    void roundTripsOwnersNodesOrderAndEdges() {
        UUID alice = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID bob = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        RouteData original = new RouteData();
        RouteService service = new RouteService(original);
        service.place(7, alice, new RoutePosition(1, 64, 2));
        service.place(7, alice, new RoutePosition(6, 70, 8));
        service.place(7, bob, new RoutePosition(9, 80, 10));

        RouteData restored = RouteData.fromSnapshot(original.snapshot());

        assertEquals(original.owner(7), restored.owner(7));
        assertEquals(original.nodes(), restored.nodes());
        assertEquals(original.order(7), restored.order(7));
        assertEquals(original.edges(7), restored.edges(7));
    }
    @Test
    void delayedPlanKeepsTheClockwiseNumbersAcrossSavingAndPlacement() {
        var state=new RoutePersistentState();
        UUID player=UUID.randomUUID();
        var first=new RoutePosition(0,-60,0);
        var base=new RoutePosition(1000000,-60,0);
        state.service().place(1,player,first);
        state.service().place(1,player,base);
        state.setCirclePlan(1,new RoutePersistentState.CirclePlan(first,base,
                state.data().allocateNodeSequence(1),state.data().allocateNodeSequence(1),true));
        var restored=RoutePersistentState.fromNbt(state.writeNbt(new net.minecraft.nbt.CompoundTag()));
        var plan=restored.circlePlan(1);
        var sides=RouteGuideGeometry.clockwiseSides(first,base);
        restored.service().place(1,player,sides.get(1),plan.last());
        restored.service().place(1,player,sides.get(0),plan.next());
        assertEquals(sides.get(0),restored.data().sequence(1,3).position());
        assertEquals(sides.get(1),restored.data().sequence(1,4).position());
        assertEquals(5L,restored.data().allocateNodeSequence(1));
    }

    @Test
    void planningExposesRemoteMapPositionsBeforeAnyBlocksArePlaced() {
        var state=new RoutePersistentState();
        var player=UUID.randomUUID();
        var start=new RoutePosition(0,-60,0);
        var base=new RoutePosition(1000000,-60,0);
        state.service().place(1,player,start);
        state.service().place(1,player,base);
        state.data().setGuide(1,RouteGuideSettings.DEFAULT.withMode(RouteGuideSettings.CIRCLE,2).withEnd(1));
        var sides=RouteGuideGeometry.clockwiseSides(start,base);

        var projected=state.nodesForClient().stream().filter(node->node.sequence()<0).toList();
        assertEquals(2,state.data().nodes().size());
        assertEquals(java.util.List.of(-3L,-4L),projected.stream().map(RouteNode::sequence).toList());
        assertEquals(sides,projected.stream().map(RouteNode::position).toList());
        assertEquals(false,state.circlePlan(1).armed());
        assertEquals(3L,state.reservedSequenceAt(1,sides.get(0)));

        var restored=RoutePersistentState.fromNbt(state.writeNbt(new net.minecraft.nbt.CompoundTag()));
        assertEquals(state.circlePlan(1),restored.circlePlan(1));
        restored.service().place(1,player,sides.get(0),restored.reservedSequenceAt(1,sides.get(0)));
        assertEquals(4,restored.nodesForClient().size());
        assertEquals(1L,restored.nodesForClient().stream().filter(node->node.sequence()<0).count());
        restored.data().setGuide(1,RouteGuideSettings.DEFAULT);
        assertEquals(3,restored.nodesForClient().size());
    }
}
