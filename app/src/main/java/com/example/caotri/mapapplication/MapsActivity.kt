package com.example.caotri.mapapplication

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.caotri.mapapplication.ui.map.CameraTarget
import com.example.caotri.mapapplication.ui.map.ListingItem
import com.example.caotri.mapapplication.ui.map.MapsUiState
import com.example.caotri.mapapplication.ui.map.PermissionDialogState
import com.example.caotri.mapapplication.ui.navigation.AppNavHost
import com.example.caotri.mapapplication.ui.navigation.ListingDetailRoute
import com.example.caotri.mapapplication.ui.theme.MapAppTheme
import java.util.concurrent.Executors

class MapsActivity :
    ComponentActivity(),
    MatrixFinderListener,
    GeocodingListener,
    DirectionFinderListener {

    private val locationExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeMatrixFinders = mutableListOf<MatrixFinder>()

    private var uiState by mutableStateOf(MapsUiState())
    private var lastLocation: Location? = null
    private var activeRequests = 0
    private var cameraRequestSeq = 0
    private var pendingRoutingAction: (() -> Unit)? = null
    private val disclosurePrefs by lazy {
        getSharedPreferences(DISCLOSURE_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var geocodingTask: Geocoding? = null
    private var directionFinderTask: DirectionFinder? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val anyGranted = hasAnyLocationPermission(grants)
        when {
            anyGranted -> enableMyLocationIfPermitted()
            shouldPromptOpenSettings(false, shouldShowLocationRationale()) -> {
                uiState = uiState.copy(permissionDialog = PermissionDialogState.OPEN_SETTINGS)
            }
            else -> Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MapAppTheme {
                AppNavHost(
                    state = uiState,
                    onFabClick = ::handleFabClick,
                    onLocationButtonResult = ::handleLocationButtonResult,
                    onLocationButtonError = ::handleLocationButtonError,
                    onAllowPermission = {
                        val dialog = uiState.permissionDialog
                        uiState = uiState.copy(permissionDialog = PermissionDialogState.NONE)
                        when (dialog) {
                            PermissionDialogState.RATIONALE -> {
                                markRoutingDisclosureAccepted()
                                launchLocationPermissionPrompt()
                            }
                            PermissionDialogState.ROUTING_DISCLOSURE -> {
                                markRoutingDisclosureAccepted()
                                val action = pendingRoutingAction
                                pendingRoutingAction = null
                                if (hasFineOrCoarsePermission()) {
                                    action?.invoke()
                                } else {
                                    Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
                                }
                            }
                            else -> Unit
                        }
                    },
                    onDismissDialog = {
                        val wasRationaleOrDisclosure =
                            uiState.permissionDialog == PermissionDialogState.RATIONALE ||
                                uiState.permissionDialog == PermissionDialogState.ROUTING_DISCLOSURE
                        pendingRoutingAction = null
                        uiState = uiState.copy(permissionDialog = PermissionDialogState.NONE)
                        if (wasRationaleOrDisclosure) {
                            Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenSettings = {
                        uiState = uiState.copy(permissionDialog = PermissionDialogState.NONE)
                        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", packageName, null)
                        }
                        startActivity(settingsIntent)
                    },
                    onShareListing = ::shareListing,
                    onRequestDirections = ::requestDirections
                )
            }
        }

        // Enable LocationComponent immediately if approximate or session-precise access is already granted;
        // otherwise keep the system LocationButton visible on the map instead of blocking launch.
        if (hasFineOrCoarsePermission()) {
            enableMyLocationIfPermitted()
        }

        geocodingTask = Geocoding(this).also { it.execute() }
    }

    override fun onResume() {
        super.onResume()
        // Re-check permission state because session-based LocationButton grants expire after leaving the app.
        val hasFine = hasFinePermission()
        val hasAny = hasFine || hasCoarsePermission()
        if (uiState.hasPreciseLocation != hasFine || uiState.isMyLocationEnabled != hasAny) {
            uiState = uiState.copy(
                hasPreciseLocation = hasFine,
                isMyLocationEnabled = hasAny,
                lastLocation = if (hasAny) uiState.lastLocation else null
            )
            if (!hasAny) {
                lastLocation = null
            }
        }
    }

    override fun onDestroy() {
        locationExecutor.shutdownNow()
        geocodingTask?.cancel()
        directionFinderTask?.cancel()
        activeMatrixFinders.forEach { it.cancel() }
        activeMatrixFinders.clear()
        super.onDestroy()
    }

    private fun showLoading() {
        activeRequests++
        if (!uiState.isLoading) {
            uiState = uiState.copy(isLoading = true)
        }
    }

    private fun hideLoading() {
        activeRequests = (activeRequests - 1).coerceAtLeast(0)
        if (activeRequests == 0 && uiState.isLoading) {
            uiState = uiState.copy(isLoading = false)
        }
    }

    private fun handleFabClick() {
        if (uiState.listings.isEmpty()) {
            Toast.makeText(this, R.string.geocoding_empty, Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasFineOrCoarsePermission()) {
            requestLocationWithRationale()
            return
        }
        val cached = lastLocation
        if (cached != null) {
            runWithRoutingDisclosure {
                val origin = lastLocation ?: return@runWithRoutingDisclosure
                launchMatrixFinders(origin)
            }
            return
        }
        loadLastLocationAsync { location ->
            if (location == null) {
                Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
                return@loadLastLocationAsync
            }
            lastLocation = location
            uiState = uiState.copy(lastLocation = location)
            runWithRoutingDisclosure {
                val origin = lastLocation ?: return@runWithRoutingDisclosure
                launchMatrixFinders(origin)
            }
        }
    }

    private fun handleLocationButtonResult(granted: Boolean) {
        if (granted) {
            enableMyLocationIfPermitted()
        } else {
            Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleLocationButtonError(error: Throwable) {
        Log.w(TAG, "LocationButton session error: ${error.javaClass.simpleName}")
        Toast.makeText(this, R.string.location_button_error, Toast.LENGTH_SHORT).show()
        if (!hasFineOrCoarsePermission()) {
            requestLocationWithRationale()
        }
    }

    private fun launchMatrixFinders(origin: Location) {
        val allPositions = uiState.listings.map { GeoPoint(it.latitude, it.longitude) }
        var i = 0
        while (i < allPositions.size) {
            val end = (i + MATRIX_BATCH_SIZE).coerceAtMost(allPositions.size)
            val finder = MatrixFinder(this, origin, ArrayList(allPositions.subList(i, end)), i)
            activeMatrixFinders.add(finder)
            finder.execute()
            i += MATRIX_BATCH_SIZE
        }
    }

    private fun hasFinePermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasCoarsePermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasFineOrCoarsePermission(): Boolean = hasFinePermission() || hasCoarsePermission()

    private fun shouldShowLocationRationale(): Boolean {
        return ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun launchLocationPermissionPrompt() {
        // ACCESS_FINE_LOCATION uses onlyForLocationButton, so runtime prompts request approximate location only.
        locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun requestLocationWithRationale() {
        // Always present prominent disclosure (including off-device proxy transmission) before the system prompt.
        uiState = uiState.copy(permissionDialog = PermissionDialogState.RATIONALE)
    }

    private fun hasAcceptedRoutingDisclosure(): Boolean {
        return disclosurePrefs.getBoolean(KEY_ROUTING_DISCLOSURE_ACCEPTED, false)
    }

    private fun markRoutingDisclosureAccepted() {
        disclosurePrefs.edit().putBoolean(KEY_ROUTING_DISCLOSURE_ACCEPTED, true).apply()
    }

    private fun runWithRoutingDisclosure(action: () -> Unit) {
        if (shouldShowRoutingDisclosure(hasFineOrCoarsePermission(), hasAcceptedRoutingDisclosure())) {
            pendingRoutingAction = action
            uiState = uiState.copy(permissionDialog = PermissionDialogState.ROUTING_DISCLOSURE)
            return
        }
        action()
    }

    private fun enableMyLocationIfPermitted() {
        val hasFine = hasFinePermission()
        val hasAny = hasFine || hasCoarsePermission()
        if (!hasAny) {
            return
        }
        uiState = uiState.copy(
            isMyLocationEnabled = true,
            hasPreciseLocation = hasFine
        )
        loadLastLocationAsync { location ->
            lastLocation = location
            if (location != null) {
                cameraRequestSeq++
                uiState = uiState.copy(
                    lastLocation = location,
                    cameraTarget = CameraTarget(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        zoom = 13.0,
                        requestId = cameraRequestSeq
                    )
                )
            }
        }
    }

    /**
     * Queries LocationManager Binder IPC off the main thread to eliminate ANR risk
     * during system_server contention, posting the result back onto the main Looper.
     */
    private fun loadLastLocationAsync(callback: (Location?) -> Unit) {
        val hasFine = hasFinePermission()
        val hasCoarse = hasCoarsePermission()
        if (!hasFine && !hasCoarse) {
            callback(null)
            return
        }
        val appContext = applicationContext
        locationExecutor.execute {
            val resolved = readLastKnownLocation(appContext, hasFine, hasCoarse)
            mainHandler.post {
                if (isFinishing || isDestroyed) {
                    return@post
                }
                callback(resolved)
            }
        }
    }

    private fun shareListing(route: ListingDetailRoute) {
        val shareText = buildString {
            if (route.title.isNotEmpty()) {
                append(route.title)
            }
            val linkOrAddress = route.shareUrl?.takeIf { it.isNotEmpty() } ?: route.formattedAddress
            if (linkOrAddress.isNotEmpty()) {
                if (isNotEmpty()) {
                    append('\n')
                }
                append(linkOrAddress)
            }
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(sendIntent, getString(R.string.share)))
    }

    private fun requestDirections(route: ListingDetailRoute) {
        val currentLoc = lastLocation
        if (currentLoc == null) {
            Toast.makeText(this, R.string.location_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        runWithRoutingDisclosure {
            val freshLoc = lastLocation ?: return@runWithRoutingDisclosure
            val origin = "${freshLoc.latitude},${freshLoc.longitude}"
            val destination = "${route.latitude},${route.longitude}"
            directionFinderTask?.cancel()
            directionFinderTask = DirectionFinder(this, origin, destination).also { it.execute() }
        }
    }

    override fun onMatrixFinderStart() {
        showLoading()
    }

    override fun onMatrixFinderSuccess(routes: MutableList<Route>?, offset: Int) {
        if (isFinishing || isDestroyed) {
            return
        }
        hideLoading()
        if (routes.isNullOrEmpty()) {
            Toast.makeText(this, R.string.matrix_empty, Toast.LENGTH_LONG).show()
            return
        }
        val updated = uiState.listings.toMutableList()
        var changed = false
        for (i in routes.indices) {
            val route = routes[i]
            val index = i + offset
            if (route?.distance == null || route.duration == null || index >= updated.size) {
                continue
            }
            val snippet = "Distance: ${route.distance.text}\nDuration: ${route.duration.text}"
            updated[index] = updated[index].copy(routeDetail = snippet)
            changed = true
        }
        if (changed) {
            uiState = uiState.copy(listings = updated)
        }
    }

    override fun onGeocodingStart() {
        showLoading()
    }

    override fun onGeocodingSuccess(infoLocations: ArrayList<InfoLocation>?) {
        if (isFinishing || isDestroyed) {
            return
        }
        hideLoading()
        if (infoLocations.isNullOrEmpty()) {
            Toast.makeText(this, R.string.geocoding_empty, Toast.LENGTH_LONG).show()
            return
        }
        val items = infoLocations.mapIndexedNotNull { idx, info ->
            val latLng = info?.latLng ?: return@mapIndexedNotNull null
            ListingItem(
                index = idx,
                title = info.title.orEmpty(),
                cost = info.cost.orEmpty(),
                areas = info.areas.orEmpty(),
                formattedAddress = info.format_address.orEmpty(),
                address = info.address.orEmpty(),
                detail = info.detail.orEmpty(),
                shareUrl = info.url,
                latitude = latLng.latitude,
                longitude = latLng.longitude,
                routeDetail = info.route
            )
        }
        uiState = uiState.copy(listings = items)
    }

    override fun onDirectionFinderStart() {
        showLoading()
        if (uiState.polylinePoints.isNotEmpty()) {
            uiState = uiState.copy(polylinePoints = emptyList())
        }
    }

    override fun onDirectionFinderSuccess(routes: MutableList<Route>?) {
        if (isFinishing || isDestroyed) {
            return
        }
        hideLoading()
        if (routes.isNullOrEmpty()) {
            Toast.makeText(this, R.string.direction_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val points = buildList {
            for (route in routes) {
                if (route?.points != null) {
                    addAll(route.points)
                }
            }
        }
        if (points.isNotEmpty()) {
            uiState = uiState.copy(polylinePoints = points)
        }
    }

    companion object {
        private const val TAG = "MapsActivity"
        private const val DISCLOSURE_PREFS_NAME = "location_disclosure_prefs"
        private const val KEY_ROUTING_DISCLOSURE_ACCEPTED = "routing_disclosure_accepted"

        // Safe batch size for OSRM public table API URL length and element limits.
        const val MATRIX_BATCH_SIZE = 50

        @JvmStatic
        @VisibleForTesting
        fun shouldShowRoutingDisclosure(hasPermission: Boolean, disclosureAccepted: Boolean): Boolean {
            return hasPermission && !disclosureAccepted
        }

        @JvmStatic
        @VisibleForTesting
        fun shouldPromptOpenSettings(anyGranted: Boolean, shouldShowRationale: Boolean): Boolean {
            return !anyGranted && !shouldShowRationale
        }

        @JvmStatic
        @VisibleForTesting
        fun hasAnyLocationPermission(grants: Map<String, Boolean>?): Boolean {
            if (grants.isNullOrEmpty()) {
                return false
            }
            return grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        }

        @JvmStatic
        @VisibleForTesting
        fun selectBestLocation(gpsLoc: Location?, netLoc: Location?): Location? {
            if (gpsLoc != null && netLoc != null) {
                return if (gpsLoc.accuracy <= netLoc.accuracy) gpsLoc else netLoc
            }
            return gpsLoc ?: netLoc
        }

        private fun readLastKnownLocation(context: Context, hasFine: Boolean, hasCoarse: Boolean): Location? {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            var gpsLoc: Location? = null
            var netLoc: Location? = null
            // Guard GPS_PROVIDER and NETWORK_PROVIDER separately so coarse-only grants still fall back to network.
            if (hasFine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                gpsLoc = try {
                    lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                } catch (_: SecurityException) {
                    null
                }
            }
            if (hasCoarse && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                netLoc = try {
                    lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                } catch (_: SecurityException) {
                    null
                }
            }
            return selectBestLocation(gpsLoc, netLoc)
        }
    }
}
