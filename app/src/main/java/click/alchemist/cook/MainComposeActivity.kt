package click.alchemist.cook

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.LocalBottomChromeInsets
import click.alchemist.cook.compose.SyncStatusDialog
import click.alchemist.cook.service.background.BackgroundService
import click.alchemist.cook.service.store.SyncStatus
import click.alchemist.cook.ui.MainViewModel
import click.alchemist.cook.ui.cooking.list.CookingList
import click.alchemist.cook.ui.recipe.RecipeNavigation
import click.alchemist.cook.ui.recipe.RecipeScreen
import click.alchemist.cook.ui.settings.SettingsNavigation
import click.alchemist.cook.ui.settings.SettingsScreen
import click.alchemist.cook.ui.shoppinglist.ShoppingListNavigation
import click.alchemist.cook.ui.shoppinglist.ShoppingScreen
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import kotlin.math.roundToInt


/**
 * Hoisted above [AppTheme] (see [MainComposeActivity.onCreate]) so its app-wide translucent
 * navigation-bar protection scrim can fade in exactly as the bottom [NavigationBar] - owned deep
 * inside [MainContent] - scrolls away, rather than sitting over it at a constant strength regardless
 * of whether it's actually needed there yet.
 */
@Stable
private class BottomBarCollapseState {
	var heightPx by mutableFloatStateOf(0f)
	var offsetPx by mutableFloatStateOf(0f)

	/** 0f: bar fully visible. 1f: bar fully collapsed/off-screen. */
	val collapseFraction: Float get() = if (heightPx > 0f) (offsetPx / heightPx).coerceIn(0f, 1f) else 0f
}


class MainComposeActivity : ComponentActivity() {
	private val viewModel: MainViewModel by viewModel()
	private val backgroundService: BackgroundService by inject()

	override fun attachBaseContext(newBase: Context?) {
		super.attachBaseContext(if (newBase == null) null else LocaleHelper.onAttach(newBase))
	}


	override fun onCreate(savedInstanceState: Bundle?) {
		// `auto` (rather than a fixed `light`/`dark`) so the icon style enableEdgeToEdge applies at
		// startup already matches day/night; AppTheme's SideEffect keeps it in sync with the app's own
		// dark/light state on every recomposition after that.
		enableEdgeToEdge(
			statusBarStyle = SystemBarStyle.auto(
				android.graphics.Color.TRANSPARENT,
				android.graphics.Color.TRANSPARENT
			)
		)

		super.onCreate(savedInstanceState)

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			// enableEdgeToEdge() enforces a translucent scrim behind the three-button nav bar by
			// default; our own NavigationBar already draws an opaque, edge-to-edge background there,
			// so the system scrim would just double up on top of it.
			window.isNavigationBarContrastEnforced = false
		}

		backgroundService.startSyncWorker()

		// Only ticks while the app is actually in the foreground: repeatOnLifecycle cancels the loop
		// as soon as the activity drops below RESUMED and restarts it fresh next time it comes back.
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				viewModel.syncPeriodically()
			}
		}

		setContent {
			val bottomBarCollapseState = remember { BottomBarCollapseState() }

			AppTheme(bottomBarCollapseFraction = bottomBarCollapseState.collapseFraction) {
				// Only the IME is consumed here, globally - no screen applies its own imePadding().
				// Status/navigation bar insets are deliberately *not* consumed at this root level:
				// each screen owns its own edge-to-edge handling (its Scaffold/TopAppBar, or the
				// bottom NavigationBar below), so bar backgrounds and translucency actually reach the
				// true screen edges instead of being padded away from them.
				Box(Modifier.imePadding()) {
					val syncStatus by viewModel.syncStatus.collectAsState()
					val cookingBadge by viewModel.cookingCount.collectAsState(0L)

					MainComposeActivityContent(syncStatus, cookingBadge, bottomBarCollapseState)
				}
			}
		}
	}

	override fun onResume() {
		super.onResume()
		// WebDAV has no push notifications, so pull in whatever changed on other devices whenever
		// the app comes back to the foreground (this also covers a fresh cold start). Debounced.
		viewModel.syncOnResume()
	}
}


@Composable
private fun MainComposeActivityContent(syncStatus: SyncStatus, cookingBadge: Long, bottomBarCollapseState: BottomBarCollapseState) {
	MainContent(syncStatus, cookingBadge, bottomBarCollapseState) { contentPadding, navHostController ->
		BoxWithConstraints(Modifier.padding(contentPadding)) {
			SharedTransitionLayout {
				NavHost(navHostController, startDestination = Screen.Recipe.baseRoute) {
					this.RecipeNavigation(navHostController, this@SharedTransitionLayout)

					composable(Screen.Cooking.baseRoute) {
						CookingList()
					}

					this.ShoppingListNavigation(navHostController, maxWidth, this@SharedTransitionLayout)

					this.SettingsNavigation(navHostController)
				}
			}
		}
	}
}


