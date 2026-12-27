package com.example.caotri.mapapplication;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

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
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Geocoding {
    private static final String TAG = "Geocoding";
    // NOTE: Avoid shipping Geocoding web-service API keys in production APKs.
    // Call the Geocoding API from a backend service instead.
    private static final String GEOCODING_URL_API = "https://maps.googleapis.com/maps/api/geocode/json?address=";
    private static final String LISTINGS_URL = "https://thuephongtro.com";
    private static final int TIMEOUT_MS = 5_000;

    private final GeocodingListener listener;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public Geocoding(GeocodingListener listener) {
        this.listener = listener;
    }

    public void execute() {
        listener.onGeocodingStart();
        if (!hasConfiguredApiKey()) {
            Log.w(TAG, "Skipping Geocoding request: missing MAPS_API_KEY.");
            listener.onGeocodingSuccess(new ArrayList<>());
            executor.shutdown();
            return;
        }
        executor.execute(() -> {
            ArrayList<InfoLocation> infoLocations = loadAndGeocodeListings();
            mainHandler.post(() -> listener.onGeocodingSuccess(infoLocations));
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

    private ArrayList<InfoLocation> loadAndGeocodeListings() {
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
                // Call findLocation once per listing instead of twice to avoid doubling API quota usage.
                InfoLocation geocoded = findLocation(infoLocation);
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
    private InfoLocation findLocation(InfoLocation infoLocation) throws IOException, JSONException {
        if (infoLocation.getAddress() == null || infoLocation.getAddress().trim().isEmpty()) {
            return null;
        }
        String link = GEOCODING_URL_API
                + URLEncoder.encode(infoLocation.getAddress(), StandardCharsets.UTF_8.name())
                + "&key=" + BuildConfig.MAPS_API_KEY;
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
                Log.w(TAG, "Geocoding HTTP status: " + code);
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
            JSONObject jsonData = new JSONObject(buffer.toString());
            if (!"OK".equals(jsonData.optString("status"))) {
                return null;
            }
            JSONArray jsonResults = jsonData.optJSONArray("results");
            if (jsonResults == null || jsonResults.length() == 0) {
                return null;
            }
            JSONObject jsonResult = jsonResults.getJSONObject(0);
            JSONObject jsonGeometry = jsonResult.getJSONObject("geometry");
            JSONObject jsonLocation = jsonGeometry.getJSONObject("location");
            infoLocation.setLatLng(new LatLng(jsonLocation.getDouble("lat"), jsonLocation.getDouble("lng")));
            infoLocation.setFormat_address(jsonResult.optString("formatted_address"));
            return infoLocation;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
