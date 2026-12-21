package net.osmand.plus.rumb;

import androidx.annotation.NonNull;

import net.osmand.PlatformUtil;
import net.osmand.plus.OsmandApplication;

import org.apache.commons.logging.Log;

/**
 * Форк rumb: свои выключатели. Правки в файлах upstream помечены комментарием «rumb:»
 * (найти все: git grep "rumb:").
 */
public final class Rumb {

	private static final Log LOG = PlatformUtil.getLog(Rumb.class);

	/**
	 * Облако OsmAnd (вход, бэкап, автобэкап, карточки «OsmAnd Cloud») выключено полностью:
	 * синхронизация — через наш git-репозиторий.
	 */
	public static final boolean CLOUD_DISABLED = true;

	/** Своя версия форка (flavor «rumb»), а не сборка upstream из этой же ветки. */
	public static boolean isRumbBuild() {
		return "rumb".equals(net.osmand.plus.BuildConfig.FLAVOR_version);
	}

	/**
	 * Из {@code OsmandApplication.onCreate}: в своей версии — {@code RumbCore.init} (код с rumb-core
	 * лежит в src-rumb, отсюда виден только по имени). В остальных версиях ничего.
	 */
	public static void onCreateApplication(@NonNull OsmandApplication app) {
		if (!isRumbBuild()) {
			return;
		}
		try {
			Class.forName("net.osmand.plus.rumb.RumbCore")
					.getMethod("init", OsmandApplication.class)
					.invoke(null, app);
		} catch (Exception e) {
			LOG.error("rumb: RumbCore.init", e);
		}
	}

	/**
	 * Свои быстрые действия (из {@code MapButtonsHelper.updateActionTypes}): «Отметить место (GPS)».
	 * Код — в src-rumb, отсюда виден только по имени.
	 */
	public static void addQuickActionTypes(@NonNull java.util.List<net.osmand.plus.quickaction.QuickActionType> types) {
		if (!isRumbBuild()) {
			return;
		}
		try {
			types.add((net.osmand.plus.quickaction.QuickActionType) Class.forName("net.osmand.plus.rumb.RumbMarkAction")
					.getField("TYPE").get(null));
		} catch (Exception e) {
			LOG.error("rumb: RumbMarkAction", e);
		}
	}

	/** Пункт главного меню «Синхронизация» (на месте облака): заголовок, null — не своя версия. */
	@androidx.annotation.Nullable
	public static String syncMenuTitle(@NonNull android.content.Context ctx) {
		if (!isRumbBuild()) {
			return null;
		}
		int id = ctx.getResources().getIdentifier("rumb_sync", "string", ctx.getPackageName());
		if (id == 0) {
			id = ctx.getResources().getIdentifier("rumb_sync", "string", "net.osmand.plus");
		}
		return id != 0 ? ctx.getString(id) : null;
	}

	/** Открыть «Синхронизацию» (экран — в src-rumb, отсюда виден только по имени). */
	public static void openSync(@NonNull android.app.Activity activity) {
		activity.startActivity(new android.content.Intent()
				.setClassName(activity, "net.osmand.plus.rumb.RumbSyncActivity"));
	}

	private Rumb() {
	}
}
