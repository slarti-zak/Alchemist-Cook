package click.alchemist.cook.ui.recipe.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import click.alchemist.cook.R
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.BackButton
import click.alchemist.cook.compose.CookIconButton
import click.alchemist.cook.compose.HeaderFilled
import click.alchemist.cook.compose.LocalBottomChromeInsets
import click.alchemist.cook.compose.previewIngredients
import click.alchemist.cook.compose.previewTimers
import click.alchemist.cook.compose.recipe.FloatingCookingButton
import click.alchemist.cook.compose.recipe.detail.RecipeImage
import click.alchemist.cook.extension.isNotNullOrBlank
import click.alchemist.cook.model.Recipe
import click.alchemist.cook.model.RecipeGraphNode
import click.alchemist.cook.viewmodel.IngredientModel
import click.alchemist.cook.viewmodel.RecipeGraphModel
import click.alchemist.cook.viewmodel.RecipeGraphNodeModel
import click.alchemist.cook.viewmodel.TimerModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.math.roundToInt


@Composable
fun RecipeDetail(
	recipeId: String,
	onBackNavigation: () -> Unit,
	onEdit: () -> Unit,
	navigateShopping: (recipeId: String, recipeServings: Int, servings: Int) -> Unit,
	sharedTransitionScope: SharedTransitionScope,
	animatedContentScope: AnimatedVisibilityScope
) {
	val viewModel = koinViewModel<RecipeDetailViewModel>(parameters = { parametersOf(recipeId) })

	val recipe by viewModel.recipe.collectAsState(null)
	val servings by viewModel.servings.collectAsState(1)

	val ingredients by viewModel.ingredients.collectAsState(emptyList())
	val timers by viewModel.timers.collectAsState(emptyList())

	LaunchedEffect(viewModel.closeEvent) {
		viewModel.closeEvent.first()
		onBackNavigation()
	}

	val scope = rememberCoroutineScope()
	RecipeDetailContent(
		recipe,
		viewModel.image,
		servings,
		ingredients,
		timers,
		viewModel.extraInstructions,
		viewModel.isPlanning,
		sharedLibrariesData = viewModel.sharedLibraries,
		onBackNavigation = onBackNavigation,
		onEdit = onEdit,
		onDelete = { scope.launch { viewModel.delete() } },
		onShare = { libraryId -> scope.launch { viewModel.share(libraryId) } },
		onServingChanged = { scope.launch { viewModel.userServings.emit(it) } },
		onTimerClick = { scope.launch { viewModel.toggleTimer(it) } },
		onTimerAddMinute = viewModel::addTimerMinute,
		onShoppingClick = {
			val localRecipe = recipe
			if (localRecipe != null) {
				navigateShopping(
					recipeId,
					localRecipe.serves.coerceAtLeast(1),
					servings
				)
			}
		},
		floatingButtonClick = { scope.launch { viewModel.toggleCooking() } },
		sharedTransitionScope = sharedTransitionScope,
		animatedContentScope = animatedContentScope
	)
}

const val RECIPE_IMAGE_FULL_HEIGHT = 200

/** How much slower the header image scrolls relative to the collapse itself, `1f` = no parallax. */
private const val IMAGE_PARALLAX_MULTIPLIER = 0.5f

