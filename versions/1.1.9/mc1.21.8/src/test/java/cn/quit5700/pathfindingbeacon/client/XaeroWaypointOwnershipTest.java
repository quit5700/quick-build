package cn.quit5700.pathfindingbeacon.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

final class XaeroWaypointOwnershipTest {
    @TempDir Path directory;

    @Test
    void ownershipSurvivesRestartWithoutClaimingAnAmbiguousOrDifferentWaypoint() throws Exception {
        var owned=new XaeroWaypointOwnership.Stamp("17-routes","17-3-circle",500000,-60,500000,"17");
        var manual=new XaeroWaypointOwnership.Stamp("17-routes","17-3-circle",500016,-60,500000,"17");
        var save=XaeroWaypointOwnership.file(directory,directory.resolve("world-one/overworld.txt"));
        var other=XaeroWaypointOwnership.file(directory,directory.resolve("world-one/nether.txt"));
        assertNotEquals(other,save);
        XaeroWaypointOwnership.write(save,Set.of(owned));
        var reloaded=XaeroWaypointOwnership.read(save);
        assertEquals(Set.of(owned),reloaded);
        assertTrue(XaeroWaypointOwnership.isOwned(reloaded,owned,1));
        assertFalse(XaeroWaypointOwnership.isOwned(reloaded,owned,2));
        assertFalse(XaeroWaypointOwnership.isOwned(reloaded,manual,1));
        assertTrue(XaeroWaypointOwnership.read(other).isEmpty());
    }
}
