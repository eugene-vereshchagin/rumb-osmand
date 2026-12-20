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

	private Rumb() {
	}
}
