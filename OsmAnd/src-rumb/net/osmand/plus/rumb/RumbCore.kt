package net.osmand.plus.rumb

import osmand.model.PointStatus

/**
 * Связь с rumb-core (формат данных и синхронизация). Только во flavor «rumb».
 * Пока — проверка, что rumb-core подключён и собирается под Android.
 */
object RumbCore {
	/** Статус точки по форме значка OsmAnd (circle / square / octagon), как в rumb-core. */
	@JvmStatic
	fun statusForBackground(background: String?): String? =
		PointStatus.fromOsmandBackground(background)?.name
}
