package com.custom.unlimitededitor

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale

enum class MarkdownTemplateType(val labelResId: Int) {
    DAILY_LOG(R.string.template_btn_daily_log),
    WEEKLY_PLANNER(R.string.template_btn_weekly_planner),
    MONTHLY_CALENDAR(R.string.template_btn_monthly_calendar),
    MEETING_NOTES(R.string.template_btn_meeting_notes),
    READING_NOTE(R.string.template_btn_reading_note),
    RETROSPECTIVE(R.string.template_btn_retrospective),
    CHECKLIST(R.string.template_btn_checklist),
    POMODORO(R.string.template_btn_pomodoro)
}

data class GeneratedMarkdownTemplate(
    val fileName: String,
    val content: String,
    val syntaxLang: SyntaxHighlighter.Lang = SyntaxHighlighter.Lang.MARKDOWN
)

data class MarkdownTemplateStrings(
    val tableColItem: String,
    val tableColDetail: String,
    val dailyFileSuffix: String,
    val dailyTitleSuffix: String,
    val dailyNoteTitle: String,
    val dailyNoteItems: List<String>,
    val dailyTipTitle: String,
    val dailyTipItems: List<String>,
    val dailyWarningTitle: String,
    val dailyWarningPlaceholder: String,
    val weeklyFileSuffix: String,
    val weeklyTitleSuffix: String,
    val weeklyNoteTitle: String,
    val weeklyNoteItems: List<String>,
    val weeklyWarningTitle: String,
    val weeklyWarningItems: List<String>,
    val monthlyFileSuffix: String,
    val monthlyTitleFormat: String,
    val weekdayHeaders: List<String>,
    val monthlyNoteTitle: String,
    val monthlyNoteItems: List<String>,
    val meetingFileSuffix: String,
    val meetingTitleSuffix: String,
    val meetingFieldDatetime: String,
    val meetingFieldLocation: String,
    val meetingFieldAttendees: String,
    val meetingFieldAuthor: String,
    val meetingNoteTitle: String,
    val meetingDiscussionHeading: String,
    val meetingTipTitle: String,
    val meetingWarningTitle: String,
    val meetingActionItem1: String,
    val readingFilePrefix: String,
    val readingFileDefaultBook: String,
    val readingTitlePrefix: String,
    val readingFieldAuthor: String,
    val readingFieldPeriod: String,
    val readingFieldCategory: String,
    val readingFieldRating: String,
    val readingNoteTitle: String,
    val readingQuotesHeading: String,
    val readingKeypointsHeading: String,
    val readingTipTitle: String,
    val readingApplyItem1: String,
    val retroFileSuffix: String,
    val retroTitleSuffix: String,
    val retroFieldPeriod: String,
    val retroFieldTarget: String,
    val retroKeepTitle: String,
    val retroProblemTitle: String,
    val retroTryTitle: String,
    val retroTryItem1: String,
    val retroSummaryHeading: String,
    val checklistFileSuffix: String,
    val checklistTitleSuffix: String,
    val checklistOverviewTitle: String,
    val checklistRequiredHeading: String,
    val checklistOptionalHeading: String,
    val checklistItem1: String,
    val checklistItem2: String,
    val checklistTipTitle: String,
    val pomodoroFileSuffix: String,
    val pomodoroTitleSuffix: String,
    val pomodoroFieldGoal: String,
    val pomodoroFieldSchedule: String,
    val pomodoroScheduleValue: String,
    val pomodoroFieldCompletedSessions: String = "Completed Sessions",
    val pomodoroNoteTitle: String,
    val pomodoroTask1: String,
    val pomodoroTipTitle: String,
    val pomodoroSessionFormat: String,
    val pomodoroWarningTitle: String,
    val pomodoroWarningPlaceholder: String,
    val syncNoteMonthly: String = "",
    val syncNoteWeekly: String = "",
    val syncNotePomodoro: String = "",
    val syncNoteDaily: String = "",
    val syncNoteMeeting: String = "",
    val syncNoteReading: String = "",
    val syncNoteChecklist: String = "",
    val syncNoteRetro: String = "",
    val dailyColEvent: String = "Target",
    val dailyColDate: String = "Date",
    val dailySampleEvent1: String = "Project deadline",
    val dailySampleEvent2: String = "Habit start",
    val readingFieldProgress: String = "Progress",
    val checklistFieldStatus: String = "Gate Status",
    val checklistStatusPendingFmt: String = "Pending (Required %1\$d/%2\$d)",
    val checklistStatusReady: String = "Ready (READY)",
    val retroMetricOutcome: String = "Outcome",
    val retroMetricFocus: String = "Focus",
    val retroMetricHealth: String = "Health",
    val retroFieldAverage: String = "Average"
)

object MarkdownTemplates {

    val ALL_TEMPLATES: List<MarkdownTemplateType> = MarkdownTemplateType.values().toList()

    val EMPTY_STATE_FEATURED_TEMPLATES: List<MarkdownTemplateType> = listOf(
        MarkdownTemplateType.DAILY_LOG,
        MarkdownTemplateType.WEEKLY_PLANNER,
        MarkdownTemplateType.MONTHLY_CALENDAR
    )

    const val POMODORO_DEFAULT_SESSIONS = 3
    const val SYNC_FRONTMATTER = "---\nte-sync: true\n---\n\n"

    private fun buildSyncFrontmatter(mode: String, note: String): String = buildString {
        append("---\nte-sync: true\nte-mode: ").append(mode).append('\n')
        val trimmedNote = note.trim()
        if (trimmedNote.isNotEmpty()) {
            append("# ").append(trimmedNote).append('\n')
        }
        append("---\n\n")
    }

    fun loadStrings(context: Context): MarkdownTemplateStrings {
        val parsedWeekdays = context.getString(R.string.template_weekdays_csv)
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val weekdays = if (parsedWeekdays.size == 7) {
            parsedWeekdays
        } else {
            listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        }
        return MarkdownTemplateStrings(
            tableColItem = context.getString(R.string.template_table_col_item),
            tableColDetail = context.getString(R.string.template_table_col_detail),
            dailyFileSuffix = context.getString(R.string.template_daily_file_suffix),
            dailyTitleSuffix = context.getString(R.string.template_daily_title_suffix),
            dailyNoteTitle = context.getString(R.string.template_daily_note_title),
            dailyNoteItems = listOf(
                context.getString(R.string.template_daily_note_item_1),
                context.getString(R.string.template_daily_note_item_2),
                context.getString(R.string.template_daily_note_item_3)
            ),
            dailyTipTitle = context.getString(R.string.template_daily_tip_title),
            dailyTipItems = listOf(
                context.getString(R.string.template_daily_tip_item_1),
                context.getString(R.string.template_daily_tip_item_2)
            ),
            dailyWarningTitle = context.getString(R.string.template_daily_warning_title),
            dailyWarningPlaceholder = context.getString(R.string.template_daily_warning_placeholder),
            weeklyFileSuffix = context.getString(R.string.template_weekly_file_suffix),
            weeklyTitleSuffix = context.getString(R.string.template_weekly_title_suffix),
            weeklyNoteTitle = context.getString(R.string.template_weekly_note_title),
            weeklyNoteItems = listOf(
                context.getString(R.string.template_weekly_note_item_1),
                context.getString(R.string.template_weekly_note_item_2)
            ),
            weeklyWarningTitle = context.getString(R.string.template_weekly_warning_title),
            weeklyWarningItems = listOf(
                context.getString(R.string.template_weekly_warning_item_1),
                context.getString(R.string.template_weekly_warning_item_2)
            ),
            monthlyFileSuffix = context.getString(R.string.template_monthly_file_suffix),
            monthlyTitleFormat = context.getString(R.string.template_monthly_title_fmt),
            weekdayHeaders = weekdays,
            monthlyNoteTitle = context.getString(R.string.template_monthly_note_title),
            monthlyNoteItems = listOf(
                context.getString(R.string.template_monthly_note_item_1),
                context.getString(R.string.template_monthly_note_item_2)
            ),
            meetingFileSuffix = context.getString(R.string.template_meeting_file_suffix),
            meetingTitleSuffix = context.getString(R.string.template_meeting_title_suffix),
            meetingFieldDatetime = context.getString(R.string.template_meeting_field_datetime),
            meetingFieldLocation = context.getString(R.string.template_meeting_field_location),
            meetingFieldAttendees = context.getString(R.string.template_meeting_field_attendees),
            meetingFieldAuthor = context.getString(R.string.template_meeting_field_author),
            meetingNoteTitle = context.getString(R.string.template_meeting_note_title),
            meetingDiscussionHeading = context.getString(R.string.template_meeting_discussion_heading),
            meetingTipTitle = context.getString(R.string.template_meeting_tip_title),
            meetingWarningTitle = context.getString(R.string.template_meeting_warning_title),
            meetingActionItem1 = context.getString(R.string.template_meeting_action_item_1),
            readingFilePrefix = context.getString(R.string.template_reading_file_prefix),
            readingFileDefaultBook = context.getString(R.string.template_reading_file_default_book),
            readingTitlePrefix = context.getString(R.string.template_reading_title_prefix),
            readingFieldAuthor = context.getString(R.string.template_reading_field_author),
            readingFieldPeriod = context.getString(R.string.template_reading_field_period),
            readingFieldCategory = context.getString(R.string.template_reading_field_category),
            readingFieldRating = context.getString(R.string.template_reading_field_rating),
            readingNoteTitle = context.getString(R.string.template_reading_note_title),
            readingQuotesHeading = context.getString(R.string.template_reading_quotes_heading),
            readingKeypointsHeading = context.getString(R.string.template_reading_keypoints_heading),
            readingTipTitle = context.getString(R.string.template_reading_tip_title),
            readingApplyItem1 = context.getString(R.string.template_reading_apply_item_1),
            retroFileSuffix = context.getString(R.string.template_retro_file_suffix),
            retroTitleSuffix = context.getString(R.string.template_retro_title_suffix),
            retroFieldPeriod = context.getString(R.string.template_retro_field_period),
            retroFieldTarget = context.getString(R.string.template_retro_field_target),
            retroKeepTitle = context.getString(R.string.template_retro_keep_title),
            retroProblemTitle = context.getString(R.string.template_retro_problem_title),
            retroTryTitle = context.getString(R.string.template_retro_try_title),
            retroTryItem1 = context.getString(R.string.template_retro_try_item_1),
            retroSummaryHeading = context.getString(R.string.template_retro_summary_heading),
            checklistFileSuffix = context.getString(R.string.template_checklist_file_suffix),
            checklistTitleSuffix = context.getString(R.string.template_checklist_title_suffix),
            checklistOverviewTitle = context.getString(R.string.template_checklist_overview_title),
            checklistRequiredHeading = context.getString(R.string.template_checklist_required_heading),
            checklistOptionalHeading = context.getString(R.string.template_checklist_optional_heading),
            checklistItem1 = context.getString(R.string.template_checklist_item_1),
            checklistItem2 = context.getString(R.string.template_checklist_item_2),
            checklistTipTitle = context.getString(R.string.template_checklist_tip_title),
            pomodoroFileSuffix = context.getString(R.string.template_pomodoro_file_suffix),
            pomodoroTitleSuffix = context.getString(R.string.template_pomodoro_title_suffix),
            pomodoroFieldGoal = context.getString(R.string.template_pomodoro_field_goal),
            pomodoroFieldSchedule = context.getString(R.string.template_pomodoro_field_schedule),
            pomodoroScheduleValue = context.getString(R.string.template_pomodoro_schedule_value),
            pomodoroFieldCompletedSessions = context.getString(R.string.template_pomodoro_field_completed_sessions),
            pomodoroNoteTitle = context.getString(R.string.template_pomodoro_note_title),
            pomodoroTask1 = context.getString(R.string.template_pomodoro_task_1),
            pomodoroTipTitle = context.getString(R.string.template_pomodoro_tip_title),
            pomodoroSessionFormat = context.getString(R.string.template_pomodoro_session_fmt),
            pomodoroWarningTitle = context.getString(R.string.template_pomodoro_warning_title),
            pomodoroWarningPlaceholder = context.getString(R.string.template_pomodoro_warning_placeholder),
            syncNoteMonthly = context.getString(R.string.template_sync_note_monthly),
            syncNoteWeekly = context.getString(R.string.template_sync_note_weekly),
            syncNotePomodoro = context.getString(R.string.template_sync_note_pomodoro),
            syncNoteDaily = context.getString(R.string.template_sync_note_daily),
            syncNoteMeeting = context.getString(R.string.template_sync_note_meeting),
            syncNoteReading = context.getString(R.string.template_sync_note_reading),
            syncNoteChecklist = context.getString(R.string.template_sync_note_checklist),
            syncNoteRetro = context.getString(R.string.template_sync_note_retro),
            dailyColEvent = context.getString(R.string.template_daily_col_event),
            dailyColDate = context.getString(R.string.template_daily_col_date),
            dailySampleEvent1 = context.getString(R.string.template_daily_sample_event_1),
            dailySampleEvent2 = context.getString(R.string.template_daily_sample_event_2),
            readingFieldProgress = context.getString(R.string.template_reading_field_progress),
            checklistFieldStatus = context.getString(R.string.template_checklist_field_status),
            checklistStatusPendingFmt = context.getString(R.string.template_checklist_status_pending_fmt),
            checklistStatusReady = context.getString(R.string.template_checklist_status_ready),
            retroMetricOutcome = context.getString(R.string.template_retro_metric_outcome),
            retroMetricFocus = context.getString(R.string.template_retro_metric_focus),
            retroMetricHealth = context.getString(R.string.template_retro_metric_health),
            retroFieldAverage = context.getString(R.string.template_retro_field_average)
        )
    }

