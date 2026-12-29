package click.alchemist.cook.ui.shoppinglist.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import click.alchemist.cook.R
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.BackButton
import click.alchemist.cook.compose.CookIconButton
import click.alchemist.cook.compose.LocalBottomChromeInsets
import click.alchemist.cook.compose.VerticalDivider
import click.alchemist.cook.compose.previewShoppingItems
import click.alchemist.cook.compose.shoppinglist.detail.ShoppingListDetail
import click.alchemist.cook.model.IngredientUnit
import click.alchemist.cook.model.ShoppingList
import click.alchemist.cook.model.ShoppingListItem
import click.alchemist.cook.ui.shoppinglist.add.ShoppingListAddIngredient
import click.alchemist.cook.viewmodel.ShoppingListModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf


@Composable
fun ShoppingListDetail(
	shoppingListId: String,
	navigateToAddItem: ((shoppingListId: String) -> Unit)? = null,
	backNavigation: () -> Unit,
	sharedTransitionScope: SharedTransitionScope,
	animatedVisibilityScope: AnimatedVisibilityScope
) {
	val viewModel = koinViewModel<ShoppingListDetailViewModel>(parameters = { parametersOf(shoppingListId) })
	val scope = rememberCoroutineScope()

	val shoppingList by viewModel.shoppingList.collectAsState(initial = null)
	val ingredients by viewModel.ingredients.collectAsState(emptyList())

	ShoppingListDetailContent(
		shoppingListId,
		shoppingList,
		ingredients,
		backNavigation = backNavigation,
		clearItem = { scope.launch { viewModel.clearList() } },
		floatingButton = navigateToAddItem?.let { { it(shoppingListId) } },
		onItemClick = viewModel::toggleState,
		onReduceIngredient = viewModel::remove,
		sharedTransitionScope = sharedTransitionScope,
		animatedVisibilityScope = animatedVisibilityScope
	)
}


