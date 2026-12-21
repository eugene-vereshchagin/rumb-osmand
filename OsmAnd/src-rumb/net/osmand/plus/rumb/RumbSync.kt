package net.osmand.plus.rumb

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.plus.OsmandApplication
import osmand.model.store.DeleteGuard
import osmand.model.store.Deletes
import osmand.model.store.GitAuth
import osmand.model.store.GitHubCheck
import osmand.model.store.Prefer
import osmand.model.store.StoreSync
import osmand.model.store.SyncResult
import java.io.File

/**
 * Синхронизация хранилища с git-сервером (шаг 4 плана): [StoreSync] из rumb-core, вход — токен
 * (хранится только в этом приложении), автообмен при открытии и закрытии приложения и при
 * появлении сети. Перед приёмом — свои правки из OsmAnd в хранилище (мосты); после приёма —
 * хранилище перечитывается и мосты кладут новое в OsmAnd.
 *
 * Защита (README, «Автосинхронизация»): входящее удаляет больше 20 точек или любой трек —
 * ничего не принимается, решает человек ([held]); одни и те же записи изменены и здесь, и на
 * сервере — тоже ([conflict]).
 */
class RumbSync(private val app: OsmandApplication) {
	private val prefs = app.getSharedPreferences("rumb_sync", Context.MODE_PRIVATE)
	private val main = Handler(Looper.getMainLooper())
	private val listeners = LinkedHashSet<() -> Unit>()
	private val auto = Runnable { request(manual = false) }

	val storeDir: File get() = File(app.filesDir, "rumb/store")

