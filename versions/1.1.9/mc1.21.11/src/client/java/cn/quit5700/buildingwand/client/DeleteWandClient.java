package cn.quit5700.buildingwand.client;
import cn.quit5700.buildingwand.network.DeleteNetworking;
import cn.quit5700.buildingwand.logic.DeleteBox;
import cn.quit5700.buildingwand.logic.DeleteSelection;
import cn.quit5700.buildingwand.logic.DeleteSelectionMemory;
import cn.quit5700.buildingwand.registry.ModItems;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import java.util.List;
import java.util.ArrayList;

public final class DeleteWandClient {
    private static final SelectionWheelClient WHEEL=new SelectionWheelClient();
    private static final DeleteSelectionMemory MEMORY=new DeleteSelectionMemory();
    private static DeleteBox box;private static long tick;
    public static DeleteBox box(){return box;}
    public static void register(){
        ClientPlayNetworking.registerGlobalReceiver(DeleteNetworking.State.ID,(p,c)->c.client().execute(()->{
            var world=c.client().level;if(world==null||!world.dimension().identifier().toString().equals(p.dimension()))return;
            int previousStage=MEMORY.stage;
            MEMORY.apply(p.stage(),point(p.first()),point(p.second()),p.revision(),p.sequence(),p.checking(),p.insufficient());
            if(previousStage!=MEMORY.stage)WHEEL.clear();
            if(previousStage!=2&&MEMORY.stage==2&&c.client().player!=null)c.client().player.displayClientMessage(net.minecraft.network.chat.Component.translatable("aux.q5.delete_next"),false);
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->{MEMORY.disconnect();box=null;});
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            tick++;
            if(client.player==null||client.level==null){MEMORY.disconnect();box=null;return;}
            MEMORY.dimension(client.level.dimension().identifier().toString());
            boolean dim=MEMORY.flashing(tick);
            for(int slot=0;slot<client.player.getInventory().getContainerSize();slot++)flash(client.player.getInventory().getItem(slot),dim);
            flash(client.player.getOffhandItem(),dim);
        });
    }
    private static void flash(ItemStack stack,boolean dim){
        if(!stack.is(ModItems.DELETE_WAND))return;
        CustomModelData original=stack.getOrDefault(DataComponents.CUSTOM_MODEL_DATA,CustomModelData.EMPTY);
        boolean previous=original.flags().size()>7&&original.flags().get(7);
        if(previous==dim)return;
        List<Boolean> flags=new ArrayList<>(original.flags());while(flags.size()<=7)flags.add(false);flags.set(7,dim);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(original.floats(),List.copyOf(flags),original.strings(),original.colors()));
    }
    public static void inactive(Minecraft client){MEMORY.pause();box=null;if(client.level==null)MEMORY.disconnect();}
    public static boolean scroll(Minecraft client,double amount){
        return WHEEL.scroll(client,amount,MEMORY.stage==2?pos(MEMORY.first):null,MEMORY.stage==2?pos(MEMORY.second):null);
    }
    public static void tick(Minecraft client,BlockPos target,boolean left,boolean right){
        if(MEMORY.activate(client.level.dimension().identifier().toString()))send(DeleteNetworking.QUERY,BlockPos.ZERO);
        if(!client.mouseHandler.isMouseGrabbed()){box=null;WandPreviewState.clear();return;}
        target=WHEEL.target(target);
        if(right){send(DeleteNetworking.CANCEL,BlockPos.ZERO);MEMORY.cancelLocally();box=null;WHEEL.clear();}
        else if(left&&!MEMORY.pending)send(MEMORY.stage==2?DeleteNetworking.CONFIRM:DeleteNetworking.PICK,target);
        if(MEMORY.stage==2){
            var a=MEMORY.first;var b=MEMORY.second;
            var adjusted=WHEEL.adjusted();
            box=adjusted==null?DeleteBox.between(a.x(),a.y(),a.z(),b.x(),b.y(),b.z()):adjusted.box();WandPreviewState.clear();
        }else{
            BlockPos first=pos(MEMORY.first);box=MEMORY.stage==1?new SelectionWheelClient.Corners(first,target).box():null;
            WandPreviewState.set(MEMORY.stage==1?List.of(first,target):List.of(target),WandPreviewState.PreviewColor.WHITE);
        }
    }
    private static void send(int action,BlockPos pos){ClientPlayNetworking.send(new DeleteNetworking.Request(action,pos,MEMORY.revision,MEMORY.request(),action==DeleteNetworking.CONFIRM&&WHEEL.adjusted()!=null?WHEEL.adjusted().first():null,action==DeleteNetworking.CONFIRM&&WHEEL.adjusted()!=null?WHEEL.adjusted().second():null));}
    private static BlockPos pos(DeleteSelection.Point p){return new BlockPos(p.x(),p.y(),p.z());}
    private static DeleteSelection.Point point(BlockPos p){return new DeleteSelection.Point(p.getX(),p.getY(),p.getZ());}
}
