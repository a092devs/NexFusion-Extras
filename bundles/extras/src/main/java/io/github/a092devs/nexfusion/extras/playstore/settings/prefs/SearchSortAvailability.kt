package io.github.a092devs.nexfusion.extras.playstore.settings.prefs

object SearchSortAvailability {
    fun supports(smallestScreenWidthDp: Int): Boolean = smallestScreenWidthDp in 1 until 600
}

