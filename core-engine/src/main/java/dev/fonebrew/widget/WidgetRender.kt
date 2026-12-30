package dev.fonebrew.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.text.format.DateFormat
import android.text.format.Formatter
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import dev.fonebrew.core_engine.R
import dev.fonebrew.data.GenerationStatus
import dev.fonebrew.domain.tasks.TaskState
import dev.fonebrew.ui.MainActivity
import java.util.Locale

/**
 * The Android half of the home-screen widgets: turns the pure models of WidgetModels.kt into
 * RemoteViews. Every word comes from a string resource and every colour from a day/night colour
 * resource; nothing here decides what to show (that is the models' job, and it is JVM-tested).
 *
 * Each widget is sent as one size-mapped RemoteViews (API 31+, this app's minSdk), so the launcher
 * picks the small, medium or large layout itself as the widget is resized, without waking the app.
 *
 * Shapes that carry a state are text glyphs next to a word, the same vocabulary the app uses
 * (⌂ on-device, ☁ cloud, ▲ overdue): colour only ever adds emphasis, it never carries the meaning.
 */
internal object WidgetRender {

    // ---- glyphs (shapes; the word next to each carries the meaning) ------------------------------
    private const val G_OPEN = "○"
    private const val G_DOING = "◐"
    private const val G_BLOCKED = "■"
    private const val G_OVERDUE = "▲"
    private const val G_WITHHELD = "◌"
    private const val G_CLEAR = "✓"
    private const val G_RUNNING = "▶"
    private const val G_LOADING = "◌"
    private const val G_READY = "●"
    private const val G_NONE = "○"
    private const val G_ON_DEVICE = "⌂"
    private const val G_CLOUD = "☁"
    private const val G_DOWN = "↓"
    private const val G_PAUSED = "‖"
    private const val G_FAILED = "✗"
    private const val G_REVIEW = "◆"
    private const val G_COMPLETE = "✓"
    private const val G_STOPPED = "■"
    private const val G_OTHER = "◇"

    private fun padGlyph(pad: PadAction): String = when (pad) {
        PadAction.NEW_CHAT -> "+"
        PadAction.TASKS -> "✓"
        PadAction.AGENT -> "‹›"
        PadAction.LOOPS -> "↻"
        PadAction.MODELS -> "▤"
        PadAction.CHATS -> "☰"
    }

    private data class RowIds(@IdRes val row: Int, @IdRes val glyph: Int, @IdRes val title: Int, @IdRes val note: Int, @IdRes val meta: Int)

    private val ROWS = listOf(
        RowIds(R.id.row1, R.id.row1_glyph, R.id.row1_title, R.id.row1_note, R.id.row1_meta),
        RowIds(R.id.row2, R.id.row2_glyph, R.id.row2_title, R.id.row2_note, R.id.row2_meta),
        RowIds(R.id.row3, R.id.row3_glyph, R.id.row3_title, R.id.row3_note, R.id.row3_meta),
        RowIds(R.id.row4, R.id.row4_glyph, R.id.row4_title, R.id.row4_note, R.id.row4_meta),
        RowIds(R.id.row5, R.id.row5_glyph, R.id.row5_title, R.id.row5_note, R.id.row5_meta),
    )

    private data class DownloadIds(@IdRes val group: Int, @IdRes val name: Int, @IdRes val meta: Int, @IdRes val bar: Int)

    private val DOWNLOADS = listOf(
        DownloadIds(R.id.dl1, R.id.dl1_name, R.id.dl1_meta, R.id.dl1_bar),
        DownloadIds(R.id.dl2, R.id.dl2_name, R.id.dl2_meta, R.id.dl2_bar),
        DownloadIds(R.id.dl3, R.id.dl3_name, R.id.dl3_meta, R.id.dl3_bar),
    )

    private val PADS = listOf(R.id.pad1, R.id.pad2, R.id.pad3, R.id.pad4, R.id.pad5, R.id.pad6)

    /**
     * One list row as text: [emphasize] paints the glyph and meta in the accent (overdue only). [word] is
     * the one word of [meta] that is always whole, and [hidden] stands for a title the widget withholds
     * where there is no room for it. TalkBack says [saidTitle] and [saidMeta].
     */
    private data class RowText(
        val glyph: String,
        val title: String,
        val meta: String,
        val emphasize: Boolean = false,
        val word: String = meta,
        val hidden: String? = null,
        val saidTitle: String = title,
        val saidMeta: String = meta,
    ) {
        fun shownTitle(fit: WidgetFit): String = if (fit.tight) hidden ?: title else title

        val spoken: String get() = listOf(saidTitle, saidMeta).filter { it.isNotBlank() }.joinToString(", ")
    }

    // The launcher redraws a layout it already shows in place, so whatever one fit sets, the others set
    // back: a widget that is resized, or whose list fills up, never keeps an earlier state.

    // ---- shared plumbing ---------------------------------------------------------------------------

    private fun sized(context: Context, kind: WidgetKind, build: (WidgetFit) -> RemoteViews): RemoteViews =
        RemoteViews(WidgetFits.of(kind, context.resources.configuration.fontScale).associate { SizeF(it.widthDp, it.heightDp) to build(it) })

