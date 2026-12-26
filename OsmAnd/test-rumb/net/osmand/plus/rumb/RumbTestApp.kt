package net.osmand.plus.rumb

import net.osmand.plus.OsmandApplication

/** Приложение без запуска OsmAnd: тестам нужны только его ресурсы, папки и настройки. */
class RumbTestApp : OsmandApplication() {
	override fun onCreate() {}
	override fun onTerminate() {}
}
