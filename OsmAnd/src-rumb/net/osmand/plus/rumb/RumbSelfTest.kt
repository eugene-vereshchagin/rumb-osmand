package net.osmand.plus.rumb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import osmand.model.Point
import osmand.model.gpx.GpxReader
import osmand.model.store.DataStore
import osmand.model.store.Photos
import osmand.model.store.StoreSync
import osmand.model.store.SyncResult
import java.io.File

/**
 * Самопроверка rumb-core на устройстве (только отладочная сборка): GPX, фото, хранилище-git,
 * синхронизация через «сервер в папке» и доступ к https. Итог — в журнал, метка «RumbSelfTest».
 * Всё — в своей папке files/rumb-selftest, данные приложения не трогает.
 *
 * adb shell am broadcast -n net.osmand.rumb/net.osmand.plus.rumb.RumbSelfTest [--es https <адрес>]
 * Хранилище с ПК папкой (tar в files/rumb/store), затем … --ez reindex true.
 * Сверка треков сейчас: … --ez tracks true. Быстрая отметка по GPS: … --ez mark true.
 * Или голый репозиторий в files/rumb/seed.git, затем … --es clone <путь к нему>
 * (если хранилище уже есть — клон во временную папку, проверка).
 */
class RumbSelfTest : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		// и в релизе: только там видно, что R8 ничего нужного не выбросил; вызвать может лишь adb (разрешение DUMP)
		val https = intent.getStringExtra("https")
		val seed = intent.getStringExtra("clone")
		val reindex = intent.getBooleanExtra("reindex", false)
		val tracks = intent.getBooleanExtra("tracks", false)
		val mark = intent.getBooleanExtra("mark", false)
		val done = goAsync()
		Thread {
			try {
				when {
					seed != null -> cloneStore(context.filesDir, File(seed))
					reindex -> reindex(context.filesDir)
					mark -> android.os.Handler(android.os.Looper.getMainLooper()).post {
						RumbMarkAction.mark(context.applicationContext as net.osmand.plus.OsmandApplication, RumbMarkAction.Preset.DEFAULTS[0])
						Log.i(TAG, "OK   отметка вызвана")
					}
					tracks -> RumbCore.tracks?.let { t -> RumbCore.worker.submit { t.sync() }.get(); Log.i(TAG, "OK   треки: ${t.lastResult}") }
						?: Log.e(TAG, "FAIL треки: мост не запущен")
					else -> run(context.filesDir, https)
				}
			} catch (t: Throwable) {
				Log.e(TAG, "FAIL необработанное: $t", t)
			} finally {
				done.finish()
			}
		}.start()
	}

	/**
	 * Хранилище приложения клоном из [seed] (голый репозиторий, положенный по adb в папку
	 * приложения): индекс git — свой, родной для устройства. Только если хранилища ещё нет.
	 */
	private fun cloneStore(files: File, seed: File) {
		// хранилище уже есть — проверка: клон во временную папку, потом удаляется
		val trial = File(files, "rumb/store").exists()
		val dir = if (trial) File(files, "rumb-selftest/clone").apply { deleteRecursively() } else File(files, "rumb/store")
		val t0 = System.currentTimeMillis()
		StoreSync.clone(seed.absolutePath, dir, keepRemote = false)
		DataStore.open(dir).use { s -> Log.i(TAG, "OK   клон${if (trial) " (проверка)" else ""}: точек ${s.allPoints.size}, треков ${s.allTracks.size} (${System.currentTimeMillis() - t0} мс)") }
		seed.deleteRecursively()
		if (trial) dir.deleteRecursively() else File(files, "rumb/favorites-base.json").delete()
	}

	/** Хранилище скопировано с ПК папкой: обновить индекс git (один раз). */
	private fun reindex(files: File) {
		val t0 = System.currentTimeMillis()
		DataStore.open(File(files, "rumb/store")).use { s ->
			s.refreshIndex()
			Log.i(TAG, "OK   индекс обновлён (${System.currentTimeMillis() - t0} мс), коммитов в истории: ${s.history(5).size}+")
		}
	}

	companion object {
		private const val TAG = "RumbSelfTest"

		/** Сама проверка; что не прошло — списком (её же гоняет тест на компьютере, test-rumb). */
		fun run(files: File, https: String?): List<String> {
			val root = File(files, "rumb-selftest").apply { deleteRecursively(); mkdirs() }
			val failed = ArrayList<String>()
			fun check(name: String, block: () -> String) {
				val t0 = System.currentTimeMillis()
				try {
					Log.i(TAG, "OK   $name: ${block()} (${System.currentTimeMillis() - t0} мс)")
				} catch (t: Throwable) {
					failed += "$name: $t"
					Log.e(TAG, "FAIL $name: $t", t)
				}
			}

			check("GPX") {
				val gpx = """<gpx><trk><trkseg><trkpt lat="55" lon="37"><time>2026-07-01T08:00:00Z</time></trkpt>""" +
					"""<trkpt lat="55.001" lon="37"><time>2026-07-01T08:01:00Z</time></trkpt></trkseg></trk></gpx>"""
				val st = GpxReader.readTrackStats(gpx.byteInputStream())
				require(st.points == 2 && !st.damaged) { "$st" }
				val fav = GpxReader.readFavorites("""<gpx><wpt lat="1" lon="2"><name>Тест</name><extensions><osmand:icon>x</osmand:icon></extensions></wpt></gpx>""".byteInputStream())
				require(fav.waypoints.single().extensions["icon"] == "x") { "$fav" }
				"точек ${st.points}, длина ${st.lengthMeters.toInt()} м"
			}

			check("Фото") {
				require(Photos.codec === AndroidImageCodec) { "кодек ${Photos.codec}" }
				val src = File(root, "big.png")
				Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).apply {
					src.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }; recycle()
				}
				val jpeg = Photos.prepare(src) ?: error("prepare → null")
				val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
				BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
				require(o.outWidth == 1280 && o.outHeight == 960) { "${o.outWidth}×${o.outHeight}" }
				val rotated = AndroidImageCodec.toJpeg(src.readBytes(), 6, Photos.MAX_SIDE, Photos.QUALITY)!!
				BitmapFactory.decodeByteArray(rotated, 0, rotated.size, o)
				require(o.outWidth == 960 && o.outHeight == 1280) { "поворот: ${o.outWidth}×${o.outHeight}" }
				require(Photos.prepare(File(root, "x.txt").apply { writeText("нет") }) == null) { "не картинка" }
				"1280×960, ${jpeg.size / 1024} КБ; поворот 960×1280"
			}

			val remote = File(root, "remote.git")
			check("Хранилище-git") {
				DataStore.open(File(root, "a")).use { s ->
					s.change("Новая точка") { put(Point(id = "p1", lat = 55.0, lon = 37.0, name = "Тест")) }
					require(s.history().size == 2) { "коммитов ${s.history().size}" }
				}
				DataStore.open(File(root, "a")).use { s -> require(s.point("p1")?.name == "Тест") { "точка не прочиталась" } }
				"коммит и чтение после повторного открытия"
			}

			check("Синхронизация (сервер в папке)") {
				StoreSync.initBare(remote)
				val a = StoreSync(File(root, "a")).apply { setRemote(remote.absolutePath) }
				val ra = a.sync()
				require(ra is SyncResult.Ok && ra.sent > 0) { "A: $ra" }
				DataStore.open(File(root, "b")).close()
				val b = StoreSync(File(root, "b")).apply { setRemote(remote.absolutePath) }
				val rb = b.sync()
				require(rb is SyncResult.Ok && rb.received > 0) { "B: $rb" }
				DataStore.open(File(root, "b")).use { s -> require(s.point("p1")?.name == "Тест") { "B не получил точку" } }
				"A отправил ${ra.sent}, B получил ${rb.received}"
			}

			if (https != null) check("HTTPS $https") {
				StoreSync.checkRemote(https, null)?.let { error(it.message) }
				"доступен"
			}

			root.deleteRecursively()
			Log.i(TAG, if (failed.isEmpty()) "ИТОГ: всё прошло" else "ИТОГ: не прошло ${failed.size}")
			return failed
		}
	}
}
