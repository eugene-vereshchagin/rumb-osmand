package net.osmand.plus.rumb

import android.util.Log
import net.osmand.plus.OsmandApplication
import osmand.model.PointStatus
import osmand.model.store.DataStore
import osmand.model.store.Photos
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Связь с rumb-core (формат данных и синхронизация). Только во flavor «rumb».
 * Хранилище — files/rumb/store (git-репозиторий); базы сверки — files/rumb/favorites-base.json
 * (избранное) и files/rumb/tracks-base.json (треки).
 */
object RumbCore {
	private const val TAG = "Rumb"

	@Volatile var store: DataStore? = null
		private set
	@Volatile var favorites: FavoritesSync? = null
		private set
	@Volatile var tracks: TracksSync? = null
		private set

	/** Поток мостов: точки и треки сверяются по очереди (хранилище читается без блокировок). */
	val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "rumb-bridge") }

	/** При запуске приложения (из [Rumb.onCreateApplication]). */
	@JvmStatic
	fun init(app: OsmandApplication) {
		// AWT на Android нет: фото к точкам сжимает платформа
		Photos.codec = AndroidImageCodec
		val root = File(app.filesDir, "rumb")
		val dir = File(root, "store")
		if (!File(dir, ".git").isDirectory) {
			Log.i(TAG, "хранилища нет ($dir) — мост не запущен")
			return
		}
		Thread({
			try {
				val t0 = System.currentTimeMillis()
				val s = DataStore.open(dir)
				store = s
				Log.i(TAG, "хранилище: точек ${s.allPoints.size}, треков ${s.allTracks.size} (${System.currentTimeMillis() - t0} мс)")
				favorites = FavoritesSync(app, s, File(root, "favorites-base.json")).also { it.start() }
				tracks = TracksSync(app, s, File(root, "tracks-base.json")).also { it.start() }
			} catch (t: Throwable) {
				Log.e(TAG, "хранилище не открылось", t)
			}
		}, "rumb-open").start()
	}

	/** Статус точки по форме значка OsmAnd (circle / square / octagon), как в rumb-core. */
	@JvmStatic
	fun statusForBackground(background: String?): String? =
		PointStatus.fromOsmandBackground(background)?.name
}
