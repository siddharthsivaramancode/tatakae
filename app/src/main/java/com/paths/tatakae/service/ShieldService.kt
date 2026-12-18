package com.paths.tatakae.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.paths.tatakae.MainActivity
import com.paths.tatakae.data.Apps
import com.paths.tatakae.data.Rules
import com.paths.tatakae.data.Store
import com.paths.tatakae.data.Surface
import com.paths.tatakae.data.Usage
import com.paths.tatakae.ui.BlockReason
import com.paths.tatakae.ui.BlockShield
import com.paths.tatakae.ui.FeedShield
import com.paths.tatakae.ui.Permissions
import com.paths.tatakae.ui.SurfaceShield
import java.time.LocalDateTime
import java.util.concurrent.Executors

class ShieldService : AccessibilityService() {

    private sealed interface Cover {
        data class Feed(val height: Int) : Cover
        data class Short(val surface: Surface, val bottom: Int?) : Cover
        data class App(val pkg: String, val reason: BlockReason) : Cover
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val check = Runnable { evaluate() }
    private var checkAt = Long.MAX_VALUE

    private var connected = false
    private var readyAt = Long.MAX_VALUE
    private var exempt = emptySet<String>()

    private var tiktokActivity: String? = null

    private var cover: Cover? = null
    private var overlay: OverlayHost? = null
    private var audioRequest: AudioFocusRequest? = null

    private var usage = emptyMap<String, Long>()
    private var usageAt = 0L
    private var usagePkg: String? = null
    private var usageLoading = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        exempt = Apps.exempt(this)
        connected = true
        // Nothing may be covered for the first five seconds, so there is always time to switch the service off.
        readyAt = SystemClock.elapsedRealtime() + GRACE_MS
        schedule(GRACE_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (Store.state.value.paused && cover == null) return
        // Content changes are constant in every app. Only the video apps' matter.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && event.packageName !in watched) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName == TIKTOK) {
            // Dialogs report widget class names, which say nothing about the screen underneath.
            event.className?.toString()?.takeIf { it.endsWith("Activity") }?.let { tiktokActivity = it }
        }
        schedule(EVENT_DELAY_MS)
    }

    override fun onInterrupt() = clear()

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun shutDown() {
        connected = false
        checkAt = Long.MAX_VALUE
        main.removeCallbacksAndMessages(null)
        clear()
    }

    /** Runs the next check after [delay], unless one is already due sooner. */
    private fun schedule(delay: Long) {
        if (!connected) return
        val now = SystemClock.elapsedRealtime()
        val at = maxOf(now + delay, readyAt)
        if (at >= checkAt) return
        main.removeCallbacks(check)
        checkAt = at
        main.postDelayed(check, at - now)
    }

    private fun evaluate() {
        checkAt = Long.MAX_VALUE
        if (!connected || SystemClock.elapsedRealtime() < readyAt) return
        try {
            val pkg = foregroundPackage()
            show(decide(pkg))
            when {
                Store.state.value.paused || !getSystemService(PowerManager::class.java).isInteractive -> Unit
                pkg in watched -> schedule(FEED_TICK_MS)
                pkg != null && pkg in Store.state.value.limits -> schedule(APP_TICK_MS)
            }
        } catch (e: RuntimeException) {
            // Fail open. A missed block is better than a covered phone.
            Log.e(TAG, "Check failed, clearing shield", e)
            clear()
            schedule(APP_TICK_MS)
        }
    }

    private fun decide(pkg: String?): Cover? {
        if (pkg == null) return null
        // The shield draws above call banners, so step aside while the phone rings.
        if (getSystemService(AudioManager::class.java).mode == AudioManager.MODE_RINGTONE) return null
        val state = Store.refresh()
        if (state.paused) return null
        if (pkg == TIKTOK) {
            if (state.sessionLeft(System.currentTimeMillis()) > 0) return null
            feedHeight()?.let { return Cover.Feed(it) }
        }
        if (pkg in watched) shortSurface(pkg, state.surfaces)?.let { return it }
        if (pkg in exempt) return null
        val cap = state.limits[pkg] ?: return null
        state.activeQuiet(LocalDateTime.now())?.let { return Cover.App(pkg, BlockReason.Quiet(it.title, it.end)) }
        return if (usedToday(pkg) >= cap * 60_000L) Cover.App(pkg, BlockReason.Cap(cap)) else null
    }

    private fun appWindows() = windows.filter {
        it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode
    }

