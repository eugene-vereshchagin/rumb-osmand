package net.osmand.plus.rumb

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import net.osmand.data.FavouritePoint
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionType
import osmand.model.Group
import osmand.model.LogEntry
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.newId
import osmand.model.withStatus
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

/**
 * «Отметить место» (шаг 5 плана): точка по GPS — не по центру карты, без вопросов. Время фикса,
 * точность и высота — в журнал точки. Пресет — группа, значок и статус («быстро с телефона»,
 * «быстро с магнитолы»). Точка пишется в хранилище, в избранное её кладёт мост; хранилища нет —
 * сразу избранное OsmAnd. Кнопка на карте — обычная кнопка быстрых действий OsmAnd.
 */
class RumbMarkAction : QuickAction {
	constructor() : super(TYPE)
	constructor(action: QuickAction) : super(action)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val preset = Preset.of(getParams())
		mark(mapActivity.app, preset)
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val ctx = parent.context
		val dp = ctx.resources.displayMetrics.density
		val cur = Preset.of(getParams())
		val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt()) }
		col.addView(TextView(ctx).apply { setText(R.string.rumb_mark_desc) })
		val presets = RadioGroup(ctx).apply { tag = TAG_PRESET }
		Preset.DEFAULTS.forEachIndexed { i, p ->
			presets.addView(RadioButton(ctx).apply { id = View.generateViewId(); setText(p.titleRes); tag = i })
		}
		col.addView(presets)
		col.addView(TextView(ctx).apply { setText(R.string.rumb_mark_group); setPadding(0, (8 * dp).toInt(), 0, 0) })
		val group = EditText(ctx).apply { tag = TAG_GROUP; isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setText(cur.group) }
		col.addView(group)
		col.addView(TextView(ctx).apply { setText(R.string.rumb_mark_status); setPadding(0, (8 * dp).toInt(), 0, 0) })
		val statuses = RadioGroup(ctx).apply { tag = TAG_STATUS }
		STATUSES.forEach { (st, res) ->
			statuses.addView(RadioButton(ctx).apply { id = View.generateViewId(); setText(res); tag = st?.name ?: "" })
		}
		col.addView(statuses)
		fun check(g: RadioGroup, t: Any) { (0 until g.childCount).map { g.getChildAt(it) }.firstOrNull { it.tag == t }?.let { g.check(it.id) } }
		check(presets, Preset.DEFAULTS.indexOfFirst { it.icon == cur.icon }.coerceAtLeast(0))
		check(statuses, cur.status?.name ?: "")
		presets.setOnCheckedChangeListener { g, id ->
			val p = Preset.DEFAULTS[g.findViewById<View>(id).tag as Int]
			group.setText(p.group); check(statuses, p.status?.name ?: "")
		}
		parent.addView(col)
	}

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		val presets = root.findViewWithTag<RadioGroup>(TAG_PRESET) ?: return true
		val i = presets.findViewById<View>(presets.checkedRadioButtonId)?.tag as? Int ?: 0
		val group = root.findViewWithTag<EditText>(TAG_GROUP)?.text?.toString()?.trim().orEmpty()
		val st = root.findViewWithTag<RadioGroup>(TAG_STATUS)?.let { g -> g.findViewById<View>(g.checkedRadioButtonId)?.tag as? String }.orEmpty()
		val p = Preset.DEFAULTS[i]
		setParameter(KEY_GROUP, group.ifEmpty { p.group })
		setParameter(KEY_ICON, p.icon)
		setParameter(KEY_WHO, p.who)
		setParameter(KEY_STATUS, st)
		return true
	}

	/** Что ставим: группа, значок, статус и чья отметка (для журнала и коммита). */
	data class Preset(val titleRes: Int, val group: String, val icon: String, val status: PointStatus?, val who: String) {
		companion object {
			val DEFAULTS = listOf(
				Preset(R.string.rumb_mark_preset_phone, "Быстрые отметки", "special_star", null, "Телефон"),
				Preset(R.string.rumb_mark_preset_car, "С дороги", "special_flag", null, "Магнитола"),
			)

			fun of(params: Map<String, String>): Preset {
				val base = DEFAULTS.firstOrNull { it.icon == params[KEY_ICON] } ?: DEFAULTS[0]
				return base.copy(
					group = params[KEY_GROUP]?.ifBlank { null } ?: base.group,
					status = params[KEY_STATUS]?.let { s -> PointStatus.entries.firstOrNull { it.name == s } },
					who = params[KEY_WHO] ?: base.who,
				)
			}
		}
	}

	companion object {
		/** Свой номер — вдали от номеров OsmAnd (у них сейчас до 83). */
		const val RUMB_MARK_ID = 9001
		private const val KEY_GROUP = "group"
		private const val KEY_ICON = "icon"
		private const val KEY_STATUS = "status"
		private const val KEY_WHO = "who"
		private const val TAG_PRESET = "rumb_preset"
		private const val TAG_GROUP = "rumb_group"
		private const val TAG_STATUS = "rumb_status"
		/** Место свежее этого — годится (старше — человек уже уехал). */
		private const val FRESH_MS = 2 * 60_000L

		private val STATUSES = listOf(
			null to R.string.rumb_mark_status_none,
			PointStatus.VERIFIED to R.string.rumb_mark_status_verified,
			PointStatus.NEEDS_SCOUTING to R.string.rumb_mark_status_scouting,
		)

		@JvmField
		val TYPE: QuickActionType = QuickActionType(RUMB_MARK_ID, "rumb.mark", RumbMarkAction::class.java)
			.nameRes(R.string.rumb_mark).iconRes(R.drawable.ic_action_favorite)
			.category(QuickActionType.MY_PLACES).nameActionRes(R.string.shared_string_add)

		/** Отметка по последнему месту GPS (из главного потока). */
		fun mark(app: OsmandApplication, preset: Preset) {
			val loc = app.locationProvider.lastKnownLocation
			val now = System.currentTimeMillis()
			if (loc == null || now - loc.time > FRESH_MS) {
				app.showToastMessage(app.getString(R.string.rumb_mark_no_gps))
				return
			}
			val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
			val name = app.getString(R.string.rumb_mark_name, SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(Date(loc.time)))
			val accuracy = if (loc.hasAccuracy()) Math.round(loc.accuracy) else null
			val store = RumbCore.store
			if (store == null) {
				// без хранилища — просто избранное OsmAnd
				val fp = FavouritePoint(loc.latitude, loc.longitude, name, preset.group, if (loc.hasAltitude()) loc.altitude else Double.NaN, loc.time)
				fp.setIconIdFromName(preset.icon)
				app.favoritesHelper.addFavourite(fp)
			} else {
				val text = buildString {
					append("Отмечено по GPS (${preset.who}): фикс ${clock.format(Date(loc.time))}")
					accuracy?.let { append(", точность $it м") }
					if (loc.hasAltitude()) append(", высота ${Math.round(loc.altitude)} м")
				}
				RumbCore.worker.execute {
					runCatching {
						store.change("${preset.who}: отметка «$name»") {
							val g = store.allGroups.firstOrNull { !it.deleted && it.name == preset.group }
								?: Group(id = newId(), name = preset.group, icon = preset.icon).also { put(it) }
							put(Point(
								id = newId(), lat = loc.latitude, lon = loc.longitude, name = name, groupId = g.id,
								ele = if (loc.hasAltitude()) loc.altitude else null, time = Instant.ofEpochMilli(loc.time).toString(),
								icon = preset.icon, log = listOf(LogEntry(Instant.ofEpochMilli(now).toString(), text)),
							).withStatus(preset.status))
						}
						RumbCore.favorites?.syncNow()
						RumbCore.sync.schedule(10_000)
					}.onFailure { android.util.Log.e("RumbMark", "отметка", it) }
				}
			}
			app.showToastMessage(if (accuracy != null) app.getString(R.string.rumb_mark_done, name, accuracy) else app.getString(R.string.rumb_mark_done_noacc, name))
		}
	}
}
