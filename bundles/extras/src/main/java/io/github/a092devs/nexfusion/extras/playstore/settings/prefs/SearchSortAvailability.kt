// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

﻿package io.github.a092devs.nexfusion.extras.playstore.settings.prefs

object SearchSortAvailability {
    fun supports(smallestScreenWidthDp: Int): Boolean = smallestScreenWidthDp in 1 until 600
}

