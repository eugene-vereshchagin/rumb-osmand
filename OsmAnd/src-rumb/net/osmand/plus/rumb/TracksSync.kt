package net.osmand.plus.rumb

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.IndexConstants
import net.osmand.plus.OsmandApplication
import net.osmand.plus.utils.FileUtils
import osmand.model.bridge.TracksBridge
import osmand.model.store.DataStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Мост «треки хранилища ↔ папка треков OsmAnd» (шаг 3 плана). Сверка и запись файлов —
 * [TracksBridge] из rumb-core; перенос и удаление файла — средствами OsmAnd ([FileUtils]:
 * его база треков, показанные на карте треки). Новый или изменённый файл OsmAnd перечитывает
 * сам — по времени изменения.
 *
 * Когда: после открытия хранилища, при каждом выходе приложения на экран (могли подложить файл)
 * и уходе с экрана (записанный трек, переименования и удаления в «Мои места»).
 */
class TracksSync(private val app: OsmandApplication, store: DataStore, baseFile: File) {
	private val main = Handler(Looper.getMainLooper())
	private val bridge = TracksBridge(store, app.getAppPath(IndexConstants.GPX_INDEX_DIR), baseFile, OsmAndFiles())
	private val delayed = Runnable { RumbCore.worker.execute { sync() } }
	/** Окна на экране (кроме открытых до запуска моста: их закрытие просто не найдётся). */
	private val started = HashSet<Activity>()

	@Volatile var lastResult: String = "ещё не было"
		private set

	fun start() {
		main.post {
			app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
				override fun onActivityStarted(a: Activity) { if (started.isEmpty() && started.add(a)) schedule(DELAY_MS) else started.add(a) }
				override fun onActivityStopped(a: Activity) { started.remove(a); if (started.isEmpty()) schedule(0) }
				override fun onActivityCreated(a: Activity, b: Bundle?) {}
				override fun onActivityResumed(a: Activity) {}
				override fun onActivityPaused(a: Activity) {}
				override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
				override fun onActivityDestroyed(a: Activity) {}
			})
			schedule(0)
		}
	}

	fun schedule(delayMs: Long) {
		main.removeCallbacks(delayed)
		main.postDelayed(delayed, delayMs)
	}

	/** Одна сверка (в потоке моста). */
	fun sync() {
		val t0 = System.currentTimeMillis()
		try {
			val r = bridge.sync()
			lastResult = r.toString()
			if (r.tooManyDeletes > 0) Log.w(TAG, "$r — нужно решение")
			else Log.i(TAG, "$r (${System.currentTimeMillis() - t0} мс)")
		} catch (t: Throwable) {
			lastResult = "ошибка: $t"
			Log.e(TAG, "сверка треков", t)
		}
	}

	/** Перенос и удаление — как это делает сам OsmAnd («Мои места»), на главном потоке. */
	private inner class OsmAndFiles : TracksBridge.Files {
		override fun move(from: File, to: File): Boolean = onMain { FileUtils.renameGpxFile(app, from, to) != null }
		override fun remove(file: File): Boolean = onMain { FileUtils.removeGpxFile(app, file) }
	}

	private fun <T> onMain(block: () -> T): T {
		if (Looper.myLooper() == Looper.getMainLooper()) return block()
		var r: Result<T>? = null
		val l = CountDownLatch(1)
		main.post { r = runCatching(block); l.countDown() }
		check(l.await(60, TimeUnit.SECONDS)) { "главный поток не ответил" }
		return r!!.getOrThrow()
	}

	companion object {
		private const val TAG = "RumbTracks"
		private const val DELAY_MS = 2000L
	}
}