    fun build(
        type: MarkdownTemplateType,
        strings: MarkdownTemplateStrings,
        nowMs: Long = System.currentTimeMillis()
    ): GeneratedMarkdownTemplate {
        val weekdays = if (strings.weekdayHeaders.size == 7) {
            strings.weekdayHeaders
        } else {
            listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        }
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val shortFmt = SimpleDateFormat("MM/dd", Locale.US)
        val cal = GregorianCalendar().apply { timeInMillis = nowMs }
        val dateStr = dateFmt.format(cal.time)
        val dowName = weekdays[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]

        val rawTemplate = when (type) {
            MarkdownTemplateType.DAILY_LOG -> {
                val futureCal = GregorianCalendar().apply {
                    timeInMillis = nowMs
                    add(Calendar.DAY_OF_MONTH, 7)
                }
                val futureDateStr = dateFmt.format(futureCal.time)
                val sb = StringBuilder()
                sb.append("# ").append(dateStr).append(" (").append(dowName).append(") ")
                    .append(strings.dailyTitleSuffix).append("\n\n")
                sb.append("| ").append(strings.dailyColEvent).append(" | ").append(strings.dailyColDate).append(" | D-Day |\n")
                sb.append("| --- | :---: | :---: |\n")
                sb.append("| ").append(strings.dailySampleEvent1).append(" | ").append(futureDateStr).append(" | D-7 |\n")
                sb.append("| ").append(strings.dailySampleEvent2).append(" | ").append(dateStr).append(" | D-Day |\n\n")
                sb.append("> [!NOTE] ").append(strings.dailyNoteTitle).append('\n')
                for (item in strings.dailyNoteItems) {
                    sb.append("> - [ ] ").append(item).append('\n')
                }
                sb.append('\n')
                sb.append("> [!TIP] ").append(strings.dailyTipTitle).append('\n')
                for (item in strings.dailyTipItems) {
                    sb.append("> - [ ] ").append(item).append('\n')
                }
                sb.append('\n')
                sb.append("> [!WARNING] ").append(strings.dailyWarningTitle).append('\n')
                sb.append("> ").append(strings.dailyWarningPlaceholder).append('\n')
                GeneratedMarkdownTemplate(
                    fileName = "${dateStr}_${strings.dailyFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.WEEKLY_PLANNER -> {
                val weekCal = GregorianCalendar().apply {
                    timeInMillis = nowMs
                    firstDayOfWeek = Calendar.MONDAY
                    minimalDaysInFirstWeek = 4
                }
                val isoWeek = weekCal.get(Calendar.WEEK_OF_YEAR)
                val isoYear = if (weekCal.get(Calendar.MONTH) == Calendar.DECEMBER && isoWeek == 1) {
                    weekCal.get(Calendar.YEAR) + 1
                } else if (weekCal.get(Calendar.MONTH) == Calendar.JANUARY && isoWeek >= 52) {
                    weekCal.get(Calendar.YEAR) - 1
                } else {
                    weekCal.get(Calendar.YEAR)
                }
                weekCal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                val mondayStr = dateFmt.format(weekCal.time)
                val weekHeaderNames = ArrayList<String>(7)
                val weekKeyCells = ArrayList<String>(7)
                for (i in 0 until 7) {
                    val dayDow = weekdays[(weekCal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
                    val shortDate = shortFmt.format(weekCal.time)
                    weekHeaderNames.add(dayDow)
                    weekKeyCells.add("`$shortDate`")
                    if (i < 6) weekCal.add(Calendar.DAY_OF_MONTH, 1)
                }
                val sundayStr = dateFmt.format(weekCal.time)
                val weekCode = String.format(Locale.US, "%04d-W%02d", isoYear, isoWeek)

                val sb = StringBuilder()
                sb.append("# ").append(weekCode).append(" ").append(strings.weeklyTitleSuffix)
                    .append(" (").append(mondayStr).append(" ~ ").append(sundayStr).append(")\n\n")
                sb.append("> [!NOTE] ").append(strings.weeklyNoteTitle).append('\n')
                for (item in strings.weeklyNoteItems) {
                    sb.append("> - [ ] ").append(item).append('\n')
                }
                sb.append('\n')
                sb.append("| ").append(weekHeaderNames.joinToString(" | ")).append(" |\n")
                sb.append("| ").append(List(7) { ":---:" }.joinToString(" | ")).append(" |\n")
                sb.append("| ").append(weekKeyCells.joinToString(" | ")).append(" |\n")
                sb.append("| ").append(List(7) { "" }.joinToString(" | ")).append(" |\n\n")
                sb.append("> [!WARNING] ").append(strings.weeklyWarningTitle).append('\n')
                for (item in strings.weeklyWarningItems) {
                    sb.append("> - [ ] ").append(item).append('\n')
                }
                GeneratedMarkdownTemplate(
                    fileName = "${weekCode}_${strings.weeklyFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.MONTHLY_CALENDAR -> {
                val targetYear = cal.get(Calendar.YEAR)
                val targetMonth = cal.get(Calendar.MONTH) + 1
                val monthCal = GregorianCalendar(targetYear, targetMonth - 1, 1)
                val firstDowOffset = (monthCal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
                val daysInMonth = monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
                val monthCode = String.format(Locale.US, "%04d-%02d", targetYear, targetMonth)
                val titleText = String.format(Locale.US, strings.monthlyTitleFormat, targetYear, targetMonth)

                val sb = StringBuilder()
                sb.append("# ").append(titleText).append("\n\n")
                sb.append("| ").append(weekdays.joinToString(" | ")).append(" |\n")
                sb.append("| ").append(List(7) { ":---:" }.joinToString(" | ")).append(" |\n")
                var day = 1
                var col = 0
                val rowCells = Array(7) { "" }
                while (col < firstDowOffset) {
                    rowCells[col] = ""
                    col++
                }
                while (day <= daysInMonth) {
                    rowCells[col] = "`$day`"
                    col++
                    if (col == 7 || day == daysInMonth) {
                        while (col < 7) {
                            rowCells[col] = ""
                            col++
                        }
                        sb.append("| ").append(rowCells.joinToString(" | ")).append(" |\n")
                        sb.append("| ").append(List(7) { "" }.joinToString(" | ")).append(" |\n")
                        for (k in 0 until 7) rowCells[k] = ""
                        col = 0
                    }
                    day++
                }
                sb.append('\n')
                sb.append("> [!NOTE] ").append(strings.monthlyNoteTitle).append('\n')
                for (item in strings.monthlyNoteItems) {
                    sb.append("> - [ ] ").append(item).append('\n')
                }
                GeneratedMarkdownTemplate(
                    fileName = "${monthCode}_${strings.monthlyFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.MEETING_NOTES -> {
                val sb = StringBuilder()
                sb.append("# ").append(dateStr).append(" ").append(strings.meetingTitleSuffix).append("\n\n")
                sb.append("| ").append(strings.tableColItem).append(" | ").append(strings.tableColDetail).append(" |\n")
                sb.append("| --- | --- |\n")
                sb.append("| ").append(strings.meetingFieldDatetime).append(" | ").append(dateStr).append(" |\n")
                sb.append("| ").append(strings.meetingFieldLocation).append(" |  |\n")
                sb.append("| ").append(strings.meetingFieldAttendees).append(" |  |\n")
                sb.append("| ").append(strings.meetingFieldAuthor).append(" |  |\n\n")
                sb.append("> [!NOTE] ").append(strings.meetingNoteTitle).append('\n')
                sb.append("> - \n\n")
                sb.append("## ").append(strings.meetingDiscussionHeading).append("\n\n")
                sb.append("- \n\n")
                sb.append("> [!TIP] ").append(strings.meetingTipTitle).append('\n')
                sb.append("> - \n\n")
                sb.append("> [!WARNING] ").append(strings.meetingWarningTitle).append('\n')
                sb.append("> - [ ] ").append(strings.meetingActionItem1).append('\n')
                GeneratedMarkdownTemplate(
                    fileName = "${dateStr}_${strings.meetingFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.READING_NOTE -> {
                val sb = StringBuilder()
                sb.append("# ").append(strings.readingTitlePrefix).append(" - ")
                    .append(strings.readingFileDefaultBook).append("\n\n")
                sb.append("| ").append(strings.tableColItem).append(" | ").append(strings.tableColDetail).append(" |\n")
                sb.append("| --- | --- |\n")
                sb.append("| ").append(strings.readingFieldAuthor).append(" |  |\n")
                sb.append("| ").append(strings.readingFieldPeriod).append(" | ").append(dateStr).append(" ~ |\n")
                sb.append("| ").append(strings.readingFieldCategory).append(" |  |\n")
                sb.append("| ").append(strings.readingFieldProgress).append(" | 0 / 300 (0%) |\n")
                sb.append("| ").append(strings.readingFieldRating).append(" | 0/5 |\n\n")
                sb.append("> [!NOTE] ").append(strings.readingNoteTitle).append('\n')
                sb.append("> \n\n")
                sb.append("## ").append(strings.readingQuotesHeading).append("\n\n")
                sb.append("> \n\n")
                sb.append("## ").append(strings.readingKeypointsHeading).append("\n\n")
                sb.append("- \n\n")
                sb.append("> [!TIP] ").append(strings.readingTipTitle).append('\n')
                sb.append("> - [ ] ").append(strings.readingApplyItem1).append('\n')
                GeneratedMarkdownTemplate(
                    fileName = "${strings.readingFilePrefix}_${strings.readingFileDefaultBook}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.RETROSPECTIVE -> {
                val sb = StringBuilder()
                sb.append("# ").append(dateStr).append(" ").append(strings.retroTitleSuffix).append("\n\n")
                sb.append("| ").append(strings.tableColItem).append(" | ").append(strings.tableColDetail).append(" |\n")
                sb.append("| --- | --- |\n")
                sb.append("| ").append(strings.retroFieldPeriod).append(" | ").append(dateStr).append(" |\n")
                sb.append("| ").append(strings.retroFieldTarget).append(" |  |\n")
                sb.append("| ").append(strings.retroMetricOutcome).append(" | 4/5 |\n")
                sb.append("| ").append(strings.retroMetricFocus).append(" | 4/5 |\n")
                sb.append("| ").append(strings.retroMetricHealth).append(" | 4/5 |\n")
                sb.append("| ").append(strings.retroFieldAverage).append(" | 4.0 / 5.0 |\n\n")
                sb.append("> [!NOTE] ").append(strings.retroKeepTitle).append('\n')
                sb.append("> - \n\n")
                sb.append("> [!WARNING] ").append(strings.retroProblemTitle).append('\n')
                sb.append("> - \n\n")
                sb.append("> [!TIP] ").append(strings.retroTryTitle).append('\n')
                sb.append("> - [ ] ").append(strings.retroTryItem1).append("\n\n")
                sb.append("## ").append(strings.retroSummaryHeading).append("\n\n")
                sb.append("- \n")
                GeneratedMarkdownTemplate(
                    fileName = "${dateStr}_${strings.retroFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.CHECKLIST -> {
                val pendingStatus = String.format(Locale.US, strings.checklistStatusPendingFmt, 0, 2)
                val sb = StringBuilder()
                sb.append("# ").append(dateStr).append(" ").append(strings.checklistTitleSuffix).append("\n\n")
                sb.append("| ").append(strings.tableColItem).append(" | ").append(strings.tableColDetail).append(" |\n")
                sb.append("| --- | --- |\n")
                sb.append("| ").append(strings.checklistFieldStatus).append(" | ").append(pendingStatus).append(" |\n\n")
                sb.append("> [!NOTE] ").append(strings.checklistOverviewTitle).append('\n')
                sb.append("> \n\n")
                sb.append("## ").append(strings.checklistRequiredHeading).append("\n\n")
                sb.append("- [ ] ").append(strings.checklistItem1).append('\n')
                sb.append("- [ ] ").append(strings.checklistItem2).append("\n\n")
                sb.append("## ").append(strings.checklistOptionalHeading).append("\n\n")
                sb.append("- [ ] ").append(strings.checklistItem1).append("\n\n")
                sb.append("> [!TIP] ").append(strings.checklistTipTitle).append('\n')
                sb.append("> \n")
                GeneratedMarkdownTemplate(
                    fileName = "${dateStr}_${strings.checklistFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }

            MarkdownTemplateType.POMODORO -> {
                val sb = StringBuilder()
                sb.append("# ").append(dateStr).append(" (").append(dowName).append(") ")
                    .append(strings.pomodoroTitleSuffix).append("\n\n")
                sb.append("| ").append(strings.tableColItem).append(" | ").append(strings.tableColDetail).append(" |\n")
                sb.append("| --- | --- |\n")
                sb.append("| ").append(strings.pomodoroFieldGoal).append(" |  |\n")
                sb.append("| ").append(strings.pomodoroFieldSchedule).append(" | ").append(strings.pomodoroScheduleValue).append(" |\n")
                sb.append("| ").append(strings.pomodoroFieldCompletedSessions).append(" | 0/").append(POMODORO_DEFAULT_SESSIONS).append(" |\n\n")
                sb.append("> [!NOTE] ").append(strings.pomodoroNoteTitle).append('\n')
                sb.append("> - [ ] ").append(strings.pomodoroTask1).append("\n\n")
                sb.append("> [!TIP] ").append(strings.pomodoroTipTitle).append('\n')
                for (sessionNum in 1..POMODORO_DEFAULT_SESSIONS) {
                    val label = String.format(Locale.US, strings.pomodoroSessionFormat, sessionNum)
                    sb.append("> - [ ] ").append(label).append('\n')
                }
                sb.append('\n')
                sb.append("> [!WARNING] ").append(strings.pomodoroWarningTitle).append('\n')
                sb.append("> ").append(strings.pomodoroWarningPlaceholder).append('\n')
                GeneratedMarkdownTemplate(
                    fileName = "${dateStr}_${strings.pomodoroFileSuffix}.md",
                    content = sb.toString().trimEnd()
                )
            }
        }
        val frontmatter = when (type) {
            MarkdownTemplateType.MONTHLY_CALENDAR -> buildSyncFrontmatter("monthly", strings.syncNoteMonthly)
            MarkdownTemplateType.WEEKLY_PLANNER -> buildSyncFrontmatter("weekly", strings.syncNoteWeekly)
            MarkdownTemplateType.POMODORO -> buildSyncFrontmatter("pomodoro", strings.syncNotePomodoro)
            MarkdownTemplateType.DAILY_LOG -> buildSyncFrontmatter("daily", strings.syncNoteDaily)
            MarkdownTemplateType.MEETING_NOTES -> buildSyncFrontmatter("meeting", strings.syncNoteMeeting)
            MarkdownTemplateType.READING_NOTE -> buildSyncFrontmatter("reading", strings.syncNoteReading)
            MarkdownTemplateType.CHECKLIST -> buildSyncFrontmatter("checklist", strings.syncNoteChecklist)
            MarkdownTemplateType.RETROSPECTIVE -> buildSyncFrontmatter("retro", strings.syncNoteRetro)
        }
        return rawTemplate.copy(content = frontmatter + rawTemplate.content)
    }
}

object MarkdownTemplateSyncEngine {

    enum class SyncDirection { TOP_TO_BOTTOM, BOTTOM_TO_TOP }

    private val TABLE_SEP_CELL_REGEX = Regex("""^:?-{1,}:?$""")
    private val BACKTICK_KEY_REGEX = Regex("""^`([^`]+)`$""")
    private val TE_SYNC_TRUE_REGEX = Regex("""^te-sync\s*:\s*true(?:\s+#.*)?$""", RegexOption.IGNORE_CASE)
    private val TE_MODE_REGEX = Regex("""^te-mode\s*:\s*([a-z0-9_-]+)(?:\s+#.*)?$""", RegexOption.IGNORE_CASE)
    private val DATE_LABEL_HINT_REGEX = Regex("""date|day|due|deadline|birth|날짜|일자|기한|마감|fecha|data|日付|日期""", RegexOption.IGNORE_CASE)
    private val PROGRESS_LABEL_HINT_REGEX = Regex("""progress|done|complete|session|task|check|status|count|ratio|진행|완료|세션|할\s*일|체크|현황|달성|progreso|complet|sesi|progresso|conclu|進捗|完了|セッション|进度|完成|進度|時段""", RegexOption.IGNORE_CASE)
    const val MAX_POMODORO_SESSIONS = 50
    private val POMODORO_SCHEDULE_CELL_REGEX = Regex("""^(\s*)(\d+)(\D+/\s*)(\d+)(\D*\(\s*)(\d+)(\D*\)\s*)$""")
    private val POMODORO_SESSION_LINE_REGEX = Regex("""^([ \t]*(?:>[ \t]*)*[-*+][ \t]+\[([ xX])\][ \t]+)(.*?\(\s*)(\d{1,3}:\d{2})(\s*\)\s*[:：][ \t]*)(.*)$""")
    private val POMODORO_NUMBER_REGEX = Regex("""\d+""")
    private val ISO_DATE_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")
    private val OPEN_PERIOD_REGEX = Regex("""^(\d{4}-\d{2}-\d{2})\s*~\s*$""")
    private val READING_PROGRESS_REGEX = Regex("""^(\d+)\s*/\s*(\d+)(?:\s*\(\d+%\))?$""")
    private val READING_STAR_RATING_REGEX = Regex("""^([0-5])\s*/\s*5$""")
    private val RETRO_METRIC_REGEX = Regex("""^(\d+(?:\.\d+)?)\s*/\s*(\d+(?:\.\d+)?)$""")
    private val RETRO_AVG_REGEX = Regex("""^\d+\.\d+\s*/\s*\d+\.\d+$""")
    private val ASSIGNEE_TOKEN_REGEX = Regex("""(?:^|\s)@[^\s@#\[\]()]+""")
    private val CHECKBOX_STATE_CAPTURE_REGEX = Regex("""^([ \t]*(?:>[ \t]*)*[-*+][ \t]+\[)([ xX])(\][ \t]+)(.*)$""")
    private val SUMMARY_LINK_REGEX = Regex("""^(?:~~)?\[(?:~~)?[^\[\]]+(?:~~)?\]\(#[^)\s]+\)(?:~~)?$""")
    private val LINK_WITH_APPENDED_TEXT_REGEX = Regex("""^((?:~~)?\[(?:~~)?[^\[\]]+(?:~~)?\]\(#[^)\s]+\)(?:~~)?)\s*(.+)$""")
    private val COMPLETE_LINK_WRAP_REGEX = Regex("""^\[([^\[\]]+)\]\(#[^)\s]+\)$""")
    private val EMBEDDED_LINK_REGEX = Regex("""\[([^\[\]]+)\]\(#[^)\s]+\)""")
    private val STRIKE_WRAP_REGEX = Regex("""^~~(.+)~~$""")
    private val SUMMARY_COUNT_BADGE_REGEX = Regex("""\s+\(\d+\)$""")
    private val BROKEN_PAREN_ANCHOR_SUFFIX_REGEX = Regex("""\s*\(#[^)\s]*\)?$""")
    private val BROKEN_BARE_ANCHOR_SUFFIX_REGEX = Regex("""\s*#[^\s()\[\]]+\)$""")
    private val WHITESPACE_RUN_REGEX = Regex("""\s+""")
    private val HEADING_LINE_REGEX = Regex("""^(#{1,6})\s+(.+?)(?:\s+#+\s*)?$""")
    private val DETAIL_HEADING_REGEX = Regex("""^(#{3,4})\s+(.+?)(?:\s+#+\s*)?$""")
    private val CALLOUT_TITLE_REGEX = Regex("""^>\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\](?:\s+(.*))?$""", RegexOption.IGNORE_CASE)
    private val CHECKBOX_LINE_REGEX = Regex("""^[ \t]*(?:>[ \t]*)*[-*+][ \t]+\[([ xX])\](?:[ \t]+(.*)|$)""")
    private val CHECKBOX_PREFIX_CAPTURE_REGEX = Regex("""^([ \t]*(?:>[ \t]*)*[-*+][ \t]+\[[ xX]\][ \t]+)(.*)$""")
    private val HR_REGEX = Regex("""^([-*_])(?:[ \t]*\1){2,}[ \t]*$""")
    private val PROGRESS_RATIO_REGEX = Regex("""^(\d+)\s*/\s*(\d+)(\s*\(\d+%\))?$""")
    private val H1_YEAR_MONTH_REGEX = Regex("""^#\s+.*?(?:19|20)\d{2}\D+(\d{1,2})(?!\d)""")
    private val DAY_NUMBER_REGEX = Regex("""^([1-9]|[12]\d|3[01])$""")
    private val ANCHOR_STRIP_REGEX = Regex("""[`~/\\()\[\]{}.,:;!?'"@#$%^&*+=<>|]+""")
    private val WORD_TOKEN_REGEX = Regex("""[a-z0-9\uAC00-\uD7A3]+""")
    private val CJK_KANA_RUN_REGEX = Regex("""[\u3040-\u30FF\u4E00-\u9FFF]+""")

    private data class ParsedTable(
        val headerLineIdx: Int,
        val sepLineIdx: Int,
        val lastBodyLineIdx: Int,
        val colCount: Int
    )

    private data class KeyValueRowPair(
        val keyRowIdx: Int,
        val contentRowIdx: Int
    )

    private data class DetailCheckboxItem(
        val lineIdx: Int,
        val checked: Boolean,
        val label: String
    )

    private data class DetailSection(
        val headingLineIdx: Int,
        val headingLevel: Int,
        val headingText: String,
        val endLineIdx: Int,
        val items: List<DetailCheckboxItem>
    )

    private data class ScopedCheckbox(
        val lineIdx: Int,
        val sectionTitle: String,
        val headingLevel: Int,
        val checked: Boolean
    )

    private data class TopCellSyncOp(
        val rawKey: String,
        val baseKeyword: String,
        val appendedKeyword: String?
    )

    data class WeeklyRowExpandResult(
        val lines: List<String>,
        val targetLine: Int,
        val targetCol: Int,
        val addedRow: Boolean
    )

    data class PomodoroSessionEnterResult(
        val lines: List<String>,
        val targetLine: Int,
        val targetCol: Int
    )

    data class PomodoroSummary(
        val focusMinutes: Int,
        val breakMinutes: Int,
        val completedSessions: Int,
        val totalSessions: Int
    )

    data class ChecklistGateLabels(
        val ready: String = "Ready (READY)",
        val pendingFmt: String = "Pending (Required %1\$d/%2\$d)"
    )

    data class RetroScoreItem(
        val label: String,
        val score: Double,
        val maxScore: Double
    )

    data class RetroSummary(
        val items: List<RetroScoreItem>,
        val average: Double,
        val maxScore: Double
    )

    private data class PomodoroSessionLine(
        val lineIdx: Int,
        val prefix: String,
        val checked: Boolean,
        val headBeforeTime: String,
        val timeText: String,
        val afterTimeBeforeMemo: String,
        val memo: String
    )

    private data class PomodoroDocInfo(
        val table: ParsedTable,
        val scheduleRowIdx: Int,
        val scheduleMatch: MatchResult,
        val focusMinutes: Int,
        val breakMinutes: Int,
        val scheduleSessionCount: Int,
        val completedRowIdx: Int?,
        val completedHadPercent: Boolean,
        val sessions: List<PomodoroSessionLine>
    )

    fun hasSyncOptIn(lines: List<String>): Boolean {
        val fmEnd = MarkdownConverter.parseYamlFrontmatterEnd(lines)
        if (fmEnd <= 0) return false
        for (i in 1 until fmEnd) {
            if (TE_SYNC_TRUE_REGEX.matches(lines[i].trim())) {
                return true
            }
        }
        return false
    }

    fun readSyncMode(lines: List<String>): String? {
        val fmEnd = MarkdownConverter.parseYamlFrontmatterEnd(lines)
        if (fmEnd <= 0) return null
        var hasOptIn = false
        var mode: String? = null
        for (i in 1 until fmEnd) {
            val trimmed = lines[i].trim()
            if (TE_SYNC_TRUE_REGEX.matches(trimmed)) {
                hasOptIn = true
            } else if (mode == null) {
                TE_MODE_REGEX.matchEntire(trimmed)?.let {
                    mode = it.groupValues[1].lowercase(Locale.ROOT)
                }
            }
        }
        return if (hasOptIn) mode else null
    }

    fun resolvePomodoroBreakMinutes(focusMinutes: Int, fallbackBreak: Int = 10): Int = when {
        focusMinutes == 25 -> 5
        focusMinutes in 1..59 -> 60 - focusMinutes
        else -> fallbackBreak
    }

    private data class DocumentTableStructure(
        val mode: String?,
        val codeMask: BooleanArray,
        val tables: List<ParsedTable>
    )

    private fun analyzeTableStructure(lines: List<String>): DocumentTableStructure {
        val codeMask = computeFencedCodeMask(lines)
        return DocumentTableStructure(
            mode = readSyncMode(lines),
            codeMask = codeMask,
            tables = findTables(lines, codeMask)
        )
    }

    internal fun isEditableSyncTableRow(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        val structure = analyzeTableStructure(lines)
        return isRuleAContentRow(lines, lineIndex, structure) ||
            isPomodoroScheduleRow(lines, lineIndex, structure) ||
            isSyncableMetadataTableRow(lineIndex, structure)
    }

    fun shouldInterceptTableRowEnter(
        lines: List<String>,
        lineIndex: Int,
        lang: SyntaxHighlighter.Lang
    ): Boolean {
        if (lang != SyntaxHighlighter.Lang.MARKDOWN || !hasSyncOptIn(lines) || lineIndex !in lines.indices) {
            return false
        }
        val structure = analyzeTableStructure(lines)
        return isRuleAContentRow(lines, lineIndex, structure) ||
            isWeeklyExpandableTableRow(lines, lineIndex, structure) ||
            isPomodoroScheduleRow(lines, lineIndex, structure) ||
            isSyncableMetadataTableRow(lineIndex, structure)
    }

    fun isReadingModeDocument(lines: List<String>): Boolean =
        hasSyncOptIn(lines) && readSyncMode(lines) == "reading"

    fun isSyncableMetadataTableRow(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        return isSyncableMetadataTableRow(lineIndex, analyzeTableStructure(lines))
    }

    private fun isSyncableMetadataTableRow(
        lineIndex: Int,
        structure: DocumentTableStructure
    ): Boolean {
        val mode = structure.mode ?: return false
        if (mode != "daily" && mode != "reading" && mode != "retro") return false
        if (structure.codeMask[lineIndex]) return false
        val table = structure.tables.firstOrNull { lineIndex in (it.sepLineIdx + 1)..it.lastBodyLineIdx } ?: return false
        return if (mode == "daily") table.colCount >= 3 else table.colCount >= 2
    }

    fun formatDDayLabel(targetIsoDate: String, nowMs: Long): String? {
        val m = ISO_DATE_REGEX.matchEntire(targetIsoDate.trim()) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        if (mo !in 1..12 || d !in 1..31) return null
        val targetCal = GregorianCalendar(y, mo - 1, d, 12, 0, 0).apply {
            isLenient = false
        }
        val todayCalRaw = GregorianCalendar().apply { timeInMillis = nowMs }
        val todayCal = GregorianCalendar(
            todayCalRaw.get(Calendar.YEAR),
            todayCalRaw.get(Calendar.MONTH),
            todayCalRaw.get(Calendar.DAY_OF_MONTH),
            12, 0, 0
        )
        return try {
            val diffDays = Math.round((targetCal.timeInMillis - todayCal.timeInMillis) / 86_400_000.0).toInt()
            when {
                diffDays > 0 -> "D-$diffDays"
                diffDays == 0 -> "D-Day"
                else -> "D+${-diffDays}"
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun syncDailyDocument(lines: List<String>, nowMs: Long): List<String>? {
        val working = ArrayList(lines)
        val mask = computeFencedCodeMask(working)
        val tables = findTables(working, mask)
        var changed = false
        for (table in tables) {
            if (table.colCount < 3) continue
            for (r in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                val cells = ArrayList(splitTableRow(working[r]))
                if (cells.size < 3) continue
                val dday = formatDDayLabel(cells[1], nowMs) ?: continue
                if (cells[2] != dday) {
                    cells[2] = dday
                    working[r] = formatTableRow(cells, table.colCount)
                    changed = true
                }
            }
        }
        return if (changed) working else null
    }

    private fun normalizeActionItemKey(label: String): String =
        WHITESPACE_RUN_REGEX.replace(label.trim(), " ").lowercase(Locale.ROOT)

    private fun syncMeetingDocument(lines: List<String>, editedLineIndex: Int?): List<String>? {
        val working = ArrayList(lines)
        val mask = computeFencedCodeMask(working)
        var warningHeaderIdx = -1
        for (i in working.indices) {
            if (mask[i]) continue
            val cm = CALLOUT_TITLE_REGEX.matchEntire(working[i].trim()) ?: continue
            if (cm.groupValues[1].equals("WARNING", ignoreCase = true)) {
                warningHeaderIdx = i
                break
            }
        }
        if (warningHeaderIdx < 0) return null
        var warningEndIdx = warningHeaderIdx
        var k = warningHeaderIdx + 1
        while (k < working.size) {
            if (mask[k] || !working[k].trim().startsWith(">")) break
            warningEndIdx = k
            k++
        }

        val bodyItems = ArrayList<Pair<Int, Pair<Boolean, String>>>()
        for (i in working.indices) {
            if (mask[i] || i in warningHeaderIdx..warningEndIdx) continue
            val m = CHECKBOX_STATE_CAPTURE_REGEX.matchEntire(working[i]) ?: continue
            val label = m.groupValues[4].trim()
            if (label.isNotEmpty() && ASSIGNEE_TOKEN_REGEX.containsMatchIn(label)) {
                bodyItems.add(i to ((m.groupValues[2] != " ") to label))
            }
        }

        val warningItems = ArrayList<Pair<Int, Pair<Boolean, String>>>()
        for (i in (warningHeaderIdx + 1)..warningEndIdx) {
            val m = CHECKBOX_STATE_CAPTURE_REGEX.matchEntire(working[i]) ?: continue
            val label = m.groupValues[4].trim()
            if (label.isNotEmpty() && ASSIGNEE_TOKEN_REGEX.containsMatchIn(label)) {
                warningItems.add(i to ((m.groupValues[2] != " ") to label))
            }
        }

        var changed = false
        val editedInWarning = editedLineIndex != null && editedLineIndex in (warningHeaderIdx + 1)..warningEndIdx

        if (editedInWarning) {
            val warningStateByKey = HashMap<String, Boolean>()
            for ((_, pair) in warningItems) {
                warningStateByKey[normalizeActionItemKey(pair.second)] = pair.first
            }
            for ((lineIdx, pair) in bodyItems) {
                val targetState = warningStateByKey[normalizeActionItemKey(pair.second)] ?: continue
                if (targetState != pair.first) {
                    val m = CHECKBOX_STATE_CAPTURE_REGEX.matchEntire(working[lineIdx]) ?: continue
                    val mark = if (targetState) "x" else " "
                    working[lineIdx] = "${m.groupValues[1]}$mark${m.groupValues[3]}${m.groupValues[4]}"
                    changed = true
                }
            }
        } else {
            val bodyStateByKey = LinkedHashMap<String, Pair<Boolean, String>>()
            for ((_, pair) in bodyItems) {
                bodyStateByKey[normalizeActionItemKey(pair.second)] = pair
            }
            val existingWarningKeys = HashSet<String>()
            for ((lineIdx, pair) in warningItems) {
                val key = normalizeActionItemKey(pair.second)
                existingWarningKeys.add(key)
                val bodyPair = bodyStateByKey[key] ?: continue
                if (bodyPair.first != pair.first) {
                    val m = CHECKBOX_STATE_CAPTURE_REGEX.matchEntire(working[lineIdx]) ?: continue
                    val mark = if (bodyPair.first) "x" else " "
                    working[lineIdx] = "${m.groupValues[1]}$mark${m.groupValues[3]}${m.groupValues[4]}"
                    changed = true
                }
            }
            var insertAt = warningEndIdx + 1
            for ((key, bodyPair) in bodyStateByKey) {
                if (key in existingWarningKeys) continue
                val mark = if (bodyPair.first) "x" else " "
                working.add(insertAt, "> - [$mark] ${bodyPair.second}")
                insertAt++
                changed = true
            }
        }
        return if (changed) working else null
    }

    private fun isRatingCellNotProgress(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.contains('%')) return false
        return READING_STAR_RATING_REGEX.matches(trimmed)
    }

    private fun syncReadingDocument(lines: List<String>, nowMs: Long): List<String>? {
        val working = ArrayList(lines)
        val mask = computeFencedCodeMask(working)
        val tables = findTables(working, mask)
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(GregorianCalendar().apply { timeInMillis = nowMs }.time)
        var changed = false

        for (table in tables) {
            if (table.colCount < 2) continue
            var completed = false
            var periodRowIdx = -1
            var periodStartDate = ""
            for (r in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                val cells = ArrayList(splitTableRow(working[r]))
                if (cells.size < 2) continue
                val valCell = cells[1].trim()
                OPEN_PERIOD_REGEX.matchEntire(valCell)?.let {
                    periodRowIdx = r
                    periodStartDate = it.groupValues[1]
                    return@let
                }
                if (isRatingCellNotProgress(valCell)) continue
                val pm = READING_PROGRESS_REGEX.matchEntire(valCell) ?: continue
                val cur = pm.groupValues[1].toIntOrNull() ?: continue
                val total = pm.groupValues[2].toIntOrNull() ?: continue
                if (total <= 0) continue
                val pct = ((cur * 100) / total).coerceIn(0, 100)
                val formatted = "$cur / $total ($pct%)"
                if (cells[1] != formatted) {
                    cells[1] = formatted
                    working[r] = formatTableRow(cells, table.colCount)
                    changed = true
                }
                if (cur >= total) {
                    completed = true
                }
            }
            if (completed && periodRowIdx >= 0 && periodStartDate.isNotEmpty()) {
                val cells = ArrayList(splitTableRow(working[periodRowIdx]))
                if (cells.size >= 2) {
                    val closed = "$periodStartDate ~ $todayStr"
                    if (cells[1] != closed) {
                        cells[1] = closed
                        working[periodRowIdx] = formatTableRow(cells, table.colCount)
                        changed = true
                    }
                }
            }
        }
        return if (changed) working else null
    }

    private fun syncChecklistDocument(
        lines: List<String>,
        labels: ChecklistGateLabels
    ): List<String>? {
        val working = ArrayList(lines)
        val mask = computeFencedCodeMask(working)
        val tables = findTables(working, mask)
        val gateTable = tables.firstOrNull { it.colCount >= 2 } ?: return null
        val statusRowIdx = gateTable.sepLineIdx + 1
        if (statusRowIdx > gateTable.lastBodyLineIdx) return null

        var reqHeadingIdx = -1
        for (i in (gateTable.lastBodyLineIdx + 1) until working.size) {
            if (mask[i]) continue
            if (HEADING_LINE_REGEX.matchEntire(working[i].trim())?.groupValues?.get(1)?.length == 2) {
                reqHeadingIdx = i
                break
            }
        }
        if (reqHeadingIdx < 0) return null

        var reqDone = 0
        var reqTotal = 0
        for (i in (reqHeadingIdx + 1) until working.size) {
            if (mask[i]) continue
            val trimmed = working[i].trim()
            if (HEADING_LINE_REGEX.matchEntire(trimmed)?.groupValues?.get(1)?.length == 2 ||
                CALLOUT_TITLE_REGEX.matches(trimmed) ||
                HR_REGEX.matches(trimmed)
            ) {
                break
            }
            val cb = CHECKBOX_LINE_REGEX.matchEntire(working[i]) ?: continue
            reqTotal++
            if (cb.groupValues[1] != " ") reqDone++
        }
        val newStatus = if (reqTotal > 0 && reqDone == reqTotal) {
            labels.ready
        } else {
            String.format(Locale.US, labels.pendingFmt, reqDone, reqTotal)
        }
        val cells = ArrayList(splitTableRow(working[statusRowIdx]))
        if (cells.size < 2 || cells[1] == newStatus) return null
        cells[1] = newStatus
        working[statusRowIdx] = formatTableRow(cells, gateTable.colCount)
        return working
    }

    fun extractRetroSummary(lines: List<String>): RetroSummary? {
        if (!hasSyncOptIn(lines) || readSyncMode(lines) != "retro") return null
        val mask = computeFencedCodeMask(lines)
        val tables = findTables(lines, mask)
        for (table in tables) {
            if (table.colCount < 2) continue
            val items = ArrayList<RetroScoreItem>()
            for (r in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                val cells = splitTableRow(lines[r])
                if (cells.size < 2) continue
                val valCell = cells[1].trim()
                if (RETRO_AVG_REGEX.matches(valCell)) continue
                val mm = RETRO_METRIC_REGEX.matchEntire(valCell) ?: continue
                val score = mm.groupValues[1].toDoubleOrNull() ?: continue
                val maxScore = mm.groupValues[2].toDoubleOrNull() ?: continue
                if (maxScore <= 0.0) continue
                items.add(RetroScoreItem(cells[0].trim(), score.coerceIn(0.0, maxScore), maxScore))
            }
            if (items.isNotEmpty()) {
                val avg = items.map { it.score }.average()
                val commonMax = items.first().maxScore
                return RetroSummary(items, avg, commonMax)
            }
        }
        return null
    }

    private fun syncRetroDocument(lines: List<String>): List<String>? {
        val working = ArrayList(lines)
        val mask = computeFencedCodeMask(working)
        val tables = findTables(working, mask)
        var changed = false
        for (table in tables) {
            if (table.colCount < 2) continue
            val scores = ArrayList<Double>()
            val maxScores = ArrayList<Double>()
            var avgRowIdx = -1
            for (r in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                val cells = splitTableRow(working[r])
                if (cells.size < 2) continue
                val valCell = cells[1].trim()
                if (RETRO_AVG_REGEX.matches(valCell)) {
                    avgRowIdx = r
                    continue
                }
                val mm = RETRO_METRIC_REGEX.matchEntire(valCell) ?: continue
                val score = mm.groupValues[1].toDoubleOrNull() ?: continue
                val maxScore = mm.groupValues[2].toDoubleOrNull() ?: continue
                if (maxScore <= 0.0) continue
                scores.add(score.coerceIn(0.0, maxScore))
                maxScores.add(maxScore)
            }
            if (avgRowIdx >= 0 && scores.isNotEmpty()) {
                val avg = scores.average()
                val commonMax = maxScores.first()
                val formatted = String.format(Locale.US, "%.1f / %.1f", avg, commonMax)
                val cells = ArrayList(splitTableRow(working[avgRowIdx]))
                if (cells.size >= 2 && cells[1] != formatted) {
                    cells[1] = formatted
                    working[avgRowIdx] = formatTableRow(cells, table.colCount)
                    changed = true
                }
            }
        }
        return if (changed) working else null
    }

    fun headingToAnchor(heading: String): String {
        val cleaned = ANCHOR_STRIP_REGEX.replace(heading.trim().lowercase(Locale.ROOT), "")
        return cleaned
            .replace(Regex("""\s+"""), "-")
            .replace(Regex("""-+"""), "-")
            .trim('-')
    }

    fun isGeneratedSummaryLink(cellText: String): Boolean {
        val trimmed = cellText.trim()
        return trimmed.isNotEmpty() && SUMMARY_LINK_REGEX.matches(trimmed)
    }

    fun sanitizeKeywordText(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        repeat(4) {
            val prev = s
            STRIKE_WRAP_REGEX.matchEntire(s)?.let { s = it.groupValues[1].trim() }
            COMPLETE_LINK_WRAP_REGEX.matchEntire(s)?.let { s = it.groupValues[1].trim() }
            if (s == prev) return@repeat
        }
        s = EMBEDDED_LINK_REGEX.replace(s) { it.groupValues[1].trim() }
        s = BROKEN_PAREN_ANCHOR_SUFFIX_REGEX.replace(s, "")
        s = BROKEN_BARE_ANCHOR_SUFFIX_REGEX.replace(s, "")
        s = s.trim()
        if (s.startsWith('[') && !s.contains(']')) s = s.removePrefix("[").trim()
        if (s.endsWith(']') && !s.contains('[')) s = s.removeSuffix("]").trim()
        return WHITESPACE_RUN_REGEX.replace(s, " ").trim()
    }

    fun extractEditableKeywordFromCell(cellText: String): String {
        val trimmed = cellText.trim()
        if (trimmed.isEmpty()) return ""
        val hadLinkWrapper = isGeneratedSummaryLink(trimmed)
        var cleaned = sanitizeKeywordText(trimmed)
        if (hadLinkWrapper) {
            cleaned = SUMMARY_COUNT_BADGE_REGEX.replace(cleaned, "").trim()
        }
        return cleaned
    }

    internal fun splitCellLinkAndAppendedText(cellText: String): Pair<String, String>? {
        val trimmed = cellText.trim()
        if (trimmed.isEmpty()) return null
        val match = LINK_WITH_APPENDED_TEXT_REGEX.matchEntire(trimmed) ?: return null
        val baseKeyword = extractEditableKeywordFromCell(match.groupValues[1])
        val appendedRaw = match.groupValues[2].trimStart(',', ';').trim()
        val appendedKeyword = sanitizeKeywordText(appendedRaw)
        if (appendedKeyword.isEmpty()) return null
        return baseKeyword to appendedKeyword
    }

    private fun unescapedPipePositions(line: String): List<Int> {
        val positions = ArrayList<Int>()
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '\\' && i + 1 < line.length && line[i + 1] == '|') {
                i += 2
                continue
            }
            if (ch == '|') positions.add(i)
            i++
        }
        return positions
    }

    fun tableCellIndexAtCol(line: String, col: Int): Int {
        if (!line.contains('|')) return -1
        val pipes = unescapedPipePositions(line)
        if (pipes.isEmpty()) return -1
        val safeCol = col.coerceIn(0, line.length)
        val hasLeadingPipe = line.trimStart().startsWith('|')
        var pipesBefore = 0
        for (p in pipes) {
            if (p < safeCol) pipesBefore++ else break
        }
        return if (hasLeadingPipe) {
            (pipesBefore - 1).coerceAtLeast(0)
        } else {
            pipesBefore
        }
    }

    fun resolveSafeCursorColAfterRowSync(oldLine: String, newLine: String, oldCol: Int): Int {
        if (!oldLine.contains('|') || !newLine.contains('|')) {
            return oldCol.coerceIn(0, newLine.length)
        }
        val cellIdx = tableCellIndexAtCol(oldLine, oldCol)
        if (cellIdx < 0) return oldCol.coerceIn(0, newLine.length)
        val newPipes = unescapedPipePositions(newLine)
        val hasLeadingPipe = newLine.trimStart().startsWith('|')
        val startPipeSlot = if (hasLeadingPipe) cellIdx else cellIdx - 1
        val endPipeSlot = startPipeSlot + 1
        val cellStart = if (startPipeSlot < 0) 0 else if (startPipeSlot < newPipes.size) newPipes[startPipeSlot] + 1 else return newLine.length
        val cellEnd = if (endPipeSlot < newPipes.size) newPipes[endPipeSlot] else newLine.length
        if (cellStart > cellEnd) return cellStart.coerceIn(0, newLine.length)
        val slice = newLine.substring(cellStart, cellEnd)
        val trimmedRight = slice.trimEnd()
        return if (trimmedRight.isEmpty()) {
            val leadSpaces = slice.indexOfFirst { !it.isWhitespace() }
            if (leadSpaces >= 0) cellStart + leadSpaces else cellStart.coerceAtMost(cellEnd)
        } else {
            (cellStart + trimmedRight.length).coerceIn(0, newLine.length)
        }
    }

    fun isRuleAContentRow(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        return isRuleAContentRow(lines, lineIndex, analyzeTableStructure(lines))
    }

    private fun isRuleAContentRow(
        lines: List<String>,
        lineIndex: Int,
        structure: DocumentTableStructure
    ): Boolean {
        if (structure.codeMask[lineIndex]) return false
        for (table in structure.tables) {
            if (lineIndex < table.sepLineIdx + 1 || lineIndex > table.lastBodyLineIdx) continue
            if (isWeeklyExpandableTable(lines, table)) continue
            if (findRuleAPairs(lines, table).any { it.contentRowIdx == lineIndex }) {
                return true
            }
        }
        return false
    }

    private fun isWeeklyExpandableTable(lines: List<String>, table: ParsedTable): Boolean {
        if (!hasSyncOptIn(lines) || table.colCount != 7) return false
        val keyRowIdx = table.sepLineIdx + 1
        if (keyRowIdx > table.lastBodyLineIdx || keyRowIdx !in lines.indices) return false
        val keyCells = splitTableRow(lines[keyRowIdx])
        if (!isBacktickKeyRow(keyCells)) return false
        val mode = readSyncMode(lines)
        if (mode == "weekly") return true
        if (mode != null) return false
        val keys = keyCells.mapNotNull { extractBacktickKey(it) }
        if (keys.isEmpty() || !keys.all { it.contains('/') }) return false
        for (r in (keyRowIdx + 1)..table.lastBodyLineIdx) {
            if (isBacktickKeyRow(splitTableRow(lines[r]))) return false
        }
        return true
    }

    fun isWeeklyExpandableTableRow(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        return isWeeklyExpandableTableRow(lines, lineIndex, analyzeTableStructure(lines))
    }

    private fun isWeeklyExpandableTableRow(
        lines: List<String>,
        lineIndex: Int,
        structure: DocumentTableStructure
    ): Boolean {
        if (structure.codeMask[lineIndex]) return false
        for (table in structure.tables) {
            if (isWeeklyExpandableTable(lines, table) && lineIndex in (table.sepLineIdx + 2)..table.lastBodyLineIdx) {
                return true
            }
        }
        return false
    }

    fun isWeeklyModeDocument(lines: List<String>): Boolean =
        hasSyncOptIn(lines) && readSyncMode(lines) == "weekly"

    fun isWeeklyCellStruckThrough(cellText: String): Boolean {
        val t = cellText.trim()
        return t.length > 4 && t.startsWith("~~") && t.endsWith("~~") && !t.substring(2, t.length - 2).contains("~~")
    }

    fun findWeeklyContentRowIndices(lines: List<String>): Set<Int> {
        if (!isWeeklyModeDocument(lines)) return emptySet()
        val codeMask = computeFencedCodeMask(lines)
        val tables = findTables(lines, codeMask)
        val rows = HashSet<Int>()
        for (table in tables) {
            if (!isWeeklyExpandableTable(lines, table)) continue
            for (r in (table.sepLineIdx + 2)..table.lastBodyLineIdx) {
                rows.add(r)
            }
        }
        return rows
    }

    fun toggleWeeklyTableCellStrike(
        lines: List<String>,
        lineIndex: Int,
        colIndex: Int,
        lang: SyntaxHighlighter.Lang = SyntaxHighlighter.Lang.MARKDOWN
    ): Pair<Int, String>? {
        if (lang != SyntaxHighlighter.Lang.MARKDOWN || !isWeeklyModeDocument(lines) || colIndex < 0) {
            return null
        }
        if (lineIndex !in lines.indices || lineIndex !in findWeeklyContentRowIndices(lines)) {
            return null
        }
        val codeMask = computeFencedCodeMask(lines)
        val table = findTables(lines, codeMask).firstOrNull {
            isWeeklyExpandableTable(lines, it) && lineIndex in (it.sepLineIdx + 2)..it.lastBodyLineIdx
        } ?: return null
        val cells = ArrayList(splitTableRow(lines[lineIndex]))
        if (colIndex !in cells.indices) return null
        val trimmed = cells[colIndex].trim()
        if (trimmed.isEmpty()) return null
        val updatedCell = if (isWeeklyCellStruckThrough(trimmed)) {
            trimmed.substring(2, trimmed.length - 2).trim()
        } else {
            "~~$trimmed~~"
        }
        if (updatedCell == trimmed) return null
        cells[colIndex] = updatedCell
        val updatedRow = formatTableRow(cells, table.colCount)
        return if (updatedRow != lines[lineIndex]) lineIndex to updatedRow else null
    }

    fun resolveCellInsertCol(line: String, cellIdx: Int): Int {
        if (!line.contains('|')) return line.length
        val pipes = unescapedPipePositions(line)
        if (pipes.isEmpty()) return line.length
        val hasLeadingPipe = line.trimStart().startsWith('|')
        val startPipeSlot = if (hasLeadingPipe) cellIdx else cellIdx - 1
        val endPipeSlot = startPipeSlot + 1
        val cellStart = if (startPipeSlot < 0) 0 else if (startPipeSlot < pipes.size) pipes[startPipeSlot] + 1 else return line.length
        val cellEnd = if (endPipeSlot < pipes.size) pipes[endPipeSlot] else line.length
        if (cellStart >= cellEnd) return cellStart.coerceIn(0, line.length)
        val slice = line.substring(cellStart, cellEnd)
        val trimmedRight = slice.trimEnd()
        return if (trimmedRight.isEmpty()) {
            (cellStart + 1).coerceAtMost(cellEnd).coerceIn(0, line.length)
        } else {
            (cellStart + trimmedRight.length).coerceIn(0, line.length)
        }
    }

    fun expandWeeklyTableRowOnEnter(
        lines: List<String>,
        rowLineIndex: Int,
        cursorCol: Int,
        lang: SyntaxHighlighter.Lang
    ): WeeklyRowExpandResult? {
        if (lang != SyntaxHighlighter.Lang.MARKDOWN || !hasSyncOptIn(lines) || rowLineIndex !in lines.indices) {
            return null
        }
        val codeMask = computeFencedCodeMask(lines)
        if (codeMask[rowLineIndex]) return null
        val tables = findTables(lines, codeMask)
        val table = tables.firstOrNull {
            isWeeklyExpandableTable(lines, it) && rowLineIndex in (it.sepLineIdx + 2)..it.lastBodyLineIdx
        } ?: return null

        val colIdx = tableCellIndexAtCol(lines[rowLineIndex], cursorCol).coerceIn(0, table.colCount - 1)
        for (r in (rowLineIndex + 1)..table.lastBodyLineIdx) {
            val cells = splitTableRow(lines[r])
            if (cells.getOrNull(colIdx).orEmpty().isBlank()) {
                return WeeklyRowExpandResult(
                    lines = lines,
                    targetLine = r,
                    targetCol = resolveCellInsertCol(lines[r], colIdx),
                    addedRow = false
                )
            }
        }
        val updated = ArrayList(lines)
        val newRow = formatTableRow(List(table.colCount) { "" }, table.colCount)
        val insertIdx = table.lastBodyLineIdx + 1
        updated.add(insertIdx, newRow)
        return WeeklyRowExpandResult(
            lines = updated,
            targetLine = insertIdx,
            targetCol = resolveCellInsertCol(newRow, colIdx),
            addedRow = true
        )
    }

    private fun parsePomodoroInfo(lines: List<String>, codeMask: BooleanArray? = null): PomodoroDocInfo? {
        if (!hasSyncOptIn(lines)) return null
        val mode = readSyncMode(lines)
        if (mode != null && mode != "pomodoro") return null
        val mask = codeMask ?: computeFencedCodeMask(lines)
        val tables = findTables(lines, mask)
        if (tables.isEmpty()) return null

        val sessions = ArrayList<PomodoroSessionLine>()
        for (i in lines.indices) {
            if (mask[i]) continue
            val m = POMODORO_SESSION_LINE_REGEX.matchEntire(lines[i]) ?: continue
            sessions.add(
                PomodoroSessionLine(
                    lineIdx = i,
                    prefix = m.groupValues[1],
                    checked = m.groupValues[2] != " ",
                    headBeforeTime = m.groupValues[3],
                    timeText = m.groupValues[4],
                    afterTimeBeforeMemo = m.groupValues[5],
                    memo = m.groupValues[6]
                )
            )
        }
        if (sessions.isEmpty()) return null

        for (table in tables) {
            if (table.colCount < 2) continue
            var scheduleRowIdx = -1
            var scheduleMatch: MatchResult? = null
            var completedRowIdx: Int? = null
            var completedHadPercent = false
            for (r in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                val cells = splitTableRow(lines[r])
                if (cells.size < 2) continue
                val valCell = cells[1].trim()
                if (scheduleRowIdx < 0) {
                    val sm = POMODORO_SCHEDULE_CELL_REGEX.matchEntire(valCell)
                    if (sm != null) {
                        scheduleRowIdx = r
                        scheduleMatch = sm
                        continue
                    }
                }
                if (completedRowIdx == null) {
                    val rm = PROGRESS_RATIO_REGEX.matchEntire(valCell)
                    if (rm != null) {
                        completedRowIdx = r
                        completedHadPercent = rm.groupValues[3].isNotEmpty()
                    }
                }
            }
            if (scheduleRowIdx >= 0 && scheduleMatch != null) {
                val focus = scheduleMatch.groupValues[2].toIntOrNull() ?: continue
                val brk = scheduleMatch.groupValues[4].toIntOrNull() ?: continue
                val sessCount = scheduleMatch.groupValues[6].toIntOrNull() ?: continue
                return PomodoroDocInfo(
                    table = table,
                    scheduleRowIdx = scheduleRowIdx,
                    scheduleMatch = scheduleMatch,
                    focusMinutes = focus,
                    breakMinutes = brk,
                    scheduleSessionCount = sessCount,
                    completedRowIdx = completedRowIdx,
                    completedHadPercent = completedHadPercent,
                    sessions = sessions
                )
            }
        }
        return null
    }

    fun isPomodoroDocument(lines: List<String>): Boolean = parsePomodoroInfo(lines) != null

    fun isPomodoroScheduleRow(lines: List<String>, lineIndex: Int): Boolean {
        val info = parsePomodoroInfo(lines) ?: return false
        return info.scheduleRowIdx == lineIndex
    }

    private fun isPomodoroScheduleRow(
        lines: List<String>,
        lineIndex: Int,
        structure: DocumentTableStructure
    ): Boolean {
        if (structure.mode != null && structure.mode != "pomodoro") return false
        if (structure.codeMask[lineIndex]) return false
        return isPomodoroScheduleRow(lines, lineIndex)
    }

    fun extractPomodoroSummary(lines: List<String>): PomodoroSummary? {
        val info = parsePomodoroInfo(lines) ?: return null
        val done = info.sessions.count { it.checked }
        return PomodoroSummary(
            focusMinutes = info.focusMinutes,
            breakMinutes = info.breakMinutes,
            completedSessions = done,
            totalSessions = info.sessions.size
        )
    }

    private fun buildNextPomodoroSessionLine(
        template: PomodoroSessionLine,
        sessionNumber: Int,
        focusMinutes: Int
    ): String {
        val uncheckedPrefix = template.prefix.replace(Regex("""\[[ xX]\]"""), "[ ]")
        val nextHead = if (POMODORO_NUMBER_REGEX.containsMatchIn(template.headBeforeTime)) {
            POMODORO_NUMBER_REGEX.replaceFirst(template.headBeforeTime, sessionNumber.toString())
        } else {
            "$sessionNumber ${template.headBeforeTime}"
        }
        val timeStr = String.format(Locale.US, "%02d:00", focusMinutes.coerceIn(1, 999))
        return "$uncheckedPrefix$nextHead$timeStr${template.afterTimeBeforeMemo}"
    }

    private fun rebuildPomodoroScheduleCell(
        match: MatchResult,
        focusMinutes: Int,
        breakMinutes: Int,
        sessionCount: Int
    ): String = match.groupValues[1] +
        focusMinutes +
        match.groupValues[3] +
        breakMinutes +
        match.groupValues[5] +
        sessionCount +
        match.groupValues[7]

    private fun formatProgressRatio(done: Int, total: Int, includePercent: Boolean): String =
        if (includePercent) {
            val pct = if (total > 0) (done * 100) / total else 0
            "$done/$total ($pct%)"
        } else {
            "$done/$total"
        }

    fun handlePomodoroLastSessionEnter(
        lines: List<String>,
        cursorLine: Int,
        cursorCol: Int,
        lang: SyntaxHighlighter.Lang
    ): PomodoroSessionEnterResult? {
        if (lang != SyntaxHighlighter.Lang.MARKDOWN) return null
        val info = parsePomodoroInfo(lines) ?: return null
        if (info.sessions.size >= MAX_POMODORO_SESSIONS) return null
        val lastSession = info.sessions.lastOrNull() ?: return null
        if (cursorLine != lastSession.lineIdx) return null
        val lineText = lines[cursorLine]
        if (cursorCol < lineText.trimEnd().length) return null

        val maxNum = info.sessions.mapNotNull {
            POMODORO_NUMBER_REGEX.find(it.headBeforeTime)?.value?.toIntOrNull()
        }.maxOrNull() ?: info.sessions.size
        val nextNum = maxOf(maxNum, info.sessions.size) + 1
        val newSessionLine = buildNextPomodoroSessionLine(lastSession, nextNum, info.focusMinutes)

        val working = ArrayList(lines)
        val insertIdx = lastSession.lineIdx + 1
        working.add(insertIdx, newSessionLine)
        val newTotal = info.sessions.size + 1
        val newDone = info.sessions.count { it.checked }

        val schedCells = ArrayList(splitTableRow(working[info.scheduleRowIdx]))
        if (schedCells.size >= 2) {
            schedCells[1] = rebuildPomodoroScheduleCell(
                info.scheduleMatch,
                info.focusMinutes,
                info.breakMinutes,
                newTotal
            )
            working[info.scheduleRowIdx] = formatTableRow(schedCells, info.table.colCount)
        }
        info.completedRowIdx?.let { compIdx ->
            val compCells = ArrayList(splitTableRow(working[compIdx]))
            if (compCells.size >= 2) {
                compCells[1] = formatProgressRatio(newDone, newTotal, info.completedHadPercent)
                working[compIdx] = formatTableRow(compCells, info.table.colCount)
            }
        }
        return PomodoroSessionEnterResult(
            lines = working,
            targetLine = insertIdx,
            targetCol = newSessionLine.length
        )
    }

    private fun syncPomodoroDocument(
        lines: List<String>,
        info: PomodoroDocInfo,
        editedLineIndex: Int?,
        direction: SyncDirection?
    ): List<String>? {
        val working = ArrayList(lines)
        val effectiveDir = direction ?: if (editedLineIndex == info.scheduleRowIdx) {
            SyncDirection.TOP_TO_BOTTOM
        } else {
            SyncDirection.BOTTOM_TO_TOP
        }

        val effectiveBreak = if (effectiveDir == SyncDirection.TOP_TO_BOTTOM) {
            resolvePomodoroBreakMinutes(info.focusMinutes, info.breakMinutes)
        } else {
            info.breakMinutes
        }
        val formattedTime = String.format(Locale.US, "%02d:00", info.focusMinutes.coerceIn(1, 999))
        val sessionLines = ArrayList(info.sessions)

        if (effectiveDir == SyncDirection.TOP_TO_BOTTOM) {
            for (s in sessionLines) {
                if (s.timeText != formattedTime) {
                    working[s.lineIdx] = "${s.prefix}${s.headBeforeTime}$formattedTime${s.afterTimeBeforeMemo}${s.memo}"
                }
            }
            val desiredCount = info.scheduleSessionCount.coerceIn(1, MAX_POMODORO_SESSIONS)
            if (desiredCount > sessionLines.size) {
                val template = sessionLines.last()
                var maxNum = sessionLines.mapNotNull {
                    POMODORO_NUMBER_REGEX.find(it.headBeforeTime)?.value?.toIntOrNull()
                }.maxOrNull() ?: sessionLines.size
                var insertAt = template.lineIdx + 1
                for (k in 0 until (desiredCount - sessionLines.size)) {
                    maxNum++
                    val newLine = buildNextPomodoroSessionLine(template, maxNum, info.focusMinutes)
                    working.add(insertAt, newLine)
                    val parsed = POMODORO_SESSION_LINE_REGEX.matchEntire(newLine)
                    if (parsed != null) {
                        sessionLines.add(
                            PomodoroSessionLine(
                                lineIdx = insertAt,
                                prefix = parsed.groupValues[1],
                                checked = false,
                                headBeforeTime = parsed.groupValues[3],
                                timeText = parsed.groupValues[4],
                                afterTimeBeforeMemo = parsed.groupValues[5],
                                memo = parsed.groupValues[6]
                            )
                        )
                    }
                    insertAt++
                }
            } else if (desiredCount < sessionLines.size) {
                var toRemove = sessionLines.size - desiredCount
                while (toRemove > 0 && sessionLines.size > 1) {
                    val last = sessionLines.last()
                    if (!last.checked && last.memo.isBlank()) {
                        working.removeAt(last.lineIdx)
                        sessionLines.removeAt(sessionLines.lastIndex)
                        toRemove--
                    } else {
                        break
                    }
                }
            }
        }

        val actualTotal = sessionLines.size
        val actualDone = sessionLines.count { it.checked }

        val schedCells = ArrayList(splitTableRow(working[info.scheduleRowIdx]))
        if (schedCells.size >= 2) {
            val newSchedVal = rebuildPomodoroScheduleCell(
                info.scheduleMatch,
                info.focusMinutes,
                effectiveBreak,
                actualTotal
            )
            if (schedCells[1] != newSchedVal) {
                schedCells[1] = newSchedVal
                working[info.scheduleRowIdx] = formatTableRow(schedCells, info.table.colCount)
            }
        }

        info.completedRowIdx?.let { compIdx ->
            val compCells = ArrayList(splitTableRow(working[compIdx]))
            if (compCells.size >= 2) {
                val newRatio = formatProgressRatio(actualDone, actualTotal, info.completedHadPercent)
                if (compCells[1] != newRatio) {
                    compCells[1] = newRatio
                    working[compIdx] = formatTableRow(compCells, info.table.colCount)
                }
            }
        }

        return if (working == lines) null else working
    }

    fun isCheckboxOrDetailLine(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        val codeMask = computeFencedCodeMask(lines)
        if (codeMask[lineIndex]) return false
        val line = lines[lineIndex]
        val trimmed = line.trim()
        if (CHECKBOX_LINE_REGEX.matches(line) || DETAIL_HEADING_REGEX.matches(trimmed)) {
            return true
        }
        val sections = parseDetailSections(lines, codeMask, 0)
        return sections.any { lineIndex in it.headingLineIdx..it.endLineIdx }
    }

    fun hasPendingTableCellKeyword(lines: List<String>, lineIndex: Int): Boolean {
        if (!hasSyncOptIn(lines) || lineIndex !in lines.indices) return false
        val codeMask = computeFencedCodeMask(lines)
        if (codeMask[lineIndex]) return false
        val tables = findTables(lines, codeMask)
        for (table in tables) {
            if (lineIndex < table.sepLineIdx + 1 || lineIndex > table.lastBodyLineIdx) continue
            val pairs = findRuleAPairs(lines, table)
            val pair = pairs.firstOrNull { it.contentRowIdx == lineIndex } ?: continue
            val keyCells = splitTableRow(lines[pair.keyRowIdx])
            val contentCells = splitTableRow(lines[pair.contentRowIdx])
            val count = minOf(keyCells.size, contentCells.size)
            for (c in 0 until count) {
                val rawKey = extractBacktickKey(keyCells[c]) ?: continue
                if (rawKey.isEmpty()) continue
                val value = contentCells[c].trim()
                if (value.isNotEmpty() && !isGeneratedSummaryLink(value)) {
                    return true
                }
            }
        }
        return false
    }

    fun syncDocument(
        lines: List<String>,
        lang: SyntaxHighlighter.Lang,
        editedLineIndex: Int? = null,
        direction: SyncDirection? = null,
        nowMs: Long = System.currentTimeMillis(),
        checklistLabels: ChecklistGateLabels = ChecklistGateLabels()
    ): List<String>? {
        if (lang != SyntaxHighlighter.Lang.MARKDOWN || lines.isEmpty() || !hasSyncOptIn(lines)) return null
        if (editedLineIndex != null && editedLineIndex < 0) return null

        val working = ArrayList(lines)
        when (readSyncMode(working)) {
            "daily" -> return syncDailyDocument(working, nowMs)
            "meeting" -> return syncMeetingDocument(working, editedLineIndex)
            "reading" -> return syncReadingDocument(working, nowMs)
            "checklist" -> return syncChecklistDocument(working, checklistLabels)
            "retro" -> return syncRetroDocument(working)
        }
        val docMonth = inferDocumentMonth(working)
        val codeMaskInitial = computeFencedCodeMask(working)
        parsePomodoroInfo(working, codeMaskInitial)?.let { pomodoroInfo ->
            return syncPomodoroDocument(working, pomodoroInfo, editedLineIndex, direction)
        }
        val tables = findTables(working, codeMaskInitial)
        if (tables.isEmpty()) return null

        val ruleAContentRowIndices = HashSet<Int>()
        val ruleAKeyRowIndices = HashSet<Int>()
        val ruleAKeysNorm = HashSet<String>()
        val tablePairsMap = HashMap<Int, List<KeyValueRowPair>>()
        var editedMatchesRuleARow = false

        for (tIdx in tables.indices) {
            val table = tables[tIdx]
            if (isWeeklyExpandableTable(working, table)) continue
            val pairs = findRuleAPairs(working, table)
            if (pairs.isEmpty()) continue
            tablePairsMap[tIdx] = pairs
            for (pair in pairs) {
                ruleAKeyRowIndices.add(pair.keyRowIdx)
                ruleAContentRowIndices.add(pair.contentRowIdx)
                if (editedLineIndex != null && pair.contentRowIdx == editedLineIndex) {
                    editedMatchesRuleARow = true
                }
                for (cell in splitTableRow(working[pair.keyRowIdx])) {
                    extractBacktickKey(cell)?.takeIf { it.isNotEmpty() }?.let { ruleAKeysNorm.add(it.lowercase(Locale.ROOT)) }
                }
            }
        }

        val effectiveDirection = direction ?: if (editedMatchesRuleARow) {
            SyncDirection.TOP_TO_BOTTOM
        } else {
            SyncDirection.BOTTOM_TO_TOP
        }

        if (effectiveDirection == SyncDirection.TOP_TO_BOTTOM && ruleAContentRowIndices.isNotEmpty()) {
            val targetPairs = ArrayList<KeyValueRowPair>()
            for (pairs in tablePairsMap.values) {
                for (pair in pairs) {
                    if (!editedMatchesRuleARow || pair.contentRowIdx == editedLineIndex) {
                        targetPairs.add(pair)
                    }
                }
            }

            val topUpdates = ArrayList<TopCellSyncOp>()
            for (pair in targetPairs) {
                val keyCells = splitTableRow(working[pair.keyRowIdx])
                val contentCells = splitTableRow(working[pair.contentRowIdx])
                for (c in keyCells.indices) {
                    val rawKey = extractBacktickKey(keyCells[c]) ?: continue
                    if (rawKey.isEmpty()) continue
                    val rawCell = contentCells.getOrNull(c)?.trim() ?: ""
                    val splitAppend = splitCellLinkAndAppendedText(rawCell)
                    if (splitAppend != null) {
                        topUpdates.add(TopCellSyncOp(rawKey, splitAppend.first, splitAppend.second))
                    } else {
                        topUpdates.add(TopCellSyncOp(rawKey, extractEditableKeywordFromCell(rawCell), null))
                    }
                }
            }

            for (op in topUpdates) {
                val rawKey = op.rawKey
                val cleanKeyword = op.baseKeyword
                val appendedKeyword = op.appendedKeyword
                val lastTableEnd = tables.maxOf { it.lastBodyLineIdx }
                val codeMask = computeFencedCodeMask(working)
                val sections = parseDetailSections(working, codeMask, lastTableEnd + 1)
                val existingSection = matchDetailSection(sections, rawKey, docMonth)

                if (appendedKeyword != null) {
                    if (existingSection == null) {
                        val newHeading = formatNewDetailHeading(rawKey, docMonth)
                        if (working.isNotEmpty() && working.last().isNotBlank()) {
                            working.add("")
                        }
                        working.add("#### $newHeading")
                        if (cleanKeyword.isNotEmpty()) {
                            working.add("- [ ] $cleanKeyword")
                        }
                        if (appendedKeyword != cleanKeyword) {
                            working.add("- [ ] $appendedKeyword")
                        }
                    } else {
                        val alreadyExists = existingSection.items.any {
                            sanitizeKeywordText(it.label) == appendedKeyword
                        }
                        if (!alreadyExists) {
                            val insertIdx = if (existingSection.items.isNotEmpty()) {
                                existingSection.items.last().lineIdx + 1
                            } else {
                                (existingSection.headingLineIdx + 1).coerceAtMost(working.size)
                            }
                            working.add(insertIdx, "- [ ] $appendedKeyword")
                        }
                    }
                } else if (cleanKeyword.isEmpty()) {
                    if (existingSection != null && existingSection.items.isNotEmpty()) {
                        val uncheckedItems = existingSection.items.filter { !it.checked }
                        val hasCheckedItems = existingSection.items.any { it.checked }
                        val hasProseNotes = ((existingSection.headingLineIdx + 1)..existingSection.endLineIdx).any { idx ->
                            idx !in existingSection.items.map { it.lineIdx }.toSet() && working[idx].isNotBlank()
                        }
                        for (item in uncheckedItems.sortedByDescending { it.lineIdx }) {
                            if (item.lineIdx in working.indices) {
                                working.removeAt(item.lineIdx)
                            }
                        }
                        if (!hasCheckedItems && !hasProseNotes && existingSection.headingLineIdx in working.indices) {
                            working.removeAt(existingSection.headingLineIdx)
                            collapseExtraBlankLinesAt(working, existingSection.headingLineIdx)
                        }
                    }
                } else {
                    if (existingSection == null) {
                        val newHeading = formatNewDetailHeading(rawKey, docMonth)
                        if (working.isNotEmpty() && working.last().isNotBlank()) {
                            working.add("")
                        }
                        working.add("#### $newHeading")
                        working.add("- [ ] $cleanKeyword")
                    } else if (existingSection.items.isEmpty()) {
                        val insertIdx = (existingSection.headingLineIdx + 1).coerceAtMost(working.size)
                        working.add(insertIdx, "- [ ] $cleanKeyword")
                    } else {
                        val firstItem = existingSection.items.first()
                        val existingClean = sanitizeKeywordText(firstItem.label)
                        if (existingClean != cleanKeyword) {
                            val prefixMatch = CHECKBOX_PREFIX_CAPTURE_REGEX.matchEntire(working[firstItem.lineIdx])
                            working[firstItem.lineIdx] = if (prefixMatch != null) {
                                prefixMatch.groupValues[1] + cleanKeyword
                            } else {
                                "- [ ] $cleanKeyword"
                            }
                        }
                    }
                }
            }
        }

        val updatedCodeMask = computeFencedCodeMask(working)
        val updatedTables = findTables(working, updatedCodeMask)

        for (tIdx in updatedTables.indices) {
            val table = updatedTables[tIdx]
            if (isWeeklyExpandableTable(working, table)) continue
            val pairs = tablePairsMap[tIdx] ?: findRuleAPairs(working, table)
            if (pairs.isEmpty()) continue
            val sections = parseDetailSections(working, updatedCodeMask, table.lastBodyLineIdx + 1)
            for (pair in pairs) {
                if (pair.keyRowIdx !in working.indices || pair.contentRowIdx !in working.indices) continue
                val keyCells = splitTableRow(working[pair.keyRowIdx])
                val contentCells = ArrayList(splitTableRow(working[pair.contentRowIdx]))
                while (contentCells.size < table.colCount) contentCells.add("")
                var rowChanged = false
                for (c in 0 until minOf(keyCells.size, contentCells.size)) {
                    val rawKey = extractBacktickKey(keyCells[c]) ?: continue
                    if (rawKey.isEmpty()) continue
                    val section = matchDetailSection(sections, rawKey, docMonth)
                    val currentCell = contentCells[c].trim()
                    val newCell = if (section != null && section.items.isNotEmpty()) {
                        val firstKeyword = sanitizeKeywordText(section.items.first().label).ifEmpty { section.headingText }
                        val anchor = headingToAnchor(section.headingText)
                        val baseLabel = if (section.items.size == 1) {
                            firstKeyword
                        } else {
                            "$firstKeyword (${section.items.size})"
                        }
                        if (section.items.all { it.checked }) {
                            "[~~$baseLabel~~](#$anchor)"
                        } else {
                            "[$baseLabel](#$anchor)"
                        }
                    } else if (isGeneratedSummaryLink(currentCell) || effectiveDirection == SyncDirection.TOP_TO_BOTTOM) {
                        ""
                    } else {
                        currentCell
                    }
                    if (newCell != currentCell) {
                        contentCells[c] = newCell
                        rowChanged = true
                    }
                }
                if (rowChanged) {
                    working[pair.contentRowIdx] = formatTableRow(contentCells, table.colCount)
                }
            }
        }

        for (tIdx in updatedTables.indices) {
            val table = updatedTables[tIdx]
            if (isWeeklyExpandableTable(working, table)) continue
            val stopBeforeLine = if (tIdx + 1 < updatedTables.size) updatedTables[tIdx + 1].headerLineIdx else working.size
            val checkboxes = collectCheckboxesBelow(
                lines = working,
                codeMask = updatedCodeMask,
                startFromLine = table.lastBodyLineIdx + 1,
                endBeforeLine = stopBeforeLine
            ).filter { cb ->
                !isRuleADetailSectionCheckbox(cb, ruleAKeysNorm, docMonth)
            }
            if (checkboxes.isEmpty()) continue
            val headerCells = splitTableRow(working[table.headerLineIdx])
            for (rowIdx in (table.sepLineIdx + 1)..table.lastBodyLineIdx) {
                if (rowIdx in ruleAKeyRowIndices || rowIdx in ruleAContentRowIndices) continue
                val cells = ArrayList(splitTableRow(working[rowIdx]))
                if (isBacktickKeyRow(cells)) continue
                var rowChanged = false
                for (c in cells.indices) {
                    val cellText = cells[c].trim()
                    val ratioMatch = PROGRESS_RATIO_REGEX.matchEntire(cellText) ?: continue
                    val oldDone = ratioMatch.groupValues[1].toIntOrNull() ?: continue
                    val oldTotal = ratioMatch.groupValues[2].toIntOrNull() ?: continue
                    val hadPercent = ratioMatch.groupValues[3].isNotEmpty()
                    if (oldDone > oldTotal && oldTotal > 0) continue

                    val labelHint = if (c == 0) headerCells.getOrNull(0) ?: "" else cells[0]
                    if (DATE_LABEL_HINT_REGEX.containsMatchIn(labelHint)) continue
                    val scoped = selectCheckboxesForLabel(checkboxes, labelHint)
                    val matchedSpecificSection = scoped.size < checkboxes.size
                    if (!hadPercent && !PROGRESS_LABEL_HINT_REGEX.containsMatchIn(labelHint) && !matchedSpecificSection) {
                        continue
                    }
                    val targetTotal = scoped.size
                    val targetDone = scoped.count { it.checked }
                    val newCell = if (hadPercent) {
                        val pct = if (targetTotal > 0) (targetDone * 100) / targetTotal else 0
                        "$targetDone/$targetTotal ($pct%)"
                    } else {
                        "$targetDone/$targetTotal"
                    }
                    if (newCell != cellText) {
                        cells[c] = newCell
                        rowChanged = true
                    }
                }
                if (rowChanged) {
                    working[rowIdx] = formatTableRow(cells, table.colCount)
                }
            }
        }

        return if (working == lines) null else working
    }

    private fun collapseExtraBlankLinesAt(working: MutableList<String>, index: Int) {
        var i = index.coerceIn(0, working.size)
        while (i > 0 && i < working.size && working[i - 1].isBlank() && working[i].isBlank()) {
            working.removeAt(i)
        }
        while (working.isNotEmpty() && working.last().isBlank()) {
            working.removeAt(working.lastIndex)
        }
    }

    private fun isRuleADetailSectionCheckbox(
        cb: ScopedCheckbox,
        ruleAKeysNorm: Set<String>,
        docMonth: Int?
    ): Boolean {
        if (cb.headingLevel == 4) return true
        if (cb.headingLevel == 3 && ruleAKeysNorm.isNotEmpty()) {
            val titleNorm = cb.sectionTitle.trim().lowercase(Locale.ROOT)
            if (titleNorm in ruleAKeysNorm) return true
            for (rawKey in ruleAKeysNorm) {
                val day = DAY_NUMBER_REGEX.matchEntire(rawKey)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val dayStr = day.toString()
                val dayPadded = dayStr.padStart(2, '0')
                if (docMonth != null) {
                    val m = docMonth.toString()
                    val mPad = m.padStart(2, '0')
                    if (titleNorm == "$m/$dayStr" || titleNorm == "$m/$dayPadded" ||
                        titleNorm == "$mPad/$dayStr" || titleNorm == "$mPad/$dayPadded"
                    ) return true
                }
                if (titleNorm.endsWith("/$dayStr") || titleNorm.endsWith("/$dayPadded")) return true
            }
        }
        return false
    }

    private fun computeFencedCodeMask(lines: List<String>): BooleanArray {
        val mask = BooleanArray(lines.size)
        var inCode = false
        var fenceChar = '`'
        var fenceLen = 3
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (!inCode) {
                val opening = MarkdownConverter.parseFenceOpening(trimmed)
                if (opening != null) {
                    inCode = true
                    fenceChar = opening.first
                    fenceLen = opening.second
                    mask[i] = true
                }
            } else {
                mask[i] = true
                if (MarkdownConverter.isFenceClosing(trimmed, fenceChar, fenceLen)) {
                    inCode = false
                }
            }
        }
        return mask
    }

    private fun findTables(lines: List<String>, codeMask: BooleanArray): List<ParsedTable> {
        val result = ArrayList<ParsedTable>()
        var i = 0
        while (i + 1 < lines.size) {
            if (codeMask[i] || codeMask[i + 1]) {
                i++
                continue
            }
            val header = lines[i].trim()
            val sep = lines[i + 1].trim()
            if (header.contains('|') && sep.contains('|') && isTableSeparatorLine(sep)) {
                val sepCells = splitTableRow(sep)
                val headerCells = splitTableRow(header)
                val colCount = maxOf(sepCells.size, headerCells.size)
                var lastBody = i + 1
                var j = i + 2
                while (j < lines.size && !codeMask[j]) {
                    val rowTrimmed = lines[j].trim()
                    if (rowTrimmed.isEmpty() || !rowTrimmed.contains('|')) break
                    lastBody = j
                    j++
                }
                if (lastBody >= i + 2) {
                    result.add(ParsedTable(i, i + 1, lastBody, colCount))
                }
                i = lastBody + 1
                continue
            }
            i++
        }
        return result
    }

    private fun isTableSeparatorLine(trimmedLine: String): Boolean {
        val cells = splitTableRow(trimmedLine)
        return cells.isNotEmpty() && cells.all { TABLE_SEP_CELL_REGEX.matches(it) }
    }

    private fun findRuleAPairs(lines: List<String>, table: ParsedTable): List<KeyValueRowPair> {
        val pairs = ArrayList<KeyValueRowPair>()
        val headerCells = splitTableRow(lines[table.headerLineIdx])
        val firstBodyIdx = table.sepLineIdx + 1
        var bodyStart = firstBodyIdx
        if (isBacktickKeyRow(headerCells) && firstBodyIdx <= table.lastBodyLineIdx) {
            val firstBodyCells = splitTableRow(lines[firstBodyIdx])
            if (!isBacktickKeyRow(firstBodyCells)) {
                pairs.add(KeyValueRowPair(table.headerLineIdx, firstBodyIdx))
                bodyStart = firstBodyIdx + 1
            }
        }
        var r = bodyStart
        while (r < table.lastBodyLineIdx) {
            val currCells = splitTableRow(lines[r])
            val nextCells = splitTableRow(lines[r + 1])
            if (isBacktickKeyRow(currCells) && !isBacktickKeyRow(nextCells)) {
                pairs.add(KeyValueRowPair(r, r + 1))
                r += 2
            } else {
                r++
            }
        }
        return pairs
    }

    private fun isBacktickKeyRow(cells: List<String>): Boolean {
        var keyCount = 0
        for (raw in cells) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (extractBacktickKey(trimmed) != null) {
                keyCount++
            } else {
                return false
            }
        }
        return keyCount > 0
    }

    private fun extractBacktickKey(cell: String): String? {
        val match = BACKTICK_KEY_REGEX.matchEntire(cell.trim()) ?: return null
        return match.groupValues[1].trim()
    }

    private fun inferDocumentMonth(lines: List<String>): Int? {
        for (line in lines) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("# ")) continue
            val m = H1_YEAR_MONTH_REGEX.find(trimmed) ?: continue
            val month = m.groupValues[1].toIntOrNull() ?: continue
            if (month in 1..12) return month
        }
        return null
    }

    private fun formatNewDetailHeading(rawKey: String, docMonth: Int?): String {
        val day = DAY_NUMBER_REGEX.matchEntire(rawKey)?.groupValues?.get(1)?.toIntOrNull()
        return if (day != null && docMonth != null) "$docMonth/$day" else rawKey
    }

    private fun parseDetailSections(
        lines: List<String>,
        codeMask: BooleanArray,
        startFromLine: Int
    ): List<DetailSection> {
        val sections = ArrayList<DetailSection>()
        var i = startFromLine.coerceAtLeast(0)
        while (i < lines.size) {
            if (codeMask[i]) {
                i++
                continue
            }
            val match = DETAIL_HEADING_REGEX.matchEntire(lines[i].trim())
            if (match == null) {
                i++
                continue
            }
            val level = match.groupValues[1].length
            val headingText = match.groupValues[2].trim()
            val items = ArrayList<DetailCheckboxItem>()
            var endIdx = i
            var j = i + 1
            while (j < lines.size) {
                if (codeMask[j]) {
                    j++
                    continue
                }
                val trimmed = lines[j].trim()
                val nextHeading = HEADING_LINE_REGEX.matchEntire(trimmed)
                if (nextHeading != null && nextHeading.groupValues[1].length <= level) break
                if (HR_REGEX.matches(trimmed) || CALLOUT_TITLE_REGEX.matches(trimmed)) break
                val cbMatch = CHECKBOX_LINE_REGEX.matchEntire(lines[j])
                if (cbMatch != null) {
                    val checked = cbMatch.groupValues[1] != " "
                    val label = cbMatch.groupValues[2].trim()
                    items.add(DetailCheckboxItem(j, checked, label))
                }
                endIdx = j
                j++
            }
            sections.add(DetailSection(i, level, headingText, endIdx, items))
            i = j
        }
        return sections
    }

    private fun matchDetailSection(
        sections: List<DetailSection>,
        rawKey: String,
        docMonth: Int?
    ): DetailSection? {
        val keyNorm = rawKey.trim().lowercase(Locale.ROOT)
        sections.firstOrNull { it.headingText.trim().lowercase(Locale.ROOT) == keyNorm }?.let { return it }
        val day = DAY_NUMBER_REGEX.matchEntire(keyNorm)?.groupValues?.get(1)?.toIntOrNull()
        if (day != null) {
            val dayStr = day.toString()
            val dayPadded = dayStr.padStart(2, '0')
            if (docMonth != null) {
                val monthStr = docMonth.toString()
                val monthPadded = monthStr.padStart(2, '0')
                val candidates = setOf(
                    "$monthStr/$dayStr",
                    "$monthStr/$dayPadded",
                    "$monthPadded/$dayStr",
                    "$monthPadded/$dayPadded"
                )
                sections.firstOrNull { it.headingText.trim() in candidates }?.let { return it }
            }
            sections.firstOrNull {
                val h = it.headingText.trim()
                h.endsWith("/$dayStr") || h.endsWith("/$dayPadded")
            }?.let { return it }
        }
        return null
    }

    private fun collectCheckboxesBelow(
        lines: List<String>,
        codeMask: BooleanArray,
        startFromLine: Int,
        endBeforeLine: Int = lines.size
    ): List<ScopedCheckbox> {
        val result = ArrayList<ScopedCheckbox>()
        var currentSectionTitle = ""
        var currentHeadingLevel = 0
        val upper = endBeforeLine.coerceIn(0, lines.size)
        for (i in startFromLine.coerceAtLeast(0) until upper) {
            if (codeMask[i]) continue
            val trimmed = lines[i].trim()
            val calloutMatch = CALLOUT_TITLE_REGEX.matchEntire(trimmed)
            if (calloutMatch != null) {
                currentSectionTitle = calloutMatch.groupValues[2].trim().ifEmpty { calloutMatch.groupValues[1] }
                currentHeadingLevel = 0
                continue
            }
            val headingMatch = HEADING_LINE_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                currentHeadingLevel = headingMatch.groupValues[1].length
                currentSectionTitle = headingMatch.groupValues[2].trim()
                continue
            }
            val cbMatch = CHECKBOX_LINE_REGEX.matchEntire(lines[i])
            if (cbMatch != null) {
                result.add(ScopedCheckbox(i, currentSectionTitle, currentHeadingLevel, cbMatch.groupValues[1] != " "))
            }
        }
        return result
    }

    private fun selectCheckboxesForLabel(
        checkboxes: List<ScopedCheckbox>,
        labelHint: String
    ): List<ScopedCheckbox> {
        if (labelHint.isBlank()) return checkboxes
        val labelNorm = labelHint.trim().lowercase(Locale.ROOT)
        val matchedSections = checkboxes
            .map { it.sectionTitle }
            .distinct()
            .filter { title -> title.isNotEmpty() && labelsShareDomainToken(labelNorm, title.lowercase(Locale.ROOT)) }
            .toSet()
        return if (matchedSections.isNotEmpty()) {
            checkboxes.filter { it.sectionTitle in matchedSections }
        } else {
            checkboxes
        }
    }

    private fun labelsShareDomainToken(a: String, b: String): Boolean {
        if (a.contains(b) || b.contains(a)) return true
        val wordsA = WORD_TOKEN_REGEX.findAll(a).map { it.value }.filter { it.length >= 2 }.toList()
        val wordsB = WORD_TOKEN_REGEX.findAll(b).map { it.value }.filter { it.length >= 2 }.toList()
        for (wa in wordsA) {
            for (wb in wordsB) {
                if (wa == wb) return true
                if (minOf(wa.length, wb.length) >= 4 && (wa.startsWith(wb) || wb.startsWith(wa))) {
                    return true
                }
            }
        }
        val cjkA = CJK_KANA_RUN_REGEX.findAll(a).map { it.value }.toList()
        val cjkB = CJK_KANA_RUN_REGEX.findAll(b).map { it.value }.toList()
        for (ra in cjkA) {
            if (ra.length < 2) continue
            for (rb in cjkB) {
                if (rb.length < 2) continue
                for (i in 0..ra.length - 2) {
                    if (rb.contains(ra.substring(i, i + 2))) return true
                }
            }
        }
        return false
    }

    private fun splitTableRow(line: String): List<String> = MarkdownConverter.splitTableRow(line)

    private fun formatTableRow(cells: List<String>, colCount: Int): String {
        val padded = ArrayList<String>(maxOf(colCount, cells.size))
        for (c in 0 until maxOf(colCount, cells.size)) {
            padded.add(cells.getOrElse(c) { "" }.trim().replace("|", "\\|"))
        }
        return "| " + padded.joinToString(" | ") + " |"
    }
}