@Composable
private fun RecipeDetailContent(
	recipe: Recipe?,
	recipeImageData: Flow<Any?>,
	servings: Int,
	ingredients: List<IngredientModel>,
	timers: List<TimerModel>,
	extendedData: Flow<RecipeGraphModel>,
	isPlaningData: Flow<Boolean>,
	sharedLibrariesData: Flow<List<click.alchemist.cook.service.store.LibraryConfig>> = kotlinx.coroutines.flow.flowOf(emptyList()),
	onBackNavigation: () -> Unit = { },
	floatingButtonClick: () -> Unit = {},
	onEdit: () -> Unit = { },
	onDelete: () -> Unit = { },
	onShare: (libraryId: String) -> Unit = {},
	onServingChanged: (Int) -> Unit = {},
	onShoppingClick: () -> Unit = {},
	onTimerClick: (TimerModel) -> Unit = {},
	onTimerAddMinute: (TimerModel) -> Unit = {},
	sharedTransitionScope: SharedTransitionScope,
	animatedContentScope: AnimatedVisibilityScope
) {
	var deleteDialog by rememberSaveable { mutableStateOf(false) }
	var shareDialog by rememberSaveable { mutableStateOf(false) }

	val isPlaning by isPlaningData.collectAsState(false)
	val sharedLibraries by sharedLibrariesData.collectAsState(emptyList())
	val recipeImage by recipeImageData.collectAsState(null)
	var hasPositioned by remember { mutableStateOf(false) }

	// Two-stage, `enterAlways`-style collapse (the app bar's own scroll flag in the old widget,
	// not `exitUntilCollapsed`): collapsing, the app bar gives up its scroll budget first and only
	// then does the header image start collapsing; expanding, the app bar claims scroll and comes
	// back immediately - regardless of where the content is scrolled to - before the image gets a
	// chance to re-expand. We let Material3's own TopAppBarScrollBehavior own the app bar's
	// height/visibility (that's what it's designed for; its heightOffsetLimit is derived from the
	// app bar's own height, not RECIPE_IMAGE_FULL_HEIGHT, so it can't be reused for the image
	// directly) and drive the image with our own bounded offset. `enterAlwaysScrollBehavior`
	// claims scroll in *both* directions from within onPreScroll, so attaching it as the outer
	// connection (on the Scaffold) and the image's as an inner one (further in, on the content
	// below) gives the app bar first refusal both ways: it collapses before the image, and - since
	// it doesn't wait for onPostScroll bubbling like exitUntilCollapsed would - it also reappears
	// before the image on the way back.
	val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())
	val imageHeightPx = with(LocalDensity.current) { RECIPE_IMAGE_FULL_HEIGHT.dp.toPx() }
	var imageOffsetPx by remember { mutableFloatStateOf(0f) }
	val headerNestedScrollConnection = remember(imageHeightPx) {
		object : NestedScrollConnection {
			// Scrolling up (finger moves up, content moves up): collapse the header before the
			// scrolling content gets to consume any of it, matching the `scroll` flag behaviour.
			override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
				if (available.y >= 0f) return Offset.Zero
				val previous = imageOffsetPx
				imageOffsetPx = (imageOffsetPx + available.y).coerceIn(-imageHeightPx, 0f)
				return Offset(0f, imageOffsetPx - previous)
			}

			// Scrolling down past what the content itself could consume (i.e. the content is
			// already at its top): re-expand the header with the leftover delta, matching
			// `exitUntilCollapsed`.
			override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
				if (available.y <= 0f) return Offset.Zero
				val previous = imageOffsetPx
				imageOffsetPx = (imageOffsetPx + available.y).coerceIn(-imageHeightPx, 0f)
				return Offset(0f, imageOffsetPx - previous)
			}
		}
	}

	Scaffold(
		// This screen always sits above the app's persistent bottom NavigationBar.
		// LocalBottomChromeInsets tracks exactly how much of that bar - and, once it's fully scrolled
		// away, the real system navigation bar underneath - is currently showing.
		contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.navigationBars).exclude(WindowInsets.ime).add(LocalBottomChromeInsets.current),
		topBar = {
			TopAppBar(
				title = {
					with(sharedTransitionScope) {
						val modifier = if (hasPositioned) {
							Modifier.sharedElement(
								rememberSharedContentState(key = "recipeText-${recipe?.id}"),
								animatedVisibilityScope = animatedContentScope,
								zIndexInOverlay = 100f
							)
						} else {
							Modifier.onGloballyPositioned { hasPositioned = true }
						}
						Text(
							text = (recipe?.name ?: "").ifBlank { stringResource(R.string.list_item_empty) },
							modifier = modifier
						)
					}
				},
				navigationIcon = { BackButton(onBackNavigation) },
				scrollBehavior = scrollBehavior,
				actions = {
					if (sharedLibraries.isNotEmpty()) {
						CookIconButton(
							onClick = { shareDialog = true },
							iconResource = R.drawable.ic_share_variant,
							contentDescription = stringResource(R.string.general_share)
						)
					}
					CookIconButton(
						onClick = onEdit,
						iconResource = R.drawable.ic_pencil,
						contentDescription = stringResource(R.string.general_edit)
					)
					CookIconButton(
						onClick = { deleteDialog = true },
						iconResource = R.drawable.ic_delete,
						contentDescription = stringResource(R.string.general_delete)
					)
				}
			)
		},
		floatingActionButton = { FloatingCookingButton(isPlaning, floatingButtonClick) },
		modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
	)
	{ paddingValues ->
		BoxWithConstraints(
			Modifier
				.padding(paddingValues)
				.nestedScroll(headerNestedScrollConnection)
		) {
			if (recipe == null) {
				CircularProgressIndicator(Modifier.align(Alignment.Center))
				return@BoxWithConstraints
			}

			with(LocalDensity.current) {
				val height = RECIPE_IMAGE_FULL_HEIGHT.dp + imageOffsetPx.toDp()
				// `layout_collapseMode="parallax"`: the visible window shrinks at the full collapse
				// rate (and clips), but the image itself only translates at a fraction of that rate,
				// so it lags behind and is progressively cropped at the trailing edge - it never gets
				// squashed/re-scaled, it just scrolls past slower than the rest of the UI.
				//
				// The image below uses `requiredHeight`, not `height`: a plain `.height()` still gets
				// coerced down to whatever (smaller) constraints this shrinking Box hands its child,
				// which was quietly squashing the image toward nothing as it collapsed - showing
				// Coil's transparent placeholder (the surface's white showing through) instead of a
				// cropped photo. `requiredHeight` keeps it at its true size regardless of the parent's
				// constraints, so there's always a full image for clipToBounds() to crop.
				Box(
					modifier = Modifier
						.fillMaxWidth()
						.height(height)
						.clipToBounds()
				) {
					with(sharedTransitionScope) {
						val recipeImageModifier = if (hasPositioned) {
							Modifier.sharedElement(
								rememberSharedContentState(key = "recipeImage-${recipe.id}"),
								animatedVisibilityScope = animatedContentScope,
							)
						} else {
							Modifier
						}
						RecipeImage(
							image = recipeImage,
							contentScale = ContentScale.Crop,
							modifier = Modifier
								.fillMaxWidth()
								.requiredHeight(RECIPE_IMAGE_FULL_HEIGHT.dp)
								.offset { IntOffset(0, (imageOffsetPx * IMAGE_PARALLAX_MULTIPLIER).roundToInt()) }
								.then(recipeImageModifier)
						)
					}
				}

				val extendedInstructions by extendedData.collectAsState(null)

				val hasInstructions = recipe.content.isNotNullOrBlank()
				val hasIngredients = ingredients.isNotEmpty()
				val hasTimers = timers.isNotEmpty()
				val hasExtendedInstructions = (extendedInstructions?.nodes?.size ?: 0) > 0

				val isWide = maxWidth >= 600.dp
				Column(Modifier.padding(top = height)) {
					val tabs = mutableListOf<RecipeTab>()
						.apply {
							if (isWide) {
								if (hasInstructions) {
									add(RecipeTab.Instructions)
								}
								if (hasExtendedInstructions) {
									add(RecipeTab.ExtendedInstructions)
								}
							} else {
								if (hasInstructions) {
									add(RecipeTab.Instructions)
								}
								if (hasExtendedInstructions) {
									add(RecipeTab.ExtendedInstructions)
								}
								if (hasIngredients) {
									add(RecipeTab.Ingredients)
								}
								if (hasTimers) {
									add(RecipeTab.Timer)
								}
							}
						}

					Row {
						RecipeContentTabs(
							Modifier.weight(2f),
							isWide,
							tabs = tabs,
							recipe = recipe,
							extendedInstructions = extendedInstructions,
							servings = servings,
							ingredients = ingredients,
							onServingChanged = onServingChanged,
							onShoppingClick = onShoppingClick,
							timers = timers,
							onTimerClick = onTimerClick,
							onTimerAddMinute = onTimerAddMinute
						)
						if (isWide && (hasTimers || hasIngredients)) {
							LazyColumn(
								Modifier
									.weight(1f)
									.widthIn(max = 300.dp),
								contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 100.dp),
								verticalArrangement = Arrangement.spacedBy(8.dp),
								content = {
									if (hasIngredients) {
										item {
											HeaderFilled(
												stringResource(R.string.cooking_ingredients_title, servings),
												Modifier.padding(vertical = 8.dp)
											)
										}
										recipeDetailIngredientListContent(servings, onServingChanged, onShoppingClick, ingredients)
									}

									if (hasTimers) {
										item {
											HeaderFilled(stringResource(R.string.recipe_tab_timer_title), Modifier.padding(vertical = 8.dp))
										}
										recipeDetailTimerListContent(timers, onTimerClick, onTimerAddMinute)
									}
								})
						}
					}
				}
			}
		}
	}

	if (deleteDialog) {
		DeleteDialog({ deleteDialog = false }, onDelete)
	}

	if (shareDialog) {
		ShareDialog(sharedLibraries, { shareDialog = false }) { libraryId ->
			shareDialog = false
			onShare(libraryId)
		}
	}
}

