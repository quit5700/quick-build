package cn.quit5700.pathfindingbeacon.route;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class RouteGuideGeometryTest {
    @Test void circleKeepsBothDiameterEndsAtBaselineAndHasPerpendicularTangents() {
        var circle = RouteGuideGeometry.diameter(new RoutePosition(0,80,0),new RoutePosition(80,123,0));
        assertEquals(40,circle.radius());
        assertEquals(.5,circle.markers().get(0).point().x());
        assertEquals(80.5,circle.markers().get(2).point().x());
        for (var mark:circle.markers()) {
            assertEquals(80.5,mark.point().y());
            double dot=(mark.point().x()-circle.center().x())*mark.tangentX()
                    +(mark.point().z()-circle.center().z())*mark.tangentZ();
            assertEquals(0,dot,1e-10);
        }
        var outline = circle.outline(.15,64);
        assertEquals(outline.get(0).from(),outline.get(outline.size()-1).to());
    }

    @Test void largeCircleLimitsRenderCostButKeepsExactMarkerCoordinates() {
        var circle=RouteGuideGeometry.diameter(new RoutePosition(0,0,0),new RoutePosition(20000,10,0));
        assertEquals(96,circle.outline(.125,96).size());
        assertEquals(10000,circle.radius());
        assertEquals(20000.5,circle.markers().get(2).point().x());
    }

    @Test void calibrationProvidesBothCornerChoicesAndSkipsDegenerateRectangles() {
        var a=new RouteGuideGeometry.Point(1,3,2);
        var b=new RouteGuideGeometry.Point(8,12,4);
        var horizontal=RouteGuideGeometry.horizontalCalibration(a,b,6);
        assertEquals(4,horizontal.size());
        for(var edge:horizontal){assertEquals(6,edge.from().y());assertEquals(6,edge.to().y());}
        assertEquals(4,RouteGuideGeometry.verticalCalibration(a,b).size());
        assertTrue(RouteGuideGeometry.horizontalCalibration(a,new RouteGuideGeometry.Point(1,12,4),6).isEmpty());
    }

    @Test void sequenceResetsPerNumberAndNeverReusesDeletedSequenceAcrossReload() {
        var data=new RouteData();
        var svc=new RouteService(data);
        var author=UUID.randomUUID();
        var a=new RoutePosition(0,90,0);
        var b=new RoutePosition(2,90,0);
        var c=new RoutePosition(3,90,0);
        svc.place(1,author,a);svc.place(1,author,b);svc.place(2,author,c);
        assertEquals(1,data.node(a).sequence());assertEquals(2,data.node(b).sequence());
        assertEquals(1,data.node(c).sequence());
        svc.remove(b);
        var reloaded=RouteData.fromSnapshot(data.snapshot());
        new RouteService(reloaded).place(1,author,b);
        assertEquals(3,reloaded.node(b).sequence());
    }
    @org.junit.jupiter.api.Test
    void clockwiseFromEnteredEndpointUsesTheBasesHeight() {
        assertEquals(java.util.List.of(new RoutePosition(100000, 0, 100000), new RoutePosition(0, 0, 0)),
                RouteGuideGeometry.clockwiseSides(new RoutePosition(100000, 0, 0), new RoutePosition(0, 0, 100000)));
        assertEquals(java.util.List.of(new RoutePosition(500000, -60, -500000), new RoutePosition(500000, -60, 500000)),
                RouteGuideGeometry.clockwiseSides(new RoutePosition(0, -60, 0), new RoutePosition(1000000, -60, 0)));
    }
}
