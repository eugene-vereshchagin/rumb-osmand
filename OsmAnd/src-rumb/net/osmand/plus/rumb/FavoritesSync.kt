package net.osmand.plus.rumb

import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.data.BackgroundType
import net.osmand.data.FavouritePoint
import net.osmand.plus.OsmandApplication
import net.osmand.plus.myplaces.favorites.FavoritesListener
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.add.AddFavoriteOptions
import net.osmand.plus.myplaces.favorites.add.AddFavoriteResult
import osmand.model.Roots
import osmand.model.bridge.BridgeBase
import osmand.model.bridge.Fav
import osmand.model.bridge.FavoritesBridge
import osmand.model.store.DataStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Мост «хранилище ↔ избранное OsmAnd» (шаг 3 плана). Сверка — [FavoritesBridge] из rumb-core;
 * здесь — перевод `FavouritePoint` ↔ [Fav] и применение: в OsmAnd — через [FavouritesHelper],
 * в хранилище — одним коммитом.
 *
 * Когда: после загрузки избранного и после каждого его сохранения (с задержкой, чтобы пачка
 * правок дала одну сверку). Своё же сохранение даёт ещё одну сверку — пустую.
 * Свой id точки — расширение `rumb_id` у точки OsmAnd (в GPX избранного — `osmand:rumb_id`).
 */
class FavoritesSync(private val app: OsmandApplication, private val store: DataStore, private val baseFile: File) {
	private val helper: FavouritesHelper get() = app.favoritesHelper
	private val worker get() = RumbCore.worker
	private val main = Handler(Looper.getMainLooper())
	private val delayed = Runnable { worker.execute { runCatching { sync() }.onFailure { Log.e(TAG, "сверка", it) } } }

	/** Избранное только что загружено из файлов: его расхождения — не правки человека (см. trustOsmAnd). */
	@Volatile private var afterLoad = false

	@Volatile var lastResult: String = "ещё не было"
		private set

	/** Из избранного разом пропало столько точек, что похоже на сбой: сверка ждёт человека; null — не ждёт. */
	@Volatile var held: Int? = null
		private set

	private val listener = object : FavoritesListener {
		override fun onFavoritesLoaded() { afterLoad = true; schedule(0) }
		override fun onSavingFavoritesFinished(success: Boolean) = schedule(DELAY_MS)
	}

	fun start() {
		main.post {
			helper.addListener(listener)
			if (helper.isFavoritesLoaded) { afterLoad = true; schedule(0) }
		}
	}

	fun schedule(delayMs: Long) {
		main.removeCallbacks(delayed)
		main.postDelayed(delayed, delayMs)
	}

	/** Сверка сейчас — из потока мостов (перед обменом с сервером и после него). */
	fun syncNow(acceptDeletes: Boolean = false) = runCatching { sync(acceptDeletes) }.onFailure { Log.e(TAG, "сверка", it) }

	/** Одна сверка (в потоке моста). */
	private fun sync(acceptDeletes: Boolean = false) {
		val t0 = System.currentTimeMillis()
		// OsmAnd ещё читает избранное (медленный запуск): пустой список — не «всё удалили».
		// Как дочитает, сверка пойдёт сама (onFavoritesLoaded).
		if (!onMain { helper.isFavoritesLoaded }) {
			Log.i(TAG, "избранное ещё не загружено — сверка позже")
			return
		}
		Roots.upgrade(store)
		val snapshot = onMain { helper.favouritePoints.filter { !it.isSpecialPoint } }
		val favs = onMain { snapshot.map { toFav(it) } }
		val base = loadBase()
		val trust = !afterLoad
		afterLoad = false
		val plan = FavoritesBridge.plan(store.allPoints, store.allGroups, favs, base, trustOsmAnd = trust)
		// удаления из хранилища (с других устройств) применяются без вопроса; наоборот — спросить
		if (plan.tooManyDeletes && !acceptDeletes) {
			held = plan.deletesInStore
			lastResult = "остановлено: из избранного пропало точек ${plan.deletesInStore} — нужно решение"
			Log.w(TAG, lastResult)
			return
		}
		held = null
		if (plan.storePut.isNotEmpty() || plan.storeGroups.isNotEmpty()) {
			store.change(message(plan)) {
				plan.storeGroups.forEach { put(it) }
				plan.storePut.forEach { put(it) }
			}
		}
		val groups = store.allGroups.filter { !it.deleted }
		// дождаться сохранений, которые уже идут: они читают те же списки, что мы сейчас поменяем
		if (plan.osmandDelete.isNotEmpty() || plan.osmandPut.any { it.index != null }) helper.saveCurrentPointsIntoFile(false)
		if (!plan.isEmpty || base.isEmpty()) onMain { apply(plan, snapshot, groups) }
		val readBack = onMain { helper.favouritePoints.filter { !it.isSpecialPoint }.map { toFav(it) } }
		saveBase(FavoritesBridge.rebase(plan.base, readBack))
		RumbFolders.refresh(store)
		lastResult = "в OsmAnd: +${plan.osmandPut.count { it.index == null }} ~${plan.osmandPut.count { it.index != null }} " +
			"−${plan.osmandDelete.size}; в хранилище: ${plan.storePut.size} (${System.currentTimeMillis() - t0} мс)"
		Log.i(TAG, lastResult)
	}

