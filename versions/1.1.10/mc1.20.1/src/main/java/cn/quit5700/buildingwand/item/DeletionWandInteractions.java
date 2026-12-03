package cn.quit5700.buildingwand.item;
import cn.quit5700.buildingwand.registry.ModItems;
import cn.quit5700.light.item.RedstoneEnergyConnectorItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.InteractionHand;
import net.fabricmc.fabric.api.event.player.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/** Common-side callbacks block vanilla left/right actions in the deletion wand. */
public final class DeletionWandInteractions {
    private static InteractionResult result(Player player){return (player.getMainHandItem().is(ModItems.AUX_WAND)||player.getMainHandItem().is(ModItems.DELETE_WAND)||player.getMainHandItem().is(ModItems.BUILDING_WAND))?InteractionResult.FAIL:InteractionResult.PASS;}
    private static InteractionResult attack(Player player) {
        if (player.getMainHandItem().getItem() instanceof RedstoneEnergyConnectorItem) return InteractionResult.FAIL;
        return result(player);
    }

    public static void register(){
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount()%10!=0) return;
            for (var player : server.getPlayerList().getPlayers()) {
                var held=player.getMainHandItem();
                net.minecraft.world.level.Level level=player.level();
                if (held.getItem() instanceof RedstoneEnergyConnectorItem
                        && level instanceof net.minecraft.server.level.ServerLevel world) {
                    RedstoneEnergyConnectorItem.updateLinks(world,held);
                }
            }
        });
        AttackBlockCallback.EVENT.register((player,world,hand,pos,face)->attack(player));
        AttackEntityCallback.EVENT.register((player,world,hand,entity,hit)->attack(player));
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (hand == InteractionHand.MAIN_HAND && !player.isSpectator()
                    && player.getItemInHand(hand).getItem() instanceof RedstoneEnergyConnectorItem connector
                    && RedstoneEnergyConnectorItem.canConnect(world.getBlockState(hit.getBlockPos()).getBlock())) {
                return connector.useOn(new UseOnContext(player, hand, hit));
            }
            return result(player);
        });
        UseEntityCallback.EVENT.register((player,world,hand,entity,hit)->result(player));
        UseItemCallback.EVENT.register((player,world,hand)->new net.minecraft.world.InteractionResultHolder<>(result(player),player.getItemInHand(hand)));
    }
}