@Composable
private fun ShareDialog(
	libraries: List<click.alchemist.cook.service.store.LibraryConfig>,
	onDismiss: () -> Unit,
	onSelected: (libraryId: String) -> Unit
) {
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text(stringResource(R.string.recipe_share_dialog_title)) },
		text = {
			Column {
				libraries.forEach { library ->
					TextButton(onClick = { onSelected(library.id) }) {
						Text(library.label)
					}
				}
			}
		},
		confirmButton = {},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text(stringResource(R.string.general_cancel)) }
		}
	)
}


@Composable
private fun RecipeContentTabs(
	modifier: Modifier,
	isWide: Boolean,
	tabs: List<RecipeTab>,
	recipe: Recipe?,
	extendedInstructions: RecipeGraphModel?,
	servings: Int,
	ingredients: List<IngredientModel>,
	onServingChanged: (Int) -> Unit,
	onShoppingClick: () -> Unit,
	timers: List<TimerModel>,
	onTimerClick: (TimerModel) -> Unit,
	onTimerAddMinute: (TimerModel) -> Unit
) {
	if (tabs.isEmpty() || recipe == null) {
		return
	}

	Column(modifier) {
		if (tabs.size == 1) {
			SelectRecipeContentTab(
				tabs[0],
				isWide,
				recipe,
				extendedInstructions,
				servings,
				ingredients,
				onServingChanged,
				onShoppingClick,
				timers,
				onTimerClick,
				onTimerAddMinute
			)
		} else {
			val pagerState = rememberPagerState(
				initialPage = 0,
				pageCount = { tabs.size })
			SecondaryTabRow(selectedTabIndex = pagerState.currentPage,
				indicator = {
					TabRowDefaults.SecondaryIndicator(
						modifier = Modifier.tabIndicatorOffset(pagerState.currentPage, matchContentSize = false),
						color = MaterialTheme.colorScheme.secondary
					)
				}) {
				tabs.forEachIndexed { index, recipeTab ->
					when (recipeTab) {
						RecipeTab.Instructions -> RecipeTab(stringResource(R.string.recipe_tab_instructions_title), index, pagerState)
						RecipeTab.ExtendedInstructions -> RecipeTab(
							stringResource(R.string.recipe_tab_instructions_extended_title),
							index,
							pagerState
						)

						RecipeTab.Ingredients -> RecipeTab(stringResource(R.string.recipe_tab_ingredients_title), index, pagerState)
						RecipeTab.Timer -> RecipeTab(stringResource(R.string.recipe_tab_timer_title), index, pagerState)
					}
				}
			}

			HorizontalPager(
				state = pagerState,
				verticalAlignment = Alignment.Top,
				key = { pageIndex ->
					if (pageIndex < tabs.size) tabs[pageIndex] else pageIndex
				}) { pageIndex ->
				val tab = if (pageIndex < tabs.size) tabs[pageIndex] else return@HorizontalPager
				SelectRecipeContentTab(
					tab,
					isWide,
					recipe,
					extendedInstructions,
					servings,
					ingredients,
					onServingChanged,
					onShoppingClick,
					timers,
					onTimerClick,
					onTimerAddMinute
				)
			}
		}
	}
}


