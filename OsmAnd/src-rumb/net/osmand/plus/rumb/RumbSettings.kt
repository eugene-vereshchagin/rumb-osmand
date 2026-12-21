package net.osmand.plus.rumb

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.backup.FileSettingsHelper
import net.osmand.plus.settings.backend.backup.SettingsHelper
import net.osmand.plus.settings.backend.backup.exporttype.ExportType
import net.osmand.plus.settings.backend.backup.items.SettingsItem
import osmand.model.settings.SettingsFolder
import java.io.File

/**
 * Настройки OsmAnd из репозитория (шаг 7 плана): `settings/<устройство>/` в хранилище — тем же
 * механизмом, что OsmAnd пишет `.osf` (`FileSettingsHelper`), распакованным и без секретов
 * ([SettingsFolder]). Карты — только списком (`maps.json`). Восстановление — из папки любого
 * устройства: обратно в `.osf` и импорт средствами OsmAnd (с заменой).
 */
class RumbSettings(private val app: OsmandApplication) {
	private val prefs = app.getSharedPreferences("rumb_settings", Context.MODE_PRIVATE)
	private val main = Handler(Looper.getMainLooper())

	/** Имя папки этого устройства. */
	var device: String
		get() = prefs.getString("device", null) ?: SettingsFolder.deviceSlug(Build.MODEL ?: "android")
		set(v) { prefs.edit().putString("device", SettingsFolder.deviceSlug(v)).apply() }

	val lastSaved: Long get() = prefs.getLong("saved", 0)

	fun devices(): List<String> = RumbCore.store?.settingsDevices().orEmpty()

	/** Сохранить настройки этого устройства в хранилище (одним коммитом). [done] — ошибка или null. */
	fun save(done: (String?) -> Unit) {
		val store = RumbCore.store ?: return done("хранилища нет")
		val helper = app.fileSettingsHelper
		val items: List<SettingsItem> = runCatching { helper.getFilteredSettingsItems(TYPES, true, false, false) }
			.getOrElse { return done(it.message ?: it.toString()) }
		val dir = File(app.cacheDir, "rumb-settings").apply { deleteRecursively(); mkdirs() }
		helper.exportSettings(dir, "export", object : FileSettingsHelper.SettingsExportListener {
			override fun onSettingsExportFinished(file: File, succeed: Boolean) {
				if (!succeed) { dir.deleteRecursively(); main.post { done("OsmAnd не выгрузил настройки") }; return }
				RumbCore.worker.execute {
					val err = runCatching {
						val files = file.inputStream().buffered().use { SettingsFolder.fromOsf(it) } + ("maps.json" to mapsList())
						val name = device
						store.change("Телефон: настройки «$name»") { putSettings(name, files) }
						prefs.edit().putLong("saved", System.currentTimeMillis()).apply()
						RumbCore.sync.schedule(5000)
					}.exceptionOrNull()?.let { Log.e(TAG, "сохранение", it); it.message ?: it.toString() }
					dir.deleteRecursively()
					main.post { done(err) }
				}
			}
		}, items, true)
	}

	/**
	 * Восстановить настройки из папки [from] (любого устройства): OsmAnd заменяет свои. [done] —
	 * ошибка (или null) и нужен ли перезапуск.
	 */
	fun restore(from: String, done: (String?, Boolean) -> Unit) {
		val store = RumbCore.store ?: return done("хранилища нет", false)
		RumbCore.worker.execute {
			val file = File(app.cacheDir, "rumb-restore.osf")
			val err = runCatching {
				val files = store.settingsFiles(from) - "maps.json"
				require(files.containsKey("items.json")) { "в settings/$from нет items.json" }
				file.writeBytes(SettingsFolder.toOsf(files))
			}.exceptionOrNull()
			if (err != null) { main.post { done(err.message, false) }; return@execute }
			main.post {
				val helper = app.fileSettingsHelper
				helper.collectSettings(file, "", 1) { ok, _, items ->
					if (!ok || items.isEmpty()) { file.delete(); done("OsmAnd не прочитал настройки", false); return@collectSettings }
					items.forEach { it.setShouldReplace(true) }
					helper.importSettings(file, items, "", 1, object : SettingsHelper.ImportListener {
						override fun onImportFinished(succeed: Boolean, needRestart: Boolean, items: List<SettingsItem>) {
							file.delete()
							done(if (succeed) null else "OsmAnd не принял настройки", needRestart)
						}
					})
				}
			}
		}
	}

	/** Карты устройства — что скачать заново (сами карты в git не кладём). */
	private fun mapsList(): ByteArray {
		val root = app.getAppPath(null)
		val exts = listOf(".obf", ".sqlitedb", ".tif")
		fun esc(t: String) = t.replace("\\", "\\\\").replace("\"", "\\\"")
		val maps = root.walkTopDown().onEnter { it.name != "tracks" && it.name != "rumb" && !it.name.startsWith(".") }
			.filter { f -> f.isFile && exts.any { f.name.endsWith(it, ignoreCase = true) } }
			.map { f -> f.relativeTo(root).path to f.length() }.sortedBy { it.first }
			.joinToString(",\n") { (p, n) -> "  {\"file\": \"${esc(p)}\", \"size\": $n}" }
		return "[\n$maps\n]\n".toByteArray()
	}

	companion object {
		private const val TAG = "RumbSettings"

		/** Что сохраняем: настройки, а не данные (точки и треки — свои, карты — списком). */
		val TYPES = listOf(
			ExportType.PROFILE, ExportType.GLOBAL, ExportType.QUICK_ACTIONS, ExportType.POI_TYPES, ExportType.AVOID_ROADS,
			ExportType.ACTIVE_MARKERS, ExportType.HISTORY_MARKERS, ExportType.SEARCH_HISTORY, ExportType.NAVIGATION_HISTORY,
			ExportType.CUSTOM_RENDER_STYLE, ExportType.CUSTOM_ROUTING, ExportType.ONLINE_ROUTING_ENGINES, ExportType.COLOR_PALETTE,
		)
	}
}
