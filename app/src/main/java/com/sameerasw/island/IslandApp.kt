package com.sameerasw.island

import android.app.Application
import com.sameerasw.island.app.BuildConfig
import com.sameerasw.island.bridge.EssentialsBridge
import com.sameerasw.island.link.AppProcess
import com.sameerasw.island.link.IslandLink
import com.sameerasw.island.link.IslandLinkProvider
import com.sameerasw.island.service.IslandNotificationListener
import com.sameerasw.island.tiles.DuoTileService
import com.sameerasw.island.tiles.IslandTileService
import com.sameerasw.island.ui.state.AppAppearance
import com.sameerasw.island.ui.state.MarqueeSpeed
import com.sameerasw.island.ui.theme.SystemFontState
import com.sameerasw.island.utils.AccessibilityAccess
import com.sameerasw.island.utils.CarConnectionMonitor
import com.sameerasw.island.utils.HapticUtil
import com.sameerasw.island.utils.HeadsUpSetting
import com.sameerasw.island.utils.OwnAppForeground

class IslandApp : Application() {
    override fun onCreate() {
        super.onCreate()
        guardBanner()
        IslandHost.current = IslandHost(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            mainActivity = MainActivity::class.java,
            notificationListener = IslandNotificationListener::class.java,
            islandTile = IslandTileService::class.java,
            duoTile = DuoTileService::class.java,
        )
        EssentialsBridge.init(this)
        if (AppProcess.isSettingsApp) IslandLink.start(this) else IslandLinkProvider.publishState(this)
        OwnAppForeground.register(this)
        SystemFontState.init(this)
        MarqueeSpeed.init(this)
        AppAppearance.init(this)
        HapticUtil.initialize(this)
        if (!AppProcess.isSettingsApp) CarConnectionMonitor.initialize(this)
    }

    // The system banner must never stay off without the island: undo it on a crash, and on the start after a kill
    private fun guardBanner() {
        if (AppProcess.isSettingsApp) {
            if (!AccessibilityAccess.isGranted(this)) runCatching { HeadsUpSetting.restore(this) }
            return
        }
        runCatching { HeadsUpSetting.restore(this) }
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { HeadsUpSetting.restore(this) }
            next?.uncaughtException(thread, error)
        }
    }
}
