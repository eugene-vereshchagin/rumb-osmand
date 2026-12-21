package net.osmand.plus.rumb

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
 * и уходе с экрана (записанный трек, переименования и удаления в «Мои места») — см. [RumbCore].
 */
class TracksSync(private val app: OsmandApplication, store: DataStore, baseFile: File) {
	private val main = Handler(Looper.getMainLooper())
	private val tracksDir = app.getAppPath(IndexConstants.GPX_INDEX_DIR)
	private val bridge = TracksBridge(store, tracksDir, baseFile, OsmAndFiles())
	private val observers = ArrayList<android.os.FileObserver>()
	private val delayed = Runnable { RumbCore.worker.execute { sync() } }
	@Volatile var lastResult: String = "ещё не было"
		private set

	/** Первая сверка; дальше — по поводам из [RumbCore] (выход на экран и уход с него). */
	fun start() = schedule(0)

	fun schedule(delayMs: Long) {
		main.removeCallbacks(delayed)
		main.postDelayed(delayed, delayMs)
	}

	/**
	 * Пока приложение на экране — следить за папкой треков (inotify, без опроса): подложили,
	 * переименовали или удалили GPX — сверка через 3 с. Свои записи моста тоже будят, но
	 * повторная сверка пустая (доли секунды) и дальше ничего не пишет.
	 */
	fun watch() {
		unwatch()
		val mask = android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.MOVED_TO or android.os.FileObserver.MOVED_FROM or
			android.os.FileObserver.DELETE or android.os.FileObserver.CREATE
		val dirs = tracksDir.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isDirectory }.toList()
		synchronized(observers) {
			for (d in dirs) {
				@Suppress("DEPRECATION")
				val o = object : android.os.FileObserver(d.path, mask) {
					override fun onEvent(event: Int, path: String?) {
						if (path == null || path.startsWith(".rumb-") || path.endsWith(".tmp")) return
						val isDir = File(d, path).isDirectory
						if (!isDir && !path.endsWith(".gpx", ignoreCase = true)) return
						if (isDir && event and android.os.FileObserver.CREATE != 0) main.post { if (observers.isNotEmpty()) watch() }
						schedule(3000)
					}
				}
				o.startWatching()
				observers += o
			}
		}
	}

	fun unwatch() = synchronized(observers) {
		observers.forEach { it.stopWatching() }
		observers.clear()
	}

	/** Одна сверка (в потоке моста). */
	fun sync() {
		val t0 = System.currentTimeMillis()
		try {
			val r = bridge.sync()
			lastResult = r.toString()
			if (r.tooManyDeletes > 0) Log.w(TAG, "$r — нужно решение")
			else Log.i(TAG, "$r (${System.currentTimeMillis() - t0} мс)")
			if (r.newTracks.isNotEmpty()) RumbCore.visits.onNewTracks(r.newTracks)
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
	}
}
