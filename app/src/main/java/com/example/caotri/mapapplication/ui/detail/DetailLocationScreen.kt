package com.example.caotri.mapapplication.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import com.example.caotri.mapapplication.R
import com.example.caotri.mapapplication.ui.theme.LocalDetailColors
import com.example.caotri.mapapplication.ui.theme.MapAppTheme

@Immutable
data class DetailLocationUiState(
    val title: String,
    val cost: String,
    val areas: String,
    val formattedAddress: String,
    val address: String,
    val routeDetail: String?,
    val detail: String,
    val shareUrl: String? = null
)

/**
 * Replaces legacy CoordinatorLayout + AppBarLayout + CollapsingToolbarLayout + Toolbar
 * (activity_detail_location.xml) and NestedScrollView + LinearLayout (content_detail_location.xml)
 * with Material 3 Scaffold, LargeTopAppBar (exitUntilCollapsed), FAB, and scrollable Column.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailLocationScreen(
    state: DetailLocationUiState,
    onShareClick: () -> Unit,
    onDirectionsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val contentMargin = dimensionResource(R.dimen.text_margin)
    val unknownRoute = stringResource(R.string.detail_route_unknown)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(text = state.title) },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    scrolledContainerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onDirectionsClick,
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ) {
                Icon(
                    painter = painterResource(android.R.drawable.ic_menu_directions),
                    contentDescription = stringResource(R.string.show_directions)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(contentMargin)
        ) {
            Button(onClick = onShareClick) {
                Text(text = stringResource(R.string.share))
            }

            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_title),
                value = state.title
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_cost),
                value = state.cost
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_areas),
                value = formatAreaText(state.areas)
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_formatted_address),
                value = state.formattedAddress
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_address),
                value = state.address
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_route),
                value = state.routeDetail ?: unknownRoute
            )
            Spacer(modifier = Modifier.height(contentMargin))
            DetailSection(
                label = stringResource(R.string.detail_label_description),
                value = state.detail
            )
        }
    }
}

@Composable
private fun DetailSection(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    DetailSection(
        label = label,
        value = AnnotatedString(value),
        modifier = modifier
    )
}

@Composable
private fun DetailSection(
    label: String,
    value: AnnotatedString,
    modifier: Modifier = Modifier
) {
    val detailColors = LocalDetailColors.current
    Column(modifier = modifier) {
        Text(
            text = label,
            color = detailColors.label,
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            text = value,
            color = detailColors.value,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

/**
 * Formats an area string ending in "2" (e.g. "25m2") using a Compose superscript span,
 * replacing legacy HtmlCompat.fromHtml("...<sup>2</sup>").
 */
internal fun formatAreaText(rawAreas: String): AnnotatedString {
    if (rawAreas.length <= 1) {
        return AnnotatedString(rawAreas)
    }
    val prefix = rawAreas.substring(0, rawAreas.length - 1)
    return buildAnnotatedString {
        append(prefix)
        withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 11.sp)) {
            append("2")
        }
    }
}

@Preview(name = "Phone", device = Devices.PHONE, showBackground = true)
@Preview(name = "Foldable", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Tablet", device = Devices.TABLET, showBackground = true)
@Preview(name = "Desktop", device = Devices.DESKTOP, showBackground = true)
private annotation class FormFactorPreviews

@FormFactorPreviews
@Composable
private fun DetailLocationScreenPreview() {
    MapAppTheme {
        DetailLocationScreen(
            state = DetailLocationUiState(
                title = "Phòng trọ Quận 10",
                cost = "3.500.000 đ",
                areas = "25m2",
                formattedAddress = "123 Đường 3 Tháng 2, TP.HCM",
                address = "123 Đường 3/2, Quận 10",
                routeDetail = null,
                detail = "Gần trường đại học, có chỗ để xe."
            ),
            onShareClick = {},
            onDirectionsClick = {}
        )
    }
}
