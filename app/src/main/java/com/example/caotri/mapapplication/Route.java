package com.example.caotri.mapapplication;

import java.util.List;


/**
 * Created by Cao Tri on 19-Jun-16.
 */
public class Route {
    public GeoPoint startLocation;
    public Distance distance;
    public String endAddress;
    public Duration duration;
    public String startAddress;
    public GeoPoint endLocation;
    public List<GeoPoint> points;

    public int getDistance() {
        return distance.value;
    }
}
