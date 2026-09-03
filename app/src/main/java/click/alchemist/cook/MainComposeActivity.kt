package click.alchemist.cook

import android.content.Context
import android.content.res.Configuration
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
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


class MainComposeActivity : ComponentActivity() {
	private val viewModel: MainViewModel by viewModel()
	private val backgroundService: BackgroundService by inject()

	override fun attachBaseContext(newBase: Context?) {
		super.attachBaseContext(if (newBase == null) null else LocaleHelper.onAttach(newBase))
	}


	override fun onCreate(savedInstanceState: Bundle?) {
		enableEdgeToEdge(
			statusBarStyle = SystemBarStyle.light(
				android.graphics.Color.TRANSPARENT,
				android.graphics.Color.TRANSPARENT
			)
		)

		super.onCreate(savedInstanceState)

		//WindowCompat.setDecorFitsSystemWindows(window, false)

		backgroundService.startSyncWorker()

		// Only ticks while the app is actually in the foreground: repeatOnLifecycle cancels the loop
		// as soon as the activity drops below RESUMED and restarts it fresh next time it comes back.
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				viewModel.syncPeriodically()
			}
		}

		setContent {
			AppTheme {
				Box(Modifier.safeDrawingPadding()) {
					val syncStatus by viewModel.syncStatus.collectAsState()
					val cookingBadge by viewModel.cookingCount.collectAsState(0L)

					MainComposeActivityContent(syncStatus, cookingBadge)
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
private fun MainComposeActivityContent(syncStatus: SyncStatus, cookingBadge: Long) {
	MainContent(syncStatus, cookingBadge) { contentPadding, navHostController ->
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
	content: @Composable (PaddingValues, NavHostController) -> Unit
) {
	val navController = rememberNavController()
	var showSyncDialog by remember { mutableStateOf(false) }

	val items = listOf(
		Screen.Recipe,
		Screen.Cooking,
		Screen.Shopping,
	)

	Scaffold(
		bottomBar = {
			val navBackStackEntry by navController.currentBackStackEntryAsState()
			val currentRoute = navBackStackEntry?.destination?.route

			// Settings is a separate flow, not one of the bottom-nav tabs — don't offer to switch
			// tabs (or show the sync indicator) while inside it. Animated rather than just cut, since
			// the rest of the UI (via SharedTransitionLayout) transitions smoothly too.
			AnimatedVisibility(
				visible = currentRoute?.startsWith(SettingsScreen.Home.route) != true,
				enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
				exit = fadeOut() + slideOutVertically(targetOffsetY = { it })
			) {
				val bottomContentPadding = WindowInsets.navigationBars.asPaddingValues()
				NavigationBar(
					Modifier.navigationBarsPadding()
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
		content = { contentPadding -> content(contentPadding, navController) }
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
