package com.example.caotri.mapapplication.ui.navigation

import android.os.Parcel
import android.os.Parcelable
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.caotri.mapapplication.ui.detail.DetailLocationScreen
import com.example.caotri.mapapplication.ui.detail.DetailLocationUiState
import com.example.caotri.mapapplication.ui.map.MapsScreen
import com.example.caotri.mapapplication.ui.map.MapsUiState

sealed interface AppRoute : NavKey, Parcelable

data object MapRoute : AppRoute {
    override fun describeContents(): Int = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = Unit

    @JvmField
    val CREATOR: Parcelable.Creator<MapRoute> = object : Parcelable.Creator<MapRoute> {
        override fun createFromParcel(source: Parcel): MapRoute = MapRoute
        override fun newArray(size: Int): Array<MapRoute?> = arrayOfNulls(size)
    }
}

data class ListingDetailRoute(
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
) : AppRoute {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(index)
        dest.writeString(title)
        dest.writeString(cost)
        dest.writeString(areas)
        dest.writeString(formattedAddress)
        dest.writeString(address)
        dest.writeString(detail)
        dest.writeString(shareUrl)
        dest.writeDouble(latitude)
        dest.writeDouble(longitude)
        dest.writeString(routeDetail)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<ListingDetailRoute> =
            object : Parcelable.Creator<ListingDetailRoute> {
                override fun createFromParcel(source: Parcel): ListingDetailRoute {
                    return ListingDetailRoute(
                        index = source.readInt(),
                        title = source.readString().orEmpty(),
                        cost = source.readString().orEmpty(),
                        areas = source.readString().orEmpty(),
                        formattedAddress = source.readString().orEmpty(),
                        address = source.readString().orEmpty(),
                        detail = source.readString().orEmpty(),
                        shareUrl = source.readString(),
                        latitude = source.readDouble(),
                        longitude = source.readDouble(),
                        routeDetail = source.readString()
                    )
                }

                override fun newArray(size: Int): Array<ListingDetailRoute?> = arrayOfNulls(size)
            }
    }
}

@Composable
fun rememberAppBackStack(initial: AppRoute = MapRoute): SnapshotStateList<AppRoute> {
    return rememberSaveable(
        saver = listSaver(
            save = { stateList -> stateList.toList() },
            restore = { saved -> saved.toMutableStateList() }
        )
    ) {
        listOf(initial).toMutableStateList()
    }
}

/**
 * Single-activity Navigation 3 host using SupportingPaneSceneStrategy so compact screens
 * push ListingDetailRoute full-screen while tablets/unfolded foldables show the map and
 * listing details side-by-side.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun AppNavHost(
    state: MapsUiState,
    onFabClick: () -> Unit,
    onLocationButtonResult: (Boolean) -> Unit,
    onLocationButtonError: (Throwable) -> Unit,
    onAllowPermission: () -> Unit,
    onDismissDialog: () -> Unit,
    onOpenSettings: () -> Unit,
    onShareListing: (ListingDetailRoute) -> Unit,
    onRequestDirections: (ListingDetailRoute) -> Unit,
    modifier: Modifier = Modifier,
    backStack: SnapshotStateList<AppRoute> = rememberAppBackStack()
) {
    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = remember(windowAdaptiveInfo) {
        calculatePaneScaffoldDirective(windowAdaptiveInfo)
            .copy(horizontalPartitionSpacerSize = 0.dp, verticalPartitionSpacerSize = 0.dp)
    }
    val isDualPane = directive.maxHorizontalPartitions > 1
    val supportingPaneStrategy = rememberSupportingPaneSceneStrategy<NavKey>(
        backNavigationBehavior = BackNavigationBehavior.PopUntilCurrentDestinationChange,
        directive = directive
    )

    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        sceneStrategies = listOf(supportingPaneStrategy),
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            entry<MapRoute>(
                metadata = SupportingPaneSceneStrategy.mainPane()
            ) {
                MapsScreen(
                    state = state,
                    onFabClick = onFabClick,
                    onListingSelected = { listing ->
                        val route = ListingDetailRoute(
                            index = listing.index,
                            title = listing.title,
                            cost = listing.cost,
                            areas = listing.areas,
                            formattedAddress = listing.formattedAddress,
                            address = listing.address,
                            detail = listing.detail,
                            shareUrl = listing.shareUrl,
                            latitude = listing.latitude,
                            longitude = listing.longitude,
                            routeDetail = listing.routeDetail
                        )
                        if (backStack.lastOrNull() is ListingDetailRoute) {
                            backStack[backStack.lastIndex] = route
                        } else {
                            backStack.add(route)
                        }
                    },
                    onLocationButtonResult = onLocationButtonResult,
                    onLocationButtonError = onLocationButtonError,
                    onAllowPermission = onAllowPermission,
                    onDismissDialog = onDismissDialog,
                    onOpenSettings = onOpenSettings
                )
            }
            entry<ListingDetailRoute>(
                metadata = SupportingPaneSceneStrategy.supportingPane()
            ) { route ->
                // Read the latest route summary from state so matrix calculations update live in dual-pane mode.
                val liveRouteDetail = state.listings.getOrNull(route.index)?.routeDetail ?: route.routeDetail
                val uiState = DetailLocationUiState(
                    title = route.title,
                    cost = route.cost,
                    areas = route.areas,
                    formattedAddress = route.formattedAddress,
                    address = route.address,
                    routeDetail = liveRouteDetail,
                    detail = route.detail,
                    shareUrl = route.shareUrl
                )
                DetailLocationScreen(
                    state = uiState,
                    onShareClick = { onShareListing(route) },
                    onDirectionsClick = {
                        onRequestDirections(route)
                        if (!isDualPane) {
                            backStack.removeLastOrNull()
                        }
                    }
                )
            }
        }
    )
}