@Composable
private fun MainContent(
	syncStatus: SyncStatus,
	cookingBadge: Long,
	bottomBarCollapseState: BottomBarCollapseState = remember { BottomBarCollapseState() },
	content: @Composable (PaddingValues, NavHostController) -> Unit
) {
	val navController = rememberNavController()
	var showSyncDialog by remember { mutableStateOf(false) }

	val items = listOf(
		Screen.Recipe,
		Screen.Cooking,
		Screen.Shopping,
	)

	val navBackStackEntry by navController.currentBackStackEntryAsState()
	val currentRoute = navBackStackEntry?.destination?.route

	// Drives the "collapse on scroll" behaviour below: 0f is fully visible, heightPx is fully
	// hidden below the screen edge. Scroll deltas bubbling up from whichever screen is active are
	// observed (not consumed - the bar's own reserved content padding never changes) and translate
	// the bar directly, mirroring RecipeDetail's header-collapse nested scroll connection.
	//
	// Driven from onPostScroll's *consumed* delta, not onPreScroll's raw available one: a drag
	// gesture over a scrollable still reaches onPreScroll even when that scrollable has no range to
	// move (its content already fits the screen) - reacting there would collapse the bar for
	// content that never actually scrolls. `consumed` is only non-zero once the list itself has
	// actually moved, which is the right signal to also start hiding the bar.
	val bottomBarNestedScrollConnection = remember {
		object : NestedScrollConnection {
			override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
				if (bottomBarCollapseState.heightPx <= 0f || consumed.y == 0f) return Offset.Zero
				bottomBarCollapseState.offsetPx =
					(bottomBarCollapseState.offsetPx - consumed.y).coerceIn(0f, bottomBarCollapseState.heightPx)
				return Offset.Zero
			}
		}
	}

	// Reappear whenever the user switches tabs, rather than staying hidden from wherever the
	// previous tab's scroll position left it.
	LaunchedEffect(currentRoute) { bottomBarCollapseState.offsetPx = 0f }

	Scaffold(
		modifier = Modifier.nestedScroll(bottomBarNestedScrollConnection),
		// Each screen's own Scaffold/TopAppBar already handles the status bar; this outer Scaffold
		// should only ever reserve space for the bottom NavigationBar it owns, not double up on
		// system-bar insets the bar already accounts for internally.
		contentWindowInsets = WindowInsets(0, 0, 0, 0),
		bottomBar = {
			// Settings is a separate flow, not one of the bottom-nav tabs — don't offer to switch
			// tabs (or show the sync indicator) while inside it. Animated rather than just cut, since
			// the rest of the UI (via SharedTransitionLayout) transitions smoothly too.
			AnimatedVisibility(
				visible = currentRoute?.startsWith(SettingsScreen.Home.route) != true,
				enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
				exit = fadeOut() + slideOutVertically(targetOffsetY = { it })
			) {
				val bottomContentPadding = WindowInsets.navigationBars.asPaddingValues()
				// No manual navigationBarsPadding() here: NavigationBar already manages its own
				// safe area, so adding one on top would double the bottom inset.
				NavigationBar(
					Modifier
						.onSizeChanged { bottomBarCollapseState.heightPx = it.height.toFloat() }
						.offset { IntOffset(0, bottomBarCollapseState.offsetPx.roundToInt()) }
				) {
					Box(Modifier.height(IntrinsicSize.Min)) {
						Row {
							items.forEach { screen ->
								NavigationBarItem(
									icon = {
										val navigationDescription = stringResource(R.string.content_description_navigation)
										if (screen == Screen.Cooking && cookingBadge > 0) {
											val notificationsDescription = stringResource(R.string.content_description_notifications, cookingBadge)
											BadgedBox(
												badge = {
													Badge {
														Text(
															cookingBadge.toString(),
															modifier = Modifier.semantics {
																this.contentDescription = notificationsDescription
															}
														)
													}
												}
											) {
												Icon(painterResource(screen.iconId), navigationDescription)
											}
										} else {
											Icon(painterResource(screen.iconId), navigationDescription)
										}
									},
									label = { Text(stringResource(screen.resourceId)) },
									selected = currentRoute?.startsWith(screen.baseRoute) ?: false,
									onClick = {
										if (currentRoute == screen.baseRoute) {
											return@NavigationBarItem
										}
										navController.navigate(screen.startingRoute) {
											// Pop up to the start destination of the graph to
											// avoid building up a large stack of destinations
											// on the back stack as users select items
											popUpTo(navController.graph.startDestinationId) {
												saveState = true
											}

											// Avoid multiple copies of the same destination when
											// reselecting the same item
											launchSingleTop = true

											// Restore state when reselecting a previously selected item
											restoreState = true
										}
									}
								)
							}
						}

						val bottomPadding = bottomContentPadding.calculateBottomPadding()
						// Both the error and the syncing indicator open the same SyncStatusDialog on tap
						// (see below) — the outer Box carries the shared padding/alignment/click handling,
						// the inner content just draws whichever indicator applies.
						if (syncStatus is SyncStatus.Error || syncStatus is SyncStatus.Syncing) {
							Box(
								modifier = Modifier
									.padding(start = 8.dp, bottom = bottomPadding)
									.align(Alignment.CenterStart)
									.clip(CircleShape)
									.clickable(
										onClickLabel = stringResource(
											if (syncStatus is SyncStatus.Error) R.string.content_description_sync_error
											else R.string.content_description_sync_active
										)
									) { showSyncDialog = true }
							) {
								if (syncStatus is SyncStatus.Error) {
									// A white backing icon behind the colored alert glyph so it stays
									// legible over the nav bar's own background; purely decorative, so
									// only the foreground icon carries the content description.
									Icon(
										painter = painterResource(id = R.drawable.ic_alert_circle_back),
										contentDescription = null,
										tint = Color.White
									)
									Icon(
										painter = painterResource(id = R.drawable.ic_alert_circle),
										contentDescription = stringResource(R.string.content_description_sync_error),
										tint = MaterialTheme.colorScheme.error
									)
								} else {
									val syncActiveDescription = stringResource(R.string.content_description_sync_active)
									CircularProgressIndicator(
										Modifier
											.size(20.dp)
											.semantics { contentDescription = syncActiveDescription },
										strokeWidth = androidx.compose.material3.ProgressIndicatorDefaults.CircularStrokeWidth * 0.5f
									)
								}
							}
						}
					}
				}
			}
		},
		content = { scaffoldPadding ->
			val density = LocalDensity.current
			val layoutDirection = LocalLayoutDirection.current
			// The bar's own item row can fully scroll away, but the real system navigation bar
			// underneath it can't - it's always there regardless of our bar's scroll offset, so
			// content (and anything anchored to this bottom padding, like a FAB) must never be
			// allowed to shrink past it or it'll render half-hidden behind system UI.
			val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
			// Capped at Scaffold's own bottom padding so this can't reserve *more* than the bar
			// actually occupies right now - covers the Settings AnimatedVisibility fully hiding the
			// bar (its measured height there is 0, regardless of our own heightPx/offsetPx
			// bookkeeping, which only tracks the scroll-collapse, not that separate show/hide); in
			// that case the floor above is moot too, since those screens reserve the system inset
			// themselves.
			val revealedBottomPadding = with(density) {
				(bottomBarCollapseState.heightPx - bottomBarCollapseState.offsetPx).coerceAtLeast(0f).toDp()
			}
				.coerceAtLeast(systemNavBarInset)
				.coerceAtMost(scaffoldPadding.calculateBottomPadding())

			// No bottom component here, and it's handed to screens as LocalBottomChromeInsets rather
			// than a hard Modifier.padding(): clipping the shared canvas to it here would stop every
			// screen's own content from ever being able to scroll behind the bar at all, defeating
			// edge-to-edge. Each screen instead folds LocalBottomChromeInsets into its own Scaffold's
			// contentWindowInsets and its scrollable content's contentPadding, so resting content
			// still clears the bar but scrolling content can pass underneath it.
			val contentPadding = PaddingValues(
				start = scaffoldPadding.calculateStartPadding(layoutDirection),
				top = scaffoldPadding.calculateTopPadding(),
				end = scaffoldPadding.calculateEndPadding(layoutDirection)
			)
			val bottomChromeInsets = WindowInsets(bottom = with(density) { revealedBottomPadding.roundToPx() })
			CompositionLocalProvider(LocalBottomChromeInsets provides bottomChromeInsets) {
				content(contentPadding, navController)
			}
		}
	)

	if (showSyncDialog) {
		SyncStatusDialog(syncStatus, dismiss = { showSyncDialog = false })
	}
}

