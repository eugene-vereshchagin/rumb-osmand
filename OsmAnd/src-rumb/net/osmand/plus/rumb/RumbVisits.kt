package net.osmand.plus.rumb

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import osmand.model.PointStatus
import osmand.model.visits.Suggestion
import osmand.model.visits.VisitCheck
import osmand.model.visits.VisitStats

/**
 * «Был тут?» на телефоне (шаг 6 плана): после записи трека — предложения по точкам, мимо которых
 * он прошёл; без человека ничего не меняется. Треки, ждущие разбора, — в настройках приложения;
 * предложения считаются заново при открытии экрана (статусы могли измениться).
 */
class RumbVisits(private val app: OsmandApplication) {
	private val prefs = app.getSharedPreferences("rumb_visits", Context.MODE_PRIVATE)
	private val main = Handler(Looper.getMainLooper())

	/** Посчитанные визиты (трек → точка → как прошёл). */
	@Volatile private var stats: Map<String, Map<String, VisitStats>> = emptyMap()

	/** Сколько предложений ждёт — для пункта меню. */
	@Volatile var pendingCount: Int = prefs.getInt("count", 0)
		private set

	private var pendingTracks: Set<String>
		get() = prefs.getStringSet("tracks", emptySet())!!.toSet()
		set(v) { prefs.edit().putStringSet("tracks", v).apply() }

	/** Новые треки из OsmAnd (поток мостов): посчитать и, если есть что спросить, — уведомить. */
	fun onNewTracks(ids: List<String>) {
		if (ids.isEmpty()) return
		pendingTracks = pendingTracks + ids
		val list = compute(pendingTracks)
		if (list.isNotEmpty()) notifyUser(list.size)
	}

	/** Предложения по ждущим трекам (или по всем пройденным — [all]); из потока мостов. */
	fun compute(ids: Collection<String>? = null, all: Boolean = false, progress: (Int, Int) -> Unit = { _, _ -> }): List<Suggestion> {
		val store = RumbCore.store ?: return emptyList()
		val tracks = if (all) store.allTracks.filter { !it.deleted }.map { it.id } else (ids ?: pendingTracks).toList()
		val st = VisitCheck.stats(store, tracks) { progress(it, tracks.size) }
		stats = if (all) st else stats + st
		val list = VisitCheck.suggestions(store, stats)
		// ждут разбора только новые треки (не «все треки»): разобранные — больше не ждут
		val pending = pendingTracks
		val stillPending = list.mapTo(HashSet()) { it.trackId }.filterTo(HashSet()) { it in pending }
		if (!all) pendingTracks = stillPending
		pendingCount = list.count { it.trackId in stillPending }
		prefs.edit().putInt("count", pendingCount).apply()
		return list
	}

	/** Применить отмеченные: статус и журнал одним коммитом, затем избранное и обмен. */
	fun apply(list: List<Suggestion>, onlyLog: Boolean, done: (List<Suggestion>) -> Unit) = RumbCore.worker.execute {
		val store = RumbCore.store ?: return@execute
		runCatching {
			VisitCheck.apply(store, list, "${who()}: «Был тут?» — ${list.size}", { logText(it) }, if (onlyLog) { _ -> null } else { s -> s.to })
			RumbCore.favorites?.syncNow()
			RumbCore.sync.schedule(5000)
		}.onFailure { Log.e(TAG, "применить", it) }
		val left = compute()
		main.post { done(left) }
	}

	/** Отклонить отмеченные: по этим трекам больше не предлагать. */
	fun reject(list: List<Suggestion>, done: (List<Suggestion>) -> Unit) = RumbCore.worker.execute {
		val store = RumbCore.store ?: return@execute
		runCatching { VisitCheck.reject(store, list, "${who()}: «Был тут?» — не был, ${list.size}") }.onFailure { Log.e(TAG, "отклонить", it) }
		val left = compute()
		main.post { done(left) }
	}

	fun logText(sg: Suggestion): String {
		val near = distance(sg.stats.minDistance)
		val stay = sg.stats.stayMillis?.takeIf { it >= 60_000 }
		return if (stay != null) app.getString(R.string.rumb_visits_log_stay, near, duration(stay)) else app.getString(R.string.rumb_visits_log, near)
	}

	fun distance(m: Double): String =
		if (m < 1000) app.getString(R.string.rumb_m, Math.round(m).toInt()) else app.getString(R.string.rumb_km, String.format("%.1f", m / 1000))

	fun duration(ms: Long): String {
		val min = ms / 60_000
		return if (min >= 60) app.getString(R.string.rumb_h_min, (min / 60).toInt(), (min % 60).toInt()) else app.getString(R.string.rumb_min, min.toInt())
	}

	fun statusName(st: PointStatus): String = app.getString(when (st) {
		PointStatus.PLANNED -> R.string.rumb_status_planned
		PointStatus.VERIFIED -> R.string.rumb_status_verified
		PointStatus.NEEDS_SCOUTING -> R.string.rumb_status_scouting
		PointStatus.ARCHIVED -> R.string.rumb_status_archived
	})

	private fun who() = "Телефон"

	private fun notifyUser(n: Int) = main.post {
		val nm = NotificationManagerCompat.from(app)
		if (!nm.areNotificationsEnabled()) return@post
		app.getSystemService(NotificationManager::class.java)
			.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.rumb_visits), NotificationManager.IMPORTANCE_DEFAULT))
		val open = PendingIntent.getActivity(app, 0, Intent(app, RumbVisitsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
		val note = NotificationCompat.Builder(app, CHANNEL)
			.setSmallIcon(R.drawable.ic_action_favorite)
			.setContentTitle(app.getString(R.string.rumb_visits))
			.setContentText(app.getString(R.string.rumb_visits_notify, n))
			.setContentIntent(open).setAutoCancel(true).build()
		runCatching { nm.notify(NOTIFY_ID, note) }.onFailure { Log.w(TAG, "уведомление", it) }
	}

	companion object {
		private const val TAG = "RumbVisits"
		private const val CHANNEL = "rumb_visits"
		private const val NOTIFY_ID = 9002
	}
}
