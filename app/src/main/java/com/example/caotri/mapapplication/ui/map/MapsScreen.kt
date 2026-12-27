package com.example.caotri.mapapplication.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.locationbutton.compose.LocationButton
import androidx.core.locationbutton.compose.LocationButtonTextType
import com.example.caotri.mapapplication.R
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MarkerInfoWindow
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState

/**
 * Intentionally NOT annotated @Immutable because it holds List collections;
 * Strong Skipping Mode compares list references in O(1) via ===.
 */
data class MapsUiState(
    val listings: List<ListingItem> = emptyList(),
    val polylinePoints: List<LatLng> = emptyList(),
    val isMyLocationEnabled: Boolean = false,
    val hasPreciseLocation: Boolean = false,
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
    val zoom: Float = 12f,
    val requestId: Int = 0
)

enum class PermissionDialogState {
    NONE,
    RATIONALE,
    OPEN_SETTINGS
}

/**
 * Compose replacement for activity_maps.xml (CoordinatorLayout + SupportMapFragment + FAB + ProgressBar).
 * Renders GoogleMap edge-to-edge using Scaffold innerPadding as map contentPadding so controls and
 * attribution remain legible outside system bars while the map canvas spans full screen.
 * Uses the Android 17+ Jetpack LocationButton for session-based precise location access.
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
    val cameraPositionState = rememberCameraPositionState()
    val mapProperties = remember(state.isMyLocationEnabled) {
        MapProperties(isMyLocationEnabled = state.isMyLocationEnabled)
    }
    val mapUiSettings = remember(state.isMyLocationEnabled) {
        MapUiSettings(myLocationButtonEnabled = state.isMyLocationEnabled)
    }

    LaunchedEffect(state.cameraTarget) {
        val target = state.cameraTarget ?: return@LaunchedEffect
        cameraPositionState.animate(
            update = CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(target.latitude, target.longitude))
                    .zoom(target.zoom)
                    .build()
            )
        )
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
        ) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = cameraPositionState,
                properties = mapProperties,
                uiSettings = mapUiSettings,
                contentPadding = innerPadding
            ) {
                state.listings.forEach { listing ->
                    key(listing.index) {
                        val markerState = rememberUpdatedMarkerState(
                            position = LatLng(listing.latitude, listing.longitude)
                        )
                        MarkerInfoWindow(
                            state = markerState,
                            title = listing.title,
                            snippet = listing.cost,
                            onInfoWindowClick = { onListingSelected(listing) }
                        ) {
                            ListingInfoWindow(
                                title = listing.title,
                                cost = listing.cost
                            )
                        }
                    }
                }

                if (state.polylinePoints.isNotEmpty()) {
                    Polyline(
                        points = state.polylinePoints,
                        geodesic = true,
                        color = Color.Blue,
                        width = 10f
                    )
                }
            }

            if (!state.hasPreciseLocation) {
                LocationButton(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 16.dp,
                            bottom = innerPadding.calculateBottomPadding() + 16.dp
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
        PermissionDialogState.RATIONALE -> {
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
private fun ListingInfoWindow(
    title: String,
    cost: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(color = Color.White, shape = RoundedCornerShape(6.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(android.R.drawable.ic_dialog_map),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = title,
                color = Color.Black,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium
            )
            if (cost.isNotEmpty()) {
                Text(
                    text = cost,
                    color = Color.DarkGray,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
