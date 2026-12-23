package net.osmand.plus.rumb

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.enums.ThemeUsageContext
import osmand.model.store.Prefer

/**
 * «Синхронизация» — на месте облака OsmAnd (шаг 4 плана): состояние, «Синхронизировать»,
 * «Пауза до лучших времён», автообмен, решения (удаления с сервера, конфликт), подключение
 * репозитория по адресу и токену. Вся работа — в [RumbSync].
 */
class RumbSyncActivity : AppCompatActivity() {
	private val sync get() = RumbCore.sync
	private lateinit var status: TextView
	private lateinit var details: TextView
	private lateinit var syncNow: Button
	private lateinit var pause: Button
	private lateinit var auto: CheckBox
	private lateinit var decision: LinearLayout
	private lateinit var decisionText: TextView
	private lateinit var yes: Button
	private lateinit var no: Button
	private lateinit var url: EditText
	private lateinit var token: EditText
	private lateinit var connect: Button
	private lateinit var disconnect: Button
	private lateinit var connectError: TextView
	private lateinit var deviceName: EditText
	private lateinit var saveSettings: Button
	private lateinit var settingsStatus: TextView
	private lateinit var restoreList: LinearLayout
	private val refresh = { render() }
	private val tick = object : Runnable { override fun run() { render(); status.postDelayed(this, 30_000) } }

	override fun onSupportNavigateUp(): Boolean { finish(); return true }

