package com.pocketmind.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketmind.app.phone.AndroidPhone
import com.pocketmind.app.phone.ScreenService
import com.pocketmind.app.ui.Access
import com.pocketmind.app.ui.ChatActions
import com.pocketmind.app.ui.ChatScreen
import com.pocketmind.app.ui.Look
import com.pocketmind.app.ui.ModelActions
import com.pocketmind.app.ui.ModelsList
import com.pocketmind.app.ui.NotesScreen
import com.pocketmind.app.ui.Page
import com.pocketmind.app.ui.PocketMindTheme
import com.pocketmind.app.ui.Say
import com.pocketmind.app.ui.SettingsActions
import com.pocketmind.app.ui.SettingsScreen
import com.pocketmind.app.widget.Shortcut
import com.pocketmind.core.ModelCatalog
import com.pocketmind.core.ModelSpec
import com.pocketmind.core.recommend
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val shortcuts = MutableStateFlow<Shortcut?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation the same intent comes back, and must not run its task twice.
        if (savedInstanceState == null) use(intent)
        setContent { PocketMindTheme { Main(application as PocketMindApp, shortcuts, ::open) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        use(intent)
    }

    private fun use(intent: Intent?) {
        val app = application as PocketMindApp
        val fromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!fromHistory) Shortcut.from(intent, app)?.let { shortcuts.value = it }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

private enum class Place { CHAT, SETTINGS, MODELS, NOTES }

@Composable
private fun Main(app: PocketMindApp, shortcuts: MutableStateFlow<Shortcut?>, open: (Intent) -> Unit) {
    var place by rememberSaveable { mutableStateOf(Place.CHAT) }
    // Goes up on every return to the app, because access can change in the phone's settings.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose { } }

    val chat by app.assistant.state.collectAsStateWithLifecycle()
    val states by app.models.states.collectAsStateWithLifecycle()
    val modelId by app.settings.modelId.collectAsStateWithLifecycle()
    val model = modelId?.let(ModelCatalog::find)?.takeIf { states[it.id] == ModelState.Ready }

    var importing by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = importing?.let(ModelCatalog::find)
        if (uri != null && target != null) app.models.import(target, uri)
        importing = null
    }
    val modelActions = remember {
        ModelActions(
            download = app.models::download,
            cancel = app.models::cancel,
            delete = { m: ModelSpec ->
                app.assistant.stop()
                app.assistant.unload()
                app.models.delete(m)
            },
            use = { m -> app.assistant.unload(); app.settings.setModel(m.id); place = Place.CHAT },
            import = { m -> importing = m.id; picker.launch(arrayOf("*/*")) },
        )
    }

    @Composable
    fun Models() {
        val downloaded = states.filterValues { it == ModelState.Ready }.keys
        val device = remember(visit, downloaded) { app.models.device() }
        ModelsList(device, remember(device, downloaded) { recommend(device, downloaded = downloaded) }, states, modelId, modelActions)
    }

    if (model == null) {
        Page("Pick a mind for your phone", null) {
            Say("PocketMind runs an AI model on this phone. Download one once, and it works without internet after that.", Modifier.padding(horizontal = 6.dp), color = Look.inkSoft)
            Models()
        }
        return
    }

    val shortcut by shortcuts.collectAsStateWithLifecycle()
    LaunchedEffect(shortcut) {
        shortcut?.let { place = Place.CHAT; app.assistant.use(it); shortcuts.value = null }
    }

    BackHandler(place != Place.CHAT) { place = if (place == Place.SETTINGS) Place.CHAT else Place.SETTINGS }
    when (place) {
        Place.CHAT -> ChatScreen(
            chat, model.name,
            ChatActions(app.assistant::send, app.assistant::stop, app.assistant::newChat, { place = Place.SETTINGS }, { app.assistant.dropScreen() }, { app.assistant.prefillUsed() }),
        )
        Place.SETTINGS -> {
            val guardrails by app.settings.guardrails.collectAsStateWithLifecycle()
            val access = remember(visit) {
                Access(
                    screen = ScreenService.instance != null,
                    messages = app.packageName in NotificationManagerCompat.getEnabledListenerPackages(app),
                    brightness = Settings.System.canWrite(app),
                )
            }
            SettingsScreen(
                guardrails, access, model.name, remember(visit) { app.notes.all().size },
                SettingsActions(
                    setGuardrails = app.settings::setGuardrails,
                    openScreenAccess = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    openMessageAccess = { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    openBrightnessAccess = { open(AndroidPhone.brightnessAccess(app)) },
                    openAppInfo = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))) },
                    openModels = { place = Place.MODELS },
                    openNotes = { place = Place.NOTES },
                ),
                onBack = { place = Place.CHAT },
            )
        }
        Place.MODELS -> Page("Models", { place = Place.SETTINGS }) { Models() }
        Place.NOTES -> {
            var notes by remember(visit) { mutableStateOf(app.notes.all()) }
            NotesScreen(notes, { app.notes.delete(it.id); notes = app.notes.all() }, { place = Place.SETTINGS })
        }
    }
}
