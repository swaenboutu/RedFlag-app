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
import app.redflag.data.BlockingHours
import app.redflag.data.BlockingSchedule
import app.redflag.data.hours
import app.redflag.databinding.ItemSheetOptionBinding
import app.redflag.databinding.SheetScheduleBinding
import app.redflag.ui.common.AppSheet
import app.redflag.ui.common.formatBlockingHours
import app.redflag.ui.common.formatMinuteOfDay
import kotlinx.coroutines.launch

/**
 * Blocking hours, in two modes:
 * - for one app (opened from its page): follow the default setting, all day, or only from a start to an end;
 * - the default setting (opened from the settings), for every app without its own choice: all day, or from a start to an end.
 * A range may go past midnight. The choice and the times survive a rotation, as does an open time picker.
 */
class ScheduleSheet : AppSheet() {
    /** Null in the settings: the sheet then edits the default hours. */
    private val packageName get() = requireArguments().getString(ARG_PACKAGE)
    private val forApp get() = packageName != null

    private var choice = Choice.ALL_DAY
    private var start = SUGGESTED_START
    private var end = SUGGESTED_END
    private var binding: SheetScheduleBinding? = null
    private var rows: List<Pair<Choice, ItemSheetOptionBinding>> = emptyList()
    private var baseTypeface: Typeface? = null

    private enum class Choice { DEFAULT, ALL_DAY, RANGE }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val args = requireArguments()
        val settings = requireContext().container.settings
        val default = settings.defaultBlockingHours.value
        val own = if (args.containsKey(ARG_START)) BlockingSchedule("", args.getInt(ARG_START), args.getInt(ARG_END)) else null
        val current: BlockingHours? = if (forApp) own?.hours() else default

        val initial = when {
            forApp && own == null -> Choice.DEFAULT
            current == null -> Choice.ALL_DAY
            else -> Choice.RANGE
        }
        // The times shown: the current ones, otherwise the default ones, otherwise a suggestion (the evening and the night).
        val shown = current ?: default
        choice = savedInstanceState?.getString(KEY_CHOICE)?.let(Choice::valueOf) ?: initial
        start = savedInstanceState?.getInt(KEY_START) ?: shown?.startMinute ?: SUGGESTED_START
        end = savedInstanceState?.getInt(KEY_END) ?: shown?.endMinute ?: SUGGESTED_END

        val binding = SheetScheduleBinding.inflate(inflater, container, false)
        this.binding = binding
        binding.subtitle.text = if (forApp) {
            getString(R.string.schedule_sheet_subtitle, args.getString(ARG_NAME))
        } else {
            getString(R.string.schedule_default_subtitle)
        }

        val options = buildList {
            if (forApp) add(Triple(Choice.DEFAULT, getString(R.string.schedule_option_default), formatBlockingHours(requireContext(), default)))
            add(Triple(Choice.ALL_DAY, getString(R.string.schedule_option_all_day), getString(R.string.schedule_option_all_day_hint)))
            add(Triple(Choice.RANGE, getString(R.string.schedule_option_range), getString(R.string.schedule_option_range_hint)))
        }
        var baseTypeface: Typeface? = null
        rows = options.mapIndexed { index, (option, title, hint) ->
            val row = ItemSheetOptionBinding.inflate(inflater, binding.options, false)
            row.divider.visibility = if (index == 0) View.GONE else View.VISIBLE
            row.radio.isSaveEnabled = false // restored by the sheet itself, see KEY_CHOICE
            row.title.text = title
            if (baseTypeface == null) baseTypeface = row.title.typeface
            row.hint.text = hint
            row.hint.visibility = View.VISIBLE
            row.row.setOnClickListener {
                choice = option
                refresh()
            }
            binding.options.addView(row.root)
            option to row
        }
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
        rows.forEach { (option, row) ->
            val checked = option == choice
            row.radio.isChecked = checked
            row.title.setTypeface(baseTypeface, if (checked) Typeface.BOLD else Typeface.NORMAL)
        }
        val limited = choice == Choice.RANGE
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
        val container = requireContext().container
        val pkg = packageName
        val choice = choice
        val hours = BlockingHours(start, end)
        if (pkg == null) {
            container.settings.setDefaultBlockingHours(if (choice == Choice.RANGE) hours else null)
        } else {
            // The sheet closes at once: the save runs in the activity's scope, which outlives it.
            requireActivity().lifecycleScope.launch {
                when (choice) {
                    Choice.DEFAULT -> container.repository.clearBlockingSchedule(pkg)
                    Choice.ALL_DAY -> container.repository.setBlockingAllDay(pkg)
                    Choice.RANGE -> container.repository.setBlockingSchedule(pkg, hours.startMinute, hours.endMinute)
                }
            }
        }
        dismiss()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CHOICE, choice.name)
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
        private const val KEY_CHOICE = "choice"
        private const val KEY_START = "start"
        private const val KEY_END = "end"

        /** Suggested range when no hours were chosen yet: the evening and the night. */
        private const val SUGGESTED_START = 21 * 60
        private const val SUGGESTED_END = 6 * 60

        /** The hours of one app; [own] is its own choice, null when it follows the default setting. */
        fun show(activity: FragmentActivity, packageName: String, appName: String, own: BlockingSchedule?) {
            val args = bundleOf(ARG_PACKAGE to packageName, ARG_NAME to appName)
            if (own != null) {
                args.putInt(ARG_START, own.startMinute)
                args.putInt(ARG_END, own.endMinute)
            }
            show(activity, args)
        }

        /** The default hours, for every app without its own choice (from the settings). */
        fun showDefault(activity: FragmentActivity) = show(activity, Bundle())

        private fun show(activity: FragmentActivity, args: Bundle) {
            val manager = activity.supportFragmentManager
            if (manager.findFragmentByTag(TAG) != null) return
            ScheduleSheet().apply { arguments = args }.show(manager, TAG)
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
