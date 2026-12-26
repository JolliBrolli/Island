package com.sameerasw.island.service

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import com.sameerasw.island.bridge.SystemBridge
import com.sameerasw.island.utils.HeadsUpSetting

data class BannerConditions(
    val enabled: Boolean,
    val islandShown: Boolean,
    val showsNotifications: Boolean,
    val listening: Boolean,
    val landscape: Boolean,
    val allowedInLandscape: Boolean,
    val callNeedsBanner: Boolean,
) {
    // Anything the island can't show right now has to reach the user as a system banner
    val replaces: Boolean
        get() = enabled && islandShown && showsNotifications && listening && !callNeedsBanner && (!landscape || allowedInLandscape)
}

// Keeps the system banner off only while the island takes its place. Main thread only, apart from the watchdog.
class BannerReplacement(private val context: Context, private val conditions: () -> BannerConditions) {
    private val main = Handler(Looper.getMainLooper())
    private var replacing = false
    private var watchdog: Watchdog? = null

    fun sync() {
        val wanted = conditions().replaces
        if (wanted == replacing) return
        replacing = wanted
        watchdog?.stop()
        watchdog = if (wanted) Watchdog().also { it.start() } else null
        SystemBridge.current.suppressHeadsUp(wanted)
    }

    private inner class Watchdog {
        private val thread = HandlerThread("banner-watchdog").apply { start() }
        private val handler = Handler(thread.looper)

        @Volatile
        private var answered = true
        private var tripped = false

        fun start() = beat()

        fun stop() {
            thread.quit()
        }

        private fun beat() {
            answered = false
            main.post { answered = true }
            handler.postDelayed(::check, BEAT_MS)
        }

        private fun check() {
            if (!answered) {
                if (!tripped) HeadsUpSetting.restore(context)
                tripped = true
                handler.postDelayed(::check, BEAT_MS)
                return
            }
            if (tripped) {
                tripped = false
                main.post {
                    if (watchdog === this) {
                        replacing = false
                        sync()
                    }
                }
                return
            }
            beat()
        }
    }

    companion object {
        private const val BEAT_MS = 4_000L

        // Set while a ringing call the island doesn't show needs the system banner
        var callNeedsBanner = false
            set(value) {
                field = value
                current?.sync()
            }

        var current: BannerReplacement? = null
    }
}