    private fun showIf(rv: RemoteViews, @IdRes id: Int, visible: Boolean) = rv.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

    private fun wrapIfNarrow(rv: RemoteViews, fit: WidgetFit, @IdRes vararg ids: Int) =
        ids.forEach { rv.setInt(it, "setMaxLines", if (fit.narrow) 2 else 1) }

    /** A time under or in place of a longer line stops growing at 16 dp: "Wed 11:51 …" would lose its AM or PM. */
    private fun timeSize(context: Context, rv: RemoteViews, fit: WidgetFit, @IdRes id: Int) {
        val capped = fit.narrow && context.resources.configuration.fontScale > 1.3f
        rv.setTextViewTextSize(id, if (capped) TypedValue.COMPLEX_UNIT_DIP else TypedValue.COMPLEX_UNIT_SP, if (capped) 16f else 12f)
    }

    /** The widget's name and its time: side by side, or the time under the name where they don't both fit. */
    private fun bindHeader(context: Context, rv: RemoteViews, fit: WidgetFit, title: String, now: Long, titleLines: Int = 1) {
        rv.setTextViewText(R.id.header_title, title)
        rv.setInt(R.id.header_title, "setMaxLines", titleLines)
        timeSize(context, rv, fit, R.id.header_time)
        showIf(rv, R.id.header_meta, !fit.narrow)
        showIf(rv, R.id.header_time, fit.narrow)
        if (fit.narrow) rv.setTextViewText(R.id.header_time, clock(context, now)) else rv.setTextViewText(R.id.header_meta, asOf(context, now))
    }

    /**
     * A small layout's two texts. [mustSay] (a state word, or the cloud mark) is never left out and never
     * cut: it leads the line under the title, the time gives way to it two cells wide, and in a strip with
     * room for one line it joins the title (before a [named] one, which may end in "…"). [last] comes after
     * the time, where there is room. TalkBack still says it all.
     */
    private fun bindSmall(
        context: Context, rv: RemoteViews, fit: WidgetFit, @IdRes titleId: Int, title: String, @IdRes metaId: Int,
        mustSay: String?, now: Long, titleSp: Float = 16f, named: Boolean = false, last: String? = null,
    ) {
        rv.setTextViewText(titleId, if (fit.lines > 1) title else if (named) sep(context, mustSay, title) else sep(context, title, mustSay))
        val must = mustSay?.takeIf { it.isNotBlank() }
        // The third line goes to the time under a name, to the rest of the title otherwise.
        val both = must != null && (fit.lines == 4 || (fit.lines == 3 && named))
        rv.setInt(titleId, "setMaxLines", if (fit.lines == 4 || (fit.lines == 3 && !both)) 2 else 1)
        showIf(rv, metaId, fit.lines > 1)
        rv.setInt(metaId, "setMaxLines", if (both) 2 else 1)
        val large = context.resources.configuration.fontScale > 1.3f
        if (fit.narrow) timeSize(context, rv, fit, metaId)
        else rv.setTextViewTextSize(metaId, if (large) TypedValue.COMPLEX_UNIT_DIP else TypedValue.COMPLEX_UNIT_SP, if (large) 16f else 12f)
        rv.setTextViewText(
            metaId,
            when {
                !fit.narrow -> sep(context, must, if (large && must != null) clock(context, now) else asOf(context, now), last)
                must == null -> clock(context, now)
                both -> "$must\n${clock(context, now)}"
                else -> must
            },
        )
        rv.setTextViewTextSize(titleId, TypedValue.COMPLEX_UNIT_SP, if (fit.narrow) 14f else titleSp)
    }

    private fun views(context: Context, @LayoutRes layout: Int) = RemoteViews(context.packageName, layout)

    /** An explicit, immutable intent to MainActivity naming the destination (no URL scheme). */
    fun openIntent(context: Context, widgetId: Int, slot: Int, route: WidgetRoute): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(WidgetRoutes.ACTION_OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(WidgetRoutes.EXTRA_DESTINATION, route.destination.name)
        route.taskId?.let { intent.putExtra(WidgetRoutes.EXTRA_TASK_ID, it) }
        return PendingIntent.getActivity(
            context,
            WidgetRoutes.requestCode(widgetId, slot),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** "Tue 14:05" in the user's locale and 12/24-hour setting: stays true without a redraw. */
    fun clock(context: Context, at: Long): String {
        val skeleton = if (DateFormat.is24HourFormat(context)) "EEEHm" else "EEEhm"
        return DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), at).toString()
    }

    private fun asOf(context: Context, now: Long) = context.getString(R.string.widget_as_of, clock(context, now))

    private fun sep(context: Context, vararg parts: String?): String =
        parts.filterNot { it.isNullOrBlank() }.map { it!! }.reduceOrNull { a, b -> context.getString(R.string.widget_separator, a, b) }.orEmpty()

    /** Provenance as a shape and a word (binding rule 2: a cloud model is always marked a watched object). */
    private fun provenanceMark(context: Context, onDevice: Boolean): String =
        (if (onDevice) "$G_ON_DEVICE " else "$G_CLOUD ") +
            context.getString(if (onDevice) R.string.widget_provenance_on_device else R.string.widget_provenance_cloud)

