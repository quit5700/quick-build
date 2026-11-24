package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.buildingwand.aux.AuxScreens;
import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry;
import cn.quit5700.pathfindingbeacon.route.RouteGuideSettings;
import cn.quit5700.pathfindingbeacon.route.RouteNode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public final class RouteGuideScreen extends AuxScreens.Base {
    private final RouteNode node;
    private final BlockPos position;
    private boolean confirmCircle;
    private EditBox endpoint;
    private int modeRow;
    private int optionsRow;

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
        int preferredHeight = confirmCircle ? 168 : switch (guide.mode()) {
            case RouteGuideSettings.ARROWS, RouteGuideSettings.STRAIGHT -> 192;
            case RouteGuideSettings.CIRCLE -> 231;
            default -> 152;
        };
        h = Math.min(h, preferredHeight);
        y = (height-h)/2;
        int left=x+12, row=y+39, width=w-24;
        modeRow=row;
        optionsRow=row+48;
        if(confirmCircle){
            button(label("circle_confirm"),left,row,width,()->{}).active=false;
            button(label("yes"),left,row+28,width/2-2,()->{confirmCircle=false;edit(0,3);refresh();});
            button(label("no"),left+width/2+2,row+28,width/2-2,()->{confirmCircle=false;refresh();});
        }else{
            String[] modes={"pillars","arrows","straight","circle"};
            for(int i=0;i<modes.length;i++){
                final int mode=i;
                button(label(modes[i]),
                        left+(i%2)*(width/2),row+(i/2)*24,width/2-4,
                        ()->{if(mode==3){confirmCircle=true;refresh();}else edit(0,mode);});
            }
            row=optionsRow+15;
            if(guide.mode()==1 || guide.mode()==2){
                toggle(label(guide.baseline()==null?"baseline":"baseline_at",guide.baseline()),left,row+2,width,guide.baseline()!=null,()->edit(1,0));
                if(guide.mode()==2){
                    toggle(label("horizontal"),left,row+24,width/2-4,guide.horizontal(),()->edit(2,0)).active=guide.baseline()!=null;
                    toggle(label("vertical"),left+width/2,row+24,width/2-4,guide.vertical(),()->edit(3,0));
                }
            }else if(guide.mode()==3){
                row += 13;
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
                    button(label("radius",String.format(java.util.Locale.ROOT,"%.2f",radius)),left,row+23,width,()->{}).active=false;
                }
                button(label("markers"),left,row+46,width,()->edit(6,0)).active=ready;
            }
        }
        int deleteWidth=Math.min(width,Math.max(146,font.width(label("delete",node.number()))+16));
        button(label("delete",node.number()),left+width-deleteWidth,y+h-26,deleteWidth,
                ()->ClientRouteState.deleteNumber(node.number()));
    }
    @Override
    protected void drawContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partial) {
        var guide = ClientRouteState.guide(node.number());
        centered(graphics, label("shared", node.number()), x+w/2, y+22, 0xFF333333);
        int innerWidth = w-24;
        if (!confirmCircle) {
            int modeX = x+12+(guide.mode()%2)*(innerWidth/2);
            int modeY = modeRow+(guide.mode()/2)*24;
            border(graphics, modeX-1, modeY-1, innerWidth/2-2, 22, 0xFF315B86);
            for(int mode=0;mode<4;mode++){
                int cx=x+20+(mode%2)*(innerWidth/2), cy=modeRow+10+(mode/2)*24;
                graphics.fill(cx-2,cy-3,cx+3,cy-2,0xFF303030);
                graphics.fill(cx-2,cy+3,cx+3,cy+4,0xFF303030);
                graphics.fill(cx-3,cy-2,cx-2,cy+3,0xFF303030);
                graphics.fill(cx+3,cy-2,cx+4,cy+3,0xFF303030);
                if(mode==guide.mode()){
                    graphics.fill(cx-1,cy,cx+2,cy+1,0xFF315B86);
                    graphics.fill(cx,cy-1,cx+1,cy+2,0xFF315B86);
                }
            }
            Component description = switch (guide.mode()) {
                case RouteGuideSettings.ARROWS -> label("arrow_note");
                case RouteGuideSettings.STRAIGHT -> label("line_note");
                case RouteGuideSettings.CIRCLE -> {
                    var base = ClientRouteState.sequence(node.number(), guide.circleBase());
                    yield base == null ? label("base_missing") : label("base_at", node.number(), base.sequence());
                }
                default -> label("pillar_note");
            };
            fit(graphics, description, x+12, optionsRow+2);
            if (guide.mode()==RouteGuideSettings.CIRCLE) {
                fit(graphics, label("endpoint"), x+12, optionsRow+15);
            }
        }
        graphics.fill(x+12,y+h-32,x+w-12,y+h-31,0xFF8E8E8E);
        border(graphics, x+11, y+h-27, 2, 22, 0xFF8E4444);
    }

    private void fit(GuiGraphicsExtractor graphics, Component value, int left, int top) {
        int available = Math.max(1, (int)((w-24)/labelScale()));
        text(graphics, Component.literal(font.plainSubstrByWidth(value.getString(), available)), left, top, 0xFF222222);
    }
}
