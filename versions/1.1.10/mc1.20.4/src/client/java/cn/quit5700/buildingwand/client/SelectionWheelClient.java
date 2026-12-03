package cn.quit5700.buildingwand.client;

import cn.quit5700.buildingwand.logic.DeleteBox;
import cn.quit5700.buildingwand.logic.SelectionWheel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

public final class SelectionWheelClient {
    public record Corners(BlockPos first,BlockPos second) {
        public DeleteBox box() {
            return DeleteBox.between(first.getX(),first.getY(),first.getZ(),second.getX(),second.getY(),second.getZ());
        }
    }
    private BlockPos offset=BlockPos.ZERO;
    private Corners adjustment;
    public void clear(){offset=BlockPos.ZERO;adjustment=null;}
    public BlockPos target(BlockPos pos){return pos.offset(offset);}
    public Corners adjusted(){return adjustment;}
    public boolean scroll(Minecraft mc,double amount,BlockPos first,BlockPos second) {
        if(amount==0 || mc.player==null || !mc.mouseHandler.isMouseGrabbed())return false;
        var view=mc.player.getLookAngle();
        double[] direction={view.x,view.y,view.z};
        int steps=(int)Math.min(64,Math.max(1,Math.round(Math.abs(amount))))*(amount>0?1:-1);
        if(first==null || second==null) {
            int axis=SelectionWheel.axis(view.x,view.y,view.z),delta=direction[axis]>=0?steps:-steps;
            offset=offset.offset(axis==0?delta:0,axis==1?delta:0,axis==2?delta:0);
            return true;
        }
        if(adjustment!=null){first=adjustment.first();second=adjustment.second();}
        int[] a={first.getX(),first.getY(),first.getZ()},b={second.getX(),second.getY(),second.getZ()};
        int[] low=new int[3],high=new int[3];
        for(int i=0;i<3;i++){low[i]=Math.min(a[i],b[i]);high[i]=Math.max(a[i],b[i]);}
        var eye=mc.player.getEyePosition();
        int face=SelectionWheel.face(new double[]{eye.x,eye.y,eye.z},direction,low,high);
        if(face<0)return true;
        int axis=face/2,delta=direction[axis]>=0?steps:-steps;
        boolean forward=a[axis]<=b[axis];
        if(face%2==0)low[axis]=Math.min(high[axis],low[axis]+delta);
        else high[axis]=Math.max(low[axis],high[axis]+delta);
        a[axis]=forward?low[axis]:high[axis];b[axis]=forward?high[axis]:low[axis];
        adjustment=new Corners(new BlockPos(a[0],a[1],a[2]),new BlockPos(b[0],b[1],b[2]));
        return true;
    }
}
