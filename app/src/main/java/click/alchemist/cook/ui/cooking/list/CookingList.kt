package click.alchemist.cook.ui.cooking.list

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import click.alchemist.cook.R
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.Header
import click.alchemist.cook.compose.HeaderFilled
import click.alchemist.cook.compose.LocalBottomChromeInsets
import click.alchemist.cook.compose.RecipeMarkdown
import click.alchemist.cook.compose.ingredient.IngredientWithAmount
import click.alchemist.cook.compose.previewIngredients
import click.alchemist.cook.compose.previewTimers
import click.alchemist.cook.compose.recipe.FloatingCookingButton
import click.alchemist.cook.compose.recipe.RecipeExtendedInstructions
import click.alchemist.cook.compose.recipe.detail.RecipeImage
import click.alchemist.cook.compose.timer.TimerItem
import click.alchemist.cook.model.IngredientCategory
import click.alchemist.cook.model.Recipe
import click.alchemist.cook.viewmodel.TimerModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import me.onebone.toolbar.CollapsingToolbarScaffold
import me.onebone.toolbar.ScrollStrategy
import me.onebone.toolbar.rememberCollapsingToolbarScaffoldState
import org.koin.androidx.compose.koinViewModel
import java.io.File
import java.text.DateFormat
import java.util.Date


@Composable
fun CookingList() {
	val viewModel = koinViewModel<CookingListViewModel>()

	val hasExtendedGraph by viewModel.hasExtendedGraph.collectAsState(false)
	val recipes by viewModel.recipes.collectAsState(emptyList())

	val scope = rememberCoroutineScope()

	CookingListContent(
		hasExtendedGraph,
		recipes,
		viewModel::subscribeRecipe,
		viewModel::loadImage,
		onFinishRecipeClick = { scope.launch { viewModel.onFinishRecipeClick(it) } },
		onTimerClick = { item, timer -> scope.launch { viewModel.onTimerClick(item, timer) } },
		onAddMinute = viewModel::addMinute
	)
}


@Composable
private fun CookingListContent(
	hasExtendedGraph: Boolean,
	recipes: List<String>,
	recipeGetter: (String) -> Flow<CookingRecipeListItem>,
	imageLoader: suspend (Recipe) -> File?,
	onFinishRecipeClick: (CookingRecipeListItem) -> Unit,
	onTimerClick: (CookingRecipeListItem, TimerModel) -> Unit,
	onAddMinute: (TimerModel) -> Unit
) {

	val extendedGraphOffset = if (hasExtendedGraph) 1 else 0
	val pageCount = recipes.size + extendedGraphOffset
	val pagerState = rememberPagerState(pageCount = { pageCount })

	Box {
		Column(
			Modifier
				.fillMaxSize()
		) {
			// TopAppBar below already reserves/paints the status bar area itself via its default
			// windowInsets, and AppTheme draws the app-wide translucent status bar scrim - no need to
			// duplicate an (opaque) one here too.
			CollapsingToolbarScaffold(
				modifier = Modifier,
				state = rememberCollapsingToolbarScaffoldState(),
				scrollStrategy = ScrollStrategy.EnterAlways,
				toolbar = {
					TopAppBar(
						title = { Text(stringResource(R.string.title_cooking)) },
					)
				}) {
				if (recipes.isEmpty()) {
					NothingCooking(Modifier)
				} else {
					Box(
						Modifier
							.fillMaxSize()
					) {
						HorizontalPager(
							state = pagerState,
							key = { page ->
								if (page == 0 && hasExtendedGraph) {
									"Extended"
								} else {
									val recipeIndex = page - extendedGraphOffset
									if (recipeIndex >= 0 && recipeIndex <= recipes.lastIndex) {
										recipes[recipeIndex]
									}
									page
								}
							}) { page ->
							if (page == 0 && hasExtendedGraph) {
								ExtendedItem()
							} else {
								val recipeIndex = page - extendedGraphOffset
								if (recipeIndex >= 0 && recipeIndex <= recipes.lastIndex) {
									val recipeId = recipes[recipeIndex]
									RecipeItem(
										recipeId,
										recipeGetter,
										imageLoader,
										onFinishRecipeClick,
										onTimerClick = onTimerClick,
										onAddMinute = onAddMinute
									)
								}
							}
						}
					}
				}
			}
		}

		if (recipes.isNotEmpty()) {
			// This screen always sits above the app's persistent bottom NavigationBar, which doesn't
			// clip content away from itself - LocalBottomChromeInsets tracks exactly how much of it
			// (and, once it's fully scrolled away, the real system navigation bar underneath) is
			// currently showing, so the indicator stays clear of it instead of drawing behind it.
			val chromeBottomPadding = LocalBottomChromeInsets.current.asPaddingValues().calculateBottomPadding()
			HorizontalPagerIndicator(
				pageCount = pagerState.pageCount,
				currentPage = pagerState.currentPage,
				targetPage = pagerState.targetPage,
				currentPageOffsetFraction = pagerState.currentPageOffsetFraction,
				modifier = Modifier
					.align(Alignment.BottomCenter)
					.padding(16.dp)
					.padding(bottom = chromeBottomPadding),
			)
		}
	}
}


