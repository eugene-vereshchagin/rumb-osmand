package net.osmand.plus.rumb

import androidx.appcompat.app.AppCompatActivity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities

/** Стрелка «Назад» в заголовке — как на экранах OsmAnd (OsmandActionBarActivity); нажатие — onSupportNavigateUp. */
internal fun AppCompatActivity.showBackArrow(night: Boolean) {
	val app = application as OsmandApplication
	supportActionBar?.apply {
		setDisplayHomeAsUpEnabled(true)
		setHomeAsUpIndicator(app.uiUtilities.getIcon(AndroidUtils.getNavigationIconResId(app), ColorUtilities.getActiveButtonsAndLinksTextColorId(night)))
	}
}
