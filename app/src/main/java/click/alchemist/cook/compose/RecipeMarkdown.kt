package click.alchemist.cook.compose

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import click.alchemist.cook.R
import click.alchemist.cook.extension.humanReadable
import click.alchemist.cook.service.recipe.RecipeTimerParser
import click.alchemist.cook.service.recipe.RegexRecipeTimerParser
import click.alchemist.cook.service.recipe.TimerOccurrence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownAnnotatorConfig
import com.mikepenz.markdown.model.markdownInlineContent

private const val TIMER_TAG_PREFIX = "recipe_timer_"
private val TIMER_ICON_SIZE = 20.dp

/**
 * Renders recipe markdown content (instructions, extended-instruction step text, ...) using
 * https://github.com/mikepenz/multiplatform-markdown-renderer.
 *
 * In addition to standard GFM, this recognizes the app's own `((name-HH:MM:SS))` inline timer
 * marker (see [RecipeTimerParser]) and renders it as a small clock icon followed by the
 * human-readable duration - replacing the old Markwon-based `TimerSpan`.
 */
@Composable
fun RecipeMarkdown(
	text: String,
	modifier: Modifier = Modifier,
	sp: TextUnit = MaterialTheme.typography.bodyLarge.fontSize,
	color: Color = MaterialTheme.colorScheme.onSurface,
	recipeTimerParser: RecipeTimerParser = remember { RegexRecipeTimerParser() },
) {
	val style = MaterialTheme.typography.bodyLarge.copy(fontSize = sp)
	val occurrences = remember(text, recipeTimerParser) { recipeTimerParser.findAll(text) }

	val density = LocalDensity.current
	val textMeasurer = rememberTextMeasurer()

	val inlineContent = remember(occurrences, style, density, color) {
		occurrences.associate { occurrence ->
			val label = occurrence.timer.duration.humanReadable()
			val labelWidthPx = textMeasurer.measure(AnnotatedString(label), style).size.width
			val totalWidth = with(density) { TIMER_ICON_SIZE + 4.dp + labelWidthPx.toDp() }
			timerTag(occurrence) to InlineTextContent(
				Placeholder(
					width = with(density) { totalWidth.toSp() },
					height = with(density) { TIMER_ICON_SIZE.toSp() },
					placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
				)
			) { altText -> TimerInlineContent(altText, style, color) }
		}
	}

	// A single un-terminated `\n` is how recipe instructions separate lines within one block -
	// keep it a real line break instead of the GFM-default soft-wrap space (`eolAsNewLine`).
	val annotator = remember(occurrences) {
		markdownAnnotator(
			config = markdownAnnotatorConfig(eolAsNewLine = true),
			annotate = { _, child ->
				val occurrence = occurrences.firstOrNull { child.startOffset in it.range }
				if (occurrence == null) {
					false
				} else {
					// Only the first token of the `((name-HH:MM:SS))` run emits the inline
					// content; every other token inside the same match is swallowed here so it
					// doesn't *also* get appended as plain text by the default handling.
					if (child.startOffset == occurrence.range.first) {
						appendInlineContent(timerTag(occurrence), occurrence.timer.duration.humanReadable())
					}
					true
				}
			}
		)
	}

	Markdown(
		content = text,
		colors = markdownColor(text = color),
		typography = markdownTypography(text = style, paragraph = style, list = style, ordered = style, bullet = style),
		annotator = annotator,
		inlineContent = markdownInlineContent(inlineContent),
		modifier = modifier,
	)
}

private fun timerTag(occurrence: TimerOccurrence) = "$TIMER_TAG_PREFIX${occurrence.range.first}"

@Composable
private fun TimerInlineContent(altText: String, style: TextStyle, color: Color) {
	CompositionLocalProvider(LocalContentColor provides color) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Icon(
				painter = painterResource(R.drawable.ic_timer_sand_empty),
				contentDescription = null,
				modifier = Modifier.size(TIMER_ICON_SIZE)
			)
			Spacer(Modifier.width(4.dp))
			Text(altText, style = style, color = color)
		}
	}
}