	var token: String?
		get() = prefs.getString("token", null)
		private set(v) { prefs.edit().putString("token", v).apply() }
	var autoSync: Boolean
		get() = prefs.getBoolean("auto", true)
		set(v) { prefs.edit().putBoolean("auto", v).apply(); changed() }
	/** «Пауза до лучших времён»: автообмена нет, пока не снята; вручную — можно. */
	var paused: Boolean
		get() = prefs.getBoolean("paused", false)
		set(v) { prefs.edit().putBoolean("paused", v).apply(); changed() }
	val lastOk: Long get() = prefs.getLong("last_ok", 0)
	val lastError: String? get() = prefs.getString("last_error", null)
	val held: Deletes? get() = prefs.getInt("held_points", -1).takeIf { it >= 0 }?.let { Deletes(it, prefs.getInt("held_tracks", 0)) }
	val conflict: List<String> get() = prefs.getString("conflict", null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

	@Volatile var running = false
		private set

	private val auth: GitAuth? get() = token?.let { GitAuth("", it) }

	fun remote(): String? = if (File(storeDir, ".git").isDirectory) runCatching { StoreSync(storeDir).remote() }.getOrNull() else null

	/** Своих изменений, ещё не отправленных на сервер. */
	fun ahead(): Int = if (File(storeDir, ".git").isDirectory) runCatching { StoreSync(storeDir).status().ahead }.getOrDefault(0) else 0

	fun addListener(l: () -> Unit) { listeners += l }
	fun removeListener(l: () -> Unit) { listeners -= l }
	private fun changed() = main.post { listeners.toList().forEach { it() } }

	/** Слушать сеть: появилась — обменяться, если есть что отправить или прошлый раз не вышло. */
	fun start() {
		val cm = app.getSystemService(ConnectivityManager::class.java)
		runCatching {
			cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
				override fun onAvailable(network: Network) {
					if (lastError != null || ahead() > 0) schedule(3000)
				}
			})
		}.onFailure { Log.w(TAG, "сеть не слушается", it) }
	}

	/** Автообмен через [delayMs] (пачка поводов — один обмен). */
	fun schedule(delayMs: Long) {
		main.removeCallbacks(auto)
		main.postDelayed(auto, delayMs)
	}

	/**
	 * Обмен. Автоматический — только если включён, не на паузе, сервер задан и нет решения,
	 * которого ждём. [acceptDeletes] — человек согласился с удалениями во входящем.
	 */
	fun request(manual: Boolean, prefer: Prefer? = null, acceptDeletes: Boolean = false) {
		if (!manual && (!autoSync || paused || held != null || conflict.isNotEmpty())) return
		if (RumbCore.store == null) return
		RumbCore.worker.execute { exchange(manual, prefer, acceptDeletes) }
	}

	private fun exchange(manual: Boolean, prefer: Prefer?, acceptDeletes: Boolean) {
		val store = RumbCore.store ?: return
		val sy = StoreSync(storeDir, auth)
		if (sy.remote() == null) { if (manual) fail("сервер не задан"); return }
		running = true; changed()
		val t0 = System.currentTimeMillis()
		try {
			// свои правки из OsmAnd — в хранилище до приёма (README: «перед приёмом — свой коммит»)
			RumbCore.favorites?.syncNow()
			RumbCore.tracks?.sync()
			val r = runCatching { sy.sync(send = true, prefer = prefer, guard = if (acceptDeletes) null else DeleteGuard()) }
				.getOrElse { SyncResult.Failed(it.message ?: it.toString()) }
			Log.i(TAG, "обмен: $r (${System.currentTimeMillis() - t0} мс)")
			when (r) {
				is SyncResult.Ok -> {
					prefs.edit().putLong("last_ok", System.currentTimeMillis()).remove("last_error")
						.remove("held_points").remove("held_tracks").remove("conflict").apply()
					if (r.received > 0) {
						store.reload()
						RumbCore.favorites?.syncNow()
						RumbCore.tracks?.sync()
					}
				}
				is SyncResult.Conflict -> prefs.edit().putString("conflict", r.files.joinToString("\n")).remove("last_error").apply()
				is SyncResult.Failed -> {
					val e = prefs.edit().putString("last_error", r.message)
					r.held?.let { e.putInt("held_points", it.points).putInt("held_tracks", it.tracks) }
					e.apply()
				}
			}
		} finally {
			running = false; changed()
		}
	}

	private fun fail(message: String) { prefs.edit().putString("last_error", message).apply(); changed() }

	/** Человек решил не принимать удаления: пауза, решение снято. */
	fun rejectHeld() {
		prefs.edit().remove("held_points").remove("held_tracks").remove("last_error").putBoolean("paused", true).apply()
		changed()
	}

	/**
	 * Подключить репозиторий: адрес и токен проверяются (GitHub — приватный, с правом записи),
	 * затем — хранилище уже есть: задать сервер и обменяться; нет — получить его клоном.
	 * [done] — на главном потоке: null — получилось, иначе текст ошибки.
	 */
	fun connect(input: String, newToken: String?, done: (String?) -> Unit) {
		RumbCore.worker.execute {
			val err = runCatching {
				val url = StoreSync.normalizeRemote(input).getOrThrow()
				val tok = newToken?.trim()?.ifEmpty { null } ?: token
				val checked = if (url.startsWith("https://github.com/")) {
					val t = tok ?: error("нужен токен GitHub: кнопка «Создать токен»")
					GitHubCheck.login(t)
					GitHubCheck.checkDataRepo(t, url)
				} else {
					StoreSync.checkRemote(url, tok?.let { GitAuth("", it) })?.let { error(it.message) }
					url
				}
				token = tok
				if (File(storeDir, ".git").isDirectory) {
					StoreSync(storeDir).setRemote(checked)
				} else {
					running = true; changed()
					try {
						StoreSync.clone(checked, storeDir, tok?.let { GitAuth("", it) })
					} finally { running = false }
					RumbCore.openStore(app)
				}
				prefs.edit().remove("last_error").apply()
			}.exceptionOrNull()?.let { it.message ?: it.toString() }
			main.post { done(err); changed() }
			if (err == null && RumbCore.store != null) exchange(manual = true, prefer = null, acceptDeletes = false)
		}
	}

	/** Отключить сервер (хранилище остаётся). */
	fun disconnect() {
		RumbCore.worker.execute {
			runCatching { StoreSync(storeDir).setRemote(null) }
			prefs.edit().remove("token").remove("last_error").remove("held_points").remove("held_tracks").remove("conflict").apply()
			changed()
		}
	}

	companion object {
		private const val TAG = "RumbSync"
		val NEW_TOKEN_URL = GitHubCheck.NEW_TOKEN_URL
	}
}