    /** Package of the focused app window. The shield never takes focus, so it cannot hide the app beneath it. */
    private fun foregroundPackage(): String? {
        // The shade, lock screen and power menu take focus. The shield draws above them, so it has to go.
        if (windows.any { it.type == AccessibilityWindowInfo.TYPE_SYSTEM && it.isFocused }) return null
        val apps = appWindows()
        val window = apps.firstOrNull { it.isFocused } ?: apps.firstOrNull { it.isActive } ?: apps.firstOrNull()
        return window?.root?.packageName?.toString()
    }

    private fun screenHeight() = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.height()

    private fun roots(pkg: String) = appWindows().mapNotNull { it.root }.filter { it.packageName == pkg }

    private fun AccessibilityNodeInfo.tab(id: String): TabNode? {
        val found = findAccessibilityNodeInfosByViewId(id).map { it.toTab() }
        return found.firstOrNull { it.visible } ?: found.firstOrNull()
    }

    private fun shortSurface(pkg: String, on: Set<Surface>): Cover.Short? = roots(pkg).firstNotNullOfOrNull { root ->
        SurfaceDetector.find(pkg, on, screenHeight(), tiktokActivity) { root.tab(it) }
    }?.let { Cover.Short(it.surface, it.bottom) }

    private fun feedHeight(): Int? {
        val screen = screenHeight()
        return roots(TIKTOK).firstNotNullOfOrNull { root ->
            FeedDetector.coverHeight(
                screen,
                byId = { root.tab(it) },
                byLabel = { label ->
                    root.findAccessibilityNodeInfosByText(label)
                        .filter { it.contentDescription?.toString() == label }
                        .map { it.toTab() }
                        .firstOrNull { it.top > screen * 0.75f }
                },
            )
        }
    }

    private fun AccessibilityNodeInfo.toTab(): TabNode {
        // Cached nodes can lag behind a tab switch.
        val live = refresh()
        val r = Rect().also { getBoundsInScreen(it) }
        return TabNode(isSelected, live && isVisibleToUser, r.top, r.height())
    }

    /** Last known usage. Re-reads the event log off the main thread when stale. */
    private fun usedToday(pkg: String): Long {
        val now = SystemClock.elapsedRealtime()
        val stale = pkg != usagePkg || now - usageAt > USAGE_TTL_MS
        if (stale && !usageLoading && Permissions.usage(this)) {
            usageLoading = true
            worker.execute {
                val fresh = runCatching { Usage.today(this) }
                    .onFailure { Log.e(TAG, "Usage read failed", it) }
                    .getOrNull()
                main.post {
                    usageLoading = false
                    usagePkg = pkg
                    usageAt = SystemClock.elapsedRealtime()
                    if (fresh != null) usage = fresh
                    schedule(0)
                }
            }
        }
        return usage[pkg] ?: 0
    }

    private fun show(next: Cover?) {
        if (next == cover) return
        clear()
        if (next == null) return
        val host = OverlayHost(this) {
            when (next) {
                is Cover.Feed -> FeedShield(onOpen = ::openApp)
                is Cover.Short -> SurfaceShield(next.surface) {
                    performGlobalAction(if (next.bottom == null) GLOBAL_ACTION_BACK else GLOBAL_ACTION_HOME)
                }
                is Cover.App -> BlockShield(Apps.label(this, next.pkg), next.reason) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            when (next) {
                is Cover.Feed -> next.height
                is Cover.Short -> next.bottom ?: WindowManager.LayoutParams.MATCH_PARENT
                is Cover.App -> WindowManager.LayoutParams.MATCH_PARENT
            },
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Never focusable: back, home and TikTok's own tab bar keep working.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            windowAnimations = 0
            title = "Tatakae shield"
        }
        getSystemService(WindowManager::class.java).addView(host.view, params)
        overlay = host
        cover = next
        host.start()
        pauseMedia()
        Store.update(Rules::countShield)
    }

    private fun clear() {
        cover = null
        overlay?.let { host ->
            host.stop()
            runCatching { getSystemService(WindowManager::class.java).removeViewImmediate(host.view) }
                .onFailure { Log.w(TAG, "Overlay was already gone", it) }
        }
        overlay = null
        audioRequest?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        audioRequest = null
    }

    /** Without this the covered video keeps playing out loud. */
    private fun pauseMedia() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener { }
            .build()
        getSystemService(AudioManager::class.java).requestAudioFocus(request)
        audioRequest = request
    }

    private fun openApp(tab: Int) {
        clear()
        startActivity(MainActivity.intent(this, tab))
    }

    private companion object {
        const val TAG = "ShieldService"
        val watched = setOf(TIKTOK, INSTAGRAM, YOUTUBE)
        const val GRACE_MS = 5_000L
        const val EVENT_DELAY_MS = 60L
        const val FEED_TICK_MS = 400L
        const val APP_TICK_MS = 3_000L
        const val USAGE_TTL_MS = 10_000L
    }
}
