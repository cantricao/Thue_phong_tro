package com.example.caotri.mapapplication;

import android.Manifest;
import android.location.Location;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ExampleUnitTest {
    @Test
    public void routeReturnsDistanceValue() {
        Route route = new Route();
        route.distance = new Distance("2.5 km", 2500);
        route.duration = new Duration("8 mins", 480);
        assertEquals(2500, route.getDistance());
        assertEquals("8 mins", route.duration.text);
    }

    @Test
    public void decodePolyLineHandlesEmptyAndMalformedInput() {
        assertTrue(DirectionFinder.decodePolyLine("").isEmpty());
        assertTrue(DirectionFinder.decodePolyLine(null).isEmpty());
        assertTrue(DirectionFinder.decodePolyLine("_p~").isEmpty());
    }

    @Test
    public void hasAnyLocationPermissionAcceptsCoarseOnlyAndFineOnly() {
        assertFalse(MapsActivity.hasAnyLocationPermission(null));
        assertFalse(MapsActivity.hasAnyLocationPermission(Collections.emptyMap()));

        Map<String, Boolean> coarseOnly = new HashMap<>();
        coarseOnly.put(Manifest.permission.ACCESS_FINE_LOCATION, false);
        coarseOnly.put(Manifest.permission.ACCESS_COARSE_LOCATION, true);
        assertTrue(MapsActivity.hasAnyLocationPermission(coarseOnly));

        Map<String, Boolean> fineOnly = new HashMap<>();
        fineOnly.put(Manifest.permission.ACCESS_FINE_LOCATION, true);
        fineOnly.put(Manifest.permission.ACCESS_COARSE_LOCATION, false);
        assertTrue(MapsActivity.hasAnyLocationPermission(fineOnly));

        Map<String, Boolean> denied = new HashMap<>();
        denied.put(Manifest.permission.ACCESS_FINE_LOCATION, false);
        denied.put(Manifest.permission.ACCESS_COARSE_LOCATION, false);
        assertFalse(MapsActivity.hasAnyLocationPermission(denied));
    }

    @Test
    public void selectBestLocationPrefersSmallerAccuracyRadiusAndHandlesNulls() {
        assertNull(MapsActivity.selectBestLocation(null, null));

        Location gps = new Location("gps");
        gps.setAccuracy(5.0f);
        Location net = new Location("network");
        net.setAccuracy(50.0f);

        assertSame(gps, MapsActivity.selectBestLocation(gps, null));
        assertSame(net, MapsActivity.selectBestLocation(null, net));
        assertSame(gps, MapsActivity.selectBestLocation(gps, net));

        gps.setAccuracy(80.0f);
        assertSame(net, MapsActivity.selectBestLocation(gps, net));
    }
}