@Composable
private fun ExtendedItem() {
	val viewModel = koinViewModel<CookingListExtendedItemViewModel>()
	val item by viewModel.extendedGraph.collectAsState(initial = null)
	val extendedItem = item ?: return

	val timeFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
	val scope = rememberCoroutineScope()

	Column(
		modifier = Modifier
			.fillMaxSize()
	) {
		Row(
			Modifier
				.fillMaxWidth()
				.padding(8.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.SpaceBetween
		) {
			Column {
				if (extendedItem.startedAt > 0) {
					Row {
						Column {
							Text(stringResource(R.string.cooking_start_label))
							Text(stringResource(R.string.cooking_end_label))
						}
						Column(Modifier.padding(start = 8.dp)) {
							Text(timeFormat.format(Date(extendedItem.startedAt)))
							Text(timeFormat.format(Date(extendedItem.graph.endAt)))
						}
					}
				} else {
					Text(stringResource(R.string.cooking_not_started))
					Text(stringResource(R.string.cooking_end_projected_format, timeFormat.format(Date(extendedItem.graph.endAt))))
				}
			}

			Button(onClick = { scope.launch { viewModel.onStartCooking(extendedItem) } }) {
				Text(stringResource(if (extendedItem.graph.isPreview) R.string.start_cooking else R.string.stop_cooking))
			}
		}

		HorizontalDivider()

		// This screen always sits above the app's persistent bottom NavigationBar, which doesn't clip
		// content away from itself - LocalBottomChromeInsets tracks exactly how much of it (and, once
		// it's fully scrolled away, the real system navigation bar underneath) is currently showing,
		// on top of the usual bit of breathing room past the last item.
		val chromeBottomPadding = LocalBottomChromeInsets.current.asPaddingValues().calculateBottomPadding()
		RecipeExtendedInstructions(
			graphModel = extendedItem.graph,
			modifier = Modifier
				.weight(1f),
			onFinished = { scope.launch { viewModel.onCookingItemFinished(it) } },
			onTimerToggle = { scope.launch { viewModel.onCookingItemTimer(it) } },
			onAddMinute = viewModel::onAddMinute,
			contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 30.dp + chromeBottomPadding)
		)
	}
}


@Composable
private fun RecipeItem(
	recipeId: String,
	recipeGetter: (String) -> Flow<CookingRecipeListItem>,
	imageLoader: suspend (Recipe) -> File? = { null },
	onFinishRecipeClick: (CookingRecipeListItem) -> Unit = {},
	onTimerClick: (CookingRecipeListItem, TimerModel) -> Unit = { _, _ -> },
	onAddMinute: (TimerModel) -> Unit = {}
) {
	val recipeItem by recipeGetter(recipeId).collectAsState(null)
	val recipe = recipeItem
	if (recipe == null) {
		Box(Modifier.fillMaxSize())
	} else {
		RecipeItem(recipe, imageLoader, onFinishRecipeClick, onTimerClick, onAddMinute)
	}
}


