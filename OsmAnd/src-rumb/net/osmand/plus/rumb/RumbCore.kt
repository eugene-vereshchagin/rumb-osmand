package net.osmand.plus.rumb

import net.osmand.plus.OsmandApplication
import osmand.model.PointStatus
import osmand.model.store.Photos

/**
 * Связь с rumb-core (формат данных и синхронизация). Только во flavor «rumb».
 */
object RumbCore {
	/** При запуске приложения (из [Rumb.onCreateApplication]). */
	@JvmStatic
	fun init(app: OsmandApplication) {
		// AWT на Android нет: фото к точкам сжимает платформа
		Photos.codec = AndroidImageCodec
	}

	/** Статус точки по форме значка OsmAnd (circle / square / octagon), как в rumb-core. */
	@JvmStatic
	fun statusForBackground(background: String?): String? =
		PointStatus.fromOsmandBackground(background)?.name
}
