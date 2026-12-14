package app.redflag.ui.apps

import android.app.Dialog
import android.app.TimePickerDialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.redflag.R
import app.redflag.container
import app.redflag.data.BlockingSchedule
import app.redflag.databinding.ItemSheetOptionBinding
import app.redflag.databinding.SheetScheduleBinding
import app.redflag.ui.common.AppSheet
import app.redflag.ui.common.formatMinuteOfDay
import kotlinx.coroutines.launch

/**
 * The hours during which an app is interrupted: all day (the default) or only from a start to an end, which may go past midnight.
 * The choice and the times survive a rotation, as does an open time picker.
 */
class ScheduleSheet : AppSheet() {
    private val packageName get() = requireArguments().getString(ARG_PACKAGE)!!
    private val appName get() = requireArguments().getString(ARG_NAME)!!

    private var limited = false
    private var start = DEFAULT_START
    private var end = DEFAULT_END
    private var binding: SheetScheduleBinding? = null
    private var rows: List<ItemSheetOptionBinding> = emptyList()
    private var baseTypeface: Typeface? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val args = requireArguments()
        limited = savedInstanceState?.getBoolean(KEY_LIMITED) ?: args.containsKey(ARG_START)
        start = savedInstanceState?.getInt(KEY_START) ?: args.getInt(ARG_START, DEFAULT_START)
        end = savedInstanceState?.getInt(KEY_END) ?: args.getInt(ARG_END, DEFAULT_END)

        val binding = SheetScheduleBinding.inflate(inflater, container, false)
        this.binding = binding
        binding.subtitle.text = getString(R.string.schedule_sheet_subtitle, appName)

        val options = listOf(
            R.string.schedule_option_all_day to R.string.schedule_option_all_day_hint,
            R.string.schedule_option_range to R.string.schedule_option_range_hint,
        )
        var baseTypeface: Typeface? = null
        val rows = options.mapIndexed { index, (title, hint) ->
            val row = ItemSheetOptionBinding.inflate(inflater, binding.options, false)
            row.divider.visibility = if (index == 0) View.GONE else View.VISIBLE
            row.radio.isSaveEnabled = false // restored by the sheet itself, see KEY_LIMITED
            row.title.setText(title)
            if (baseTypeface == null) baseTypeface = row.title.typeface
            row.hint.setText(hint)
            row.hint.visibility = View.VISIBLE
            row.row.setOnClickListener {
                limited = index == 1
                refresh()
            }
            binding.options.addView(row.root)
            row
        }
        this.rows = rows
        this.baseTypeface = baseTypeface

        binding.btnStart.setOnClickListener { pickTime(TAG_START, start) }
        binding.btnEnd.setOnClickListener { pickTime(TAG_END, end) }
        binding.btnCancel.setOnClickListener { dismiss() }
        binding.btnConfirm.setOnClickListener { save() }
        refresh()
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // The picker answers through a fragment result, so that it still reaches the sheet after a rotation.
        childFragmentManager.setFragmentResultListener(TimePickerFragment.RESULT, viewLifecycleOwner) { _, result ->
            val minute = result.getInt(TimePickerFragment.MINUTE)
            if (result.getString(TimePickerFragment.TARGET) == TAG_START) start = minute else end = minute
            refresh()
        }
    }

    /** The system's own time picker (not Material's), in the phone's 12/24-hour format. */
    private fun pickTime(tag: String, minuteOfDay: Int) {
        if (childFragmentManager.findFragmentByTag(tag) != null) return
        TimePickerFragment().apply {
            arguments = bundleOf(TimePickerFragment.TARGET to tag, TimePickerFragment.MINUTE to minuteOfDay)
        }.show(childFragmentManager, tag)
    }

    private fun refresh() {
        val binding = binding ?: return
        rows.forEachIndexed { index, row ->
            val checked = (index == 1) == limited
            row.radio.isChecked = checked
            row.title.setTypeface(baseTypeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
        }
        val context = requireContext()
        binding.btnStart.text = formatMinuteOfDay(context, start)
        binding.btnEnd.text = formatMinuteOfDay(context, end)
        binding.btnStart.contentDescription = getString(R.string.schedule_start) + ", " + binding.btnStart.text
        binding.btnEnd.contentDescription = getString(R.string.schedule_end) + ", " + binding.btnEnd.text
        listOf(binding.btnStart, binding.btnEnd).forEach { it.isEnabled = limited }
        binding.times.alpha = if (limited) 1f else 0.5f
        val note = when {
            !limited -> null
            start == end -> getString(R.string.schedule_same_times)
            end < start -> getString(R.string.schedule_overnight)
            else -> null
        }
        binding.timesNote.text = note
        binding.timesNote.visibility = if (note == null) View.GONE else View.VISIBLE
        binding.btnConfirm.isEnabled = !limited || start != end
    }

    private fun save() {
        val repository = requireContext().container.repository
        val pkg = packageName
        val limited = limited
        val start = start
        val end = end
        // The sheet closes at once: the save runs in the activity's scope, which outlives it.
        requireActivity().lifecycleScope.launch {
            if (limited) repository.setBlockingSchedule(pkg, start, end) else repository.clearBlockingSchedule(pkg)
        }
        dismiss()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LIMITED, limited)
        outState.putInt(KEY_START, start)
        outState.putInt(KEY_END, end)
    }

    override fun onDestroyView() {
        binding = null
        rows = emptyList()
        super.onDestroyView()
    }

    companion object {
        private const val TAG = "schedule_sheet"
        private const val TAG_START = "schedule_start"
        private const val TAG_END = "schedule_end"
        private const val ARG_PACKAGE = "package"
        private const val ARG_NAME = "name"
        private const val ARG_START = "start"
        private const val ARG_END = "end"
        private const val KEY_LIMITED = "limited"
        private const val KEY_START = "start"
        private const val KEY_END = "end"

        /** Suggested range when the user limits the hours for the first time. */
        private const val DEFAULT_START = 21 * 60
        private const val DEFAULT_END = 6 * 60

        fun show(activity: FragmentActivity, packageName: String, appName: String, current: BlockingSchedule?) {
            val manager = activity.supportFragmentManager
            if (manager.findFragmentByTag(TAG) != null) return
            ScheduleSheet().apply {
                arguments = bundleOf(ARG_PACKAGE to packageName, ARG_NAME to appName).apply {
                    if (current != null) {
                        putInt(ARG_START, current.startMinute)
                        putInt(ARG_END, current.endMinute)
                    }
                }
            }.show(manager, TAG)
        }
    }
}

/** Wraps the system [TimePickerDialog] so that it survives a rotation; the chosen time goes back to [ScheduleSheet]. */
class TimePickerFragment : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val args = requireArguments()
        val minute = args.getInt(MINUTE)
        return TimePickerDialog(
            requireContext(),
            { _, hour, min ->
                parentFragmentManager.setFragmentResult(RESULT, bundleOf(TARGET to args.getString(TARGET), MINUTE to hour * 60 + min))
            },
            minute / 60,
            minute % 60,
            DateFormat.is24HourFormat(requireContext()),
        )
    }

    companion object {
        const val RESULT = "schedule_time"
        const val TARGET = "target"
        const val MINUTE = "minute"
    }
}