@Composable
private fun RecipeItem(
	recipeItem: CookingRecipeListItem,
	imageLoader: suspend (Recipe) -> File? = { null },
	onFinishRecipeClick: (CookingRecipeListItem) -> Unit = {},
	onTimerClick: (CookingRecipeListItem, TimerModel) -> Unit = { _, _ -> },
	onAddMinute: (TimerModel) -> Unit = {}
) {
	val recipe = recipeItem.recipe
	val scrollState = rememberScrollState()
	// This screen always sits above the app's persistent bottom NavigationBar, which doesn't clip
	// content away from itself - LocalBottomChromeInsets tracks exactly how much of it (and, once
	// it's fully scrolled away, the real system navigation bar underneath) is currently showing, on
	// top of the usual bit of breathing room past the bottom of the card.
	val chromeBottomPadding = LocalBottomChromeInsets.current.asPaddingValues().calculateBottomPadding()

	BoxWithConstraints(
		Modifier
			.fillMaxSize()
			.verticalScroll(scrollState)
			.padding(top = 8.dp, bottom = 30.dp + chromeBottomPadding, start = 8.dp, end = 8.dp)
	) {
		Card {
			val isWide = this@BoxWithConstraints.maxWidth > 400.dp

			Column {
				Box(contentAlignment = Alignment.BottomEnd) {
					RecipeImage(recipe, imageLoader, Modifier.aspectRatio(3f))
					FloatingCookingButton(isPlaning = true, { onFinishRecipeClick(recipeItem) }, Modifier.padding(8.dp))
				}

				if (isWide) {
					Row(Modifier.padding(8.dp)) {
						Column(Modifier.weight(0.7f)) {
							Text(
								text = recipe.name.ifBlank { stringResource(R.string.list_item_empty) },
								style = MaterialTheme.typography.headlineMedium
							)
							RecipeMarkdown(
								recipe.content,
								Modifier
									.fillMaxWidth()
									.padding(8.dp),
								sp = 18.sp
							)
						}
						Column(Modifier.weight(0.3f), horizontalAlignment = Alignment.End) {
							RecipeItemIngredients(recipeItem)
							RecipeItemTimers(recipeItem, onClick = { onTimerClick(recipeItem, it) }, onAddMinute)
						}
					}
				} else {
					Column(Modifier.padding(8.dp)) {

						Text(
							text = recipe.name.ifBlank { stringResource(R.string.list_item_empty) },
							style = MaterialTheme.typography.headlineMedium)
						RecipeMarkdown(
							text = recipe.content,
							modifier = Modifier.fillMaxWidth(),
							sp = MaterialTheme.typography.bodyLarge.fontSize
						)

						RecipeItemIngredients(recipeItem)
						RecipeItemTimers(recipeItem, onClick = { onTimerClick(recipeItem, it) }, onAddMinute)
					}
				}
			}
		}
	}
}


@Composable
private fun RecipeItemIngredients(recipeItem: CookingRecipeListItem) {
	if (recipeItem.ingredients.isNotEmpty()) {
		HeaderFilled(stringResource(R.string.cooking_ingredients_title, recipeItem.servings), Modifier.padding(vertical = 8.dp))
		for (ingredient in recipeItem.ingredients) {
			if (ingredient.unitCategory == IngredientCategory.HEADER) {
				Header(ingredient.name)
			} else {
				IngredientWithAmount(ingredient.ingredient, ingredient.amount)
			}
		}
	}
}


@Composable
private fun RecipeItemTimers(recipeItem: CookingRecipeListItem, onClick: (TimerModel) -> Unit, onAddMinute: (TimerModel) -> Unit) {
	if (recipeItem.timers.isNotEmpty()) {
		HeaderFilled(stringResource(R.string.recipe_tab_timer_title), Modifier.padding(vertical = 8.dp))
		for (timer in recipeItem.timers) {
			TimerItem(Modifier.padding(vertical = 4.dp), timer, onClick = onClick, onAddMinute = onAddMinute)
		}
	}
}

@Composable
private fun NothingCooking(modifier: Modifier = Modifier) {
	Column(
		modifier.then(
			Modifier
				.fillMaxSize()
				.padding(8.dp)
		),
		verticalArrangement = Arrangement.spacedBy(32.dp),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		Spacer(Modifier.weight(0.7f))
		Text(stringResource(R.string.list_item_empty_cooking), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
		Image(
			painterResource(R.drawable.logo), contentDescription = stringResource(R.string.content_description_logo),
			Modifier
				.fillMaxWidth()
				.weight(0.8f), contentScale = ContentScale.Fit
		)
		Spacer(Modifier.weight(1.1f))
	}
}


@Preview("Empty")
@Composable
private fun PreviewEmpty() {
	AppTheme {
		Surface(Modifier.fillMaxSize()) {
			NothingCooking()
		}
	}
}


@Preview("RecipeItem", group = "Recipe")
@Composable
private fun PreviewRecipeItem() {
	AppTheme {
		Surface(Modifier.fillMaxSize()) {
			RecipeItem(
				CookingRecipeListItem(
					Recipe("Recipe"),
					4,
					previewIngredients(),
					previewTimers()
				),
			)
		}
	}
}


@Preview("RecipeItemWide", widthDp = 800, group = "Recipe")
@Composable
private fun PreviewRecipeItemWide() {
	AppTheme {
		Surface(Modifier.fillMaxSize()) {
			RecipeItem(
				CookingRecipeListItem(
					Recipe("Recipe"),
					4,
					previewIngredients(),
					previewTimers()
				),
			)
		}
	}
}


@Preview("Extended")
@Composable
private fun PreviewExtended() {
	AppTheme {
		Surface(Modifier.fillMaxSize()) {
//            ExtendedItem(ExtendedCookingListItem(previewExtendedInstruction()))
		}
	}
}