	override fun onCreate(savedInstanceState: Bundle?) {
		val app = application as OsmandApplication
		val night = app.daynightHelper.isNightMode(ThemeUsageContext.APP)
		setTheme(if (night) R.style.OsmandDarkTheme else R.style.OsmandLightTheme)
		super.onCreate(savedInstanceState)
		title = getString(R.string.rumb_sync)
		showBackArrow(night)

		val pad = dp(16)
		val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
		fun text(sizeSp: Float = 16f) = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp); setPadding(0, dp(6), 0, dp(6)) }
		fun button(id: Int, onClick: () -> Unit) = Button(this).apply { setText(id); setOnClickListener { onClick() } }
		fun row(vararg views: View) = LinearLayout(this).apply {
			orientation = LinearLayout.HORIZONTAL
			views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }) }
		}

		status = text(17f); col.addView(status)
		details = text(13f).apply { alpha = 0.7f }; col.addView(details)
		syncNow = button(R.string.rumb_sync_now) { sync.request(manual = true) }
		pause = button(R.string.rumb_sync_pause) { sync.paused = !sync.paused }
		col.addView(row(syncNow, pause))
		decisionText = text(16f)
		yes = Button(this); no = Button(this)
		decision = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(decisionText); addView(row(yes, no)) }
		col.addView(decision)
		auto = CheckBox(this).apply { setText(R.string.rumb_sync_auto); setOnCheckedChangeListener { _, v -> if (v != sync.autoSync) sync.autoSync = v } }
		col.addView(auto)

		col.addView(text(18f).apply { setText(R.string.rumb_sync_repo); setPadding(0, dp(20), 0, dp(4)) })
		url = EditText(this).apply { setHint(R.string.rumb_sync_repo_hint); inputType = InputType.TYPE_TEXT_VARIATION_URI; isSingleLine = true }
		col.addView(url, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		token = EditText(this).apply {
			inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; isSingleLine = true
			typeface = android.graphics.Typeface.DEFAULT
		}
		col.addView(token, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		connectError = text(14f).apply { setTextColor(0xFFD32F2F.toInt()); visibility = View.GONE }
		col.addView(connectError)
		connect = button(R.string.rumb_sync_connect) { doConnect() }
		val newToken = button(R.string.rumb_sync_new_token) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RumbSync.NEW_TOKEN_URL))) }
		col.addView(row(newToken, connect))
		disconnect = button(R.string.rumb_sync_disconnect) { sync.disconnect() }
		col.addView(disconnect, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
		col.addView(text(13f).apply { setText(R.string.rumb_sync_note); alpha = 0.7f })

		// настройки этого устройства — в settings/<устройство>/ хранилища (шаг 7)
		col.addView(text(18f).apply { setText(R.string.rumb_settings); setPadding(0, dp(20), 0, dp(4)) })
		col.addView(text(13f).apply { setText(R.string.rumb_settings_note); alpha = 0.7f })
		deviceName = EditText(this).apply { setHint(R.string.rumb_settings_device); isSingleLine = true; setText(RumbCore.settings.device) }
		col.addView(deviceName, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		saveSettings = button(R.string.rumb_settings_save) { doSaveSettings() }
		col.addView(saveSettings, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		settingsStatus = text(14f); col.addView(settingsStatus)
		restoreList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		col.addView(restoreList)

		val scroll = ScrollView(this).apply { addView(col) }
		// Android 15 рисует под системными панелями — отступы от них
		ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
			val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
			v.setPadding(b.left, b.top, b.right, b.bottom); insets
		}
		setContentView(scroll)
		androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !night
		url.setText(sync.remote().orEmpty())
	}

	override fun onStart() {
		super.onStart()
		sync.addListener(refresh)
		tick.run()
	}

	override fun onStop() {
		sync.removeListener(refresh)
		status.removeCallbacks(tick)
		super.onStop()
	}

	private fun doConnect() {
		connect.isEnabled = false
		connectError.visibility = View.GONE
		sync.connect(url.text.toString(), token.text.toString()) { err ->
			connect.isEnabled = true
			if (err != null) { connectError.text = err; connectError.visibility = View.VISIBLE }
			else token.setText("")
		}
	}

	private fun doSaveSettings() {
		val name = deviceName.text.toString().trim()
		if (name.isNotEmpty()) RumbCore.settings.device = name
		deviceName.setText(RumbCore.settings.device)
		saveSettings.isEnabled = false
		settingsStatus.setText(R.string.rumb_sync_running)
		RumbCore.settings.save { err ->
			saveSettings.isEnabled = true
			settingsStatus.text = err?.let { getString(R.string.rumb_sync_error, it) } ?: getString(R.string.rumb_settings_saved, RumbCore.settings.device)
			render()
		}
	}

	private fun doRestore(from: String) {
		androidx.appcompat.app.AlertDialog.Builder(this)
			.setTitle(getString(R.string.rumb_settings_restore, from))
			.setMessage(R.string.rumb_settings_restore_confirm)
			.setNegativeButton(android.R.string.cancel, null)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				settingsStatus.setText(R.string.rumb_sync_running)
				RumbCore.settings.restore(from) { err, restart ->
					settingsStatus.text = when {
						err != null -> getString(R.string.rumb_sync_error, err)
						restart -> getString(R.string.rumb_settings_restored_restart, from)
						else -> getString(R.string.rumb_settings_restored, from)
					}
				}
			}.show()
	}

	private fun render() {
		val remote = sync.remote()
		val conflict = sync.conflict
		val lines = ArrayList<String>()
		when {
			sync.running -> lines += getString(R.string.rumb_sync_running)
			RumbCore.store == null -> lines += getString(R.string.rumb_sync_no_store)
			remote == null -> lines += getString(R.string.rumb_sync_no_remote)
			else -> {
				val now = System.currentTimeMillis()
				lines += when {
					sync.lastOk <= 0 -> getString(R.string.rumb_sync_never)
					now - sync.lastOk < DateUtils.MINUTE_IN_MILLIS -> getString(R.string.rumb_sync_just_now)
					else -> getString(R.string.rumb_sync_ago, DateUtils.getRelativeTimeSpanString(sync.lastOk, now, DateUtils.MINUTE_IN_MILLIS))
				}
				sync.ahead().takeIf { it > 0 }?.let { lines += getString(R.string.rumb_sync_ahead, it) }
				if (sync.paused) lines += getString(R.string.rumb_sync_paused)
			}
		}
		if (!sync.running) sync.lastError?.let { lines += getString(R.string.rumb_sync_error, it) }
		status.text = lines.joinToString("\n")
		details.text = getString(R.string.rumb_sync_bridges, RumbCore.favorites?.lastResult ?: "—", RumbCore.tracks?.lastResult ?: "—")
		details.visibility = if (RumbCore.store != null) View.VISIBLE else View.GONE

		val connected = remote != null
		syncNow.isEnabled = connected && !sync.running
		pause.isEnabled = connected
		pause.setText(if (sync.paused) R.string.rumb_sync_resume else R.string.rumb_sync_pause)
		auto.isChecked = sync.autoSync
		token.setHint(if (sync.token != null) R.string.rumb_sync_token_saved else R.string.rumb_sync_token_hint)
		disconnect.visibility = if (connected) View.VISIBLE else View.GONE
		connect.isEnabled = !sync.running

		saveSettings.isEnabled = RumbCore.store != null
		val devices = RumbCore.settings.devices()
		if (restoreList.childCount != devices.size || restoreList.tag != devices) {
			restoreList.removeAllViews(); restoreList.tag = devices
			devices.forEach { d -> restoreList.addView(Button(this).apply { text = getString(R.string.rumb_settings_restore, d); setOnClickListener { doRestore(d) } }) }
		}
		if (settingsStatus.text.isNullOrEmpty() && RumbCore.settings.lastSaved > 0)
			settingsStatus.text = getString(R.string.rumb_settings_saved_at, DateUtils.getRelativeTimeSpanString(RumbCore.settings.lastSaved))

		when {
			conflict.isNotEmpty() -> {
				decision.visibility = View.VISIBLE
				decisionText.text = getString(R.string.rumb_sync_conflict, conflict.size)
				yes.setText(R.string.rumb_sync_mine); yes.setOnClickListener { sync.request(manual = true, prefer = Prefer.MINE) }
				no.setText(R.string.rumb_sync_theirs); no.setOnClickListener { sync.request(manual = true, prefer = Prefer.THEIRS) }
			}
			sync.lostOnMap != null -> {
				decision.visibility = View.VISIBLE
				decisionText.text = getString(R.string.rumb_sync_lost, sync.lostOnMap ?: 0)
				yes.setText(R.string.rumb_sync_accept); yes.setOnClickListener { sync.acceptLostOnMap() }
				no.setText(R.string.rumb_sync_later); no.setOnClickListener { finish() }
			}
			else -> decision.visibility = View.GONE
		}
	}

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
