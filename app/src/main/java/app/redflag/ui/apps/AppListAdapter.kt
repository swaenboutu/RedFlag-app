package app.redflag.ui.apps

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.redflag.R
import app.redflag.data.displayLabel
import app.redflag.databinding.ItemAppBinding
import app.redflag.ui.common.applyCard
import app.redflag.ui.common.dp
import app.redflag.ui.common.themeColor
import app.redflag.ui.common.themeResId

/** The list of apps: a single white card, with the issues of each app as chips. */
class AppListAdapter(
    private val onClick: (AppItem) -> Unit,
) : ListAdapter<AppItem, AppListAdapter.ViewHolder>(Diff) {

    class ViewHolder(val binding: ItemAppBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            // Rounded icon corners: `clipToOutline` in XML needs Android 12.
            binding.icon.clipToOutline = true
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        with(holder.binding) {
            icon.setImageDrawable(item.app.icon)
            name.text = item.app.label
            appDivider.visibility = if (item.first) View.GONE else View.VISIBLE

            val labels = item.problems.mapNotNull { it.displayLabel(root.context, item.overrides) }
            subtitle.setText(R.string.problems_none)
            subtitle.visibility = if (labels.isEmpty()) View.VISIBLE else View.GONE
            chips.visibility = if (labels.isEmpty()) View.GONE else View.VISIBLE
            bindChips(chips, labels)

            root.setOnClickListener { onClick(item) }
            root.applyCard(roundTop = item.first, roundBottom = item.last, gapAfterDp = 0)
        }
    }

    /**
     * A single line of chips: the first one takes the room it needs (up to ~200 dp), the next one makes do with the rest, then
     * "+N" for the others.
     */
    private fun bindChips(container: LinearLayout, labels: List<String>) {
        container.removeAllViews()
        val shown = labels.take(MAX_CHIPS)
        shown.forEachIndexed { index, label ->
            container.addView(chip(container, label, maxWidthDp = if (index == 0 && shown.size > 1) 200 else 150))
        }
        val more = labels.size - shown.size
        if (more > 0) container.addView(chip(container, "+$more", maxWidthDp = 48))
    }

    private fun chip(parent: View, text: String, maxWidthDp: Int) = TextView(parent.context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 20.dp(parent)).apply {
            marginEnd = 6.dp(parent)
        }
        this.text = text
        background = androidx.core.content.ContextCompat.getDrawable(context, context.themeResId(R.attr.rf_drawable_bg_chip_warning))
        setTextColor(context.themeColor(R.attr.rf_color_on_warning_container))
        typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_medium)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
        gravity = android.view.Gravity.CENTER
        setPadding(8.dp(parent), 0, 8.dp(parent), 0)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        maxWidth = maxWidthDp.dp(parent)
        includeFontPadding = false
    }

    private object Diff : DiffUtil.ItemCallback<AppItem>() {
        override fun areItemsTheSame(old: AppItem, new: AppItem) = old.app.packageName == new.app.packageName
        // Not `old == new`: the icon is a new Drawable at each listing (no equals), every row would look changed and be rebound.
        // So the whole item is compared with the app (and its icon) taken from the new one; only the app's label is compared apart.
        override fun areContentsTheSame(old: AppItem, new: AppItem) =
            old.app.label == new.app.label && old.copy(app = new.app) == new
    }

    private companion object {
        const val MAX_CHIPS = 2
    }
}
