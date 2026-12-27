package com.example.caotri.mapapplication;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DirectionFinder {
    private static final String TAG = "DirectionFinder";
    // NOTE: Legacy Directions API endpoint. Migrate to Routes API (POST https://routes.googleapis.com/directions/v2:computeRoutes)
    // behind a server-side proxy for production apps so API keys are never shipped inside APKs.
    private static final String DIRECTION_URL_API = "https://maps.googleapis.com/maps/api/directions/json?";
    private static final int TIMEOUT_MS = 10_000;

    private final DirectionFinderListener listener;
    private final String origin;
    private final String destination;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public DirectionFinder(DirectionFinderListener listener, String origin, String destination) {
        this.listener = listener;
        this.origin = origin;
        this.destination = destination;
    }

    public void execute() {
        listener.onDirectionFinderStart();
        if (!hasConfiguredApiKey() || origin == null || origin.isEmpty() || destination == null || destination.isEmpty()) {
            Log.w(TAG, "Skipping Directions request: missing MAPS_API_KEY or origin/destination.");
            listener.onDirectionFinderSuccess(Collections.emptyList());
            executor.shutdown();
            return;
        }
        executor.execute(() -> {
            List<Route> routes = Collections.emptyList();
            try {
                String raw = fetchUrl(createUrl());
                if (raw != null) {
                    routes = parseJson(raw);
                }
            } catch (IOException | JSONException e) {
                Log.e(TAG, "Failed to fetch or parse directions", e);
            }
            List<Route> finalRoutes = routes;
            mainHandler.post(() -> listener.onDirectionFinderSuccess(finalRoutes));
            executor.shutdown();
        });
    }

    public void cancel() {
        executor.shutdownNow();
    }

    private boolean hasConfiguredApiKey() {
        String key = BuildConfig.MAPS_API_KEY;
        return key != null && !key.trim().isEmpty() && !"DEFAULT_API_KEY".equals(key.trim());
    }

    private String createUrl() throws UnsupportedEncodingException {
        String urlOrigin = URLEncoder.encode(origin, StandardCharsets.UTF_8.name());
        String urlDestination = URLEncoder.encode(destination, StandardCharsets.UTF_8.name());
        return DIRECTION_URL_API + "origin=" + urlOrigin + "&destination=" + urlDestination + "&key=" + BuildConfig.MAPS_API_KEY;
    }

    private String fetchUrl(String link) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(link);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            // Do not automatically retry 400/403/429 responses.
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Directions HTTP status: " + code);
                return null;
            }
            try (InputStream is = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                StringBuilder buffer = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    buffer.append(line).append('\n');
                }
                return buffer.toString();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private List<Route> parseJson(String data) throws JSONException {
        List<Route> routes = new ArrayList<>();
        JSONObject jsonData = new JSONObject(data);
        if (!"OK".equals(jsonData.optString("status"))) {
            return routes;
        }
        JSONArray jsonRoutes = jsonData.optJSONArray("routes");
        if (jsonRoutes == null) {
            return routes;
        }
        for (int i = 0; i < jsonRoutes.length(); i++) {
            JSONObject jsonRoute = jsonRoutes.getJSONObject(i);
            JSONArray jsonLegs = jsonRoute.optJSONArray("legs");
            if (jsonLegs == null || jsonLegs.length() == 0) {
                continue;
            }
            Route route = new Route();
            JSONObject overviewPolylineJson = jsonRoute.getJSONObject("overview_polyline");
            JSONObject jsonLeg = jsonLegs.getJSONObject(0);
            JSONObject jsonDistance = jsonLeg.getJSONObject("distance");
            JSONObject jsonDuration = jsonLeg.getJSONObject("duration");
            JSONObject jsonEndLocation = jsonLeg.getJSONObject("end_location");
            JSONObject jsonStartLocation = jsonLeg.getJSONObject("start_location");

            route.distance = new Distance(jsonDistance.getString("text"), jsonDistance.getInt("value"));
            route.duration = new Duration(jsonDuration.getString("text"), jsonDuration.getInt("value"));
            route.endAddress = jsonLeg.getString("end_address");
            route.startAddress = jsonLeg.getString("start_address");
            route.startLocation = new LatLng(jsonStartLocation.getDouble("lat"), jsonStartLocation.getDouble("lng"));
            route.endLocation = new LatLng(jsonEndLocation.getDouble("lat"), jsonEndLocation.getDouble("lng"));
            route.points = decodePolyLine(overviewPolylineJson.getString("points"));

            routes.add(route);
        }
        return routes;
    }

    static List<LatLng> decodePolyLine(final String poly) {
        if (poly == null || poly.isEmpty()) {
            return Collections.emptyList();
        }
        int len = poly.length();
        int index = 0;
        List<LatLng> decoded = new ArrayList<>();
        int lat = 0;
        int lng = 0;

        while (index < len) {
            int b;
            int shift = 0;
            int result = 0;
            do {
                if (index >= len) {
                    return decoded;
                }
                b = poly.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);
            int dlat = ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));
            lat += dlat;

            shift = 0;
            result = 0;
            do {
                if (index >= len) {
                    return decoded;
                }
                b = poly.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20);
            int dlng = ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));
            lng += dlng;

            decoded.add(new LatLng(lat / 100000d, lng / 100000d));
        }
        return decoded;
    }
}
