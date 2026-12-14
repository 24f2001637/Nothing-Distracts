package com.example.notification

import android.content.pm.ApplicationInfo
import android.os.Build

/**
 * Curated offline catalog of social media & messaging packages, augmented with Android's
 * CATEGORY_SOCIAL metadata (API 26+) so installed social apps are accurately identified
 * without any network lookup.
 */
object SocialMediaCatalog {

    val KNOWN_SOCIAL_PACKAGES: Set<String> = setOf(
        // Instagram
        "com.instagram.android",
        "com.instagram.lite",
        "com.instagram.barcelona", // Threads

        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",

        // Facebook & Messenger
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.orca",
        "com.facebook.mlite",

        // Snapchat
        "com.snapchat.android",

        // Telegram
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "org.telegram.plus",

        // Reddit
        "com.reddit.frontpage",

        // X (Twitter)
        "com.twitter.android",
        "com.twitter.android.lite",

        // YouTube
        "com.google.android.youtube",

        // Additional major social & short-form distraction platforms
        "com.zhiliaoapp.musically", // TikTok
        "com.ss.android.ugc.trill", // TikTok global
        "com.discord",
        "com.linkedin.android",
        "com.pinterest",
        "tv.twitch.android.app",
        "xyz.blueskyweb.app",
        "org.joinmastodon.android",
        "com.tumblr"
    )

    fun isSocialMediaApp(packageName: String, appInfo: ApplicationInfo? = null): Boolean {
        if (packageName in KNOWN_SOCIAL_PACKAGES) return true
        if (appInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (appInfo.category == ApplicationInfo.CATEGORY_SOCIAL) return true
        }
        return false
    }
}
