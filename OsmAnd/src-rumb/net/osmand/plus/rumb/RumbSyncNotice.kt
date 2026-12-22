package net.osmand.plus.rumb

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Handler
import android.os.Looper
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity

/**
 * Окна о синхронизации поверх карты: при запуске — «автосинхронизация выключена, данные могут быть
 * устаревшими» (один раз за запуск), и когда обмен остановился и ждёт человека (конфликт,
 * пропажа избранного) — раньше об этом было видно только на экране «Синхронизация».
 */
class RumbSyncNotice(private val sync: RumbSync) {
	private val main = Handler(Looper.getMainLooper())
	private var top: Activity? = null
	private var offShown = false
	private var decisionShown = false
	private var dialog: AlertDialog? = null

	init { sync.addListener { check() } }

	fun onResumed(a: Activity) { if (a is MapActivity) { top = a; main.postDelayed({ check() }, 1500) } }

	fun onPaused(a: Activity) {
		if (top !== a) return
		top = null
		dialog?.let { runCatching { it.dismiss() } }
		dialog = null
	}

	private fun check() {
		val needs = sync.lostOnMap != null || sync.conflict.isNotEmpty()
		if (!needs) decisionShown = false
		val a = top ?: return
		if (a.isFinishing || dialog?.isShowing == true || sync.running) return
		val off = !sync.autoSync || sync.paused
		if (!(needs && !decisionShown) && !(off && !offShown)) return
		if (sync.remote() == null) return
		val b = AlertDialog.Builder(a).setTitle(R.string.rumb_sync)
		if (needs && !decisionShown) {
			decisionShown = true
			b.setMessage(R.string.rumb_sync_needs_you)
				.setPositiveButton(R.string.rumb_sync_open) { _, _ -> a.startActivity(Intent(a, RumbSyncActivity::class.java)) }
		} else {
			offShown = true
			b.setMessage(R.string.rumb_sync_off_notice)
				.setPositiveButton(R.string.rumb_sync_turn_on) { _, _ ->
					sync.autoSync = true; sync.paused = false; sync.request(manual = false)
				}
		}
		dialog = b.setNegativeButton(R.string.rumb_sync_later, null).show()
	}
}
