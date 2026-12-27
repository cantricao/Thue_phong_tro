package com.example.caotri.mapapplication;

import android.location.Location;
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

public class MatrixFinder {
    private static final String TAG = "MatrixFinder";
    // NOTE: Legacy Distance Matrix API endpoint. Migrate to Routes API
    // (POST https://routes.googleapis.com/distanceMatrix/v2:computeRouteMatrix)
    // behind a server-side proxy for production apps so API keys are never shipped inside APKs.
    private static final String MATRIX_URL_API = "https://maps.googleapis.com/maps/api/distancematrix/json?origins=";
    private static final int TIMEOUT_MS = 10_000;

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
        if (!hasConfiguredApiKey() || origin == null || destinations.isEmpty()) {
            Log.w(TAG, "Skipping Distance Matrix request: missing MAPS_API_KEY, origin, or destinations.");
            listener.onMatrixFinderSuccess(Collections.emptyList(), offset);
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
                Log.e(TAG, "Failed to fetch or parse distance matrix", e);
            }
            List<Route> finalRoutes = routes;
            mainHandler.post(() -> listener.onMatrixFinderSuccess(finalRoutes, offset));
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
        String sOrigin = origin.getLatitude() + "," + origin.getLongitude();
        String urlOrigin = URLEncoder.encode(sOrigin, StandardCharsets.UTF_8.name());
        StringBuilder sDestination = new StringBuilder();
        for (int i = 0; i < destinations.size(); i++) {
            if (i > 0) {
                sDestination.append('|');
            }
            LatLng point = destinations.get(i);
            sDestination.append(point.latitude).append(',').append(point.longitude);
        }
        String urlDestination = URLEncoder.encode(sDestination.toString(), StandardCharsets.UTF_8.name());
        return MATRIX_URL_API + urlOrigin + "&destinations=" + urlDestination + "&key=" + BuildConfig.MAPS_API_KEY;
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
                Log.w(TAG, "Distance Matrix HTTP status: " + code);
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
        JSONArray jsonRows = jsonData.optJSONArray("rows");
        if (jsonRows == null || jsonRows.length() == 0) {
            return routes;
        }
        JSONObject jsonRow = jsonRows.getJSONObject(0);
        JSONArray jsonElements = jsonRow.optJSONArray("elements");
        if (jsonElements == null) {
            return routes;
        }
        for (int i = 0; i < jsonElements.length(); i++) {
            JSONObject jsonRoute = jsonElements.getJSONObject(i);
            if (!"OK".equals(jsonRoute.optString("status"))) {
                // Keep index alignment with destinations list when a single element fails.
                routes.add(null);
                continue;
            }
            Route route = new Route();
            JSONObject jsonDuration = jsonRoute.getJSONObject("duration");
            JSONObject jsonDistance = jsonRoute.getJSONObject("distance");
            route.distance = new Distance(jsonDistance.getString("text"), jsonDistance.getInt("value"));
            route.duration = new Duration(jsonDuration.getString("text"), jsonDuration.getInt("value"));
            routes.add(route);
        }
        return routes;
    }
}
