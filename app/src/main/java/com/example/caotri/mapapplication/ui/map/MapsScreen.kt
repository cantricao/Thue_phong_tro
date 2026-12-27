package com.example.caotri.mapapplication.ui.map

import android.location.Location
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.locationbutton.compose.LocationButton
import androidx.core.locationbutton.compose.LocationButtonTextType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.caotri.mapapplication.BuildConfig
import com.example.caotri.mapapplication.GeoPoint
import com.example.caotri.mapapplication.R
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val LISTINGS_SOURCE_ID = "listings-source"
private const val LISTINGS_LAYER_ID = "listings-layer"
private const val ROUTE_SOURCE_ID = "route-source"
private const val ROUTE_LAYER_ID = "route-layer"
private const val PROP_LISTING_INDEX = "listing_index"

// Default camera center: Ho Chi Minh City (matches thuephongtro.com listings).
private val DEFAULT_CAMERA_TARGET = LatLng(10.7769, 106.7009)
private const val DEFAULT_CAMERA_ZOOM = 12.0

/**
 * Intentionally NOT annotated @Immutable because it holds List collections;
 * Strong Skipping Mode compares list references in O(1) via ===.
 */
data class MapsUiState(
    val listings: List<ListingItem> = emptyList(),
    val polylinePoints: List<GeoPoint> = emptyList(),
    val isMyLocationEnabled: Boolean = false,
    val hasPreciseLocation: Boolean = false,
    val lastLocation: Location? = null,
    val isLoading: Boolean = false,
    val cameraTarget: CameraTarget? = null,
    val permissionDialog: PermissionDialogState = PermissionDialogState.NONE
)

data class ListingItem(
    val index: Int,
    val title: String,
    val cost: String,
    val areas: String,
    val formattedAddress: String,
    val address: String,
    val detail: String,
    val shareUrl: String?,
    val latitude: Double,
    val longitude: Double,
    val routeDetail: String? = null
)

data class CameraTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double = 13.0,
    val requestId: Int = 0
)

enum class PermissionDialogState {
    NONE,
    RATIONALE,
    ROUTING_DISCLOSURE,
    OPEN_SETTINGS
}

/**
 * Free, open-source MapLibre Native screen powered by OpenFreeMap (or self-hosted Protomaps/PMTiles)
 * vector tiles via BuildConfig.MAP_STYLE_URL — zero Google Maps SDK or paid API keys required.
 * Renders edge-to-edge while adjusting MapLibre compass, logo, and required OSM attribution margins
 * outside system bars, and keeps the Android 17+ Jetpack LocationButton for session-based precise location.
 */