    /** Day and night values of a colour resource, for RemoteViews.setColorInt (resolved by the launcher). */
    private fun dayNight(context: Context, @ColorRes color: Int): Pair<Int, Int> {
        fun inMode(night: Int): Int {
            val config = Configuration(context.resources.configuration)
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            return context.createConfigurationContext(config).getColor(color)
        }
        return inMode(Configuration.UI_MODE_NIGHT_NO) to inMode(Configuration.UI_MODE_NIGHT_YES)
    }

    @Volatile private var accent: Pair<Int, Int>? = null
    @Volatile private var plain: Pair<Int, Int>? = null

    /** The accent for overdue, and the plain colour back for a row that no longer is. */
    private fun emphasize(context: Context, rv: RemoteViews, on: Boolean, @IdRes vararg ids: Int) {
        val (day, night) = if (on) {
            accent ?: dayNight(context, R.color.widget_accent).also { accent = it }
        } else {
            plain ?: dayNight(context, R.color.widget_text_mid).also { plain = it }
        }
        ids.forEach { rv.setColorInt(it, "setTextColor", day, night) }
    }

    private fun opens(context: Context, rv: RemoteViews, widgetId: Int, slot: Int, route: WidgetRoute, spoken: String) {
        rv.setOnClickPendingIntent(android.R.id.background, openIntent(context, widgetId, slot, route))
        rv.setContentDescription(android.R.id.background, context.getString(R.string.widget_spoken_open, spoken, destinationName(context, route.destination)))
    }

    private fun destinationName(context: Context, d: WidgetDestination): String = context.getString(
        when (d) {
            WidgetDestination.NEW_CHAT, WidgetDestination.CHAT -> R.string.widget_dest_chat
            WidgetDestination.CHATS -> R.string.widget_pad_chats
            WidgetDestination.TASKS -> R.string.widget_dest_tasks
            WidgetDestination.AGENT_REVIEW -> R.string.widget_dest_agent
            WidgetDestination.LOOPS -> R.string.widget_dest_loops
            WidgetDestination.MODELS -> R.string.widget_dest_models
        },
    )

    fun label(context: Context, kind: WidgetKind): String = context.getString(
        when (kind) {
            WidgetKind.NEXT_UP -> R.string.widget_next_up_label
            WidgetKind.MODEL -> R.string.widget_model_label
            WidgetKind.DOWNLOADS -> R.string.widget_downloads_label
            WidgetKind.AGENT_REVIEW -> R.string.widget_agent_label
            WidgetKind.LOOP_RUNS -> R.string.widget_loops_label
            WidgetKind.QUICK_START -> R.string.widget_quick_label
        },
    )

    private fun homeRoute(kind: WidgetKind): WidgetRoute = WidgetRoute(
        when (kind) {
            WidgetKind.NEXT_UP -> WidgetDestination.TASKS
            WidgetKind.MODEL -> WidgetDestination.CHAT
            WidgetKind.DOWNLOADS -> WidgetDestination.MODELS
            WidgetKind.AGENT_REVIEW -> WidgetDestination.AGENT_REVIEW
            WidgetKind.LOOP_RUNS -> WidgetDestination.LOOPS
            // The error state of Quick start opens the chat, never "New chat": no side effect.
            WidgetKind.QUICK_START -> WidgetDestination.CHAT
        },
    )

