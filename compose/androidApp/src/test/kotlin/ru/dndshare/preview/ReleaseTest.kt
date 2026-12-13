package ru.dndshare.preview

import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val feed = URL("https://example.org/preview/android.json")
    private val manifest = """{"applicationId":"preview","versionCode":2,"versionName":"0.2.0","apk":"preview.apk","sha256":"${"a".repeat(64)}"}"""

    @Test fun onlyNewerVersions() {
        assertNull(Release.newer(feed, manifest, "preview", 2))
        assertNull(Release.newer(feed, manifest, "preview", 3))
        val release = requireNotNull(Release.newer(feed, manifest, "preview", 1))
        assertEquals("https://example.org/preview/preview.apk", release.apk.toString())
    }

    @Test fun rejectsWrongIdentityOrUntrustedFiles() {
        assertThrows(IllegalArgumentException::class.java) { Release.newer(feed, manifest, "other", 1) }
        for (file in listOf("../x.apk", "https://example.net/x.apk", "//a.apk", "x.zip")) {
            assertThrows(IllegalArgumentException::class.java) {
                Release.newer(feed, manifest.replace("preview.apk", file), "preview", 1)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            Release.newer(feed, manifest.replace("a".repeat(64), "bad"), "preview", 1)
        }
    }
}
