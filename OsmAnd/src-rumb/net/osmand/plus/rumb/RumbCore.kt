package net.osmand.plus.rumb

import android.app.Activity
import android.app.Application
import android.os.Bundle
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
	lateinit var sync: RumbSync
		private set
	lateinit var visits: RumbVisits
		private set
	lateinit var settings: RumbSettings
		private set

	/** Поток мостов и обмена: всё с хранилищем — по очереди (оно читается без блокировок). */
	val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "rumb-bridge") }

	/** Окна на экране: приложение вышло на экран — пусто → одно, ушло — одно → пусто. */
	private val started = HashSet<Activity>()

	/** При запуске приложения (из [Rumb.onCreateApplication], главный поток). */
	@JvmStatic
	fun init(app: OsmandApplication) {
		// AWT на Android нет: фото к точкам сжимает платформа
		Photos.codec = AndroidImageCodec
		sync = RumbSync(app).also { it.start() }
		val notice = RumbSyncNotice(sync)
		visits = RumbVisits(app)
		settings = RumbSettings(app)
		app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
			override fun onActivityStarted(a: Activity) { if (started.isEmpty()) onForeground(); started.add(a) }
			override fun onActivityStopped(a: Activity) { started.remove(a); if (started.isEmpty()) onBackground() }
			override fun onActivityCreated(a: Activity, b: Bundle?) {}
			override fun onActivityResumed(a: Activity) { notice.onResumed(a) }
			override fun onActivityPaused(a: Activity) { notice.onPaused(a) }
			override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
			override fun onActivityDestroyed(a: Activity) {}
		})
		if (!File(sync.storeDir, ".git").isDirectory) {
			Log.i(TAG, "хранилища нет (${sync.storeDir}) — мосты не запущены, подключение — «Синхронизация»")
			return
		}
		worker.execute { openStore(app) }
	}

	/** Открыть хранилище и запустить мосты (при запуске или после подключения клоном). */
	@Synchronized
	fun openStore(app: OsmandApplication) {
		if (store != null) return
		try {
			val t0 = System.currentTimeMillis()
			val s = DataStore.open(sync.storeDir)
			store = s
			RumbFolders.refresh(s)
			Log.i(TAG, "хранилище: точек ${s.allPoints.size}, треков ${s.allTracks.size} (${System.currentTimeMillis() - t0} мс)")
			val root = sync.storeDir.parentFile!!
			favorites = FavoritesSync(app, s, File(root, "favorites-base.json")).also { it.start() }
			tracks = TracksSync(app, s, File(root, "tracks-base.json")).also { t ->
				t.start()
				// приложение уже на экране (хранилище открылось позже) — следить сразу
				android.os.Handler(android.os.Looper.getMainLooper()).post { if (started.isNotEmpty()) t.watch() }
			}
			sync.schedule(5000)
		} catch (t: Throwable) {
			Log.e(TAG, "хранилище не открылось", t)
		}
	}

	/** Вышли на экран: могли подложить файлы треков, на сервере — новое. */
	private fun onForeground() {
		tracks?.schedule(2000)
		tracks?.watch()
		sync.schedule(4000)
	}

	/** Ушли с экрана: записанный трек, правки в «Моих местах» — в хранилище и на сервер. */
	private fun onBackground() {
		tracks?.unwatch()
		tracks?.schedule(0)
		sync.schedule(1000)
	}

	/** Статус точки по форме значка OsmAnd (circle / square / octagon), как в rumb-core. */
	@JvmStatic
	fun statusForBackground(background: String?): String? =
		PointStatus.fromOsmandBackground(background)?.name
}