@Composable
private fun SelectRecipeContentTab(
	tab: RecipeTab,
	isWide: Boolean,
	recipe: Recipe,
	extendedInstructions: RecipeGraphModel?,
	servings: Int,
	ingredients: List<IngredientModel>,
	onServingChanged: (Int) -> Unit,
	onShoppingClick: () -> Unit,
	timers: List<TimerModel>,
	onTimerClick: (TimerModel) -> Unit,
	onTimerAddMinute: (TimerModel) -> Unit
) {
	when (tab) {
		RecipeTab.Instructions ->
			RecipeDetailInstruction(
				recipe.content,
				Modifier
					.fillMaxSize(),
				if (isWide) 18.sp else MaterialTheme.typography.bodyLarge.fontSize
			)

		RecipeTab.ExtendedInstructions -> RecipeDetailExtendedInstruction(extendedInstructions!!)
		RecipeTab.Ingredients -> RecipeDetailIngredientList(servings, ingredients, onServingChanged, onShoppingClick)
		RecipeTab.Timer -> RecipeDetailTimerList(timers, onTimerClick, onTimerAddMinute)
	}
}


@Composable
fun RecipeTab(title: String, tabIndex: Int, pagerState: PagerState) {
	val scope = rememberCoroutineScope()
	Tab(selected = (pagerState.targetPage) == tabIndex,
		onClick = { scope.launch { pagerState.animateScrollToPage(tabIndex) } }) {
		Text(title, Modifier.padding(vertical = 8.dp), textAlign = TextAlign.Center)
	}
}