@Composable
fun MapsScreen(
    state: MapsUiState,
    onFabClick: () -> Unit,
    onListingSelected: (ListingItem) -> Unit,
    onLocationButtonResult: (Boolean) -> Unit,
    onLocationButtonError: (Throwable) -> Unit,
    onAllowPermission: () -> Unit,
    onDismissDialog: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    val currentListings by rememberUpdatedState(state.listings)
    var selectedListing by remember { mutableStateOf<ListingItem?>(null) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleRef by remember { mutableStateOf<Style?>(null) }

    val mapView = remember(context) {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Sync MapLibre sources & layers whenever style loads or listings/route change.
    LaunchedEffect(styleRef, state.listings) {
        val style = styleRef ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>(LISTINGS_SOURCE_ID) ?: return@LaunchedEffect
        val features = state.listings.map { item ->
            Feature.fromGeometry(Point.fromLngLat(item.longitude, item.latitude)).apply {
                addNumberProperty(PROP_LISTING_INDEX, item.index)
            }
        }
        source.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    LaunchedEffect(styleRef, state.polylinePoints) {
        val style = styleRef ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE_ID) ?: return@LaunchedEffect
        if (state.polylinePoints.size >= 2) {
            val coords = state.polylinePoints.map { Point.fromLngLat(it.longitude, it.latitude) }
            source.setGeoJson(LineString.fromLngLats(coords))
        } else {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        }
    }

    LaunchedEffect(mapRef, state.cameraTarget) {
        val map = mapRef ?: return@LaunchedEffect
        val target = state.cameraTarget ?: return@LaunchedEffect
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(target.latitude, target.longitude))
                    .zoom(target.zoom)
                    .build()
            )
        )
    }

    LaunchedEffect(mapRef, styleRef, state.isMyLocationEnabled, state.lastLocation) {
        val map = mapRef ?: return@LaunchedEffect
        val style = styleRef ?: return@LaunchedEffect
        val locationComponent = map.locationComponent
        if (state.isMyLocationEnabled) {
            try {
                if (!locationComponent.isLocationComponentActivated) {
                    val options = LocationComponentActivationOptions.builder(context, style)
                        .useDefaultLocationEngine(false)
                        .build()
                    locationComponent.activateLocationComponent(options)
                    locationComponent.renderMode = RenderMode.COMPASS
                }
                locationComponent.isLocationComponentEnabled = true
                state.lastLocation?.let { locationComponent.forceLocationUpdate(it) }
            } catch (_: SecurityException) {
                // Permission revoked mid-session; onResume() will reconcile UI state.
            }
        } else if (locationComponent.isLocationComponentActivated) {
            locationComponent.isLocationComponentEnabled = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(
                onClick = onFabClick,
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ) {
                Icon(
                    painter = painterResource(android.R.drawable.ic_dialog_map),
                    contentDescription = stringResource(R.string.khoang_cach)
                )
            }
        }
    ) { innerPadding ->
        val leftMarginPx = with(density) { (innerPadding.calculateLeftPadding(layoutDirection) + 12.dp).roundToPx() }
        val topMarginPx = with(density) { (innerPadding.calculateTopPadding() + 12.dp).roundToPx() }
        val rightMarginPx = with(density) { (innerPadding.calculateRightPadding(layoutDirection) + 12.dp).roundToPx() }
        val bottomMarginPx = with(density) { (innerPadding.calculateBottomPadding() + 12.dp).roundToPx() }

        LaunchedEffect(mapRef, leftMarginPx, topMarginPx, rightMarginPx, bottomMarginPx) {
            val map = mapRef ?: return@LaunchedEffect
            map.uiSettings.apply {
                // Keep OSM attribution & MapLibre logo clear of system bars and floating buttons.
                setCompassMargins(leftMarginPx, topMarginPx, rightMarginPx, bottomMarginPx)
                setLogoMargins(leftMarginPx, topMarginPx, rightMarginPx, bottomMarginPx)
                setAttributionMargins(leftMarginPx, topMarginPx, rightMarginPx, bottomMarginPx)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    mapView.apply {
                        getMapAsync { map ->
                            mapRef = map
                            map.cameraPosition = CameraPosition.Builder()
                                .target(DEFAULT_CAMERA_TARGET)
                                .zoom(DEFAULT_CAMERA_ZOOM)
                                .build()
                            map.addOnMapClickListener { point ->
                                val screenPoint = map.projection.toScreenLocation(point)
                                val hits = map.queryRenderedFeatures(screenPoint, LISTINGS_LAYER_ID)
                                val tappedIndex = hits.firstOrNull()
                                    ?.getNumberProperty(PROP_LISTING_INDEX)
                                    ?.toInt()
                                selectedListing = tappedIndex?.let { idx ->
                                    currentListings.firstOrNull { it.index == idx }
                                }
                                tappedIndex != null
                            }
                            map.setStyle(BuildConfig.MAP_STYLE_URL) { loadedStyle ->
                                loadedStyle.addSource(GeoJsonSource(ROUTE_SOURCE_ID))
                                loadedStyle.addLayer(
                                    LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
                                        lineColor("#1565C0"),
                                        lineWidth(5f),
                                        lineCap(Property.LINE_CAP_ROUND),
                                        lineJoin(Property.LINE_JOIN_ROUND)
                                    )
                                )
                                loadedStyle.addSource(GeoJsonSource(LISTINGS_SOURCE_ID))
                                loadedStyle.addLayer(
                                    CircleLayer(LISTINGS_LAYER_ID, LISTINGS_SOURCE_ID).withProperties(
                                        circleColor("#008000"),
                                        circleRadius(9f),
                                        circleStrokeColor("#FFFFFF"),
                                        circleStrokeWidth(2.5f)
                                    )
                                )
                                styleRef = loadedStyle
                            }
                        }
                    }
                }
            )

            val activeListing = selectedListing
            if (activeListing != null) {
                ListingPreviewCard(
                    listing = activeListing,
                    onViewDetails = {
                        onListingSelected(activeListing)
                        selectedListing = null
                    },
                    onDismiss = { selectedListing = null },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = 88.dp,
                            bottom = innerPadding.calculateBottomPadding() + if (!state.hasPreciseLocation) 76.dp else 16.dp
                        )
                )
            }

            if (!state.hasPreciseLocation) {
                LocationButton(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 16.dp,
                            bottom = innerPadding.calculateBottomPadding() + 44.dp
                        ),
                    backgroundColor = MaterialTheme.colorScheme.primary,
                    textColor = Color.White,
                    iconTint = Color.White,
                    cornerRadius = 24.dp,
                    pressedCornerRadius = 12.dp,
                    textType = LocationButtonTextType.UsePreciseLocation,
                    clickablePadding = PaddingValues(6.dp),
                    onError = onLocationButtonError,
                    onPermissionResult = onLocationButtonResult
                )
            }

            if (state.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }

    when (state.permissionDialog) {
        PermissionDialogState.NONE -> Unit
        PermissionDialogState.RATIONALE,
        PermissionDialogState.ROUTING_DISCLOSURE -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text(text = stringResource(R.string.location_rationale_title)) },
                text = { Text(text = stringResource(R.string.location_rationale_message)) },
                confirmButton = {
                    TextButton(onClick = onAllowPermission) {
                        Text(text = stringResource(R.string.allow))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text(text = stringResource(R.string.cancel))
                    }
                }
            )
        }
        PermissionDialogState.OPEN_SETTINGS -> {
            AlertDialog(
                onDismissRequest = onDismissDialog,
                title = { Text(text = stringResource(R.string.location_denied_title)) },
                text = { Text(text = stringResource(R.string.location_denied_message)) },
                confirmButton = {
                    TextButton(onClick = onOpenSettings) {
                        Text(text = stringResource(R.string.open_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDialog) {
                        Text(text = stringResource(R.string.cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun ListingPreviewCard(
    listing: ListingItem,
    onViewDetails: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = listing.title,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall
            )
            if (listing.cost.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = listing.cost,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.cancel))
                }
                Button(onClick = onViewDetails) {
                    Text(text = stringResource(R.string.view_details))
                }
            }
        }
    }
}
