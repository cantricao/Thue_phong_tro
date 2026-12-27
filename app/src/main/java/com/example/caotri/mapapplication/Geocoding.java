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
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads rental listings and geocodes addresses through the backend proxy (POST /api/geocode -> Geocoding API v4),
 * keeping server-side API keys completely off the Android APK.
 */
public class Geocoding {
    private static final String TAG = "Geocoding";
    private static final String LISTINGS_URL = "https://thuephongtro.com";
    private static final int TIMEOUT_MS = 5_000;
    private static final Set<String> FAILED_ADDRESS_KEYS = ConcurrentHashMap.newKeySet();

    private final GeocodingListener listener;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public Geocoding(GeocodingListener listener) {
        this.listener = listener;
    }

    public void execute() {
        listener.onGeocodingStart();
        String baseUrl = DirectionFinder.getProxyBaseUrl();
        if (baseUrl == null) {
            Log.w(TAG, "Skipping Geocoding request: missing ROUTES_PROXY_BASE_URL.");
            listener.onGeocodingSuccess(new ArrayList<>());
            executor.shutdown();
            return;
        }
        executor.execute(() -> {
            ArrayList<InfoLocation> infoLocations = loadAndGeocodeListings(baseUrl);
            mainHandler.post(() -> listener.onGeocodingSuccess(infoLocations));
            executor.shutdown();
        });
    }

    public void cancel() {
        executor.shutdownNow();
    }

    @VisibleForTesting
    static void clearFailedAddressLatch() {
        FAILED_ADDRESS_KEYS.clear();
    }

    private ArrayList<InfoLocation> loadAndGeocodeListings(String baseUrl) {
        ArrayList<InfoLocation> results = new ArrayList<>();
        try {
            Document tphcm = Jsoup.connect(LISTINGS_URL)
                    .timeout(TIMEOUT_MS)
                    .get();
            Elements listingElements = tphcm.getElementsByClass("d2");
            for (Element ele : listingElements) {
                Element linkEl = ele.select("a").first();
                if (linkEl == null) {
                    continue;
                }
                String href = linkEl.absUrl("href");
                if (href.isEmpty()) {
                    href = LISTINGS_URL + linkEl.attr("href");
                }
                Document detailDoc = Jsoup.connect(href)
                        .timeout(TIMEOUT_MS)
                        .ignoreHttpErrors(true)
                        .get();
                Elements boldTags = detailDoc.select("b");
                Elements italicTags = detailDoc.select("i");
                Element costEl = detailDoc.getElementsByClass("r").first();
                Element detailEl = detailDoc.getElementsByClass("chitiet").first();
                if (boldTags.size() <= 7
                        || italicTags.size() <= 2
                        || costEl == null
                        || detailEl == null
                        || !detailDoc.getElementsByClass("divms").isEmpty()) {
                    continue;
                }
                InfoLocation infoLocation = new InfoLocation(
                        detailDoc.title(),
                        costEl.text(),
                        italicTags.get(2).text(),
                        boldTags.get(7).text(),
                        detailEl.text()
                );
                infoLocation.setUrl(href);
                InfoLocation geocoded = findLocation(baseUrl, infoLocation);
                if (geocoded != null) {
                    results.add(geocoded);
                }
            }
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Failed to load or geocode listings", e);
        }
        return results;
    }

    @Nullable
    private InfoLocation findLocation(String baseUrl, InfoLocation infoLocation) throws IOException, JSONException {
        String address = infoLocation.getAddress();
        if (address == null) {
            return null;
        }
        String trimmed = address.trim();
        if (trimmed.isEmpty() || FAILED_ADDRESS_KEYS.contains(trimmed)) {
            return null;
        }
        JSONObject payload = new JSONObject();
        payload.put("address", trimmed);

        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/geocode");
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
                FAILED_ADDRESS_KEYS.add(trimmed);
                Log.w(TAG, "Geocode proxy rejected address with HTTP " + code + "; latching key.");
                return null;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Geocode proxy HTTP status: " + code);
                return null;
            }
            StringBuilder buffer = new StringBuilder();
            try (InputStream is = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    buffer.append(line).append('\n');
                }
            }
            return applyGeocodeResponse(infoLocation, buffer.toString()) ? infoLocation : null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @VisibleForTesting
    static boolean applyGeocodeResponse(InfoLocation infoLocation, String json) throws JSONException {
        JSONObject jsonData = new JSONObject(json);
        JSONArray jsonResults = jsonData.optJSONArray("results");
        if (jsonResults == null || jsonResults.length() == 0) {
            return false;
        }
        JSONObject jsonResult = jsonResults.getJSONObject(0);
        JSONObject jsonLocation = jsonResult.optJSONObject("location");
        if (jsonLocation == null
                || !jsonLocation.has("latitude")
                || !jsonLocation.has("longitude")) {
            return false;
        }
        infoLocation.setLatLng(new LatLng(jsonLocation.getDouble("latitude"), jsonLocation.getDouble("longitude")));
        infoLocation.setFormat_address(jsonResult.optString("formattedAddress"));
        return true;
    }
}
