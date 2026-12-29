package click.alchemist.cook.ui.recipe.shopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import click.alchemist.cook.R
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.BackButton
import click.alchemist.cook.compose.CookIconButton
import click.alchemist.cook.compose.Header
import click.alchemist.cook.compose.ListDropdownMenu
import click.alchemist.cook.compose.LocalBottomChromeInsets
import click.alchemist.cook.model.Ingredient
import click.alchemist.cook.model.IngredientCategory
import click.alchemist.cook.model.ShoppingList
import click.alchemist.cook.viewmodel.Serving
import click.alchemist.cook.viewmodel.ShoppingListModel
import org.koin.androidx.compose.koinViewModel


@Composable

fun RecipeShopping(recipeId: String, serving: Serving, onBackNavigation: () -> Unit) {
	val viewModel = koinViewModel<RecipeShoppingViewModel>()
	LaunchedEffect(recipeId) {
		viewModel.load(recipeId, serving)
	}

	val ingredients by viewModel.ingredients.collectAsState()
	val selectedShoppingList by viewModel.selectedShoppingList.collectAsState()
	val shoppingLists by viewModel.shoppingLists.collectAsState()

	RecipeShoppingContent(
		ingredients,
		selectedShoppingList,
		shoppingLists,
		onBackClick = onBackNavigation,
		floatingButtonClick = {
			viewModel.addToShoppingList()
			onBackNavigation()
		},
		onShoppingListSelected = viewModel::setSelectedShoppingList,
		onItemClick = viewModel::toggleIngredient
	)
}


@Composable
fun RecipeShoppingContent(
	ingredients: List<RecipeShoppingIngredient>?,
	selectedShoppingList: ShoppingListModel?,
	shoppingLists: List<ShoppingListModel>,
	floatingButtonClick: () -> Unit = {},
	onBackClick: () -> Unit = {},
	onShoppingListSelected: (ShoppingListModel?) -> Unit = {},
	onItemClick: (RecipeShoppingIngredient) -> Unit = {},
) {
	Scaffold(
		// This screen always sits above the app's persistent bottom NavigationBar.
		// LocalBottomChromeInsets tracks exactly how much of that bar - and, once it's fully scrolled
		// away, the real system navigation bar underneath - is currently showing, so the list below
		// can still scroll behind it while resting content stays clear.
		contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.navigationBars).exclude(WindowInsets.ime).add(LocalBottomChromeInsets.current),
		topBar = {
			TopAppBar(
				title = {
					ListDropdownMenu(
						selected = selectedShoppingList,
						items = shoppingLists,
						Modifier.fillMaxWidth(),
						onShoppingListSelected
					) {
						Text(it?.shoppingList?.name ?: "none")
					}
				},
				navigationIcon = { BackButton(onBackClick) },
				actions = {
					CookIconButton(onClick = floatingButtonClick, iconResource = R.drawable.ic_check, contentDescription = stringResource(R.string.general_accept))
				}
			)
		}) { paddingValues ->
		if (ingredients == null) return@Scaffold
		// Merged into contentPadding, not applied as Modifier.padding() on the list itself: that
		// would clip it from ever scrolling behind the bars at all, defeating edge-to-edge.
		val layoutDirection = LocalLayoutDirection.current
		LazyColumn(
			Modifier.fillMaxSize(),
			contentPadding = PaddingValues(
				start = 8.dp + paddingValues.calculateStartPadding(layoutDirection),
				top = 8.dp + paddingValues.calculateTopPadding(),
				end = 8.dp + paddingValues.calculateEndPadding(layoutDirection),
				bottom = 8.dp + paddingValues.calculateBottomPadding()
			),
			verticalArrangement = Arrangement.spacedBy(8.dp),
			content = {
				items(ingredients, key = { it.id }) {
					if (it.ingredient.unitCategory == IngredientCategory.HEADER) {
						Header(it.ingredient.name)
					} else {
						RecipeShoppingItem(it, onClick = { onItemClick(it) })
					}
				}
			})
	}
}


@Preview
@Composable
private fun Preview() {
	AppTheme {
		val shoppingListModel = ShoppingListModel(ShoppingList("Shopping"))
		RecipeShoppingContent(
			listOf(
				RecipeShoppingIngredient(Ingredient("Ingredient 1"), Ingredient("Ingredient 1")),
				RecipeShoppingIngredient(Ingredient("Ingredient 2"), null),
			),
			shoppingListModel,
			listOf(shoppingListModel),
		)
	}
}
