package click.alchemist.cook.service.markdown

import android.widget.TextView
import io.noties.markwon.editor.MarkwonEditor
import java.util.concurrent.ExecutorService

interface MarkdownService {
	fun getExecutor(): ExecutorService
	fun render(markdown: String, textView: TextView)

	/**
	 * Same rendering as [render], but sets the [TextView]'s text synchronously on the calling thread
	 * instead of scheduling it on a background executor. Use this for items inside a `LazyColumn`
	 * (e.g. the extended-instruction step list): [render]'s async text setter changes the view's
	 * height *after* Compose has already measured/laid out that list item, which the lazy list
	 * doesn't account for retroactively - items further down end up positioned as if every prior
	 * item were still at its pre-render (near-zero) height, and the list can't be scrolled far
	 * enough to reach the true end. The per-node text here is short, so precomputing it off the main
	 * thread has no meaningful benefit anyway.
	 */
	fun renderSync(markdown: String, textView: TextView)
	fun createEditor(): MarkwonEditor
}