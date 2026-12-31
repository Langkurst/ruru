package io.github.langkurst.ruru.app.update

import io.github.langkurst.ruru.app.WEBSITE_URL
import io.github.langkurst.ruru.app.WebsiteUpdates
import io.github.langkurst.ruru.app.UpdateState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ruru reaches the internet only when the person presses one of these buttons: Check for updates (computers), on the
 * Equaliser page on Windows, Download and install Equalizer APO, Browse (the shared profile library, everywhere) with its
 * Upvote, and Send or Take it back under a result of Test my headphones (everywhere). These checks keep it that way: the network code lives in one file (UpdateHttp.kt, which all of them use, so
 * a new button adds no second place that can open a connection and the file keeps refusing anything that is not
 * https), the apps never call any of them at start-up, and the library is asked for at its six addresses only and
 * only from its sheet. Phones get one network file each (Android HttpsURLConnection, iPhone NSURLSession) for that library
 * alone; Android asks for the internet permission and no other network one.
 */
class NetworkGuardTest {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    private fun sources(): List<File> = root.walkTopDown()
        .onEnter { it.name !in setOf("build", ".git", ".gradle", ".kotlin", ".claude", ".cheapag", ".wrangler", "_private", "node_modules", "third_party", "spikes") && it != File(root, "tools") }
        .filter { it.isFile && it.extension in setOf("kt", "swift", "java") && "${File.separator}src${File.separator}" in it.path }
        .filterNot { "${File.separator}test${File.separator}" in it.path || "Test${File.separator}" in it.path.substringAfter("src${File.separator}") }
        .toList()

    /** The only files that may open a connection: computers, Android, iPhone. */
    private val PLACES = listOf("LibraryTransport.android.kt", "LibraryTransport.ios.kt", "UpdateHttp.kt")

    @Test
    fun `only the updater's HTTP file uses the network`() {
        val pattern = Regex("""java\.net\.http|HttpURLConnection|HttpsURLConnection|java\.net\.Socket|java\.net\.URL\b|openConnection\(|\.openStream\(|URLSession|NSURLSession|NSURLConnection|dataTaskWithURL|NWConnection|CFStream|okhttp|ktor|WebView|HttpClient""")
        val offenders = sources().filter { pattern.containsMatchIn(it.readText()) }.map { it.name }.sorted()
        // Computers: UpdateHttp.kt. Phones: one file each, for the profile library (Browse and Upvote) and nothing else.
        assertEquals(PLACES, offenders, "network code must stay in these three files and nowhere else")
    }

