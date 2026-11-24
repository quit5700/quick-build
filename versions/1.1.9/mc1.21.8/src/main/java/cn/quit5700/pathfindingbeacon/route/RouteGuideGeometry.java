package cn.quit5700.pathfindingbeacon.route;

import java.util.ArrayList;
import java.util.List;

/** Geometry in block-center coordinates. Rendering density does not affect node placement. */
public final class RouteGuideGeometry {
    private RouteGuideGeometry() {}

    public record Point(double x, double y, double z) {}
    public record Segment(Point from, Point to) {}
    public record Marker(Point point, double tangentX, double tangentZ) {}

    public record Circle(Point center, double radius, double directionX, double directionZ) {
        public List<Marker> markers() {
            return List.of(marker(directionX,directionZ), marker(-directionZ,directionX),
                    marker(-directionX,-directionZ), marker(directionZ,-directionX));
        }
        private Marker marker(double dx, double dz) {
            return new Marker(new Point(center.x()+radius*dx,center.y(),center.z()+radius*dz),-dz,dx);
        }
        public List<Segment> outline(double maxError, int segmentBudget) {
            if (!(maxError > 0) || segmentBudget < 12) throw new IllegalArgumentException("Circle outline limits");
            double step = 2*Math.acos(Math.max(-1, 1-maxError/radius));
            int count = Math.min(segmentBudget, Math.max(12, (int)Math.ceil(2*Math.PI/step)));
            List<Segment> segments = new ArrayList<>(count);
            Point start = marker(directionX,directionZ).point();
            Point previous = start;
            for (int i=1; i<count; i++) {
                double angle = i*2*Math.PI/count;
                double cs = Math.cos(angle), sn = Math.sin(angle);
                Point next = marker(directionX*cs-directionZ*sn,directionX*sn+directionZ*cs).point();
                segments.add(new Segment(previous,next));
                previous = next;
            }
            segments.add(new Segment(previous,start));
            return List.copyOf(segments);
        }
    }

    /** Positions to generate, in clockwise order when viewed from above with north up. */
    public static List<RoutePosition> clockwiseSides(RoutePosition first, RoutePosition base) {
        if (first.x()==base.x() && first.z()==base.z()) return List.of();
        long x=(long)first.x()+base.x()+1, z=(long)first.z()+base.z()+1;
        long dx=(long)base.x()-first.x(), dz=(long)base.z()-first.z();
        return List.of(new RoutePosition((int)Math.floorDiv(x+dz,2),base.y(),(int)Math.floorDiv(z-dx,2)),
                new RoutePosition((int)Math.floorDiv(x-dz,2),base.y(),(int)Math.floorDiv(z+dx,2)));
    }

    public static Circle diameter(RoutePosition first, RoutePosition second) {
        double x = (double)second.x()-first.x(), z = (double)second.z()-first.z();
        double distance = Math.hypot(x,z);
        if (distance == 0) throw new IllegalArgumentException("Circle diameter is zero");
        return new Circle(new Point(first.x()+.5+x/2,first.y()+.5,first.z()+.5+z/2),
                distance/2,-x/distance,-z/distance);
    }

    public static List<Segment> horizontalCalibration(Point a, Point b, double baselineY) {
        if (a.x()==b.x() || a.z()==b.z()) return List.of();
        return rectangle(new Point(a.x(),baselineY,a.z()),new Point(b.x(),baselineY,b.z()),
                new Point(b.x(),baselineY,a.z()),new Point(a.x(),baselineY,b.z()));
    }

    public static List<Segment> verticalCalibration(Point a, Point b) {
        if (a.y()==b.y() || (a.x()==b.x() && a.z()==b.z())) return List.of();
        return rectangle(a,b,new Point(a.x(),b.y(),a.z()),new Point(b.x(),a.y(),b.z()));
    }

    private static List<Segment> rectangle(Point a,Point b,Point c,Point d) {
        return List.of(new Segment(a,c),new Segment(c,b),new Segment(b,d),new Segment(d,a));
    }
}