	private fun message(plan: FavoritesBridge.Plan): String {
		val p = plan.storePut
		if (p.size == 1) {
			val x = p[0]
			val what = when {
				x.deleted -> "удалена"
				store.point(x.id) == null -> "новая"
				else -> "правка"
			}
			return "Телефон: точка «${x.name}» — $what"
		}
		return "Телефон: изменения избранного OsmAnd (${p.size})"
	}

	/** Применить план к OsmAnd (главный поток). */
	private fun apply(plan: FavoritesBridge.Plan, snapshot: List<FavouritePoint>, groups: List<osmand.model.Group>) {
		val ignored = Roots(groups).ignoredGroups
		helper.runBulkUpdate {
			// группы: значок, цвет, видимость — из хранилища
			for (g in groups) {
				if (ignored.has(g.name)) continue
				val used = plan.osmandPut.any { it.fav.category == g.name } ||
					helper.favoriteGroups.any { it.name == g.name }
				if (!used) continue
				val fg = helper.ensureFavoriteGroup(g.name, false)
				g.color?.let(FavoritesBridge::parseColor)?.let { fg.color = it }
				g.icon?.let { fg.iconName = it }
				fg.backgroundType = BackgroundType.CIRCLE
				fg.isVisible = !g.hidden
			}
			val left = plan.osmandDelete.mapTo(HashSet()) { snapshot[it].category.orEmpty() }
			plan.osmandPut.forEach { p -> p.index?.let { i -> if (snapshot[i].category != p.fav.category) left += snapshot[i].category.orEmpty() } }
			for (d in plan.osmandDelete) helper.deleteFavourite(snapshot[d], false, false)
			for (put in plan.osmandPut) {
				val f = put.fav
				if (put.index == null) add(f) else update(snapshot[put.index!!], f)
			}
			// папка опустела и показывать её незачем (ушла в «Игнор», удалена или переименована в хранилище)
			val shown = groups.filter { !ignored.has(it.name) }.mapTo(HashSet()) { it.name }
			for (name in left) if (name.isNotEmpty() && name !in shown)
				helper.getGroup(name)?.takeIf { it.points.isEmpty() }?.let { helper.deleteGroup(it, false) }
			// скрыта папка, где скрыты (в архиве) все точки, — так же, как OsmAnd решит после перезапуска
			for (g in groups) helper.getGroup(g.name)?.let { fg ->
				fg.isVisible = !g.hidden && (fg.points.isEmpty() || fg.points.any { it.isVisible })
			}
		}
		helper.sortAll()
		helper.saveCurrentPointsIntoFile(true)
	}