sealed class Screen(val baseRoute: String, val startingRoute: String, @StringRes val resourceId: Int, @DrawableRes val iconId: Int) {
	data object Recipe : Screen(RecipeScreen.List.route, RecipeScreen.List.route, R.string.title_recipe, R.drawable.ic_format_list_text)
	data object Cooking : Screen("cooking", "cooking", R.string.title_cooking, R.drawable.ic_chef_hat)
	data object Shopping : Screen(ShoppingScreen.Overview.route, ShoppingScreen.Overview.route, R.string.title_shopping, R.drawable.ic_cart)
}


@Composable
@Preview("Syncing")
private fun PreviewSyncing() {
	AppTheme {
		MainContent(SyncStatus.Syncing, 1) { _, _ -> }
	}
}


@Composable
@Preview("Error")
private fun PreviewError() {
	AppTheme {
		MainContent(SyncStatus.Error("PUT recipes/pasta/recipe.md failed: HTTP 507"), 1) { _, _ -> }
	}
}

@Composable
@Preview("Syncing Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
private fun PreviewSyncingDark() {
	AppTheme {
		MainContent(SyncStatus.Syncing, 1) { _, _ -> }
	}
}


@Composable
@Preview("Error Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
private fun PreviewErrorDark() {
	AppTheme {
		MainContent(SyncStatus.Error("PUT recipes/pasta/recipe.md failed: HTTP 507"), 1) { _, _ -> }
	}
}
