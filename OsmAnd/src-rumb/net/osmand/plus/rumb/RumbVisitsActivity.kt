package net.osmand.plus.rumb

import android.os.Bundle
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.enums.ThemeUsageContext
import osmand.model.visits.Suggestion

/**
 * «Был тут?» — список предложений с галочками (уверенные отмечены заранее): «Отметить» (статус и
 * запись в журнал), «Только в журнал», «Не был» (больше не предлагать); «Проверить все треки».
 */
class RumbVisitsActivity : AppCompatActivity() {
	private val visits get() = RumbCore.visits
	private lateinit var status: TextView
	private lateinit var list: LinearLayout
	private lateinit var buttons: List<Button>
	private val rows = ArrayList<Pair<CheckBox, Suggestion>>()

	override fun onSupportNavigateUp(): Boolean { finish(); return true }

	override fun onCreate(savedInstanceState: Bundle?) {
		val app = application as OsmandApplication
		val night = app.daynightHelper.isNightMode(ThemeUsageContext.APP)
		setTheme(if (night) R.style.OsmandDarkTheme else R.style.OsmandLightTheme)
		super.onCreate(savedInstanceState)
		title = getString(R.string.rumb_visits)
		showBackArrow(night)
		val pad = dp(16)
		val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
		status = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }
		col.addView(status)
		list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		col.addView(list)
		fun button(id: Int, onClick: () -> Unit) = Button(this).apply { setText(id); setOnClickListener { onClick() } }
		val mark = button(R.string.rumb_visits_apply) { act { s, d -> visits.apply(s, onlyLog = false, done = d) } }
		val log = button(R.string.rumb_visits_log_only) { act { s, d -> visits.apply(s, onlyLog = true, done = d) } }
		val no = button(R.string.rumb_visits_reject) { act { s, d -> visits.reject(s, d) } }
		val all = button(R.string.rumb_visits_check_all) { load(all = true) }
		buttons = listOf(mark, log, no, all)
		buttons.forEach { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
		val scroll = ScrollView(this).apply { addView(col) }
		ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
			val b = insets.getInsets(WindowInsetsCompat.Type.systemBars()); v.setPadding(b.left, b.top, b.right, b.bottom); insets
		}
		setContentView(scroll)
		WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !night
		load(all = false)
	}

	private fun act(block: (List<Suggestion>, (List<Suggestion>) -> Unit) -> Unit) {
		val chosen = rows.filter { it.first.isChecked }.map { it.second }
		if (chosen.isEmpty()) return
		busy(true)
		block(chosen) { left -> show(left) }
	}

	private fun load(all: Boolean) {
		if (RumbCore.store == null) { status.setText(R.string.rumb_sync_no_store); buttons.forEach { it.isEnabled = false }; return }
		busy(true)
		RumbCore.worker.execute {
			val res = visits.compute(all = all) { done, total -> if (done % 5 == 0 || done == total) runOnUiThread { status.text = getString(R.string.rumb_visits_checking, done, total) } }
			runOnUiThread { show(res) }
		}
	}

	private fun busy(b: Boolean) {
		buttons.forEach { it.isEnabled = !b }
		if (b) status.setText(R.string.rumb_sync_running)
	}

	private fun show(res: List<Suggestion>) {
		busy(false)
		rows.clear(); list.removeAllViews()
		val store = RumbCore.store ?: return
		status.text = if (res.isEmpty()) getString(R.string.rumb_visits_none) else getString(R.string.rumb_visits_found, res.size)
		for (sg in res) {
			val p = store.point(sg.pointId) ?: continue
			val t = store.track(sg.trackId)
			val basis = listOfNotNull(
				sg.to?.let { visits.statusName(sg.from) + " → " + visits.statusName(it) } ?: getString(R.string.rumb_visits_only_log),
				getString(R.string.rumb_visits_near, visits.distance(sg.stats.minDistance)),
				sg.stats.stayMillis?.takeIf { it >= 60_000 }?.let { getString(R.string.rumb_visits_stay, visits.duration(it)) },
				sg.stats.nearTime?.let { DateUtils.formatDateTime(this, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME) },
			).joinToString(" · ")
			val cb = CheckBox(this).apply {
				text = "${p.name}\n$basis\n${t?.name.orEmpty()}"
				isChecked = sg.confident
				setPadding(dp(4), dp(8), 0, dp(8))
			}
			rows += cb to sg
			list.addView(cb)
		}
		buttons.take(3).forEach { it.visibility = if (res.isEmpty()) View.GONE else View.VISIBLE }
	}

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