    /** The error state: says so in words, names the app (from app_name), and still opens it. */
    fun error(context: Context, widgetId: Int, kind: WidgetKind): RemoteViews {
        val rv = views(context, R.layout.widget_loading)
        val title = label(context, kind)
        val body = context.getString(R.string.widget_error, context.getString(R.string.app_name))
        rv.setTextViewText(R.id.loading_title, title)
        rv.setTextViewText(R.id.loading_body, body)
        opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, homeRoute(kind), "$title. $body")
        return rv
    }

    private fun bindList(
        context: Context,
        rv: RemoteViews,
        fit: WidgetFit,
        header: String,
        now: Long,
        rows: List<RowText>,
        emptyText: String,
    ) {
        bindHeader(context, rv, fit, header, now)
        val slots = if (fit.size == WidgetSize.LARGE) 5 else 3
        val shown = fit.rows
        rv.setTextViewText(R.id.empty_text, emptyText)
        showIf(rv, R.id.empty_text, rows.isEmpty())
        ROWS.take(slots).forEachIndexed { i, ids ->
            val row = rows.getOrNull(i).takeIf { i < shown }
            showIf(rv, ids.row, row != null)
            if (row != null) {
                rv.setTextViewText(ids.glyph, row.glyph)
                rv.setTextViewText(ids.title, row.shownTitle(fit))
                // Beside the name; two cells wide, under it.
                val meta = if (fit.narrow) row.word else row.meta
                rv.setTextViewText(ids.meta, meta)
                rv.setTextViewText(ids.note, meta)
                showIf(rv, ids.meta, !fit.tight)
                showIf(rv, ids.note, fit.tight && meta.isNotBlank())
                emphasize(context, rv, row.emphasize, ids.glyph, ids.meta, ids.note)
            }
        }
    }

    private fun spokenList(header: String, rows: List<RowText>, emptyText: String, take: Int): String =
        (listOf(header) + rows.take(take).map { it.spoken }.ifEmpty { listOf(emptyText) }).joinToString(". ")

    // ---- Next up -----------------------------------------------------------------------------------

    private fun taskRow(context: Context, row: NextUpRow): RowText {
        val title = when {
            row.withheldBy == Withheld.CHAT -> context.getString(R.string.widget_task_withheld)
            row.withheldBy == Withheld.PRIVACY -> context.getString(R.string.widget_task_private)
            row.title.isNullOrBlank() -> context.getString(R.string.widget_task_untitled)
            else -> row.title
        }
        val said = when (row.withheldBy) {
            Withheld.CHAT -> context.getString(R.string.widget_task_withheld_spoken)
            Withheld.PRIVACY -> context.getString(R.string.widget_task_private_spoken)
            null -> title
        }
        val due = when (row.due) {
            DueKind.OVERDUE -> context.getString(R.string.widget_due_overdue)
            DueKind.SOON -> context.getString(R.string.widget_due_soon)
            DueKind.TODAY -> context.getString(R.string.widget_due_today)
            DueKind.IN_DAYS -> context.getString(R.string.widget_due_in_days, row.inDays)
            DueKind.NONE -> null
        }
        val state = when (row.state) {
            TaskState.DOING -> context.getString(R.string.widget_task_doing)
            TaskState.BLOCKED -> context.getString(R.string.widget_task_blocked)
            else -> null
        }
        val glyph = when {
            row.due == DueKind.OVERDUE -> G_OVERDUE
            row.withheld -> G_WITHHELD
            row.state == TaskState.DOING -> G_DOING
            row.state == TaskState.BLOCKED -> G_BLOCKED
            else -> G_OPEN
        }
        return RowText(
            glyph, title, sep(context, due, state),
            emphasize = row.due == DueKind.OVERDUE,
            // One word: what is due within a day, else what is blocked or being done, else the days left.
            word = (if (row.due == DueKind.IN_DAYS) state ?: due else due ?: state).orEmpty(),
            hidden = if (row.withheld) context.getString(R.string.widget_hidden) else null,
            saidTitle = said,
        )
    }

    fun nextUp(context: Context, widgetId: Int, m: NextUpModel, now: Long): RemoteViews {
        val header = context.getString(R.string.widget_next_up_label)
        val asOf = asOf(context, now)
        val empty = context.getString(R.string.widget_next_up_empty)
        val rows = m.rows.map { taskRow(context, it) }
        val counts = sep(
            context,
            context.resources.getQuantityString(R.plurals.widget_tasks_open, m.openCount, m.openCount),
            m.overdueCount.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.widget_tasks_overdue, it, it) },
            m.dueCount.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.widget_tasks_due, it, it) },
        )
        val route = WidgetRoute(WidgetDestination.TASKS)
        return sized(context, WidgetKind.NEXT_UP) { fit ->
            when (fit.size) {
                WidgetSize.SMALL, WidgetSize.WIDE -> views(context, R.layout.widget_list_small).also { rv ->
                    val first = rows.firstOrNull()
                    rv.setTextViewText(R.id.small_glyph, first?.glyph ?: G_CLEAR)
                    bindSmall(context, rv, fit, R.id.small_title, first?.shownTitle(fit) ?: empty, R.id.small_meta, if (fit.narrow) first?.word else first?.meta, now, titleSp = 14f, named = true)
                    emphasize(context, rv, first?.emphasize == true, R.id.small_glyph, R.id.small_meta)
                    // The one task shown is the target: the To-do list opens on it, highlighted.
                    val target = WidgetRoute(WidgetDestination.TASKS, m.rows.firstOrNull()?.taskId)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_SMALL, target, "$header. ${first?.spoken ?: empty}. $asOf")
                }
                WidgetSize.MEDIUM -> views(context, R.layout.widget_list_medium).also { rv ->
                    bindList(context, rv, fit, header, now, rows, empty)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spokenList(header, rows, empty, 3) + ". $asOf")
                }
                WidgetSize.LARGE -> views(context, R.layout.widget_list_large).also { rv ->
                    bindList(context, rv, fit, header, now, rows, empty)
                    rv.setTextViewText(R.id.footer_text, counts)
                    wrapIfNarrow(rv, fit, R.id.footer_text)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spokenList(header, rows, empty, fit.rows) + ". $counts. $asOf")
                }
            }
        }
    }

    /** The value and the model's name, which wrap in a narrow widget. */
    private fun statLines(rv: RemoteViews, fit: WidgetFit, value: String, modelLine: String) {
        rv.setTextViewText(R.id.stat_value, value)
        rv.setTextViewText(R.id.stat_line1, modelLine)
        rv.setTextViewTextSize(R.id.stat_value, TypedValue.COMPLEX_UNIT_SP, if (fit.narrow) 16f else 18f)
        wrapIfNarrow(rv, fit, R.id.stat_value, R.id.stat_line1)
    }

    // ---- Model -------------------------------------------------------------------------------------

    fun model(context: Context, widgetId: Int, m: ModelStatusModel, now: Long): RemoteViews {
        val header = context.getString(R.string.widget_model_label)
        val asOf = asOf(context, now)
        val active = m.phase == ModelPhase.LOADING || m.phase == ModelPhase.GENERATING
        val mode = when (m.mode) {
            GenerationStatus.Mode.TEXT -> null
            GenerationStatus.Mode.COUNCIL -> context.getString(R.string.widget_mode_council)
            GenerationStatus.Mode.IMAGE -> context.getString(R.string.widget_mode_image)
            GenerationStatus.Mode.OBJECT_3D -> context.getString(R.string.widget_mode_object3d)
        }
        val (glyph, word) = when (m.phase) {
            ModelPhase.GENERATING -> G_RUNNING to sep(context, context.getString(R.string.widget_model_generating), mode)
            ModelPhase.LOADING -> G_LOADING to sep(context, context.getString(R.string.widget_model_loading), mode)
            ModelPhase.READY -> G_READY to context.getString(R.string.widget_model_ready)
            ModelPhase.NO_MODEL -> G_NONE to context.getString(R.string.widget_model_none)
        }
        val value = "$glyph $word"
        // An image, 3D or Council turn may not run on the chat's text model at all: then the line says
        // where the turn itself runs, so cloud work is never shown under an on-device model's name.
        val run = m.runOnDevice
        val runWords = run?.let { context.getString(if (it) R.string.widget_model_run_on_device else R.string.widget_model_run_cloud) }
        val modelLine = when {
            run != null -> (if (run) "$G_ON_DEVICE " else "$G_CLOUD ") + runWords
            m.model != null -> (if (m.model.onDevice) "$G_ON_DEVICE " else "$G_CLOUD ") + m.model.name
            else -> context.getString(R.string.widget_model_none_hint)
        }
        val provenanceOnDevice = run ?: m.model?.onDevice
        val provenance = provenanceOnDevice?.let {
            context.getString(if (it) R.string.widget_provenance_on_device else R.string.widget_provenance_cloud)
        }
        // The small layout has room for one mark: cloud, the watched case, is never left out.
        val cloudMark = if (ModelStatus.usesCloud(m)) provenanceMark(context, onDevice = false) else null
        val time = when {
            active && m.since != null -> context.getString(R.string.widget_since, clock(context, m.since))
            !active && m.lastEndedAt != null -> context.getString(R.string.widget_model_last_ended, clock(context, m.lastEndedAt))
            else -> null
        }
        val onDeviceCount = context.resources.getQuantityString(R.plurals.widget_model_on_device_count, m.modelsOnDevice, m.modelsOnDevice)
        val downloads = if (m.downloadsRunning == 0) {
            context.getString(R.string.widget_model_no_downloads)
        } else {
            context.resources.getQuantityString(R.plurals.widget_model_downloads_running, m.downloadsRunning, m.downloadsRunning)
        }
        val route = WidgetRoute(if (m.phase == ModelPhase.NO_MODEL) WidgetDestination.MODELS else WidgetDestination.CHAT)
        val spokenModel = when {
            runWords != null -> "$runWords, $provenance"
            m.model != null -> context.getString(R.string.widget_model_chats_use, m.model.name) + ", " + provenance
            else -> modelLine
        }
        val base = "$header. $word. $spokenModel"
        return sized(context, WidgetKind.MODEL) { fit ->
            when (fit.size) {
                WidgetSize.SMALL, WidgetSize.WIDE -> views(context, R.layout.widget_stat_small).also { rv ->
                    bindSmall(context, rv, fit, R.id.stat_value, value, R.id.stat_caption, cloudMark, now)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, sep(context, base, time) + ". $asOf")
                }
                WidgetSize.MEDIUM -> views(context, R.layout.widget_stat_medium).also { rv ->
                    bindHeader(context, rv, fit, header, now)
                    statLines(rv, fit, value, modelLine)
                    rv.setTextViewText(R.id.stat_line2, if (fit.narrow) provenance.orEmpty() else sep(context, provenance, time))
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, sep(context, base, time) + ". $asOf")
                }
                WidgetSize.LARGE -> views(context, R.layout.widget_stat_large).also { rv ->
                    bindHeader(context, rv, fit, header, now)
                    statLines(rv, fit, value, modelLine)
                    rv.setTextViewText(R.id.stat_line2, sep(context, provenance, time))
                    rv.setTextViewText(R.id.stat_line3, onDeviceCount)
                    rv.setTextViewText(R.id.stat_line4, downloads)
                    wrapIfNarrow(rv, fit, R.id.stat_line2, R.id.stat_line3)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, sep(context, base, time) + ". $onDeviceCount. $downloads. $asOf")
                }
            }
        }
    }

    // ---- Model downloads ---------------------------------------------------------------------------

    private fun downloadPhase(context: Context, phase: DownloadPhase): Pair<String, String> = when (phase) {
        DownloadPhase.RUNNING -> G_DOWN to context.getString(R.string.widget_download_running)
        DownloadPhase.PAUSED -> G_PAUSED to context.getString(R.string.widget_download_paused)
        DownloadPhase.FAILED -> G_FAILED to context.getString(R.string.widget_download_failed)
    }

    /** The words of a download's meta line, without its glyph (for TalkBack). */
    private fun downloadWords(context: Context, row: DownloadRow): String {
        val bytes = if (row.totalBytes > 0) {
            context.getString(
                R.string.widget_download_bytes,
                Formatter.formatShortFileSize(context, row.downloadedBytes),
                Formatter.formatShortFileSize(context, row.totalBytes),
            )
        } else {
            context.getString(R.string.widget_download_bytes_unknown, Formatter.formatShortFileSize(context, row.downloadedBytes))
        }
        return sep(context, downloadPhase(context, row.phase).second, row.percent?.let { context.getString(R.string.widget_download_percent, it) }, bytes)
    }

    private fun downloadMeta(context: Context, row: DownloadRow): String =
        downloadPhase(context, row.phase).first + " " + downloadWords(context, row)

    private fun bindDownload(rv: RemoteViews, fit: WidgetFit, ids: DownloadIds, row: DownloadRow?, meta: String?) {
        showIf(rv, ids.group, row != null)
        if (row == null) return
        rv.setTextViewText(ids.name, row.name)
        rv.setTextViewText(ids.meta, meta)
        wrapIfNarrow(rv, fit, ids.meta)
        val percent = row.percent
        // No length from the server: no bar, rather than a guessed or animated one.
        showIf(rv, ids.bar, percent != null)
        if (percent != null) rv.setProgressBar(ids.bar, 100, percent, false)
    }

    fun downloads(context: Context, widgetId: Int, m: DownloadsModel, now: Long): RemoteViews {
        val header = context.getString(R.string.widget_downloads_label)
        val asOf = asOf(context, now)
        val empty = context.getString(R.string.widget_downloads_empty)
        val metas = m.rows.map { downloadMeta(context, it) }
        val count = context.resources.getQuantityString(R.plurals.widget_downloads_count, m.rows.size, m.rows.size)
        val route = WidgetRoute(WidgetDestination.MODELS)
        val spokenRows = m.rows.map { r -> "${r.name}, ${downloadWords(context, r)}" }
        return sized(context, WidgetKind.DOWNLOADS) { fit ->
            when (fit.size) {
                WidgetSize.SMALL, WidgetSize.WIDE -> views(context, R.layout.widget_progress_small).also { rv ->
                    val (glyph, word) = when {
                        m.rows.isEmpty() -> G_NONE to context.getString(R.string.widget_downloads_none_short)
                        m.runningCount > 0 && m.overallPercent != null -> G_DOWN to context.getString(R.string.widget_download_percent, m.overallPercent)
                        else -> downloadPhase(context, m.rows.first().phase)
                    }
                    val meta = if (m.rows.isEmpty()) asOf else sep(context, count, asOf)
                    bindSmall(context, rv, fit, R.id.small_title, "$glyph $word", R.id.small_meta, count.takeIf { m.rows.isNotEmpty() }, now)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, "$header. $word. $meta")
                }
                WidgetSize.MEDIUM -> views(context, R.layout.widget_progress_medium).also { rv ->
                    bindHeader(context, rv, fit, header, now, titleLines = if (fit.narrow) 2 else 1)
                    rv.setTextViewText(R.id.empty_text, empty)
                    showIf(rv, R.id.empty_text, m.rows.isEmpty())
                    bindDownload(rv, fit, DOWNLOADS[0], m.rows.firstOrNull(), metas.firstOrNull())
                    val spoken = (listOf(header) + spokenRows.take(1).ifEmpty { listOf(empty) } + listOf(asOf)).joinToString(". ")
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spoken)
                }
                WidgetSize.LARGE -> views(context, R.layout.widget_progress_large).also { rv ->
                    bindHeader(context, rv, fit, header, now, titleLines = if (fit.narrow) 2 else 1)
                    rv.setTextViewText(R.id.empty_text, empty)
                    showIf(rv, R.id.empty_text, m.rows.isEmpty())
                    val shown = if (fit.narrow) 2 else DOWNLOADS.size
                    DOWNLOADS.forEachIndexed { i, ids -> bindDownload(rv, fit, ids, m.rows.getOrNull(i).takeIf { i < shown }, metas.getOrNull(i)) }
                    val more = m.rows.size - shown
                    rv.setTextViewText(R.id.footer_text, if (more <= 0) "" else context.getString(R.string.widget_downloads_more, more))
                    val spoken = (listOf(header) + spokenRows.ifEmpty { listOf(empty) } + listOf(asOf)).joinToString(". ")
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spoken)
                }
            }
        }
    }

    // ---- Agent review ------------------------------------------------------------------------------

    fun agentReview(context: Context, widgetId: Int, m: AgentReviewModel, now: Long): RemoteViews {
        val header = context.getString(R.string.widget_agent_label)
        val asOf = asOf(context, now)
        val p = m.pending
        val (glyph, word) = when (m.phase) {
            AgentPhase.READY -> G_REVIEW to context.resources.getQuantityString(R.plurals.widget_agent_ready, p?.changeCount ?: 0, p?.changeCount ?: 0)
            AgentPhase.WORKING -> G_LOADING to context.getString(R.string.widget_agent_working)
            AgentPhase.FAILED -> G_FAILED to context.getString(R.string.widget_agent_failed)
            AgentPhase.NOTHING_PROPOSED -> G_NONE to context.getString(R.string.widget_agent_nothing)
            AgentPhase.IDLE -> G_NONE to context.getString(R.string.widget_agent_idle)
            AgentPhase.NO_HOST -> G_NONE to context.getString(R.string.widget_agent_no_host)
        }
        val title = "$glyph $word"
        val body = context.getString(
            when (m.phase) {
                AgentPhase.READY -> R.string.widget_agent_ready_body
                AgentPhase.WORKING -> R.string.widget_agent_working_body
                AgentPhase.FAILED -> R.string.widget_agent_failed_body
                AgentPhase.NOTHING_PROPOSED, AgentPhase.IDLE -> R.string.widget_agent_idle_body
                AgentPhase.NO_HOST -> R.string.widget_agent_no_host_body
            },
        )
        val time = m.at?.let { context.getString(R.string.widget_since, clock(context, it)) }
        // Provenance of the model behind this state (a run in progress, or the proposal), at every size.
        val prov = m.onDevice?.let { provenanceMark(context, it) }
        val detail = if (m.phase == AgentPhase.READY && p != null) {
            sep(
                context,
                context.getString(R.string.widget_agent_lines, p.linesAdded, p.linesRemoved),
                context.resources.getQuantityString(R.plurals.widget_agent_files_read, p.filesRead, p.filesRead),
                (if (p.onDevice) "$G_ON_DEVICE " else "$G_CLOUD ") +
                    context.getString(if (p.onDevice) R.string.widget_agent_by_on_device else R.string.widget_agent_by_cloud),
            )
        } else {
            prov
        }
        val action = context.getString(if (m.phase == AgentPhase.READY) R.string.widget_agent_action_review else R.string.widget_agent_action_open)
        val route = WidgetRoute(WidgetDestination.AGENT_REVIEW)
        val spoken = sep(context, "$header. $word", prov, time)
        return sized(context, WidgetKind.AGENT_REVIEW) { fit ->
            when (fit.size) {
                WidgetSize.SMALL, WidgetSize.WIDE -> views(context, R.layout.widget_card_small).also { rv ->
                    // The snapshot time (it stays true if this frame outlives the process), after the
                    // cloud mark when a cloud model is behind this state.
                    bindSmall(context, rv, fit, R.id.card_title, title, R.id.card_meta, prov.takeIf { m.onDevice == false }, now)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, "$spoken. $asOf")
                }
                WidgetSize.MEDIUM -> views(context, R.layout.widget_card_medium).also { rv ->
                    bindHeader(context, rv, fit, header, now)
                    rv.setTextViewText(R.id.card_title, title)
                    rv.setTextViewText(R.id.card_body, sep(context, prov, time, body))
                    rv.setInt(R.id.card_body, "setMaxLines", if (fit.narrow) 3 else 2)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, "$spoken. $body. $asOf")
                }
                WidgetSize.LARGE -> views(context, R.layout.widget_card_large).also { rv ->
                    bindHeader(context, rv, fit, header, now)
                    rv.setTextViewText(R.id.card_title, title)
                    rv.setTextViewText(R.id.card_body, body)
                    val detailLine = if (fit.narrow) prov.orEmpty() else sep(context, detail, time)
                    rv.setTextViewText(R.id.card_detail, detailLine)
                    showIf(rv, R.id.card_detail, detailLine.isNotBlank())
                    rv.setTextViewText(R.id.card_action, action)
                    rv.setContentDescription(R.id.card_action, action)
                    rv.setOnClickPendingIntent(R.id.card_action, openIntent(context, widgetId, WidgetRoutes.SLOT_ACTION, route))
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, sep(context, "$spoken. $body", detail.takeIf { m.phase == AgentPhase.READY }) + ". $asOf")
                }
            }
        }
    }

    // ---- Loop runs ---------------------------------------------------------------------------------

    private fun loopState(context: Context, row: LoopRunRow): Pair<String, String> = when (row.state) {
        LoopRunState.RUNNING -> G_RUNNING to context.getString(R.string.widget_loop_running)
        LoopRunState.COMPLETE -> G_COMPLETE to context.getString(R.string.widget_loop_complete)
        LoopRunState.STOPPED -> G_STOPPED to context.getString(R.string.widget_loop_stopped)
        LoopRunState.FAILED -> G_FAILED to context.getString(R.string.widget_loop_failed)
        // A stop reason this phone can't classify: a neutral shape and the run log's own word.
        LoopRunState.OTHER -> G_OTHER to row.stateKey
    }

    private fun spendText(context: Context, spend: SpendText?, spoken: Boolean): String? = spend?.let {
        when {
            it.minorUnits -> context.getString(R.string.widget_loop_spend_minor, it.amount)
            it.estimated -> context.getString(if (spoken) R.string.widget_loop_spend_estimated else R.string.widget_loop_spend_est, it.amount)
            else -> it.amount
        }
    }

    fun loopRuns(context: Context, widgetId: Int, runs: List<LoopRunRow>, now: Long): RemoteViews {
        val header = context.getString(R.string.widget_loops_label)
        val asOf = asOf(context, now)
        val empty = context.getString(R.string.widget_loops_empty)
        fun name(r: LoopRunRow) = when {
            r.namesHidden -> context.getString(R.string.widget_loop_private)
            else -> r.loopName ?: context.getString(R.string.widget_loop_unsaved)
        }
        fun said(r: LoopRunRow) = if (r.namesHidden) context.getString(R.string.widget_loop_private_spoken) else name(r)
        val hidden = context.getString(R.string.widget_hidden)
        val rows = runs.map { r ->
            val (glyph, word) = loopState(context, r)
            RowText(glyph, name(r), word, hidden = hidden.takeIf { r.namesHidden }, saidTitle = said(r))
        }
        val richRows = runs.map { r ->
            val (glyph, word) = loopState(context, r)
            RowText(
                glyph, name(r), sep(context, word, spendText(context, r.spend, spoken = false)),
                word = word, hidden = hidden.takeIf { r.namesHidden }, saidTitle = said(r),
                saidMeta = sep(context, word, spendText(context, r.spend, spoken = true)),
            )
        }
        val route = WidgetRoute(WidgetDestination.LOOPS)
        return sized(context, WidgetKind.LOOP_RUNS) { fit ->
            when (fit.size) {
                WidgetSize.SMALL, WidgetSize.WIDE -> views(context, R.layout.widget_list_small).also { rv ->
                    val first = runs.firstOrNull()
                    val row = rows.firstOrNull()
                    rv.setTextViewText(R.id.small_glyph, row?.glyph ?: G_NONE)
                    val state = sep(context, row?.meta, first?.step)
                    val meta = sep(context, state, asOf)
                    // The step after the time: it is a name, and may end in "…".
                    bindSmall(context, rv, fit, R.id.small_title, row?.shownTitle(fit) ?: empty, R.id.small_meta, row?.meta, now, titleSp = 14f, named = true, last = first?.step)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, "$header. ${row?.saidTitle ?: empty}. $meta")
                }
                WidgetSize.MEDIUM -> views(context, R.layout.widget_list_medium).also { rv ->
                    bindList(context, rv, fit, header, now, rows, empty)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spokenList(header, rows, empty, 3) + ". $asOf")
                }
                WidgetSize.LARGE -> views(context, R.layout.widget_list_large).also { rv ->
                    bindList(context, rv, fit, header, now, richRows, empty)
                    val footer = if (runs.isEmpty()) "" else context.resources.getQuantityString(R.plurals.widget_loops_count, runs.size, runs.size)
                    rv.setTextViewText(R.id.footer_text, footer)
                    opens(context, rv, widgetId, WidgetRoutes.SLOT_MAIN, route, spokenList(header, richRows, empty, fit.rows) + ". $asOf")
                }
            }
        }
    }

    // ---- Quick start -------------------------------------------------------------------------------

    private fun padLabel(context: Context, pad: PadAction): String = context.getString(
        when (pad) {
            PadAction.NEW_CHAT -> R.string.widget_pad_new_chat
            PadAction.TASKS -> R.string.widget_pad_tasks
            PadAction.AGENT -> R.string.widget_pad_agent
            PadAction.LOOPS -> R.string.widget_pad_loops
            PadAction.MODELS -> R.string.widget_pad_models
            PadAction.CHATS -> R.string.widget_pad_chats
        },
    )

    fun quickStart(context: Context, widgetId: Int): RemoteViews =
        sized(context, WidgetKind.QUICK_START) { fit ->
            val layout = when (fit.size) {
                WidgetSize.SMALL -> R.layout.widget_pads_small
                WidgetSize.WIDE -> R.layout.widget_pads_wide
                WidgetSize.MEDIUM -> R.layout.widget_pads_medium
                WidgetSize.LARGE -> R.layout.widget_pads_large
            }
            views(context, layout).also { rv ->
                QuickStart.pads(fit.size).forEachIndexed { i, pad ->
                    val id = PADS[i]
                    val label = padLabel(context, pad)
                    // One pad fills a strip: glyph and label on one line. In a grid or row, the glyph sits
                    // over the label so the label gets the pad's whole width.
                    val text = if (fit.size == WidgetSize.SMALL) "${padGlyph(pad)}  $label" else "${padGlyph(pad)}\n$label"
                    val intent = openIntent(context, widgetId, WidgetRoutes.padSlot(pad), WidgetRoute(pad.destination))
                    rv.setTextViewText(id, text)
                    rv.setContentDescription(id, label)
                    rv.setOnClickPendingIntent(id, intent)
                    // The one-pad layout: the whole widget is the target, so it is never smaller than
                    // the launcher's own cell, however short the strip is.
                    if (fit.size == WidgetSize.SMALL) {
                        rv.setOnClickPendingIntent(android.R.id.background, intent)
                        rv.setContentDescription(android.R.id.background, label)
                        val border = if (fit.fills) 0 else context.resources.getDimensionPixelSize(R.dimen.widget_pad_gap)
                        rv.setViewPadding(android.R.id.background, border, border, border, border)
                        intArrayOf(RemoteViews.MARGIN_START, RemoteViews.MARGIN_TOP, RemoteViews.MARGIN_END, RemoteViews.MARGIN_BOTTOM)
                            .forEach { rv.setViewLayoutMargin(id, it, border.toFloat(), TypedValue.COMPLEX_UNIT_PX) }
                    }
                }
            }
        }
}
