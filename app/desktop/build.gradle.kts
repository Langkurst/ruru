import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.provider.Property
import org.gradle.internal.os.OperatingSystem
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":app:shared"))
    implementation(project(":platform:windows"))
    // dbus-java and junixsocket (5 jars) serve only the Linux Bluetooth module, so only Linux builds pack it (the
    // Windows and macOS installers are built on their own hosts). Main.kt finds the class by name.
    if (OperatingSystem.current().isLinux) implementation(project(":platform:linux"))
    implementation(project(":platform:macos"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.resources)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

val ruruVersion: String = providers.gradleProperty("ruru.version").get()

compose.desktop {
    application {
        mainClass = "io.github.langkurst.ruru.desktop.MainKt"
        // Ruru sits in the tray all day, so the JVM is tuned for a small footprint: a capped heap
        // that is handed back to the system, one light JIT tier, small thread stacks.
        jvmArgs += listOf(
            "-Xms16m", "-Xmx128m", "-Xss512k",
            "-XX:+UseSerialGC", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30",
            "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=48m", "-XX:MaxMetaspaceSize=128m",
            // Java2D's Direct3D pipeline costs ~80 MB just to draw the tray icon; the window draws with
            // Compose's own renderer, so the old pipeline is switched off.
            "-Dsun.java2d.d3d=false", "-Dsun.java2d.noddraw=true",
            // What draws the window is settled in Main.kt, not here.
            "-Dfile.encoding=UTF-8",
        )
        // Class data sharing: the build writes ruru.jsa next to the jars (see the task at the bottom), a list
        // of the classes Ruru loads on start, so a start skips most class loading. A missing or out-of-date
        // archive is ignored (the app starts as it did before, only without the speed-up). Deliberately not
        // -XX:+AutoCreateSharedArchive: measured, the one run that has to record the archive takes 17 s to
        // draw its window. Windows only: the other systems' packages are built on their own hosts.
        if (OperatingSystem.current().isWindows) {
            jvmArgs += listOf(
                "-XX:SharedArchiveFile=\$APPDIR/ruru.jsa", "-Xlog:cds=off", "-Xlog:cds+dynamic=off",
            )
        }

        // Release builds (createReleaseDistributable, packageRelease*) shrink the app with ProGuard:
        // unused library code is dropped, nothing is renamed, so a crash report still reads clearly.
        // The rules say what must stay (Ruru's own code, the Windows Bluetooth calls through JNA).
        buildTypes.release.proguard {
            isEnabled.set(true)
            obfuscate.set(false)
            optimize.set(true)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }

        nativeDistributions {
            // Windows gets an MSI from jpackage and a setup program from packaging/windows (Inno Setup),
            // which replaces jpackage's own .exe installer.
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Ruru"
            packageVersion = ruruVersion
            description = "Ruru"
            vendor = "Langkurst"
            copyright = "Copyright (c) 2026 Langkurst and Earshot contributors. Code under the MIT licence, 3D goose under LICENSE-GOOSE.md."
            licenseFile.set(rootProject.file("LICENSE"))
            // jdk.unsupported for JNA; java.xml and jdk.security.auth for dbus-java (Linux Bluetooth: its D-Bus introspection and the user id for D-Bus login).
            // java.net.http for Check for updates and the Equalizer APO download: without it the packaged app throws
            // NoClassDefFoundError the moment either starts (0.2.0 to 0.3.2 shipped without it). The module check at the bottom of this file holds it.
            modules("jdk.unsupported", "java.xml", "jdk.security.auth", "java.net.http")
            // OS-specific files bundled with the app (the macOS Bluetooth helper is built into resources/macos by CI).
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                menuGroup = "Ruru"
                perUserInstall = true
                shortcut = true
                dirChooser = true
                upgradeUuid = "6f1d1c0e-5a8b-4b8e-9d55-2f4b7a3c9e21"
                iconFile.set(rootProject.file("art/ruru.ico"))
                // Double-clicking a .ruru-eq file opens Ruru on "Add this profile?" (the MSI registers this; the setup program
                // from packaging/windows registers the same file type and the ruru:// links for the person who installs it).
                fileAssociation("application/x-ruru-eq", "ruru-eq", "Ruru equaliser profile", rootProject.file("art/ruru.ico"))
            }
            macOS {
                bundleID = "io.github.langkurst.ruru"
                // macOS refuses a bundle version that starts with 0, so before 1.0 the bundle says 1.0.0, and so do
                // Finder's Get Info and the About panel. The window's footer and the file name on GitHub show the real version.
                if (ruruVersion.startsWith("0.")) {
                    packageVersion = "1.0.0"
                    dmgPackageVersion = "1.0.0"
                }
                iconFile.set(rootProject.file("art/ruru.icns"))
                // .ruru-eq files open in Ruru (CFBundleDocumentTypes and UTExportedTypeDeclarations, below), and so do ruru://
                // links (CFBundleURLTypes). Written here rather than with fileAssociation(): jpackage copies an association's
                // icon into Resources after signing the app, which breaks the signature ("a sealed resource is missing or
                // invalid"). The file type uses the app's own icon, Ruru.icns, which is already inside the signed app.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSBluetoothAlwaysUsageDescription</key>
                        <string>Ruru talks to your headphones over Bluetooth to show and change their settings.</string>
                        <key>CFBundleDocumentTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleTypeName</key>
                                <string>Ruru equaliser profile</string>
                                <key>CFBundleTypeRole</key>
                                <string>Viewer</string>
                                <key>LSHandlerRank</key>
                                <string>Owner</string>
                                <key>CFBundleTypeIconFile</key>
                                <string>Ruru.icns</string>
                                <key>LSItemContentTypes</key>
                                <array>
                                    <string>io.github.langkurst.ruru.eq</string>
                                </array>
                            </dict>
                        </array>
                        <key>UTExportedTypeDeclarations</key>
                        <array>
                            <dict>
                                <key>UTTypeIdentifier</key>
                                <string>io.github.langkurst.ruru.eq</string>
                                <key>UTTypeDescription</key>
                                <string>Ruru equaliser profile</string>
                                <key>UTTypeIconFile</key>
                                <string>Ruru.icns</string>
                                <key>UTTypeConformsTo</key>
                                <array>
                                    <string>public.json</string>
                                    <string>public.data</string>
                                </array>
                                <key>UTTypeTagSpecification</key>
                                <dict>
                                    <key>public.filename-extension</key>
                                    <array>
                                        <string>ruru-eq</string>
                                    </array>
                                    <key>public.mime-type</key>
                                    <array>
                                        <string>application/x-ruru-eq</string>
                                    </array>
                                </dict>
                            </dict>
                        </array>
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>Ruru equaliser profile link</string>
                                <key>CFBundleURLSchemes</key>
                                <array>
                                    <string>ruru</string>
                                </array>
                            </dict>
                        </array>
                    """.trimIndent()
                }
            }
            linux {
                packageName = "ruru"
                iconFile.set(rootProject.file("art/ruru.png"))
                // jpackage adds the vendor and the angle brackets itself, so this is the address alone.
                debMaintainer = "145878628+Langkurst@users.noreply.github.com"
                rpmLicenseType = "MIT"
                menuGroup = "AudioVideo"
                // .ruru-eq files open in Ruru. The second line adds x-scheme-handler/ruru to the menu entry's MimeType, which is how
                // a Linux desktop knows ruru:// links are Ruru's (the extension in it is only a name jpackage needs).
                fileAssociation("application/x-ruru-eq", "ruru-eq", "Ruru equaliser profile", rootProject.file("art/ruru.png"))
                fileAssociation("x-scheme-handler/ruru", "ruru-link", "Ruru equaliser profile link", rootProject.file("art/ruru.png"))
            }
        }
    }
}

// The Java runtime's modules file (jlink output) is 54 MB uncompressed. The plugin already strips debug data, headers, man
// pages and native commands, but exposes no compression setting (it is internal to the plugin), so it is set here by name.
// (jlink 21 marks the numeric spelling the plugin passes, --compress 1, as deprecated: it works and prints a warning. The
// plugin's enum offers no other spelling, so the 45 MB check at the bottom and the loud failure here, if the plugin renames
// the property, are what guard it.)
// Only jlink's string sharing is used (35 MB): the installer's own LZMA squeezes the file to the same 10 MB either way, so
// the download does not grow. Zip compression (25 MB on disk) was measured and rejected: LZMA cannot shrink zipped data, so
// the setup program grew by 13 MB (50.5 to 63.7 MB).
tasks.withType<AbstractJLinkTask>().configureEach {
    @Suppress("UNCHECKED_CAST")
    val level = javaClass.methods.first { it.name == "getCompressionLevel\$compose" }.invoke(this) as Property<Any>
    val sharing = Class.forName("org.jetbrains.compose.desktop.application.internal.RuntimeCompressionLevel")
        .enumConstants.first { (it as Enum<*>).name == "CONSTANT_STRING_SHARING" }
    level.set(sharing)
}

// Renders the real app to a PNG: ./gradlew :app:desktop:snapshot -Pout=shots/home.png -Pdemo[=sony|sennheiser|soundcore|jbl|skullcandy|airpods] -Plight
// Wide layout: add -Pwidth=1100 -Pheight=720 -Pframe (and -Ppage=settings, -Pscale=1). Narrow: -Ptab=more. Pages not built yet: -PallPages [-Psystem=android]. Sleep tab: -Ptab=sleep -Psystem=android [-Psleep=idle|empty|running|ringing|blocked]. Equaliser page: -Ppage=equaliser [-Peq=notinstalled|downloading|installer|failed|notset|off|on] [-PeqView=graphic|parametric]
tasks.register<JavaExec>("snapshot") {
    group = "ruru"
    description = "Render the app off-screen to a PNG"
    mainClass.set("io.github.langkurst.ruru.desktop.SnapshotKt")
    classpath = sourceSets["main"].runtimeClasspath
    val outPath = rootProject.file(providers.gradleProperty("out").getOrElse("build/snapshots/ruru.png")).path
    args(
        listOfNotNull(
            outPath,
            "--height=" + providers.gradleProperty("height").getOrElse("1600"),
            "--width=" + providers.gradleProperty("width").getOrElse("400"),
            providers.gradleProperty("scale").orNull?.let { "--scale=$it" },
            providers.gradleProperty("page").orNull?.let { "--page=$it" },
            providers.gradleProperty("tab").orNull?.let { "--tab=$it" },
            providers.gradleProperty("system").orNull?.let { "--system=$it" },
            if (providers.gradleProperty("allPages").isPresent) "--all-pages" else null,
            if (providers.gradleProperty("frame").isPresent) "--frame" else null,
            providers.gradleProperty("mode").orNull?.let { "--mode=$it" },
            if (providers.gradleProperty("none").isPresent) "--none" else null,
            // -Pdemo for Bose's simulated headphones, -Pdemo=<maker> (sony, sennheiser, soundcore, jbl, skullcandy, airpods) for another maker's.
            providers.gradleProperty("demo").orNull?.let { if (it.isBlank() || it == "true") "--demo" else "--demo=$it" },
            if (providers.gradleProperty("light").isPresent) "--light" else null,
            providers.gradleProperty("update").orNull?.let { "--update=$it" },
            providers.gradleProperty("eq").orNull?.let { "--eq=$it" },
            providers.gradleProperty("eqView").orNull?.let { "--eq-view=$it" },
            // -PeqImport=mid draws the Equaliser page part way through importing a profile, -PeqImport=done just after it.
            providers.gradleProperty("eqImport").orNull?.let { "--eq-import=$it" },
            providers.gradleProperty("night").orNull?.let { "--night=$it" },
            if (providers.gradleProperty("lab").isPresent) "--lab" else null,
            // -Ptest=found|asking|sent draws Test my headphones at that point, with a made-up answer from the list (nothing goes online).
            providers.gradleProperty("test").orNull?.let { "--test=$it" },
            providers.gradleProperty("pairing").orNull?.let { if (it.isBlank() || it == "true") "--pairing" else "--pairing=$it" },
            providers.gradleProperty("sleep").orNull?.let { "--sleep=$it" },
            // -Plibrary=fake gives the Library page (-Ppage=library, or -Ptab=library on a phone) a made-up library (-Plibrary=offline its one plain sentence), -Pdrop=profile|other
            // the drop zone over the curve, -Pprompt=1 the "Add this profile?" card for a made-up profile that needs adjusting.
            providers.gradleProperty("library").orNull?.let { "--library=$it" },
            providers.gradleProperty("libraryView").orNull?.let { "--library-view=$it" },
            providers.gradleProperty("drop").orNull?.let { "--drop=$it" },
            providers.gradleProperty("prompt").orNull?.let { "--prompt=$it" },
            // -Ptray draws the tray menu's window (the one that opens from the tray icon on Windows) instead of the app.
            if (providers.gradleProperty("tray").isPresent) "--tray" else null,
            if (providers.gradleProperty("visuals").isPresent) "--visuals" else null,
        ),
    )
}

// Tries Check for updates against GitHub for real, pretending to be an older version. It downloads and
// checks the file, prints the command it would run, and installs nothing:
// ./gradlew :app:desktop:updateCheck -Pfake=0.1.0 -Pkind=msi
tasks.register<JavaExec>("updateCheck") {
    group = "ruru"
    description = "Try the updater against GitHub with a pretend older version (installs nothing)"
    mainClass.set("io.github.langkurst.ruru.desktop.UpdateCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    args("--fake=" + providers.gradleProperty("fake").getOrElse("0.1.0"), "--kind=" + providers.gradleProperty("kind").getOrElse("msi"))
}

// Checks the app's controller against real headphones (changes the mode and bass, then puts them back).
tasks.register<JavaExec>("hardwareCheck") {
    group = "ruru"
    description = "Change and restore settings on connected headphones through the app's controller"
    mainClass.set("io.github.langkurst.ruru.desktop.HardwareCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    // The check notes here what it is about to change, so the next run can undo a run that was cut short.
    args(layout.buildDirectory.file("hardware-check-pending.txt").get().asFile.path)
}

// Runs both parts of Test my headphones on real headphones, reads each change back, and checks that everything ends as it began. Sends nothing online.
tasks.register<JavaExec>("headphoneTestCheck") {
    group = "ruru"
    description = "Run Test my headphones on connected headphones and check that every setting is put back"
    mainClass.set("io.github.langkurst.ruru.desktop.HeadphoneTestCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Says the battery level of connected headphones once, and prints how it went. Changes no setting.
tasks.register<JavaExec>("voiceCheck") {
    group = "ruru"
    description = "Say the connected headphones' battery level out loud once"
    mainClass.set("io.github.langkurst.ruru.desktop.VoiceCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Class data sharing needs two archives, both made here once the app folder exists (Windows builds only).
// jpackage's runtime has none (jlink strips java.exe and writes none), so:
//   1. start Ruru in "dump" mode: the JVM writes a base archive for exactly this runtime and exits. Ruru.cfg
//      names ruru.jsa as the archive, so that is where it lands; it is moved to runtime/bin/server/classes.jsa.
//   2. start Ruru once with --warm-up: it shows its window in demo mode, quits after the first frame, and the
//      JVM writes ruru.jsa (the classes Ruru really used) on the way out. The archive finds its jars again
//      when the folder is installed somewhere else, as long as the files are the same.
if (OperatingSystem.current().isWindows) {
    val appFolders = listOf("main-release", "main").associateWith { layout.buildDirectory.dir("compose/binaries/$it/app/Ruru").get().asFile }
    tasks.matching { it.name == "createReleaseDistributable" || it.name == "createDistributable" }.configureEach {
        val folder = appFolders.getValue(if (name.contains("Release")) "main-release" else "main")
        val scratch = layout.buildDirectory.dir("class-archive").get().asFile
        doLast {
            fun running() = ProcessHandle.allProcesses().anyMatch { p ->
                p.info().command().map { it.startsWith(folder.path, ignoreCase = true) }.orElse(false)
            }
            // Ruru.exe returns at once and hands over to a JVM process of its own, so wait for that one too.
            fun runRuru(vararg args: String, env: Map<String, String>): String {
                val builder = ProcessBuilder(listOf(folder.resolve("Ruru.exe").path) + args).directory(folder).redirectErrorStream(true)
                builder.environment().putAll(env)
                val process = builder.start()
                val output = process.inputStream.bufferedReader().readText()
                process.waitFor()
                val deadline = System.currentTimeMillis() + 180_000
                Thread.sleep(1_000)
                while (running() && System.currentTimeMillis() < deadline) Thread.sleep(500)
                return output
            }
            // jvm.lib (1.1 MB) is the import library for programs that embed the JVM; nothing in the app loads it. Setup only (this task's output is what the
            // Inno Setup script packs); the MSI is jpackage's own image and keeps it.
            folder.resolve("runtime/lib/jvm.lib").delete()
            val jsa = folder.resolve("app/ruru.jsa")
            val base = folder.resolve("runtime/bin/server/classes.jsa")
            jsa.delete()
            val output = runRuru(env = mapOf("JAVA_TOOL_OPTIONS" to "-Xshare:dump"))
            if (jsa.isFile) {
                jsa.setWritable(true)
                jsa.copyTo(base, overwrite = true)
                jsa.delete()
            }
            check(base.isFile) { "No classes.jsa after the dump run: $output" }
            // Own instance folder: a Ruru running in the tray (a developer's own) must not take this start over.
            scratch.mkdirs()
            runRuru("--demo", "--warm-up", env = mapOf("RURU_INSTANCE_DIR" to scratch.path, "JAVA_TOOL_OPTIONS" to "-XX:+AutoCreateSharedArchive"))
            logger.lifecycle(if (jsa.isFile) "Class archive written: ${jsa.length() / 1024} KB" else "No app class archive was written (the app still runs)")
        }
    }
}
// The packaged app runs on a trimmed Java runtime. Code that needs a module the runtime leaves out compiles and
// passes every test on a full JDK, then fails only in the installed app (Check for updates hung for this reason).
// So every packaged app's runtime is read after it is made, and the build stops if a needed module is missing.
tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
    doLast {
        val requiredRuntimeModules = listOf("java.net.http", "jdk.crypto.ec", "jdk.unsupported")
        val roots = outputs.files.files.filter { it.exists() }
        val release = roots.asSequence().flatMap { it.walkTopDown() }
            .firstOrNull { it.name == "release" && it.isFile && it.parentFile.name != "bin" && it.readText().contains("MODULES=") }
            ?: error("No runtime 'release' file found under $roots")
        val modules = release.readLines().first { it.startsWith("MODULES=") }.substringAfter('=').trim('"').split(' ').toSet()
        val missing = requiredRuntimeModules.filterNot { it in modules }
        check(missing.isEmpty()) { "The packaged Java runtime is missing $missing (${release.path})" }
        // The compression set near the top of this file reaches the runtime image: 54 MB without it, 35 MB with it (measured on Windows).
        val modulesFile = release.parentFile.resolve("lib/modules")
        if (OperatingSystem.current().isWindows) check(modulesFile.length() < 45L * 1024 * 1024) { "The Java runtime's modules file is ${modulesFile.length() / 1024 / 1024} MB: the jlink compression did not apply (${modulesFile.path})" }
        logger.lifecycle("Runtime modules checked: ${requiredRuntimeModules.joinToString()} present")
    }
}

// Measures the handover to an installer and the time Ruru takes to close, with a dummy child instead of a setup
// (installs nothing). See HandoverCheck.kt for the arguments.
tasks.register<JavaExec>("handoverCheck") {
    group = "ruru"
    description = "Time Ruru's close and check a detached child survives it (installs nothing)"
    mainClass.set("io.github.langkurst.ruru.desktop.HandoverCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// The 3D owl's licence goes inside every installed copy.
tasks.matching { it.name == "prepareAppResources" }.configureEach { (this as Sync).from(rootProject.file("LICENSE-GOOSE.md")) }
