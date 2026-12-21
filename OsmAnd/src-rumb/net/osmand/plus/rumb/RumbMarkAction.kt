package net.osmand.plus.rumb

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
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
		val sel = Preset.DEFAULTS.indexOfFirst { it.icon == cur.icon }.coerceAtLeast(0)
		(0 until presets.childCount).map { presets.getChildAt(it) }.firstOrNull { it.tag == sel }?.let { presets.check(it.id) }
		parent.addView(col)
	}

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		val presets = root.findViewWithTag<RadioGroup>(TAG_PRESET) ?: return true
		val i = presets.findViewById<View>(presets.checkedRadioButtonId)?.tag as? Int ?: 0
		val p = Preset.DEFAULTS[i]
		setParameter(KEY_ICON, p.icon)
		setParameter(KEY_WHO, p.who)
		return true
	}

	/**
	 * Что ставим: значок и чья отметка (для журнала и коммита). Группа у всех одна —
	 * [GROUP] (решение автора 21.12.2026: отметки с дороги разбираются потом, папку не выбирать).
	 */
	data class Preset(val titleRes: Int, val group: String, val icon: String, val status: PointStatus?, val who: String) {
		companion object {
			val DEFAULTS = listOf(
				Preset(R.string.rumb_mark_preset_phone, GROUP, "special_star", null, "Телефон"),
				Preset(R.string.rumb_mark_preset_car, GROUP, "special_flag", null, "Магнитола"),
			)

			fun of(params: Map<String, String>): Preset {
				val base = DEFAULTS.firstOrNull { it.icon == params[KEY_ICON] } ?: DEFAULTS[0]
				return base.copy(who = params[KEY_WHO] ?: base.who)
			}
		}
	}

	companion object {
		/** Свой номер — вдали от номеров OsmAnd (у них сейчас до 83). */
		const val RUMB_MARK_ID = 9001
		private const val KEY_ICON = "icon"
		private const val KEY_WHO = "who"
		const val GROUP = "На разбор с дороги"
		private const val MAX_ACCURACY_M = 100f
		private const val TAG_PRESET = "rumb_preset"
		/** Место свежее этого — годится (старше — человек уже уехал). */
		private const val FRESH_MS = 2 * 60_000L

		@JvmField
		val TYPE: QuickActionType = QuickActionType(RUMB_MARK_ID, "rumb.mark", RumbMarkAction::class.java)
			.nameRes(R.string.rumb_mark).iconRes(R.drawable.ic_action_favorite)
			.category(QuickActionType.MY_PLACES).nameActionRes(R.string.shared_string_add)

		/**
		 * Свежее место: у OsmAnd, а если его нет (в помещении, GPS ещё ищет спутники) — последнее
		 * место Android (fused, gps, network) не старше [FRESH_MS] и точнее [MAX_ACCURACY_M].
		 */
		@android.annotation.SuppressLint("MissingPermission")
		private fun freshLocation(app: OsmandApplication, now: Long): net.osmand.Location? {
			val own = app.locationProvider.lastKnownLocation
			if (own != null && now - own.time <= FRESH_MS) return own
			val lm = app.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return null
			val best = listOf("fused", android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
				.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
				.filter { now - it.time <= FRESH_MS && it.hasAccuracy() && it.accuracy <= MAX_ACCURACY_M }
				.minByOrNull { it.accuracy }
			android.util.Log.i("RumbMark", "место OsmAnd: ${own?.let { "${(now - it.time) / 1000} с назад" } ?: "нет"}; Android: ${best?.let { "${it.provider}, ${Math.round(it.accuracy)} м" } ?: "нет"}")
			return best?.let { net.osmand.Location(it.provider ?: "android", it.latitude, it.longitude).apply {
				time = it.time
				if (it.hasAccuracy()) accuracy = it.accuracy
				if (it.hasAltitude()) altitude = it.altitude
			} }
		}

		/** Отметка по последнему месту GPS (из главного потока). */
		fun mark(app: OsmandApplication, preset: Preset) {
			val now = System.currentTimeMillis()
			val loc = freshLocation(app, now)
			if (loc == null) {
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
					append("Отмечено по ${if (loc.provider == "gps" || loc.provider == null) "GPS" else "месту ${loc.provider}"} (${preset.who}): фикс ${clock.format(Date(loc.time))}")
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
			val where = String.format(Locale.ROOT, "%.5f, %.5f", loc.latitude, loc.longitude)
			app.showToastMessage(if (accuracy != null) app.getString(R.string.rumb_mark_done, name, where, accuracy) else app.getString(R.string.rumb_mark_done_noacc, name, where))
		}
	}
}
