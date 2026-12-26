package net.osmand.plus.rumb

import androidx.test.core.app.ApplicationProvider
import net.osmand.data.FavouritePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import osmand.model.Group
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.store.DataStore
import osmand.model.store.Photos

/** Код форка на компьютере, без телефона: ./gradlew :OsmAnd:testRumbOpenglArm64DebugUnitTest */
@RunWith(RobolectricTestRunner::class)
@Config(application = RumbTestApp::class, sdk = [34], qualifiers = "ru")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RumbForkTest {
	@get:Rule val tmp = TemporaryFolder()
	private val app: RumbTestApp get() = ApplicationProvider.getApplicationContext()

	/** Та же самопроверка, что на устройстве: GPX, фото, хранилище-git, обмен через «сервер в папке». */
	@Test
	fun selfTestPasses() {
		Photos.codec = AndroidImageCodec
		assertEquals(emptyList<String>(), RumbSelfTest.run(tmp.root, null))
	}

	@Test
	fun archivedPointsHideUnlessFolderShowsThem() {
		DataStore.open(tmp.newFolder("store")).use { s ->
			s.change("тест") {
				put(Group(id = "g1", name = "Скрывает"))
				put(Group(id = "g2", name = "Показывает", showArchived = true))
				put(Point(id = "live", lat = 1.0, lon = 1.0, name = "Живая", groupId = "g1"))
				put(Point(id = "old", lat = 2.0, lon = 2.0, name = "Архивная", groupId = "g1", status = PointStatus.ARCHIVED))
			}
			RumbFolders.refresh(s)
		}
		fun fav(id: String?) = FavouritePoint(1.0, 1.0, id ?: "чужая", "").apply { id?.let { amenityExtensions = mapOf(FavoritesSync.ID to it) } }
		val all = listOf(fav("live"), fav("old"), fav(null))
		assertEquals(listOf("live", "чужая"), RumbFolders.listed(all, "Скрывает").map { it.name })
		assertEquals(3, RumbFolders.listed(all, "Показывает").size)
		assertEquals(1, RumbFolders.archivedCount(all))
		assertTrue(RumbFolders.isShown("Показывает")); assertFalse(RumbFolders.isShown("Скрывает"))
	}

	@Test
	fun visitTextsAreReadable() {
		val v = RumbVisits(app)
		assertEquals("40 м", v.distance(40.2))
		assertEquals("25 мин", v.duration(25 * 60_000L)); assertEquals("1 ч 5 мин", v.duration(65 * 60_000L))
		for (st in PointStatus.entries) assertTrue(st.name, v.statusName(st).isNotBlank())
	}

	@Test
	fun markPresetIsRestoredFromButton() {
		val (phone, car) = RumbMarkAction.Preset.DEFAULTS
		assertEquals(phone, RumbMarkAction.Preset.of(emptyMap()))
		assertEquals(car, RumbMarkAction.Preset.of(mapOf("icon" to car.icon)))
		assertEquals("Пикап", RumbMarkAction.Preset.of(mapOf("icon" to car.icon, "who" to "Пикап")).who)
	}

	/** Экраны из меню вызываются по имени класса: переименовали — пункт молча пропадёт. */
	@Test
	fun menuScreensExist() {
		val items = Rumb.menuItems(app)
		assertEquals(3, items.size)
		for (i in items) if (i[1].startsWith("net.osmand.plus.rumb.") && i[1].endsWith("Activity")) Class.forName(i[1])
		val types = ArrayList<net.osmand.plus.quickaction.QuickActionType>()
		Rumb.addQuickActionTypes(types)
		assertEquals(listOf(RumbMarkAction.RUMB_MARK_ID), types.map { it.id })
	}
}
