package cn.quit5700.pathfindingbeacon.client;

import cn.quit5700.pathfindingbeacon.route.*;
import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry.Point;
import cn.quit5700.pathfindingbeacon.route.RouteGuideGeometry.Segment;
import java.util.*;

public final class RouteGuideRenderData {
    public record Stroke(int number, Segment segment, boolean blink) {}
    private RouteGuideRenderData() {}

    public static List<Stroke> build(List<RouteNode> nodes,List<RouteEdge> edges,Map<Integer,RouteGuideSettings> guides){
        List<Stroke> result=new ArrayList<>();
        for(RouteEdge edge:edges){
            var guide=guides.getOrDefault(edge.number(),RouteGuideSettings.DEFAULT);
            if(guide.mode()!=RouteGuideSettings.ARROWS && guide.mode()!=RouteGuideSettings.STRAIGHT)continue;
            Point a=center(edge.first()),b=center(edge.second());
            if(guide.mode()==RouteGuideSettings.ARROWS){
                Point u=plane(a,guide.baseline()),v=plane(b,guide.baseline());
                arrow(result,edge.number(),u,v);arrow(result,edge.number(),v,u);
            }else{
                result.add(new Stroke(edge.number(),new Segment(plane(a,guide.baseline()),plane(b,guide.baseline())),false));
                if(guide.horizontal()&&guide.baseline()!=null)
                    for(Segment line:RouteGuideGeometry.horizontalCalibration(a,b,guide.baseline()+.5))result.add(new Stroke(edge.number(),line,true));
                if(guide.vertical())
                    for(Segment line:RouteGuideGeometry.verticalCalibration(a,b))result.add(new Stroke(edge.number(),line,true));
            }
        }
        guides.forEach((number,guide)->{
            if(guide.mode()!=RouteGuideSettings.CIRCLE)return;
            var a=nodes.stream().filter(n->n.number()==number && n.sequence()==guide.circleBase()).findFirst().orElse(null);
            var b=nodes.stream().filter(n->n.number()==number && n.sequence()==guide.circleEnd()).findFirst().orElse(null);
            if(a==null || b==null || (a.position().x()==b.position().x() && a.position().z()==b.position().z()))return;
            var circle=RouteGuideGeometry.diameter(a.position(),b.position());
            for(Segment line:circle.outline(.125,192))result.add(new Stroke(number,line,false));
            if(guide.tangents())for(var marker:circle.markers()){
                Point point=marker.point();
                Point start=new Point(point.x()-1.75*marker.tangentX(),point.y(),point.z()-1.75*marker.tangentZ());
                Point end=new Point(point.x()+1.75*marker.tangentX(),point.y(),point.z()+1.75*marker.tangentZ());
                result.add(new Stroke(number,new Segment(start,end),false));
                result.add(new Stroke(number,new Segment(new Point(point.x(),point.y()-.18,point.z()),
                        new Point(point.x(),point.y()+.4,point.z())),false));
            }
        });
        return List.copyOf(result);
    }

    private static Point center(RoutePosition pos){return new Point(pos.x()+.5,pos.y()+.5,pos.z()+.5);}
    private static Point plane(Point p,Integer y){return y==null?p:new Point(p.x(),y+.5,p.z());}
    private static void arrow(List<Stroke> strokes,int number,Point a,Point b){
        double dx=b.x()-a.x(),dy=b.y()-a.y(),dz=b.z()-a.z();
        double length=Math.sqrt(dx*dx+dy*dy+dz*dz);
        if(length<1e-8)return;
        dx/=length;dy/=length;dz/=length;
        double span=Math.min(2,length*.47),start=Math.min(.55,span*.5);
        Point tip=new Point(a.x()+dx*span,a.y()+dy*span,a.z()+dz*span);
        Point tail=new Point(a.x()+dx*start,a.y()+dy*start,a.z()+dz*start);
        strokes.add(new Stroke(number,new Segment(tail,tip),false));
        double side=Math.hypot(dx,dz),sx=side>1e-8?-dz/side:.5,sz=side>1e-8?dx/side:.5;
        for(int sign:new int[]{-1,1}){
            var wing=new Point(tip.x()-.32*dx+sign*.21*sx,tip.y()-.32*dy,tip.z()-.32*dz+sign*.21*sz);
            strokes.add(new Stroke(number,new Segment(wing,tip),false));
        }
    }
}
