package io.github.langkurst.ruru.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The tip link can be hidden in the README, the website or the Sponsor button. Wherever it does show, it's the app's page. */
class SupportLinkTest {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun `every Ko-fi link in the README, the website and the Sponsor button is the page the app opens`() {
        assertTrue(SUPPORT_URL.startsWith("https://ko-fi.com/"), SUPPORT_URL)
        val page = SUPPORT_URL.removePrefix("https://ko-fi.com/")
        for (path in listOf("README.md", "site/index.html")) {
            val links = Regex("https://ko-fi\\.com/[A-Za-z0-9_-]+").findAll(File(root, path).readText()).map { it.value }.toSet()
            assertEquals(emptySet(), links - SUPPORT_URL, "$path links another Ko-fi page")
        }
        val funding = File(root, ".github/FUNDING.yml").readLines().map { it.trim() }.firstOrNull { it.startsWith("ko_fi:") }
        assertTrue(funding == null || funding == "ko_fi:" || funding == "ko_fi: $page", "FUNDING.yml has $funding")
    }

    @Test
    fun `the README links the website the app opens`() {
        assertTrue(WEBSITE_URL in File(root, "README.md").readText(), "README.md does not link $WEBSITE_URL")
    }
}
