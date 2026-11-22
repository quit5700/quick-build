package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.buildingwand.aux.AuxScreens;
import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry;
import cn.quit5700.pathfindingbeacon.route.RouteGuideSettings;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public final class RouteGuideScreen extends AuxScreens.Base {
    private final RouteNode node;
    private final BlockPos position;
    private boolean confirmCircle;
    private EditBox endpoint;

    public RouteGuideScreen(RouteNode node) {
        super(Component.translatable("qb.route.title",node.number(),node.sequence()));
        this.node=node;
        position=new BlockPos(node.position().x(),node.position().y(),node.position().z());
    }

    private static Component label(String key,Object... args){return Component.translatable("qb.route."+key,args);}
    private void edit(int action,long value){ClientRouteState.action(position,action,value);}

    @Override protected void init(){
        super.init();
        var guide=ClientRouteState.guide(node.number());
        int left=x+12, row=y+32, width=w-24;
        if(confirmCircle){
            button(label("circle_confirm"),left,row,width,()->{}).active=false;
            button(label("yes"),left,row+28,width/2-2,()->{confirmCircle=false;edit(0,3);refresh();});
            button(label("no"),left+width/2+2,row+28,width/2-2,()->{confirmCircle=false;refresh();});
        }else{
            String[] modes={"pillars","arrows","straight","circle"};
            for(int i=0;i<modes.length;i++){
                final int mode=i;
                button(Component.literal(guide.mode()==i?"◉ ":"○ ").append(label(modes[i])),
                        left+(i%2)*(width/2),row+(i/2)*24,width/2-4,
                        ()->{if(mode==3){confirmCircle=true;refresh();}else edit(0,mode);});
            }
            row+=55;
            if(guide.mode()==1 || guide.mode()==2){
                toggle(label("baseline"),left,row,width,guide.baseline()!=null,()->edit(1,0));
                if(guide.mode()==2){
                    toggle(label("horizontal"),left,row+24,width/2-4,guide.horizontal(),()->edit(2,0)).active=guide.baseline()!=null;
                    toggle(label("vertical"),left+width/2,row+24,width/2-4,guide.vertical(),()->edit(3,0));
                }
            }else if(guide.mode()==3){
                String text=endpoint==null?(guide.circleEnd()==0?"":Long.toString(guide.circleEnd())):endpoint.getValue();
                endpoint=addRenderableWidget(new EditBox(font,left,row,width-74,20,label("endpoint")));
                endpoint.setMaxLength(19);
                endpoint.setResponder(value->{
                    String digits=value.replaceAll("[^0-9]","");
                    if(!digits.equals(value))endpoint.setValue(digits);
                });
                endpoint.setValue(text);
                button(label("apply"),left+width-70,row,70,()->{
                    try {
                        long value=Long.parseLong(endpoint.getValue());
                        if(value==guide.circleBase()||ClientRouteState.sequence(node.number(),value)==null){
                            status=label("invalid_endpoint");return;
                        }
                        edit(4,value);status=Component.empty();
                    }catch(NumberFormatException e){status=label("invalid_endpoint");}
                });
                var a=ClientRouteState.sequence(node.number(),guide.circleBase());
                var b=ClientRouteState.sequence(node.number(),guide.circleEnd());
                boolean ready=a!=null && b!=null && !a.equals(b);
                if(ready){
                    double radius=RouteGuideGeometry.diameter(a.position(),b.position()).radius();
                    button(label("radius",String.format(java.util.Locale.ROOT,"%.2f",radius)),left,row+25,width,()->{}).active=false;
                }
                toggle(label("tangents"),left,row+50,width/2-4,guide.tangents(),()->edit(5,0));
                button(label("markers"),left+width/2,row+50,width/2-4,()->edit(6,0)).active=ready;
            }
        }
        button(label("delete",node.number()),left,y+h-27,width,()->ClientRouteState.deleteNumber(node.number()));
    }
}
