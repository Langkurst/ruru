package io.github.langkurst.ruru.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.langkurst.ruru.android.service.ServiceNeed
import io.github.langkurst.ruru.android.sleep.SleepService
import io.github.langkurst.ruru.app.RURU_VERSION
import io.github.langkurst.ruru.app.tools.AndroidAudio
import io.github.langkurst.ruru.ui.PlatformSwitch
import io.github.langkurst.ruru.ui.RuruScreen
import io.github.langkurst.ruru.ui.RuruTheme
import io.github.langkurst.ruru.ui.res.Res
import io.github.langkurst.ruru.ui.res.eq_android_global_hint
import io.github.langkurst.ruru.ui.res.eq_android_global_label
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val askNearby = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) app.model.controller.value.retryNow()
    }

    // Mic check asks for the microphone only when the person taps it.
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        AndroidAudio.micPermissionAnswered(granted)
    }

    // Android 13 and newer: the notification that keeps Ruru running (and shows the alarm screen) is asked for when the equaliser or the first alarm is switched on.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshAlarmScreen() }

    // Backup: the system's "Save as" and "Open" screens, for the files the person picks (no storage permission needed).
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { app.backupFiles.deliver(it) }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { app.backupFiles.deliver(it) }

    private val app get() = application as RuruApplication

    // The functions this activity hands to the application. Each is one object, so onDestroy can tell whether it is still the one set.
    private val createLauncher: (String) -> Unit = { name -> createBackup.launch(name) }
    private val openLauncher: () -> Unit = { openBackup.launch(arrayOf("application/json", "text/plain")) }
    private val micLauncher: () -> Unit = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) }
    private val scanLauncher: (String) -> Unit = { permission ->
        runOnUiThread {
            if (!askedForScan && !isFinishing) {
                askedForScan = true
                askNearby.launch(arrayOf(permission))
            }
        }
    }

    /** The notification permission is asked for once per run. */
    private var askedForNotifications = false

    /** The scan permission is asked for once per run when a scan was skipped for want of it. */
    private var askedForScan = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app.backupFiles.launchCreate = createLauncher
        app.backupFiles.launchOpen = openLauncher
        AndroidAudio.requestMicPermission = micLauncher
        // Android 12 and newer: "Nearby devices" covers connecting and scanning, so one dialog asks for both.
        // The scan is only ever used to hear AirPods and Beats battery adverts and to find a headset's LE address.
        if (Build.VERSION.SDK_INT >= 31) {
            val missing = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                askedForScan = true
                askNearby.launch(missing.toTypedArray())
            }
        }
        // Older Android needs the location permission for any scan (and says nothing when it is missing), so
        // it is asked for only when an advert listen was skipped: never at start-up, never used for location.
        app.platform.onScanAccessNeeded = scanLauncher
        // "--ez demo true" on the launch intent starts in demo mode (CI uses it on an emulator). The demo
        // equaliser is a fake one: it changes no sound and starts no service.
        val demo = intent?.getBooleanExtra("demo", false) == true
        if (demo) {
            app.model.setDemo(true)
            app.proEq.setDemo(true)
        }
        // "--ei sleepDemoSeconds 60" also starts a short sleep session (the emulator check looks for its notification).
        val sleepDemo = intent?.getIntExtra("sleepDemoSeconds", 0) ?: 0
        if (demo && sleepDemo > 0) {
            SleepService.pendingDemoSeconds = sleepDemo
            app.sleepModel.engine.start(app.sleepModel.plan.value)
        }
        io.github.langkurst.ruru.media.NowPlayingHub.source = app.nowPlaying
        app.model.start()
        // What was on when Ruru last closed runs again (and starts the service); the equaliser's first switch-on asks for notifications.
        app.proEq
        // The collector belongs to this activity (not the application), so a turned phone's old activity never
        // asks through a launcher that is no longer registered.
        if (Build.VERSION.SDK_INT >= 33) {
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    // Asked for when the equaliser is first on, or when the first alarm is switched on (the alarm screen is a notification).
                    combine(app.serviceNeeds.needs, app.sleepModel.alarms) { needs, alarms -> ServiceNeed.Eq in needs || alarms.any { it.enabled } }
                        .collect { wanted ->
                            if (wanted && !askedForNotifications && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                askedForNotifications = true
                                if (!isFinishing) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                }
            }
        }
        val extras = listOf(
            PlatformSwitch(
                label = Res.string.eq_android_global_label,
                hint = Res.string.eq_android_global_hint,
                isOn = { app.eqBackend.useGlobalSession.value },
                set = { app.eqBackend.setUseGlobalSession(it) },
            ),
        )
        // Android's "Remove animations" (animator duration scale 0) turns Ruru's motion off too.
        val reduceMotion = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        // A profile that another app or the website handed to Ruru is shown on "Add this sound setting?" (not again after the phone is turned).
        if (savedInstanceState == null) IncomingProfiles.handle(intent, contentResolver)
        // System Back on the Library page goes back to the tab it was opened from instead of leaving the app.
        val libraryBack = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = app.model.leaveLibrary()
        }
        onBackPressedDispatcher.addCallback(this, libraryBack)
        lifecycleScope.launch { app.model.tab.collect { libraryBack.isEnabled = it == io.github.langkurst.ruru.app.PhoneTab.Library } }
        setContent {
            RuruTheme(reduceMotion = reduceMotion) {
                RuruScreen(app.model, RURU_VERSION, Modifier.windowInsetsPadding(WindowInsets.safeDrawing), extras = extras, proEq = app.proEq, night = app.night, sleep = app.sleepModel, backup = app.backup, library = app.library)
            }
        }
    }

    // Ruru is already open and another profile arrives (singleTask).
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingProfiles.handle(intent, contentResolver)
    }

    // Adverts are listened to only while Ruru is on screen.
    override fun onStart() {
        super.onStart()
        app.platform.inFront = true
        refreshAlarmScreen()
        // The person may have just allowed notification access for the Now Playing card.
        app.nowPlaying.recheck()
    }

    override fun onStop() {
        app.platform.inFront = false
        super.onStop()
    }

    /** The Sleep tab's note about the alarm screen follows Android's settings, which the person may have just changed. */
    private fun refreshAlarmScreen() {
        (app.sleepModel.engine as? io.github.langkurst.ruru.android.sleep.AndroidSleepEngine)?.refreshAlarmScreenAccess()
    }

    // The application outlives this activity, so what it holds of the activity (its launchers) is let go here.
    // A turned phone makes the new activity's onCreate run before the old one's onDestroy, so only what is still ours is cleared.
    override fun onDestroy() {
        app.backupFiles.release(createLauncher, openLauncher)
        if (AndroidAudio.requestMicPermission === micLauncher) AndroidAudio.requestMicPermission = null
        if (app.platform.onScanAccessNeeded === scanLauncher) app.platform.onScanAccessNeeded = null
        super.onDestroy()
    }
}