	private fun add(f: Fav) {
		val opts = AddFavoriteOptions()  // без адреса и сохранения: сохраняем один раз в конце
		var n = 1
		while (true) {
			val name = when {
				n == 1 && f.name.isNotEmpty() -> f.name
				f.name.isEmpty() -> "(без имени)" + if (n > 1) " ($n)" else ""
				else -> "${f.name} ($n)"
			}
			val p = FavouritePoint(f.lat, f.lon, name, f.category, f.ele ?: Double.NaN, (f.time ?: 0L) * 1000)
			fill(p, f)
			// одинаковое имя в той же группе OsmAnd не принимает — тогда «Имя (2)»
			when (helper.addFavourite(p, opts)) {
				AddFavoriteResult.ADDED -> { p.isVisible = !f.hidden; return }
				else -> if (++n > 50) { Log.w(TAG, "не добавлена: ${f.name}"); return }
			}
		}
	}

	private fun update(p: FavouritePoint, f: Fav) {
		if (p.category != f.category || p.name != f.name || p.description != f.description || p.address != f.address) {
			editName(p, f)
		}
		p.latitude = f.lat; p.longitude = f.lon
		f.ele?.let { p.altitude = it }
		f.time?.let { p.timestamp = it * 1000 }
		fill(p, f)
		p.isVisible = !f.hidden
	}

	/**
	 * Имя и папка. Не через `helper.editFavouriteName`: он сохраняет файлы на каждую точку, пока мы
	 * меняем списки, и такое сохранение возвращало точки в старую папку (22.12.2026: 198 копий).
	 * Сохраняем один раз, в конце [apply].
	 */
	private fun editName(p: FavouritePoint, f: Fav) {
		val g = helper.getGroup(f.category)
		val name = if (g != null && g.points.any { it !== p && it.name == f.name }) g.getUniquePointName(f.name) else f.name
		if (p.category != f.category) {
			helper.getGroup(p.category)?.points?.let { l -> l.indexOfFirst { it === p }.takeIf { it >= 0 }?.let(l::removeAt) }
			p.category = f.category
			helper.ensureFavoriteGroup(f.category, false).points.add(p)
		}
		p.name = name
	}

	private fun fill(p: FavouritePoint, f: Fav) {
		p.description = f.description
		p.address = f.address
		p.color = f.color ?: 0
		if (f.icon != null) p.setIconIdFromName(f.icon!!) else p.iconId = 0
		p.backgroundType = BackgroundType.getByTypeName(f.background, BackgroundType.CIRCLE)
		p.amenityExtensions = LinkedHashMap(p.amenityExtensions).apply { put(ID, f.rumbId!!) }
	}

	/**
	 * Точка так, как OsmAnd её сохранит в GPX и прочитает обратно: в памяти бывает иначе (значок,
	 * которого OsmAnd не знает, после загрузки становится значком группы), и без этого после
	 * перезапуска сверка видела бы правки, которых никто не делал.
	 */
	private fun toFav(p: FavouritePoint): Fav = read(FavouritePoint.fromWpt(p.toWpt(app), p.category))

	private fun read(p: FavouritePoint): Fav = Fav(
		rumbId = p.amenityExtensions[ID],
		lat = p.latitude, lon = p.longitude, name = p.name, category = p.category.orEmpty(),
		description = p.description, address = p.address,
		icon = if (p.iconId == 0) null else p.iconName,
		color = p.color.takeIf { it != 0 },
		background = p.backgroundType?.typeName,
		hidden = !p.isVisible,
		ele = p.altitude.takeIf { !it.isNaN() && it != 0.0 },
		time = p.timestamp.takeIf { it > 0 }?.div(1000),
	)

	private fun loadBase(): Map<String, BridgeBase> = FavoritesBridge.loadBase(baseFile)

	private fun saveBase(b: Map<String, BridgeBase>) = FavoritesBridge.saveBase(baseFile, b)

	private fun <T> onMain(block: () -> T): T {
		if (Looper.myLooper() == Looper.getMainLooper()) return block()
		var r: Result<T>? = null
		val l = CountDownLatch(1)
		main.post { r = runCatching(block); l.countDown() }
		check(l.await(60, TimeUnit.SECONDS)) { "главный поток не ответил" }
		return r!!.getOrThrow()
	}

	companion object {
		private const val TAG = "RumbFavorites"
		const val ID = "rumb_id"
		private const val DELAY_MS = 3000L
	}
}
