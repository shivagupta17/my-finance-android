package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Encapsulates dynamic bottom padding state calculated from system insets (e.g. 3-button nav or gestures)
 * and the floating application sections navigation bar capsule.
 */
data class ScreenBottomPadding(
    val systemBottomPadding: Dp = 0.dp,
    val fabBottomPadding: Dp = 104.dp,
    val contentBottomWithFab: Dp = 180.dp,
    val contentBottomNoFab: Dp = 104.dp
)

val LocalScreenBottomPadding = compositionLocalOf {
    ScreenBottomPadding(
        systemBottomPadding = 0.dp,
        fabBottomPadding = 104.dp,
        contentBottomWithFab = 180.dp,
        contentBottomNoFab = 104.dp
    )
}

/**
 * Standardized Screen Shell & Layout Defaults for all primary navigation tabs.
 * Enforces unified margins, floating action button placement, and scroll insets,
 * dynamically adapting to both 3-button navigation and gesture navigation.
 */
object ScreenLayoutDefaults {
    val HorizontalPadding: Dp = 16.dp
    val TopPadding: Dp = 16.dp
    val Spacing: Dp = 16.dp
    val CardCornerRadius: Dp = 16.dp
    val FabEndPadding: Dp = 16.dp
    
    // Dynamic accessors reading from LocalScreenBottomPadding to adapt to navigation mode
    val ContentBottomPaddingNoFab: Dp
        @Composable get() = LocalScreenBottomPadding.current.contentBottomNoFab

    val ContentBottomPaddingWithFab: Dp
        @Composable get() = LocalScreenBottomPadding.current.contentBottomWithFab

    val FabBottomPadding: Dp
        @Composable get() = LocalScreenBottomPadding.current.fabBottomPadding
}

/**
 * Reusable Screen Shell ensuring identical layout hierarchy and insets across tabs.
 */
@Composable
fun StandardScreenShell(
    modifier: Modifier = Modifier,
    floatingActionButton: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.(contentPadding: PaddingValues) -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize()
    ) {
        val fabBottom = ScreenLayoutDefaults.FabBottomPadding
        val scrollContentPadding = PaddingValues(
            start = ScreenLayoutDefaults.HorizontalPadding,
            end = ScreenLayoutDefaults.HorizontalPadding,
            top = ScreenLayoutDefaults.TopPadding,
            bottom = if (floatingActionButton != null) {
                ScreenLayoutDefaults.ContentBottomPaddingWithFab
            } else {
                ScreenLayoutDefaults.ContentBottomPaddingNoFab
            }
        )

        content(scrollContentPadding)

        if (floatingActionButton != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = ScreenLayoutDefaults.FabEndPadding,
                        bottom = fabBottom
                    )
            ) {
                floatingActionButton()
            }
        }
    }
}
