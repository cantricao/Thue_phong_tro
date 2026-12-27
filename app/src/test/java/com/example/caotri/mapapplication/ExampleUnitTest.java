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

    @Test
    public void parseRoutesResponseParsesDistanceDurationAndPolyline() throws Exception {
        String json = "{ \"routes\": [{ \"distanceMeters\": 772, \"duration\": \"165s\", "
                + "\"polyline\": { \"encodedPolyline\": \"_p~iF~ps|U_ulLnnqC_mqNvxq`@\" } }] }";
        java.util.List<Route> routes = DirectionFinder.parseRoutesResponse(json);
        assertEquals(1, routes.size());
        assertEquals(772, routes.get(0).distance.value);
        assertEquals("772 m", routes.get(0).distance.text);
        assertEquals(165, routes.get(0).duration.value);
        assertEquals("3 min", routes.get(0).duration.text);
        assertEquals(3, routes.get(0).points.size());
        assertEquals("2.5 km", DirectionFinder.formatDistanceMeters(2500));
        assertEquals("1 h 5 min", DirectionFinder.formatDurationSeconds(3900));
    }

    @Test
    public void parseRouteMatrixResponseMapsOutOfOrderIndicesAndSkipsMissingRoutes() throws Exception {
        String json = "["
                + "{ \"originIndex\": 0, \"destinationIndex\": 2, \"distanceMeters\": 5598, \"duration\": \"402s\", \"condition\": \"ROUTE_EXISTS\", \"status\": {} },"
                + "{ \"originIndex\": 0, \"destinationIndex\": 1, \"condition\": \"ROUTE_NOT_FOUND\", \"status\": {} },"
                + "{ \"originIndex\": 0, \"destinationIndex\": 0, \"distanceMeters\": 822, \"duration\": \"160s\", \"condition\": \"ROUTE_EXISTS\", \"status\": {} }"
                + "]";
        java.util.List<Route> routes = MatrixFinder.parseRouteMatrixResponse(json, 3);
        assertEquals(3, routes.size());
        assertEquals(822, routes.get(0).distance.value);
        assertNull(routes.get(1));
        assertEquals(5598, routes.get(2).distance.value);
        assertEquals("5.6 km", routes.get(2).distance.text);
    }

    @Test
    public void shouldPromptOpenSettingsOnlyWhenDeniedWithoutRationale() {
        assertFalse(MapsActivity.shouldPromptOpenSettings(true, false));
        assertFalse(MapsActivity.shouldPromptOpenSettings(true, true));
        assertFalse(MapsActivity.shouldPromptOpenSettings(false, true));
        assertTrue(MapsActivity.shouldPromptOpenSettings(false, false));
    }

    @Test
    public void applyGeocodeResponseParsesGeocodingV4Payload() throws Exception {
        InfoLocation info = new InfoLocation("Title", "3M", "20m2", "123 St", "Detail");
        String v4Json = "{ \"results\": [{ \"placeId\": \"ChIJ123\", "
                + "\"location\": { \"latitude\": 10.77, \"longitude\": 106.69 }, "
                + "\"formattedAddress\": \"123 St, District 10, HCMC\" }] }";
        assertTrue(Geocoding.applyGeocodeResponse(info, v4Json));
        assertEquals(10.77, info.getLatLng().latitude, 0.0001);
        assertEquals(106.69, info.getLatLng().longitude, 0.0001);
        assertEquals("123 St, District 10, HCMC", info.getFormat_address());
        assertFalse(Geocoding.applyGeocodeResponse(info, "{ \"results\": [] }"));
    }
}