@Composable
private fun ShoppingListDetailContent(
	shoppingListId: String,
	shoppingList: ShoppingListModel?,
	items: List<ShoppingListItem>,
	backNavigation: () -> Unit = {},
	clearItem: () -> Unit = {},
	floatingButton: (() -> Unit)? = null,
	onItemClick: (ShoppingListItem) -> Unit = {},
	onReduceIngredient: (ShoppingListItem, amount: String, IngredientUnit) -> Unit = { _, _, _ -> },
	sharedTransitionScope: SharedTransitionScope,
	animatedVisibilityScope: AnimatedVisibilityScope
) {
	var dialogOpenFor by remember { mutableStateOf<ShoppingListItem?>(null) }

	val plusIcon = painterResource(R.drawable.ic_plus)
	var hasPositioned by remember { mutableStateOf(false) }
	val snackbarHostState = remember { SnackbarHostState() }
	with(sharedTransitionScope) {
		val modifier = if (hasPositioned) {
			Modifier
				.sharedBounds(
					rememberSharedContentState(key = "shoppinglist-${shoppingListId}"),
					animatedVisibilityScope = animatedVisibilityScope,
					enter = fadeIn() + scaleIn(),
					exit = fadeOut() + scaleOut(),
					resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
				)
				.skipToLookaheadSize()
		} else {
			Modifier.onGloballyPositioned { hasPositioned = true }
		}
		Scaffold(
			modifier = modifier,
			// This screen always sits above the app's persistent bottom NavigationBar.
			// LocalBottomChromeInsets tracks exactly how much of that bar - and, once it's fully
			// scrolled away, the real system navigation bar underneath - is currently showing, so the
			// lists below can still scroll behind it while resting content (and the FAB) stay clear.
			contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.navigationBars).exclude(WindowInsets.ime).add(LocalBottomChromeInsets.current),
			snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
			topBar = {
				TopAppBar(
					title = {
						val textModifier = if (hasPositioned) {
							Modifier
								.sharedElement(
									rememberSharedContentState(key = "shoppinglist-text-${shoppingListId}"),
									animatedVisibilityScope = animatedVisibilityScope
								)
						} else {
							Modifier
						}
						Text(
							text = shoppingList?.shoppingList?.name ?: "",
							modifier = Modifier
								.fillMaxWidth()
								.then(textModifier)
						)
					},
					navigationIcon = { BackButton(backNavigation) },
					actions = {
						CookIconButton(
							onClick = clearItem,
							iconResource = R.drawable.ic_notification_clear_all,
							contentDescription = stringResource(R.string.general_clear)
						)
					}
				)
			},
			floatingActionButton = {
				if (floatingButton != null) {
					val fabModifier = if (hasPositioned) {
						Modifier
							.sharedElement(
								rememberSharedContentState(key = "shoppinglist-fab"),
								animatedVisibilityScope = animatedVisibilityScope
							)
							.sharedBounds(
								rememberSharedContentState(key = "shoppinglist-add-fab"),
								animatedVisibilityScope = animatedVisibilityScope,
								enter = fadeIn() + scaleIn(),
								exit = fadeOut() + scaleOut(),
								resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
							)
							.skipToLookaheadSize()
					} else {
						Modifier
					}
					FloatingActionButton(
						onClick = floatingButton,
						modifier = fabModifier
					) {
						Icon(painter = plusIcon, contentDescription = stringResource(R.string.content_description_add_ingredient))
					}
				}
			}) { paddingValues ->
			val layoutDirection = LocalLayoutDirection.current
			val showAddList = floatingButton == null
			if (showAddList) {
				Row(
					Modifier
						.fillMaxSize()
						// No bottom here - each pane below handles its own, so the list pane can
						// actually scroll behind it rather than being hard-clipped above it.
						.padding(
							start = paddingValues.calculateStartPadding(layoutDirection),
							top = paddingValues.calculateTopPadding(),
							end = paddingValues.calculateEndPadding(layoutDirection)
						)
				) {
					Box(
						Modifier.weight(0.5f)
					) {
						ShoppingListDetail(
							items = items,
							contentPadding = PaddingValues(bottom = paddingValues.calculateBottomPadding()),
							onClick = onItemClick,
							onLongClick = { dialogOpenFor = it }
						)
					}
					VerticalDivider(Modifier.fillMaxHeight())
					Box(
						Modifier
							.weight(0.5f)
							.padding(bottom = paddingValues.calculateBottomPadding())
					) {
						ShoppingListAddIngredient(shoppingListId, snackbarHostState)
					}
				}
			} else {
				ShoppingListDetail(
					modifier = Modifier.fillMaxSize(),
					items = items,
					contentPadding = paddingValues,
					onClick = onItemClick,
					onLongClick = { dialogOpenFor = it }
				)
			}

			dialogOpenFor?.let { dialogOpenForValue ->
				ShoppingListReduceDialog(
					ingredient = dialogOpenForValue,
					dismiss = { dialogOpenFor = null },
					apply = { amount, unit -> onReduceIngredient(dialogOpenForValue, amount, unit) })
			}
		}
	}
}


@Preview(name = "Portrait")
@Composable
private fun Preview() {
	AppTheme {
		SharedTransitionLayout {
			AnimatedVisibility(visible = true) {

				val list = ShoppingListModel(ShoppingList("Preview List"))
				val items = previewShoppingItems()
				ShoppingListDetailContent(
					shoppingListId = "shoppingListId",
					shoppingList = list,
					items = items,
					floatingButton = {},
					sharedTransitionScope = this@SharedTransitionLayout,
					animatedVisibilityScope = this@AnimatedVisibility
				)
			}
		}
	}
}


@Preview(widthDp = 600, heightDp = 300, name = "Landscape")
@Composable
private fun PreviewWide() {
	AppTheme {
		SharedTransitionLayout {
			AnimatedVisibility(visible = true) {
				val list = ShoppingListModel(ShoppingList("Preview List"))
				val items = previewShoppingItems()
				ShoppingListDetailContent(
					shoppingListId = "shoppingListId",
					shoppingList = list,
					items = items,
					sharedTransitionScope = this@SharedTransitionLayout,
					animatedVisibilityScope = this@AnimatedVisibility
				)
			}
		}
	}
}