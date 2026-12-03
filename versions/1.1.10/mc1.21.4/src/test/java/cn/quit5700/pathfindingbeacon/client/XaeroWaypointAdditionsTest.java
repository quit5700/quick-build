package cn.quit5700.pathfindingbeacon.client;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XaeroWaypointAdditionsTest {
    @TempDir Path directory;

    @Test
    void addsEachCoordinateOnlyOnceInTheSameSet() {
        var first=stamp("20\u53f7\u7ebf","20-1",30);
        var next=stamp("20\u53f7\u7ebf","20-2",30);
        var otherLine=stamp("21\u53f7\u7ebf","21-1",30);
        var ledger=new XaeroWaypointOwnership.Additions(Set.of(),Set.of(),List.of());

        assertTrue(ledger.record(id(1),first,Set.of()));
        assertFalse(ledger.record(id(2),next,Set.of()));
        assertTrue(ledger.record(new XaeroWaypointOwnership.NodeId(21,1),otherLine,Set.of()));
        assertEquals(Set.of(first,otherLine),ledger.added());
    }

    @Test
    void emptySnapshotAndRestartKeepTheCreationLedger() throws Exception {
        var point=stamp("20\u53f7\u7ebf","20-1",30);
        var journal=XaeroWaypointOwnership.additionsFile(directory.resolve("waypoints.json"));
        var ledger=new XaeroWaypointOwnership.Additions(Set.of(),Set.of(),List.of());
        assertTrue(ledger.record(id(1),point,Set.of()));
        XaeroWaypointOwnership.write(journal,ledger.added());

        var next=new XaeroWaypointOwnership.Additions(XaeroWaypointOwnership.read(journal),Set.of(),List.of());
        assertEquals(Set.of(point),next.added());
        assertFalse(next.record(id(1),point,Set.of()));
        assertTrue(next.record(id(1),stamp("20\u53f7\u7ebf","20-1",31),Set.of()));
    }

    @Test
    void preservesOldArchivingAndAcceptsARealNewPlacement() {
        var archived=stamp("20\u53f7\u7ebf","20-1",30);
        var oldArchive=List.of(new XaeroWaypointOwnership.Tracked(id(1),archived));
        var ledger=new XaeroWaypointOwnership.Additions(Set.of(),Set.of(),oldArchive);

        assertFalse(ledger.record(id(1),archived,Set.of()));
        assertTrue(ledger.record(id(2),stamp("20\u53f7\u7ebf","20-2",30),Set.of()));
        assertEquals(archived,oldArchive.get(0).waypoint());
    }

    @Test
    void protectsLegacyAndManuallyCreatedWaypointsFromDuplicates() {
        var legacy=stamp("20\u53f7\u7ebf","20-1",30);
        var candidate=stamp("20\u53f7\u7ebf","20-2",31);
        var ledger=new XaeroWaypointOwnership.Additions(Set.of(),Set.of(legacy),List.of());
        assertFalse(ledger.record(id(1),legacy,Set.of()));
        assertFalse(ledger.record(id(2),candidate,Set.of(candidate.location())));
        assertEquals(Set.of(candidate),ledger.added());
        assertFalse(ledger.record(id(2),candidate,Set.of()));
    }

    private static XaeroWaypointOwnership.NodeId id(long sequence) {
        return new XaeroWaypointOwnership.NodeId(20,sequence);
    }

    private static XaeroWaypointOwnership.Stamp stamp(String set,String name,int x) {
        return new XaeroWaypointOwnership.Stamp(set,name,x,111,0,"20");
    }
}