@Composable
private fun DeleteDialog(
	onDismiss: () -> Unit,
	onYes: () -> Unit = {}
) {
	AlertDialog(
		onDismissRequest = onDismiss,
		confirmButton = { TextButton(onClick = onYes) { Text(stringResource(R.string.general_accept)) } },
		dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.general_cancel)) } },
		title = { Text(stringResource(R.string.recipe_delete_confirm_title)) },
		properties = DialogProperties(usePlatformDefaultWidth = true)
	)
}


@Preview(name = "Normal")
@Composable
private fun Preview() {
	AppTheme {
		SharedTransitionLayout {
			AnimatedContent(targetState = true) {
				RecipeDetailContent(
					recipe = Recipe("My Recipe", "My Instructions"),
					recipeImageData = MutableStateFlow(null),
					servings = 1,
					ingredients = previewIngredients(),
					timers = previewTimers(),
					extendedData = MutableStateFlow(
						RecipeGraphModel(
							nodes = listOf(RecipeGraphNodeModel(RecipeGraphNode("id1", "Instruction"), "")),
							true
						)
					),
					isPlaningData = MutableStateFlow(false),
					sharedTransitionScope = this@SharedTransitionLayout,
					animatedContentScope = this@AnimatedContent
				)
			}
		}
	}
}


@Preview(name = "Wide", widthDp = 1000, heightDp = 600)
@Composable
private fun PreviewWide() {
	AppTheme {
		SharedTransitionLayout {
			AnimatedContent(targetState = false) {
				RecipeDetailContent(
					recipe = Recipe("My Recipe Wide", "My Instructions"),
					recipeImageData = MutableStateFlow(null),
					servings = 1,
					ingredients = previewIngredients(),
					timers = previewTimers(),
					extendedData = MutableStateFlow(
						RecipeGraphModel(
							nodes = listOf(RecipeGraphNodeModel(RecipeGraphNode("id1", "Instruction"), "")),
							true
						)
					),
					isPlaningData = MutableStateFlow(false),
					sharedTransitionScope = this@SharedTransitionLayout,
					animatedContentScope = this@AnimatedContent
				)
			}
		}
	}
}


@Preview(name = "Wide no extended", widthDp = 1000, heightDp = 600)
@Composable
private fun PreviewWideNoExtended() {
	AppTheme {
		SharedTransitionLayout {
			AnimatedContent(targetState = false) {
				RecipeDetailContent(
					recipe = Recipe("My Recipe Wide", "My Instructions"),
					recipeImageData = MutableStateFlow(null),
					servings = 1,
					ingredients = previewIngredients(),
					timers = previewTimers(),
					extendedData = MutableStateFlow(RecipeGraphModel(emptyList(), true)),
					isPlaningData = MutableStateFlow(false),
					sharedTransitionScope = this@SharedTransitionLayout,
					animatedContentScope = this@AnimatedContent
				)
			}
		}
	}
}


