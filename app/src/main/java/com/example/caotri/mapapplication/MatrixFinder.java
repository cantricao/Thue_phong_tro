package com.example.caotri.mapapplication;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Computes route matrices via the backend Routes API v2 proxy (POST /api/route-matrix),
 * keeping server-side API keys out of the Android APK.
 */
public class MatrixFinder {
    private static final String TAG = "MatrixFinder";
    private static final int TIMEOUT_MS = 10_000;
    private static final Set<String> FAILED_REQUEST_KEYS = ConcurrentHashMap.newKeySet();

    private final MatrixFinderListener listener;
    private final Location origin;
    private final List<LatLng> destinations;
    private final int offset;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public MatrixFinder(MatrixFinderListener listener, Location origin, List<LatLng> destinations, int offset) {
        this.listener = listener;
        this.origin = origin;
        this.destinations = new ArrayList<>(destinations);
        this.offset = offset;
    }

    public void execute() {
        listener.onMatrixFinderStart();
        String baseUrl = DirectionFinder.getProxyBaseUrl();
        if (baseUrl == null || origin == null || destinations.isEmpty()) {
            Log.w(TAG, "Skipping Route Matrix request: missing ROUTES_PROXY_BASE_URL, origin, or destinations.");
            listener.onMatrixFinderSuccess(Collections.emptyList(), offset);
            executor.shutdown();
            return;
        }
        String requestKey = buildRequestKey(origin, destinations);
        if (FAILED_REQUEST_KEYS.contains(requestKey)) {
            Log.w(TAG, "Skipping previously failed Route Matrix request (400/403/429 latch).");
            listener.onMatrixFinderSuccess(Collections.emptyList(), offset);
            executor.shutdown();
            return;
        }
        executor.execute(() -> {
            List<Route> routes = Collections.emptyList();
            try {
                JSONObject payload = buildRequestPayload(new LatLng(origin.getLatitude(), origin.getLongitude()), destinations, "DRIVE");
                String raw = postJson(baseUrl + "/api/route-matrix", payload, requestKey);
                if (raw != null) {
                    routes = parseRouteMatrixResponse(raw, destinations.size());
                }
            } catch (IOException | JSONException e) {
                Log.e(TAG, "Failed to fetch or parse Route Matrix API response", e);
            }
            List<Route> finalRoutes = routes;
            mainHandler.post(() -> listener.onMatrixFinderSuccess(finalRoutes, offset));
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

    private static String buildRequestKey(Location origin, List<LatLng> destinations) {
        StringBuilder sb = new StringBuilder();
        sb.append(origin.getLatitude()).append(',').append(origin.getLongitude()).append("->");
        for (LatLng dest : destinations) {
            sb.append(dest.latitude).append(',').append(dest.longitude).append('|');
        }
        return sb.toString();
    }

    static JSONObject buildRequestPayload(LatLng origin, List<LatLng> destinations, String travelMode) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("origin", DirectionFinder.toLatLngJson(origin));
        JSONArray destArray = new JSONArray();
        for (LatLng point : destinations) {
            destArray.put(DirectionFinder.toLatLngJson(point));
        }
        payload.put("destinations", destArray);
        payload.put("travelMode", travelMode);
        return payload;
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
                Log.w(TAG, "Route Matrix proxy rejected request with HTTP " + code + "; latching key.");
                return null;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Route Matrix proxy HTTP status: " + code);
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

    /**
     * Routes API computeRouteMatrix returns an array whose elements may be out of order.
     * Map each result back using destinationIndex so alignment with destinationMarkers holds.
     */
    @VisibleForTesting
    static List<Route> parseRouteMatrixResponse(String data, int destinationCount) throws JSONException {
        List<Route> routes = new ArrayList<>(Collections.nCopies(destinationCount, null));
        JSONArray elements = new JSONArray(data);
        for (int i = 0; i < elements.length(); i++) {
            JSONObject element = elements.getJSONObject(i);
            int destinationIndex = element.optInt("destinationIndex", -1);
            if (destinationIndex < 0 || destinationIndex >= destinationCount) {
                continue;
            }
            if (!"ROUTE_EXISTS".equals(element.optString("condition"))) {
                continue;
            }
            JSONObject status = element.optJSONObject("status");
            if (status != null && status.optInt("code", 0) != 0) {
                continue;
            }
            int distanceMeters = element.optInt("distanceMeters", 0);
            int durationSeconds = DirectionFinder.parseDurationSeconds(element.optString("duration", "0s"));
            Route route = new Route();
            route.distance = new Distance(DirectionFinder.formatDistanceMeters(distanceMeters), distanceMeters);
            route.duration = new Duration(DirectionFinder.formatDurationSeconds(durationSeconds), durationSeconds);
            routes.set(destinationIndex, route);
        }
        return routes;
    }
}
