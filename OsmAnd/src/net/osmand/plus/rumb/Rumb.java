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

	/**
	 * Свои пункты главного меню: «Синхронизация» (на месте облака) и «Был тут?» — заголовок и экран
	 * (экраны — в src-rumb, отсюда видны только по имени). Пусто — не своя версия.
	 */
	@NonNull
	public static java.util.List<String[]> menuItems(@NonNull android.content.Context ctx) {
		java.util.List<String[]> items = new java.util.ArrayList<>();
		if (!isRumbBuild()) {
			return items;
		}
		String[][] all = {
				{"rumb_sync", "net.osmand.plus.rumb.RumbSyncActivity", "drawer_rumb_sync_id"},
				{"rumb_visits", "net.osmand.plus.rumb.RumbVisitsActivity", "drawer_rumb_visits_id"},
		};
		for (String[] item : all) {
			int id = ctx.getResources().getIdentifier(item[0], "string", ctx.getPackageName());
			if (id == 0) {
				id = ctx.getResources().getIdentifier(item[0], "string", "net.osmand.plus");
			}
			if (id != 0) {
				items.add(new String[] {ctx.getString(id), item[1], item[2]});
			}
		}
		return items;
	}

	/** Открыть свой экран по имени класса. */
	public static void open(@NonNull android.app.Activity activity, @NonNull String className) {
		activity.startActivity(new android.content.Intent().setClassName(activity, className));
	}

	private Rumb() {
	}

	/** Действие без панели и вопросов: быстрая отметка места (RumbMarkAction, id 9001). */
	public static boolean isInstantAction(@androidx.annotation.Nullable net.osmand.plus.quickaction.QuickAction action) {
		return action != null && action.getType() == 9001;
	}
}
