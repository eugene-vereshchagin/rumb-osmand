package net.osmand.plus.rumb

import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.data.FavouritePoint
import osmand.model.PointStatus
import osmand.model.store.DataStore

/**
 * «Показывать архивные точки в этой папке» (`showArchived` группы в хранилище, общее с компьютером):
 * выключено — архивных нет в списке папки, в её счётчике и в поиске, только их число в меню папки.
 * Списки OsmAnd спрашивают через [Rumb]; отвечаем по снимку — хранилище меняется в другом потоке.
 */
object RumbFolders {
	private class State(val archived: Set<String>, val shown: Set<String>)

	@Volatile private var state = State(emptySet(), emptySet())

	/** Перечитать из хранилища (поток мостов): после открытия и после каждой сверки избранного. */
	fun refresh(store: DataStore) {
		state = State(
			store.allPoints.filter { !it.deleted && it.status == PointStatus.ARCHIVED }.mapTo(HashSet()) { it.id },
			store.allGroups.filter { !it.deleted && it.showArchived }.mapTo(HashSet()) { it.name },
		)
	}

	private fun State.has(p: FavouritePoint) = p.amenityExtensions[FavoritesSync.ID] in archived

	/** Точки папки для списка. */
	@JvmStatic
	fun listed(points: List<FavouritePoint>, folder: String): List<FavouritePoint> {
		val s = state
		return if (s.archived.isEmpty() || folder in s.shown) points else points.filter { !s.has(it) }
	}

	@JvmStatic
	fun archivedCount(points: List<FavouritePoint>): Int = state.let { s -> points.count { s.has(it) } }

	@JvmStatic
	fun isShown(folder: String): Boolean = folder in state.shown

	/** Переключить настройку папки; [done] — в главном потоке, когда списки можно обновить. */
	@JvmStatic
	fun toggle(folder: String, done: Runnable) {
		RumbCore.worker.execute {
			try {
				val store = RumbCore.store ?: return@execute
				val g = store.allGroups.firstOrNull { !it.deleted && it.name == folder } ?: return@execute
				store.change("Телефон: папка «$folder»: архивные ${if (g.showArchived) "скрыты" else "показаны"}") {
					put(g.copy(showArchived = !g.showArchived))
				}
				refresh(store)
				RumbCore.sync.schedule(3000)
			} catch (t: Throwable) {
				Log.e("RumbFolders", "настройка папки", t)
			} finally {
				Handler(Looper.getMainLooper()).post(done)
			}
		}
	}
}
