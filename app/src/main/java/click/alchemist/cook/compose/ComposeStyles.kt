package click.alchemist.cook.compose

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

fun textStyle() = TextStyle()

fun textSubtitleStyle() = textStyle().copy(fontSize = 12.sp, color = COLOR1_0)

fun textIngredientStyle() = textStyle().copy(fontSize = 16.sp, fontWeight = FontWeight.Bold)

@Composable
fun textIngredientStyleDisabled() = textIngredientStyle().copy(
	textDecoration = TextDecoration.LineThrough,
	color = MaterialTheme.colorScheme.outline
)

fun textIngredientAmountUnitStyle() = textStyle().copy(fontSize = 14.sp)

@Composable
fun textHeaderStyle() = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

/**
 * Requires the hosting [Activity] to be edge-to-edge (see [androidx.activity.enableEdgeToEdge]) with
 * a transparent status bar style — [Window.statusBarColor] has no non-deprecated replacement, so
 * instead of painting the system-drawn bar we let it stay transparent and paint our own scrim behind
 * it from within the composition.
 *
 * @param bottomBarCollapseFraction How far MainComposeActivity's persistent bottom NavigationBar is
 * currently scrolled away (0f fully visible, 1f fully off-screen) — fades in [NavigationBarProtection]
 * as it goes, since that scrim is only needed once the bar itself is no longer covering the system
 * navigation bar area. Screens with no such bar (e.g. Previews) simply leave it at the default 0f.
 */
@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), bottomBarCollapseFraction: Float = 0f, content: @Composable () -> Unit) {
	val colorScheme = if (darkTheme) {
		darkColorScheme
	} else {
		lightColorScheme
	}


	val view = LocalView.current
	if (!view.isInEditMode) {
		SideEffect {
			val window = (view.context as Activity).window
			WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkTheme
		}
	}

	MaterialTheme(
		colorScheme = colorScheme,
		typography = Typography(),
		shapes = Shapes(medium = RoundedCornerShape(8.dp))
	) {
		Box(Modifier.fillMaxSize()) {
			content()
			// Screens draw their own content (and, where they have one, their own TopAppBar) all the
			// way up to y=0 - nothing pads them away from the status bar. This scrim sits on top of
			// that, fading from the brand color to fully transparent, so status bar icons stay legible
			// over whatever's scrolled underneath without blocking it out entirely (i.e. translucent,
			// not an opaque bar).
			StatusBarProtection()
			// window.isNavigationBarContrastEnforced = false (set in MainComposeActivity) turns off
			// the system's own translucent nav bar scrim, on the assumption our own opaque bottom
			// NavigationBar always covers that area - which no longer holds once it's scrolled away.
			// This is that same translucency, drawn by us instead, faded in exactly as the bar
			// scrolls behind it (rather than sitting, fully strength, over an already-opaque bar) so
			// the system bar icons/gesture pill stay legible whenever content is revealed underneath.
			NavigationBarProtection(alpha = bottomBarCollapseFraction)
		}
	}
}

@Composable
private fun BoxScope.StatusBarProtection(color: Color = MaterialTheme.colorScheme.primary) {
	Box(
		Modifier
			.align(Alignment.TopCenter)
			.fillMaxWidth()
			.height(with(LocalDensity.current) { (WindowInsets.statusBars.getTop(this) * 1.2f).toDp() })
			.background(
				Brush.verticalGradient(
					listOf(
						color.copy(alpha = 0.85f),
						color.copy(alpha = 0.5f),
						Color.Transparent
					)
				)
			)
	)
}

@Composable
private fun BoxScope.NavigationBarProtection(alpha: Float, color: Color = MaterialTheme.colorScheme.surfaceContainer) {
	Box(
		Modifier
			.align(Alignment.BottomCenter)
			.fillMaxWidth()
			.height(with(LocalDensity.current) { (WindowInsets.navigationBars.getBottom(this) * 1.2f).toDp() })
			.background(
				Brush.verticalGradient(
					listOf(
						Color.Transparent,
						color.copy(alpha = 0.5f * alpha),
						color.copy(alpha = 0.85f * alpha)
					)
				)
			)
	)
}