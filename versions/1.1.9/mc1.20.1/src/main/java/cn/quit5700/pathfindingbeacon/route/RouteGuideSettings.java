package cn.quit5700.pathfindingbeacon.route;

import net.minecraft.network.FriendlyByteBuf;

public record RouteGuideSettings(int mode, Integer baseline, boolean horizontal, boolean vertical,
                                 long circleBase, long circleEnd, boolean tangents) {
    public static final int PILLARS=0, ARROWS=1, STRAIGHT=2, CIRCLE=3;
    public static final RouteGuideSettings DEFAULT=new RouteGuideSettings(PILLARS,null,false,false,0,0,false);

    public RouteGuideSettings {
        if(mode<PILLARS || mode>CIRCLE)mode=PILLARS;
        if(baseline==null)horizontal=false;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(mode);
        buf.writeBoolean(baseline!=null);
        if(baseline!=null)buf.writeInt(baseline);
        buf.writeBoolean(horizontal);buf.writeBoolean(vertical);
        buf.writeVarLong(circleBase);buf.writeVarLong(circleEnd);buf.writeBoolean(tangents);
    }
    public static RouteGuideSettings read(FriendlyByteBuf buf) {
        return new RouteGuideSettings(buf.readVarInt(),buf.readBoolean()?buf.readInt():null,
                buf.readBoolean(),buf.readBoolean(),buf.readVarLong(),buf.readVarLong(),buf.readBoolean());
    }

    public RouteGuideSettings withMode(int value,long current) {
        return new RouteGuideSettings(value,baseline,horizontal,vertical,
                value==CIRCLE?current:circleBase,
                value==CIRCLE&&circleEnd==current?0:circleEnd,tangents);
    }
    public RouteGuideSettings toggleBaseline(int currentY) {
        return new RouteGuideSettings(mode,baseline==null?currentY:null,false,vertical,circleBase,circleEnd,tangents);
    }
    public RouteGuideSettings toggleHorizontal() {
        return baseline==null?this:new RouteGuideSettings(mode,baseline,!horizontal,vertical,circleBase,circleEnd,tangents);
    }
    public RouteGuideSettings toggleVertical() {
        return new RouteGuideSettings(mode,baseline,horizontal,!vertical,circleBase,circleEnd,tangents);
    }
    public RouteGuideSettings withEnd(long sequence) {
        return new RouteGuideSettings(mode,baseline,horizontal,vertical,circleBase,sequence,tangents);
    }
    public RouteGuideSettings toggleTangents() {
        return new RouteGuideSettings(mode,baseline,horizontal,vertical,circleBase,circleEnd,!tangents);
    }
}
