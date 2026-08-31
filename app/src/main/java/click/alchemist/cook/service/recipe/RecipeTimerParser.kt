package click.alchemist.cook.service.recipe

import click.alchemist.cook.model.Recipe
import click.alchemist.cook.model.Timer

interface RecipeTimerParser {
    fun parse(recipe: Recipe): List<Timer>
    fun parseSingle(text: CharSequence, expectParenthesis: Boolean): Timer

    /**
     * Finds every `((name-HH:MM:SS))` timer marker in [text], together with the range of
     * characters (including the `((` `))` delimiters) each one occupies. Used to render inline
     * timer content (icon + duration) at the right spot in markdown-rendered text - see
     * [click.alchemist.cook.compose.RecipeMarkdown].
     */
    fun findAll(text: CharSequence): List<TimerOccurrence>
}

/**
 * A [Timer] found in some text, together with the range of characters (including the `((` `))`
 * delimiters) it was parsed from.
 */
data class TimerOccurrence(val range: IntRange, val timer: Timer)
