package click.alchemist.cook.ui.recipe.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import click.alchemist.cook.compose.RecipeMarkdown

@Composable
fun RecipeDetailInstruction(instructions: String, modifier: Modifier = Modifier, sp: TextUnit = MaterialTheme.typography.bodyLarge.fontSize) {
	Column(
		modifier = modifier.then(
			Modifier.verticalScroll(rememberScrollState())
		),
		verticalArrangement = Arrangement.Top
	) {
		RecipeMarkdown(
			instructions,
			Modifier
				.fillMaxWidth()
				.padding(horizontal = 16.dp, vertical = 16.dp),
			sp
		)
	}
}
