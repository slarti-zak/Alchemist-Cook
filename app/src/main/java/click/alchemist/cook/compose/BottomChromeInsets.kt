package click.alchemist.cook.compose

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.compositionLocalOf

/**
 * How much space MainComposeActivity's persistent bottom NavigationBar - and, beneath it, the real
 * system navigation bar it can never shrink past - currently occupies at the bottom of the screen.
 * Tracks the app bar's live collapse-on-scroll offset (see MainComposeActivity's
 * BottomBarCollapseState), settling on just the real system inset once the app bar is fully hidden.
 *
 * Screens that sit under the persistent bar should fold this into their own Scaffold's
 * contentWindowInsets in place of WindowInsets.navigationBars, and pass the result on to their
 * scrollable content's own `contentPadding` (never a plain Modifier.padding(), which would prevent
 * it from ever scrolling behind the bar at all). MainComposeActivity no longer clips screens' own
 * canvas at the bottom for this purpose - each screen is expected to reserve exactly this much of
 * its own bottom edge itself, so its content can actually pass underneath while scrolling.
 *
 * Defaults to zero for anything composed outside MainComposeActivity's tree (e.g. @Preview
 * functions) - `compositionLocalOf`'s default factory can't itself call the @Composable
 * `WindowInsets.navigationBars` getter, and MainComposeActivity always provides a real value anyway.
 * Screens like Settings, where the persistent bar is never shown at all, don't read this Local -
 * they keep reserving the real system inset themselves, as before.
 */
val LocalBottomChromeInsets = compositionLocalOf { WindowInsets(0, 0, 0, 0) }
