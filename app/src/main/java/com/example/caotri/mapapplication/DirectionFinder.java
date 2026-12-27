package com.example.caotri.mapapplication;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches route directions via the backend Routes API v2 proxy (POST /api/routes),
 * keeping server-side API keys out of the Android APK.
 */
public class DirectionFinder {
    private static final String TAG = "DirectionFinder";
    private static final int TIMEOUT_MS = 10_000;
    private static final Set<String> FAILED_REQUEST_KEYS = ConcurrentHashMap.newKeySet();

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
        String baseUrl = getProxyBaseUrl();
        LatLng originPoint = parseLatLng(origin);
        LatLng destinationPoint = parseLatLng(destination);
        if (baseUrl == null || originPoint == null || destinationPoint == null) {
            Log.w(TAG, "Skipping Routes request: missing ROUTES_PROXY_BASE_URL or valid coordinates.");
            listener.onDirectionFinderSuccess(Collections.emptyList());
            executor.shutdown();
            return;
        }
        String requestKey = originPoint.latitude + "," + originPoint.longitude
                + "->" + destinationPoint.latitude + "," + destinationPoint.longitude;
        if (FAILED_REQUEST_KEYS.contains(requestKey)) {
            Log.w(TAG, "Skipping previously failed Routes request (400/403/429 latch): " + requestKey);
            listener.onDirectionFinderSuccess(Collections.emptyList());
            executor.shutdown();
            return;
        }
        executor.execute(() -> {
            List<Route> routes = Collections.emptyList();
            try {
                JSONObject payload = buildRequestPayload(originPoint, destinationPoint, "DRIVE");
                String raw = postJson(baseUrl + "/api/routes", payload, requestKey);
                if (raw != null) {
                    routes = parseRoutesResponse(raw);
                }
            } catch (IOException | JSONException e) {
                Log.e(TAG, "Failed to fetch or parse Routes API response", e);
            }
            List<Route> finalRoutes = routes;
            mainHandler.post(() -> listener.onDirectionFinderSuccess(finalRoutes));
            executor.shutdown();
        });
    }

    public void cancel() {
        executor.shutdownNow();
    }

    @VisibleForTesting
    static void clearFailedRequestLatch() {
        FAILED_REQUEST_KEYS.clear();
    }

    @Nullable
    static String getProxyBaseUrl() {
        String raw = BuildConfig.ROUTES_PROXY_BASE_URL;
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "UNCONFIGURED".equals(trimmed)) {
            return null;
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @Nullable
    static LatLng parseLatLng(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            double lat = Double.parseDouble(parts[0].trim());
            double lng = Double.parseDouble(parts[1].trim());
            if (!Double.isFinite(lat) || !Double.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
                return null;
            }
            return new LatLng(lat, lng);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static JSONObject buildRequestPayload(LatLng origin, LatLng destination, String travelMode) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("origin", toLatLngJson(origin));
        payload.put("destination", toLatLngJson(destination));
        payload.put("travelMode", travelMode);
        return payload;
    }

    static JSONObject toLatLngJson(LatLng point) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("latitude", point.latitude);
        obj.put("longitude", point.longitude);
        return obj;
    }

    private String postJson(String link, JSONObject payload, String requestKey) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(link);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            int code = conn.getResponseCode();
            // Do not automatically retry 400, 403, or 429 responses.
            if (code == 400 || code == 403 || code == 429) {
                FAILED_REQUEST_KEYS.add(requestKey);
                Log.w(TAG, "Routes proxy rejected request with HTTP " + code + "; latching key.");
                return null;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Routes proxy HTTP status: " + code);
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

    @VisibleForTesting
    static List<Route> parseRoutesResponse(String data) throws JSONException {
        List<Route> routes = new ArrayList<>();
        JSONObject jsonData = new JSONObject(data);
        JSONArray jsonRoutes = jsonData.optJSONArray("routes");
        if (jsonRoutes == null) {
            return routes;
        }
        for (int i = 0; i < jsonRoutes.length(); i++) {
            JSONObject jsonRoute = jsonRoutes.getJSONObject(i);
            Route route = new Route();
            int distanceMeters = jsonRoute.optInt("distanceMeters", 0);
            int durationSeconds = parseDurationSeconds(jsonRoute.optString("duration", "0s"));
            route.distance = new Distance(formatDistanceMeters(distanceMeters), distanceMeters);
            route.duration = new Duration(formatDurationSeconds(durationSeconds), durationSeconds);
            JSONObject polylineObj = jsonRoute.optJSONObject("polyline");
            String encodedPolyline = polylineObj != null ? polylineObj.optString("encodedPolyline", "") : "";
            route.points = decodePolyLine(encodedPolyline);
            routes.add(route);
        }
        return routes;
    }

    static int parseDurationSeconds(@Nullable String duration) {
        if (duration == null) {
            return 0;
        }
        String trimmed = duration.trim();
        if (trimmed.endsWith("s")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        try {
            return (int) Math.round(Double.parseDouble(trimmed));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String formatDistanceMeters(int meters) {
        if (meters < 1000) {
            return meters + " m";
        }
        return String.format(Locale.US, "%.1f km", meters / 1000.0);
    }

    static String formatDurationSeconds(int seconds) {
        if (seconds < 60) {
            return seconds + " s";
        }
        int totalMinutes = (int) Math.round(seconds / 60.0);
        if (totalMinutes < 60) {
            return totalMinutes + " min";
        }
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return minutes == 0 ? hours + " h" : hours + " h " + minutes + " min";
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
