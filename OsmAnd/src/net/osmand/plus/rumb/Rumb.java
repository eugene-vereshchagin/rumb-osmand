package net.osmand.plus.rumb;

/**
 * Форк rumb: свои выключатели. Правки в файлах upstream помечены комментарием «rumb:»
 * (найти все: git grep "rumb:").
 */
public final class Rumb {

	/**
	 * Облако OsmAnd (вход, бэкап, автобэкап, карточки «OsmAnd Cloud») выключено полностью:
	 * синхронизация — через наш git-репозиторий.
	 */
	public static final boolean CLOUD_DISABLED = true;

	/** Своя версия форка (flavor «rumb»), а не сборка upstream из этой же ветки. */
	public static boolean isRumbBuild() {
		return "rumb".equals(net.osmand.plus.BuildConfig.FLAVOR_version);
	}

	private Rumb() {
	}
}