    @Test
    fun `the desktop app builds the updater but never presses its button`() {
        val main = sources().single { it.name == "Main.kt" && "desktop" in it.path }.readText()
        assertTrue("DesktopUpdates.forThisSystem" in main, "Main.kt should build the updater")
        assertTrue(!Regex("""updates\.check\(|\.check\(\)""").containsMatchIn(main), "nothing may check for updates at start-up")
        // Only the screen's button calls check().
        val callers = sources().filter { Regex("""\.check\(\)|::check\b""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("Desk.kt", "RuruScreen.kt", "UpdateCard.kt", "UpdateCheck.kt"), callers)
    }

    @Test
    fun `the Equalizer APO download starts only from its button, never at start-up`() {
        // Only the model (for the page's button) starts an installer, and only the page presses the model.
        val starters = sources().filter { Regex("""installer\?\.start\(\)|installer!!\.start\(\)""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("ProEqModel.kt"), starters)
        val pressers = sources().filter { Regex("""startInstall""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("EqualiserPage.kt", "ProEqModel.kt"), pressers)
        val main = sources().single { it.name == "Main.kt" && "desktop" in it.path }.readText()
        assertTrue(!Regex("""startInstall|\.start\(\)\s*//\s*apo""").containsMatchIn(main), "Main.kt builds the installer but never starts it")
        assertTrue("ApoInstaller.forThisSystem" in main)
        // The installer is built with the updater's HTTP file and no network code of its own.
        val installer = sources().single { it.name == "ApoInstaller.kt" }.readText()
        assertTrue("JdkUpdateHttp" in installer && "java.net" !in installer)
    }

    @Test
    fun `the downloader only follows https and the Equalizer APO address is https on SourceForge`() {
        val http = sources().single { it.name == "UpdateHttp.kt" }.readText()
        assertTrue("Redirect.NEVER" in http && "Only https addresses are used" in http, "redirects are followed by hand, each hop https")
        assertTrue(io.github.langkurst.ruru.app.eq.ApoRelease.PINNED.url.startsWith("https://sourceforge.net/projects/equalizerapo/"))
    }

    private val otherNetworkPermissions = listOf(
        "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_NETWORK_STATE", "CHANGE_WIFI_STATE", "NEARBY_WIFI_DEVICES", "ACCESS_COARSE_LOCATION",
    )

    @Test
    fun `the Android app asks for the internet permission and no other network permission`() {
        val manifest = File(root, "app/android/src/main/AndroidManifest.xml").readText()
        val live = manifest.lines().filterNot { it.trim().startsWith("<!--") }.joinToString("\n")
        assertEquals(1, Regex("""android\.permission\.INTERNET""").findAll(live).count(), "exactly one INTERNET permission")
        for (other in otherNetworkPermissions) assertTrue("android.permission.$other" !in live, "$other must not be asked for")
    }

    /**
     * The manifest in the source can stay as it is while a library adds a permission when the APK is
     * merged, so a built APK is checked too, with the SDK's `aapt2 dump permissions`. It runs when an
     * APK and the SDK are both there (a build of the Android app came first); otherwise there is
     * nothing to check and the test passes on the manifest test above.
     */
    @Test
    fun `a built Android APK declares the internet permission and no other network one`() {
        // Only APKs built since the manifest last changed: an older build output left in the folder (say a
        // release APK from weeks ago) describes an app that no longer exists and would fail for the wrong reason.
        val manifest = File(root, "app/android/src/main/AndroidManifest.xml").lastModified()
        val apks = File(root, "app/android/build/outputs/apk").walkTopDown()
            .filter { it.isFile && it.extension == "apk" && it.lastModified() >= manifest }.toList()
        val sdk = listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT")).map(::File).firstOrNull { it.isDirectory }
        val tool = sdk?.let { File(it, "build-tools").listFiles()?.sortedDescending() }.orEmpty().asSequence()
            .flatMap { dir -> sequenceOf("aapt2.exe", "aapt2", "aapt.exe", "aapt").map { File(dir, it) } }
            .firstOrNull { it.isFile }
        if (apks.isEmpty() || tool == null) return
        for (apk in apks) {
            val process = ProcessBuilder(tool.path, "dump", "permissions", apk.path).redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText()
            assertEquals(0, process.waitFor(), "aapt could not read ${apk.name}: $out")
            assertTrue("uses-permission" in out, "aapt printed no permissions for ${apk.name}: $out")
            assertTrue("android.permission.INTERNET" in out, "${apk.name} should ask for the internet permission:\n$out")
            for (other in otherNetworkPermissions) assertTrue("android.permission.$other" !in out, "${apk.name} asks for $other:\n$out")
        }
    }

    @Test
    fun `on phones the button opens the website and nothing is opened before it is pressed`() {
        val opened = mutableListOf<String>()
        val updates = WebsiteUpdates("0.1.3") { opened += it; true }
        assertEquals(emptyList(), opened)
        updates.check()
        assertEquals(listOf("$WEBSITE_URL/?have=0.1.3"), opened)
        assertEquals(UpdateState.OpenedWebsite, updates.state.value)
        updates.dismiss()
        assertEquals(UpdateState.Idle, updates.state.value)
        // With no browser to hand the card stays away, as the button did before.
        val none = WebsiteUpdates("0.1.3") { false }
        none.check()
        assertEquals(UpdateState.Idle, none.state.value)
    }

    @Test
    fun `the library is asked only from Browse and Upvote, at its addresses, through one transport per system`() {
        assertEquals("https://ruru-app.pages.dev/api/library", io.github.langkurst.ruru.app.eq.LibraryClient.LIST_URL)
        assertEquals("https://ruru-app.pages.dev/api/library/makers", io.github.langkurst.ruru.app.eq.LibraryClient.MAKERS_URL)
        assertEquals("https://ruru-app.pages.dev/api/vote", io.github.langkurst.ruru.app.eq.LibraryClient.VOTE_URL)
        assertEquals("https://ruru-app.pages.dev/api/mine/edit", io.github.langkurst.ruru.app.eq.TransportLibraryOwnerApi.EDIT_URL)
        assertEquals("https://ruru-app.pages.dev/api/mine/version", io.github.langkurst.ruru.app.eq.TransportLibraryOwnerApi.VERSION_URL)
        assertEquals("https://ruru-app.pages.dev/api/mine/delete", io.github.langkurst.ruru.app.eq.TransportLibraryOwnerApi.DELETE_URL)
        // The only addresses a transport is handed are built here, from those constants; no transport writes one of its own.
        for (name in listOf("LibraryTransport.android.kt", "LibraryTransport.ios.kt", "LibraryTransport.desktop.kt", "TransportLibraryApi.kt", "LibraryTransport.kt")) {
            val file = sources().singleOrNull { it.name == name } ?: continue
            val code = file.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/*") }.joinToString("\n")
            assertTrue("\"http" !in code, "$name writes an address of its own")
        }
        // Each transport only works on the library's own https address.
        for (name in listOf("LibraryTransport.android.kt", "LibraryTransport.ios.kt", "LibraryTransport.desktop.kt")) {
            assertTrue("LibraryClient.BASE + \"/\"" in sources().single { it.name == name }.readText(), "$name must refuse any other address")
        }
        // Timeouts and size caps are there on both phone transports.
        val android = sources().single { it.name == "LibraryTransport.android.kt" }.readText()
        assertTrue("connectTimeout" in android && "readTimeout" in android && "instanceFollowRedirects = false" in android && "maxBytes" in android)
        val ios = sources().single { it.name == "LibraryTransport.ios.kt" }.readText()
        assertTrue("timeoutIntervalForRequest" in ios && "ephemeralSessionConfiguration" in ios && "maxBytes" in ios)
        // Only the library code sends anything or asks the transport.
        val posters = sources().filter { Regex("""\.postJson\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryTransport.desktop.kt"), posters)
        val transportCallers = sources().filter { Regex("""\btransport\.(get|post)\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("HeadphoneTestSender.kt", "LibraryOwner.kt", "LibraryTransport.kt"), transportCallers, "only TransportLibraryApi, the owner requests and the headphone test call a transport")
        // The owner requests (edit, new version, delete) are made only by the manage sheet's model, after a button press.
        val ownerCallers = sources().filter { Regex("""\bapi\.(edit|newVersion|delete)\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryManage.kt"), ownerCallers, "only the manage sheet's model sends an owner request")
        val makers = sources().filter { it.name != "Library.kt" && it.name != "LibraryTransport.kt" && Regex("""\.makers\(""").containsMatchIn(it.readText()) }
        assertEquals(emptyList(), makers.map { it.name })
        // Only the model asks the library, and only opening the Library page, its controls and the Upvote button make it.
        val askers = sources().filter { Regex("""\bapi\.(list|vote|unvote|report|versions)\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("Library.kt"), askers)
        val openers = sources().filter { Regex("""\b(library|model)\??\.open\(\)""").containsMatchIn(it.readText()) && "LibraryModel" in it.readText() }.map { it.name }.sorted()
        assertEquals(listOf("RuruScreen.kt"), openers, "only the screen opens the library, and it does so when the person opens the Library page")
        val voters = sources().filter { Regex("""\bmodel\.(toggleVote|vote|unvote)\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryPage.kt"), voters, "only the vote pill votes")
        // Making the transport, the API or the model happens only at the apps' entry points, and they never press anything.
        val makesModel = sources().filter { Regex("""\bcreateLibraryModel\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryTransport.kt", "Main.kt", "MainViewController.kt", "RuruApplication.kt"), makesModel)
        val makesTransport = sources().filter { Regex("""\bsystemLibraryTransport\(\)""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryTransport.android.kt", "LibraryTransport.desktop.kt", "LibraryTransport.ios.kt", "LibraryTransport.kt"), makesTransport)
        val press = Regex("""\blibrary\??\.(open|retry|vote|loadMore|setSearch|setAllHeadphones|close)\(""")
        for (entry in listOf("Main.kt", "MainViewController.kt", "RuruApplication.kt", "MainActivity.kt")) {
            val text = sources().single { it.name == entry }.readText()
            assertTrue(!press.containsMatchIn(text), "$entry builds the library but never presses a button of it")
        }
        // The model asks nothing until it is opened (also checked by running it, in LibraryTest).
        val model = sources().single { it.name == "Library.kt" }.readText()
        val initBlock = model.substringAfter("class LibraryModel(").substringBefore("fun setHeadphones")
        assertTrue("scope.launch" !in initBlock && "api.list" !in initBlock, "making the model starts nothing")
    }

    @Test
    fun `a test result is sent only by the Send button under it`() {
        assertEquals("https://ruru-app.pages.dev/api/test", io.github.langkurst.ruru.app.tools.TestWire.TEST_URL)
        assertEquals("https://ruru-app.pages.dev/api/test/remove", io.github.langkurst.ruru.app.tools.TestWire.REMOVE_URL)
        // One class makes the requests, one model asks it to, and one panel presses the model.
        val senders = sources().filter { Regex("""\bsender\.(send|remove)\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("HeadphoneTest.kt"), senders)
        val pressers = sources().filter { Regex("""\btest(\.|::)(send|takeBack|look|tryChanges)\b""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        // Two developer tools press them too, the picture tool and the check on real headphones, but over senders of their own: neither has a way online.
        val tools = listOf("HeadphoneTestCheck.kt", "SnapshotHeadphoneTest.kt")
        assertEquals((tools + "TestPanel.kt").sorted(), pressers, "only the panel's buttons start a test or send one, and the two tools")
        for (tool in tools) {
            val text = sources().single { it.name == tool }.readText()
            assertTrue(!Regex("""TransportTestSender|LibraryTransport|createHeadphoneTest""").containsMatchIn(text), "$tool never sends")
        }
        val model = sources().single { it.name == "HeadphoneTest.kt" }.readText()
        // A Test my headphones button on another page starts the first test. The screen wires it, and it reads and sends nothing.
        val openers = sources().filter { Regex("""\btest(\.|::)open\b""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("RuruScreen.kt"), openers)
        val open = model.substringAfter("fun open()").substringBefore("fun look()")
        assertTrue(listOf("sender.", "send(", "tryChanges", "takeBack").none { it in open }, "a press on another page only looks")
        // Following the connection (which starts by itself) never sends anything to the list.
        assertTrue("sender." !in model.substringAfter("fun watch()").substringBefore("fun look()"))
        // The model is made by the screen, over the one transport.
        val makers = sources().filter { Regex("""\bcreateHeadphoneTest\(""").containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryTransport.kt", "RuruScreen.kt"), makers)
    }

    @Test
    fun `no other phone file or Swift file opens a connection`() {
        val phoneFiles = sources().filter { "androidMain" in it.path || "iosMain" in it.path || "${File.separator}app${File.separator}android${File.separator}" in it.path }
        assertTrue(phoneFiles.size > 20)
        val pattern = Regex("""java\.net\.|HttpsURLConnection|HttpURLConnection|URLSession|NSURLConnection|dataTaskWithURL|NWConnection|CFStream|okhttp|ktor|WebView|HttpClient|UpdateHttp|openConnection\(""")
        val offenders = phoneFiles.filter { pattern.containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(listOf("LibraryTransport.android.kt", "LibraryTransport.ios.kt"), offenders)
        // The Swift shell never opens a connection either.
        val swift = File(root, "iosApp").walkTopDown().filter { it.isFile && it.extension == "swift" }.toList()
        assertTrue(swift.isNotEmpty())
        val swiftPattern = Regex("""URLSession|NSURLSession|URLRequest|NWConnection|CFStream|WKWebView|Data\(contentsOf: *URL\(string""")
        assertEquals(emptyList(), swift.filter { swiftPattern.containsMatchIn(it.readText()) }.map { it.name })
        assertEquals("https://ruru-app.pages.dev/eq/", io.github.langkurst.ruru.dsp.EqLinks.LIBRARY_URL)
        // The share button puts the code after the # so nothing reaches the site until the person presses Submit there.
        assertTrue('?' !in io.github.langkurst.ruru.dsp.EqLinks.shareUrl("RURU-EQ1:abc"))
    }
}
