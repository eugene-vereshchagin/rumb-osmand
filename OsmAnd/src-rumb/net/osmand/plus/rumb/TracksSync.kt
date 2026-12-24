package net.osmand.plus.rumb

import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.IndexConstants
import net.osmand.plus.OsmandApplication
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.utils.FileUtils
import net.osmand.shared.gpx.GpxDataItem
import net.osmand.shared.gpx.GpxParameter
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
	/** Оформление не записано: OsmAnd ещё не прочёл трек в свою базу — сверить ещё раз. */
	@Volatile private var looksPending = false
	private var looksRetries = 0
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
			looksPending = false
			val r = bridge.sync()
			if (!looksPending) looksRetries = 0 else if (looksRetries++ < 5) schedule(5000)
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

		// цвет и толщина — в базе треков OsmAnd: из файла он читает их только у нового трека
		override fun look(file: File): TracksBridge.Look? {
			// без чтения файлов: сверка смотрит все треки сразу
			val item = app.gpxDbHelper.getItem(SharedUtil.kFile(file), false) ?: return null
			val color = item.getParameter<Int>(GpxParameter.COLOR)?.takeIf { it != 0 }
			return TracksBridge.Look(color?.let { "#%08x".format(it) }, item.getParameter<String>(GpxParameter.WIDTH))
		}

		override fun setLook(file: File, look: TracksBridge.Look): Boolean = onMain {
			val db = app.gpxDbHelper
			// нет в базе — OsmAnd ещё читает файл; повторим позже
			val item: GpxDataItem? = if (db.isInitialized()) db.getItem(SharedUtil.kFile(file)) else null
			if (item == null) { looksPending = true; return@onMain false }
			item.setParameter(GpxParameter.COLOR, look.color?.let { android.graphics.Color.parseColor(it) })
			item.setParameter(GpxParameter.WIDTH, look.width)
			db.updateDataItem(item).also { app.osmandMap.refreshMap() }
		}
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
