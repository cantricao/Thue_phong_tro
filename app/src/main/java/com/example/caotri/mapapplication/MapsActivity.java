package com.example.caotri.mapapplication;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapsApiSettings;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MapsActivity extends AppCompatActivity implements
        OnMapReadyCallback,
        GoogleMap.InfoWindowAdapter,
        GoogleMap.OnInfoWindowClickListener,
        MatrixFinderListener,
        GeocodingListener,
        DirectionFinderListener {

    private interface LocationCallback {
        void onLocationResult(@Nullable Location location);
    }

    private static final int MATRIX_BATCH_SIZE = 23;
    public static final int RESULT_SHOW_DIRECTIONS = 2;

    private GoogleMap mMap;
    private final List<Marker> destinationMarkers = new ArrayList<>();
    private final Map<Marker, InfoLocation> markerInfoMap = new HashMap<>();
    private final List<MatrixFinder> activeMatrixFinders = new ArrayList<>();
    private final ExecutorService locationExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private List<InfoLocation> pendingLocations;
    private List<Polyline> polylinePaths;
    private Location mLastLocation;
    private InfoLocation details;
    private ProgressBar progressBar;
    private int activeRequests = 0;
    private boolean permissionFlowStartedThisLaunch = false;

    private Geocoding geocodingTask;
    private DirectionFinder directionFinderTask;

    private final ActivityResultLauncher<Intent> detailLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_SHOW_DIRECTIONS) {
                    requestDirections();
                }
            }
    );

    private final ActivityResultLauncher<String[]> locationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            grants -> {
                boolean anyGranted = hasAnyLocationPermission(grants);
                if (anyGranted) {
                    enableMyLocationIfPermitted();
                } else if (shouldPromptOpenSettings(false, shouldShowLocationRationale())) {
                    showOpenSettingsDialog();
                } else {
                    Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show();
                }
            }
    );

    @VisibleForTesting
    static boolean shouldPromptOpenSettings(boolean anyGranted, boolean shouldShowRationale) {
        return !anyGranted && !shouldShowRationale;
    }

    @VisibleForTesting
    static boolean hasAnyLocationPermission(@Nullable Map<String, Boolean> grants) {
        if (grants == null || grants.isEmpty()) {
            return false;
        }
        return Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_FINE_LOCATION))
                || Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_COARSE_LOCATION));
    }

    @VisibleForTesting
    @Nullable
    static Location selectBestLocation(@Nullable Location gpsLoc, @Nullable Location netLoc) {
        if (gpsLoc != null && netLoc != null) {
            // Smaller accuracy radius (in meters) indicates a more accurate fix.
            return gpsLoc.getAccuracy() <= netLoc.getAccuracy() ? gpsLoc : netLoc;
        }
        return gpsLoc != null ? gpsLoc : netLoc;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maps);

        progressBar = findViewById(R.id.progress_bar);

        // Register Google Maps Platform usage attribution ID before initializing the map.
        MapsApiSettings.addInternalUsageAttributionId(getApplicationContext(), "gmp_git_agentskills_v1");

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        if (!isApiKeyConfigured()) {
            Toast.makeText(this, R.string.missing_api_key, Toast.LENGTH_LONG).show();
        }

        geocodingTask = new Geocoding(this);
        geocodingTask.execute();
    }

    @Override
    protected void onDestroy() {
        locationExecutor.shutdownNow();
        if (geocodingTask != null) {
            geocodingTask.cancel();
        }
        if (directionFinderTask != null) {
            directionFinderTask.cancel();
        }
        for (MatrixFinder finder : activeMatrixFinders) {
            finder.cancel();
        }
        activeMatrixFinders.clear();
        super.onDestroy();
    }

    private boolean isApiKeyConfigured() {
        String key = BuildConfig.MAPS_API_KEY;
        return key != null && !key.trim().isEmpty() && !"DEFAULT_API_KEY".equals(key.trim());
    }

    private void showLoading() {
        activeRequests++;
        if (progressBar != null) {
            progressBar.setVisibility(View.VISIBLE);
        }
    }

    private void hideLoading() {
        activeRequests = Math.max(0, activeRequests - 1);
        if (progressBar != null && activeRequests == 0) {
            progressBar.setVisibility(View.GONE);
        }
    }

    public void onFabClick(View v) {
        if (destinationMarkers.isEmpty()) {
            Toast.makeText(this, R.string.geocoding_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasFineOrCoarsePermission()) {
            requestLocationWithRationale();
            return;
        }
        if (mLastLocation != null) {
            launchMatrixFinders(mLastLocation);
            return;
        }
        loadLastLocationAsync(location -> {
            if (location == null) {
                Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show();
                return;
            }
            mLastLocation = location;
            launchMatrixFinders(location);
        });
    }

    private void launchMatrixFinders(@NonNull Location origin) {
        // Snapshot LatLng coordinates on the main thread before invoking background tasks.
        List<LatLng> allPositions = new ArrayList<>(destinationMarkers.size());
        for (Marker marker : destinationMarkers) {
            allPositions.add(marker.getPosition());
        }
        int size = allPositions.size();
        for (int i = 0; i < size; i += MATRIX_BATCH_SIZE) {
            int end = Math.min(i + MATRIX_BATCH_SIZE, size);
            MatrixFinder finder = new MatrixFinder(this, origin, allPositions.subList(i, end), i);
            activeMatrixFinders.add(finder);
            finder.execute();
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        mMap.setInfoWindowAdapter(this);
        mMap.setOnInfoWindowClickListener(this);

        if (pendingLocations != null) {
            addLocationMarkers(pendingLocations);
            pendingLocations = null;
        }

        if (hasFineOrCoarsePermission()) {
            enableMyLocationIfPermitted();
        } else if (!permissionFlowStartedThisLaunch) {
            permissionFlowStartedThisLaunch = true;
            requestLocationWithRationale();
        }
    }

    private boolean hasFinePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasCoarsePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasFineOrCoarsePermission() {
        return hasFinePermission() || hasCoarsePermission();
    }

    private boolean shouldShowLocationRationale() {
        return ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_FINE_LOCATION)
                || ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    private void launchLocationPermissionPrompt() {
        locationPermissionLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        });
    }

    private void requestLocationWithRationale() {
        if (shouldShowLocationRationale()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.location_rationale_title)
                    .setMessage(R.string.location_rationale_message)
                    .setPositiveButton(R.string.allow, (dialog, which) -> launchLocationPermissionPrompt())
                    .setNegativeButton(R.string.cancel, (dialog, which) ->
                            Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show())
                    .show();
        } else {
            launchLocationPermissionPrompt();
        }
    }

    private void showOpenSettingsDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.location_denied_title)
                .setMessage(R.string.location_denied_message)
                .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                    Intent settingsIntent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    settingsIntent.setData(Uri.fromParts("package", getPackageName(), null));
                    startActivity(settingsIntent);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void enableMyLocationIfPermitted() {
        if (mMap == null || !hasFineOrCoarsePermission()) {
            return;
        }
        try {
            mMap.setMyLocationEnabled(true);
        } catch (SecurityException e) {
            return;
        }
        loadLastLocationAsync(location -> {
            mLastLocation = location;
            if (location != null && mMap != null) {
                LatLng userLatLng = new LatLng(location.getLatitude(), location.getLongitude());
                CameraPosition cameraPosition = new CameraPosition.Builder()
                        .target(userLatLng)
                        .zoom(12)
                        .build();
                mMap.animateCamera(CameraUpdateFactory.newCameraPosition(cameraPosition));
            }
        });
    }

    /**
     * Queries LocationManager Binder IPC off the main thread to eliminate ANR risk
     * during system_server contention, posting the result back onto the main Looper.
     */
    private void loadLastLocationAsync(@NonNull LocationCallback callback) {
        boolean hasFine = hasFinePermission();
        boolean hasCoarse = hasCoarsePermission();
        if (!hasFine && !hasCoarse) {
            callback.onLocationResult(null);
            return;
        }
        Context appContext = getApplicationContext();
        locationExecutor.execute(() -> {
            Location resolved = readLastKnownLocation(appContext, hasFine, hasCoarse);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                callback.onLocationResult(resolved);
            });
        });
    }

    @Nullable
    private static Location readLastKnownLocation(Context context, boolean hasFine, boolean hasCoarse) {
        LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            return null;
        }
        Location gpsLoc = null;
        Location netLoc = null;
        // Guard GPS_PROVIDER and NETWORK_PROVIDER separately so coarse-only grants still fall back to network.
        if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            try {
                gpsLoc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            } catch (SecurityException ignored) {
                gpsLoc = null;
            }
        }
        if (hasCoarse && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            try {
                netLoc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            } catch (SecurityException ignored) {
                netLoc = null;
            }
        }
        return selectBestLocation(gpsLoc, netLoc);
    }

    @Override
    public View getInfoWindow(@NonNull Marker marker) {
        return prepareInfoView(marker);
    }

    @Override
    public View getInfoContents(@NonNull Marker marker) {
        return null;
    }

    private View prepareInfoView(final Marker marker) {
        LinearLayout infoView = new LinearLayout(this);
        infoView.setOrientation(LinearLayout.HORIZONTAL);
        infoView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        infoView.setBackgroundColor(Color.WHITE);
        int padding = (int) (8 * getResources().getDisplayMetrics().density);
        infoView.setPadding(padding, padding, padding, padding);

        ImageView infoImageView = new ImageView(this);
        Drawable drawable = ContextCompat.getDrawable(this, android.R.drawable.ic_dialog_map);
        infoImageView.setImageDrawable(drawable);
        infoView.addView(infoImageView);

        LinearLayout subInfoView = new LinearLayout(this);
        subInfoView.setOrientation(LinearLayout.VERTICAL);
        subInfoView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView subInfoTitle = new TextView(this);
        subInfoTitle.setText(marker.getTitle());
        TextView subInfoSnippet = new TextView(this);
        subInfoSnippet.setText(marker.getSnippet());

        subInfoView.addView(subInfoTitle);
        subInfoView.addView(subInfoSnippet);
        infoView.addView(subInfoView);

        return infoView;
    }

    @Override
    public void onMatrixFinderStart() {
        showLoading();
    }

    @Override
    public void onMatrixFinderSuccess(List<Route> routes, int offset) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        hideLoading();
        if (routes == null || routes.isEmpty()) {
            Toast.makeText(this, R.string.matrix_empty, Toast.LENGTH_LONG).show();
            return;
        }
        for (int i = 0; i < routes.size(); i++) {
            Route route = routes.get(i);
            int markerIndex = i + offset;
            if (route == null || route.distance == null || route.duration == null
                    || markerIndex >= destinationMarkers.size()) {
                continue;
            }
            String snippet = "Distance: " + route.distance.text + "\nDuration: " + route.duration.text;
            InfoLocation info = markerInfoMap.get(destinationMarkers.get(markerIndex));
            if (info != null) {
                info.setRoute(snippet);
            }
        }
    }

    @Override
    public void onGeocodingStart() {
        showLoading();
    }

    @Override
    public void onGeocodingSuccess(ArrayList<InfoLocation> infoLocations) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        hideLoading();
        if (infoLocations == null || infoLocations.isEmpty()) {
            Toast.makeText(this, R.string.geocoding_empty, Toast.LENGTH_LONG).show();
            return;
        }
        if (mMap == null) {
            pendingLocations = new ArrayList<>(infoLocations);
            return;
        }
        addLocationMarkers(infoLocations);
    }

    private void addLocationMarkers(List<InfoLocation> infoLocations) {
        if (mMap == null) {
            return;
        }
        for (InfoLocation infoLocation : infoLocations) {
            if (infoLocation == null || infoLocation.getLatLng() == null) {
                continue;
            }
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .title(infoLocation.getTitle())
                    .position(infoLocation.getLatLng())
                    .snippet(infoLocation.getCost()));
            if (marker != null) {
                destinationMarkers.add(marker);
                markerInfoMap.put(marker, infoLocation);
            }
        }
    }

    @Override
    public void onInfoWindowClick(@NonNull Marker marker) {
        details = markerInfoMap.get(marker);
        if (details == null) {
            return;
        }
        if (mLastLocation != null) {
            details.setLocation(mLastLocation.getLatitude() + "," + mLastLocation.getLongitude());
        }
        Intent intent = new Intent(this, DetailLocation.class);
        intent.putExtra("details", details);
        detailLauncher.launch(intent);
    }

    private void requestDirections() {
        if (details == null || details.getLatLng() == null || details.getLocation() == null) {
            Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        String destination = details.getLatLng().latitude + "," + details.getLatLng().longitude;
        String origin = details.getLocation();
        if (directionFinderTask != null) {
            directionFinderTask.cancel();
        }
        directionFinderTask = new DirectionFinder(this, origin, destination);
        directionFinderTask.execute();
    }

    @Override
    public void onDirectionFinderStart() {
        showLoading();
        if (polylinePaths != null) {
            for (Polyline polylinePath : polylinePaths) {
                polylinePath.remove();
            }
            polylinePaths = null;
        }
    }

    @Override
    public void onDirectionFinderSuccess(List<Route> routes) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        hideLoading();
        if (mMap == null || routes == null || routes.isEmpty()) {
            Toast.makeText(this, R.string.direction_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        polylinePaths = new ArrayList<>();
        PolylineOptions polylineOptions = new PolylineOptions()
                .geodesic(true)
                .color(Color.BLUE)
                .width(10);
        for (Route route : routes) {
            if (route != null && route.points != null) {
                polylineOptions.addAll(route.points);
            }
        }
        if (!polylineOptions.getPoints().isEmpty()) {
            polylinePaths.add(mMap.addPolyline(polylineOptions));
        }
    }
}
