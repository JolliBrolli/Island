package com.sameerasw.island

import com.sameerasw.island.service.BannerConditions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerConditionsTest {
    private val ready = BannerConditions(
        enabled = true, islandShown = true, showsNotifications = true, listening = true,
        landscape = false, allowedInLandscape = false, callNeedsBanner = false,
    )

    @Test fun replacesWhileTheIslandCanShowIt() = assertTrue(ready.replaces)

    @Test fun bannerComesBackWheneverTheIslandCannotShowIt() {
        assertFalse(ready.copy(enabled = false).replaces)
        assertFalse(ready.copy(islandShown = false).replaces)
        assertFalse(ready.copy(showsNotifications = false).replaces)
        assertFalse(ready.copy(listening = false).replaces)
        assertFalse(ready.copy(callNeedsBanner = true).replaces)
    }

    @Test fun landscapeNeedsItsOwnSwitch() {
        assertFalse(ready.copy(landscape = true).replaces)
        assertTrue(ready.copy(landscape = true, allowedInLandscape = true).replaces)
    }
}
