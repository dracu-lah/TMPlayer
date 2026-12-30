package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkTargetTest {
    @Test
    fun informationPagesOpenInTheTab() {
        listOf(
            "https://tmplayer.org",
            "https://tmplayer.org/",
            "https://tmplayer.org/privacy/",
            "https://tmplayer.org/support/?utm_source=about&utm_medium=app",
            "https://web.tmplayer.org/x",
            "HTTPS://TMPlayer.ORG/legal/",
            "https://tmplayer.org:443/changelog/",
            "https://www.themoviedb.org",
            "https://anilist.co",
            "https://www.tvmaze.com",
            "https://www.omdbapi.com",
            "https://www.wikidata.org",
            "https://www.opensubtitles.com",
            "https://subdl.com",
            "https://sentry.io",
            "https://github.com/dracu-lah/TMPlayer",
        ).forEach { assertTrue(LinkTarget.inTab(it), it) }
    }

    @Test
    fun everythingElseGoesOutside() {
        listOf(
            "https://t.me/tmplayer_chat",
            "https://telegram.me/x",
            "tg://resolve?domain=x",
            "upi://pay?pa=a@b",
            "mailto:a@tmplayer.org",
            "https://buymeacoffee.com/nevil.dev",
            "https://github.com/sponsors/dracu-lah",
            "https://github.com/dracu-lah/TMPlayer/releases",
            "https://github.com/dracu-lah/TMPlayer/releases/tag/v1.0.0",
            "https://github.com/dracu-lah/TMPlayer/issues/new?title=x",
            "https://github.com/dracu-lah/TMPlayer/discussions",
            "https://my.telegram.org",
            "https://play.google.com/store/apps/details?id=com.tmplayer",
            "https://www.youtube.com/watch?v=x",
            "https://example.org/page",
        ).forEach { assertFalse(LinkTarget.inTab(it), it) }
    }

    @Test
    fun trickyAndBrokenAddressesGoOutside() {
        listOf(
            "http://tmplayer.org/privacy/",
            "https://tmplayer.org.evil.com/",
            "https://eviltmplayer.org/",
            "https://evil.com/tmplayer.org",
            "https://evil.com/?u=https://tmplayer.org",
            "https://evil.com#.tmplayer.org",
            "https://tmplayer.org@evil.com/",
            "https://user@tmplayer.org/",
            "https://evil.com\\@tmplayer.org",
            "https://evil.com\\.tmplayer.org",
            "https://tmplayer.org\\.evil.com",
            "https://tmplayer.org%2eevil.com",
            "https://tmplayer.org:8443/",
            "https:///tmplayer.org",
            "https://",
            "tmplayer.org",
            "//tmplayer.org",
            " https://tmplayer.org",
            "https://tmplayer.org/\nx",
            "javascript:alert(1)",
            "",
            "::::",
            "https://[::1]/",
        ).forEach { assertFalse(LinkTarget.inTab(it), it) }
    }
}
