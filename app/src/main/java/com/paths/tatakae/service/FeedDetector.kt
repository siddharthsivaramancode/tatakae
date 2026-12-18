package com.paths.tatakae.service

import com.paths.tatakae.data.Surface

const val TIKTOK = "com.zhiliaoapp.musically"

/** What the detector needs to know about one on-screen node. */
data class TabNode(val selected: Boolean, val visible: Boolean, val top: Int, val height: Int = 0)

/**
 * Decides whether TikTok is showing its Home video feed.
 *
 * Read from fyp.xml and dms.xml (TikTok 48.2.4, 1080x2340). The bottom bar q47 spans [0,2049][1080,2196]:
 *   Home q3z, Friends q3y, Create q3v, Inbox q40, Profile q41.
 * In fyp.xml only Home carries selected=true. In dms.xml only Inbox does.
 *
 * The shield needs positive proof that Home is selected. Every other screen, including DM threads
 * with no bottom bar, is left alone.
 */
object FeedDetector {
    private const val COVER = 0.86f
    const val HOME_ID = "$TIKTOK:id/q3z"
    const val INBOX_ID = "$TIKTOK:id/q40"

    /** TikTok renames its obfuscated ids between releases, so the content description is the fallback. */
    const val HOME_LABEL = "Home"

    /** Height in pixels to cover from the top of the screen, or null when the feed is not showing. */
    fun coverHeight(screenHeight: Int, byId: (String) -> TabNode?, byLabel: (String) -> TabNode?): Int? {
        val home = byId(HOME_ID)
            ?: (if (byId(INBOX_ID) == null) byLabel(HOME_LABEL) else null)
            ?: return null
        if (!home.selected || !home.visible) return null
        // The tab must sit at the bottom of the screen. Anything else is a different view.
        if (home.top < screenHeight * 0.75f || home.top >= screenHeight) return null
        return cap(screenHeight, home.top)
    }

    fun cap(screenHeight: Int, barTop: Int) = minOf((screenHeight * COVER).toInt(), barTop)
}

const val INSTAGRAM = "com.instagram.android"
const val YOUTUBE = "com.google.android.youtube"

/** A short-video surface on screen. [bottom] is where the app's own tab bar starts, or null to cover everything. */
data class SurfaceHit(val surface: Surface, val bottom: Int?)

/**
 * Finds short-video surfaces outside the Home feed. Ids come from the installed packages:
 * Instagram 459.0 (clips_tab, clips_viewer_view_pager) and YouTube 21.49 (reel_recycler, reel_watch_player, pivot_bar).
 */
object SurfaceDetector {
    private const val FRIENDS_ID = "$TIKTOK:id/q3y"
    private const val REELS_TAB = "$INSTAGRAM:id/clips_tab"
    private val reelsViewers = listOf("$INSTAGRAM:id/clips_viewer_view_pager")
    private val shortsViewers = listOf("$YOUTUBE:id/reel_recycler", "$YOUTUBE:id/reel_watch_player")
    private const val YOUTUBE_BAR = "$YOUTUBE:id/pivot_bar"

    val packages = mapOf(
        Surface.TIKTOK_FRIENDS to TIKTOK, Surface.TIKTOK_SEARCH to TIKTOK,
        Surface.INSTAGRAM_REELS to INSTAGRAM, Surface.YOUTUBE_SHORTS to YOUTUBE,
    )

    /** [activity] is the last activity class the app reported, which is how TikTok search is recognised. */
    fun find(pkg: String, on: Set<Surface>, screen: Int, activity: String?, byId: (String) -> TabNode?): SurfaceHit? {
        fun bar(id: String) = byId(id)?.takeIf { it.visible && it.top > screen * 0.75f && it.top < screen }
        // A viewer has to fill the screen. Reel thumbnails and inline previews are not the feed.
        fun fills(ids: List<String>) = ids.any { id -> byId(id)?.let { it.visible && it.height > screen * 0.6f } == true }
        return when (pkg) {
            TIKTOK -> {
                val friends = bar(FRIENDS_ID)
                when {
                    Surface.TIKTOK_FRIENDS in on && friends?.selected == true ->
                        SurfaceHit(Surface.TIKTOK_FRIENDS, FeedDetector.cap(screen, friends.top))
                    Surface.TIKTOK_SEARCH in on && friends == null && activity?.contains(".search.") == true ->
                        SurfaceHit(Surface.TIKTOK_SEARCH, null)
                    else -> null
                }
            }
            INSTAGRAM -> if (Surface.INSTAGRAM_REELS !in on) null else bar(REELS_TAB).let { tab ->
                if (tab?.selected == true || fills(reelsViewers)) SurfaceHit(Surface.INSTAGRAM_REELS, tab?.top) else null
            }
            YOUTUBE -> if (Surface.YOUTUBE_SHORTS in on && fills(shortsViewers)) SurfaceHit(Surface.YOUTUBE_SHORTS, bar(YOUTUBE_BAR)?.top) else null
            else -> null
        }
    }
}
