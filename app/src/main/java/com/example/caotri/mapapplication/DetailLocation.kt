package com.example.caotri.mapapplication

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import com.example.caotri.mapapplication.ui.detail.DetailLocationScreen
import com.example.caotri.mapapplication.ui.detail.DetailLocationUiState
import com.example.caotri.mapapplication.ui.theme.MapAppTheme

class DetailLocation : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val infoLocation = IntentCompat.getParcelableExtra(intent, "details", InfoLocation::class.java)
        if (infoLocation == null) {
            finish()
            return
        }
        val uiState = DetailLocationUiState(
            title = infoLocation.title.orEmpty(),
            cost = infoLocation.cost.orEmpty(),
            areas = infoLocation.areas.orEmpty(),
            formattedAddress = infoLocation.format_address.orEmpty(),
            address = infoLocation.address.orEmpty(),
            routeDetail = infoLocation.route,
            detail = infoLocation.detail.orEmpty(),
            shareUrl = infoLocation.url
        )
        title = uiState.title

        setContent {
            MapAppTheme {
                DetailLocationScreen(
                    state = uiState,
                    onShareClick = { shareListing(uiState) },
                    onDirectionsClick = {
                        setResult(MapsActivity.RESULT_SHOW_DIRECTIONS)
                        finish()
                    }
                )
            }
        }
    }

    private fun shareListing(state: DetailLocationUiState) {
        val shareText = buildString {
            if (state.title.isNotEmpty()) {
                append(state.title)
            }
            val linkOrAddress = state.shareUrl?.takeIf { it.isNotEmpty() } ?: state.formattedAddress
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
}
