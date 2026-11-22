package cn.quit5700.light.logic;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ConnectorInteractionPolicyTest {
    @Test void ordinaryRightClickTakesPrecedenceAndLeftClickIsBlocked() throws Exception {
        Path root = Path.of("src/main/java/cn/quit5700");
        String item = Files.readString(root.resolve("light/item/RedstoneEnergyConnectorItem.java"));
        String callbacks = Files.readString(root.resolve("buildingwand/item/DeletionWandInteractions.java"));
        assertFalse(item.contains("isShiftKeyDown"));
        assertTrue(callbacks.contains("return connector.useOn(new UseOnContext(player, hand, hit))"));
        assertTrue(callbacks.contains("hand == InteractionHand.MAIN_HAND"));
        assertTrue(callbacks.contains("pos,face)->attack(player)"));
        assertTrue(callbacks.contains("entity,hit)->attack(player)"));
    }
}
