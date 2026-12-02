package com.tplayer.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.tplayer.app.BuildConfig
import com.tplayer.app.MediaFolder
import com.tplayer.app.MediaItem
import com.tplayer.app.MediaLibrary
import com.tplayer.app.PlaybackService
import com.tplayer.app.Player
import com.tplayer.app.YouTubeAccount
import com.tplayer.app.Prefs
import com.tplayer.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun formatTime(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Requests focus once, so a remote control has a starting point (ignored on touch screens). */
@Composable
private fun rememberInitialFocus(enabled: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    LaunchedEffect(enabled) {
        if (enabled) runCatching { requester.requestFocus() }
    }
    return requester
}

// ---------------------------------------------------------------- home

@Composable
fun HomeScreen(
    isTv: Boolean,
    onLibrary: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenUrl: () -> Unit,
    onSettings: () -> Unit,
) {
    val p = LocalPalette.current
    val first = rememberInitialFocus(isTv)
    Box(Modifier.fillMaxSize().pageBackground().systemBarsPadding()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.ic_logo), null, Modifier.size(104.dp))
            Spacer(Modifier.height(18.dp))
            Text("TPlayer", color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.welcome_subtitle),
                color = p.textSecondary, fontSize = 15.sp, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Column(Modifier.widthIn(max = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(
                    stringResource(R.string.browse_media), onLibrary,
                    Modifier.fillMaxWidth().focusRequester(first), primary = true, icon = R.drawable.ic_folder,
                )
                if (!isTv) {
                    PillButton(stringResource(R.string.open_file), onOpenFile, Modifier.fillMaxWidth(), icon = R.drawable.ic_video)
                }
                PillButton(stringResource(R.string.open_url), onOpenUrl, Modifier.fillMaxWidth(), icon = R.drawable.ic_link)
                PillButton(stringResource(R.string.settings), onSettings, Modifier.fillMaxWidth(), icon = R.drawable.ic_settings)
            }
            Spacer(Modifier.height(22.dp))
            Text(stringResource(R.string.developed_by), color = p.textSecondary, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------- shared pieces

@Composable
private fun PageHeader(title: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_back, stringResource(R.string.back), onBack)
        Spacer(Modifier.width(4.dp))
        Text(title, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CenterMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, color = p.textSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            PillButton(action, onAction, primary = true)
        }
    }
}

// ---------------------------------------------------------------- media library

@Composable
fun LibraryScreen(isTv: Boolean, onBack: () -> Unit, onPlay: (List<MediaItem>, Int) -> Unit) {
    val context = LocalContext.current
    val permissions = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    var granted by remember {
        mutableStateOf(permissions.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED })
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result.values.any { it }
    }
    var folders by remember { mutableStateOf<List<MediaFolder>?>(null) }
    var openPath by rememberSaveable { mutableStateOf<String?>(null) }
    val open = folders?.firstOrNull { it.path == openPath }

    LaunchedEffect(Unit) {
        if (!granted) request.launch(permissions)
    }
    LaunchedEffect(granted) {
        if (granted) folders = withContext(Dispatchers.IO) { MediaLibrary.load(context) }
    }
    BackHandler { if (open != null) openPath = null else onBack() }

    Column(Modifier.fillMaxSize().pageBackground().systemBarsPadding()) {
        PageHeader(open?.name ?: stringResource(R.string.library)) { if (open != null) openPath = null else onBack() }
        val list = folders
        when {
            !granted -> CenterMessage(stringResource(R.string.permission_needed), stringResource(R.string.grant_access)) {
                request.launch(permissions)
            }
            list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = LocalPalette.current.accent) }
            list.isEmpty() -> CenterMessage(stringResource(R.string.library_empty))
            open == null -> {
                val first = rememberInitialFocus(isTv)
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    itemsIndexed(list) { i, folder ->
                        ListRow(
                            title = folder.name,
                            subtitle = pluralStringResource(R.plurals.files_count, folder.items.size, folder.items.size),
                            icon = R.drawable.ic_folder,
                            onClick = { openPath = folder.path },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            trailing = { Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp), tint = LocalPalette.current.textSecondary) },
                        )
                    }
                }
            }
            else -> {
                val first = rememberInitialFocus(isTv)
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    itemsIndexed(open.items) { i, item ->
                        ListRow(
                            title = item.title,
                            subtitle = if (item.durationMs > 0) formatTime(item.durationMs / 1000.0) else null,
                            icon = if (item.isVideo) R.drawable.ic_video else R.drawable.ic_music,
                            // The whole folder becomes the playlist, starting from the chosen file.
                            onClick = { onPlay(open.items, i) },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- dialogs

@Composable
fun DialogPanel(title: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(p.panel)
            .padding(vertical = 16.dp),
    ) {
        Text(
            title, color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 22.dp).padding(bottom = 10.dp),
        )
        content()
    }
}

/** A list to pick one value from; works with touch and with a remote control. */
@Composable
fun ChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        DialogPanel(title) {
            val focus = remember { FocusRequester() }
            val start = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
            val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            LazyColumn(Modifier.heightIn(max = 380.dp), state = state, contentPadding = PaddingValues(horizontal = 8.dp)) {
                itemsIndexed(options) { i, (value, label) ->
                    ListRow(
                        title = label,
                        selected = value == selected,
                        onClick = { onSelect(value); onDismiss() },
                        modifier = if (i == start) Modifier.focusRequester(focus) else Modifier,
                        trailing = if (value == selected) {
                            { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = androidx.compose.ui.graphics.Color.White) }
                        } else null,
                    )
                }
            }
        }
    }
}

@Composable
fun UrlDialog(onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val submit = {
        var url = text.trim()
        if (url.isNotEmpty()) {
            if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(url)) url = "https://$url"
            onOpen(url)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        DialogPanel(stringResource(R.string.url_title)) {
            Column(Modifier.padding(horizontal = 22.dp)) {
                Text(stringResource(R.string.url_hint), color = p.textSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("https://", color = p.textSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.accent, cursorColor = p.accent,
                        focusedTextColor = p.text, unfocusedTextColor = p.text,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                    PillButton(stringResource(R.string.cancel), onDismiss)
                    PillButton(stringResource(R.string.open), submit, primary = true)
                }
            }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = LocalPalette.current.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 14.dp, top = 18.dp, bottom = 4.dp),
    )
}

/**
 * Everything about how the player behaves. Used on the settings page and in the quick
 * settings dialog that opens from the player itself.
 */
@Composable
fun PlayerSettingRows(isTv: Boolean, pipSupported: Boolean) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @Composable
    fun Switch(title: Int, flag: Prefs.Flag, hint: Int? = null, onChange: (Boolean) -> Unit = {}) = ListRow(
        stringResource(title),
        { flag.toggle(); onChange(flag.value) },
        subtitle = hint?.let { stringResource(it) },
        trailing = { Toggle(flag.value) },
    )

    @Composable
    fun ButtonSwitch(feature: Int, flag: Prefs.Flag) = ListRow(
        stringResource(R.string.show_button, stringResource(feature)),
        { flag.toggle() },
        trailing = { Toggle(flag.value) },
    )

    @Composable
    fun Value(text: String) = Text(text, color = LocalPalette.current.textSecondary, fontSize = 14.sp)

    if (!isTv) {
        ListRow(
            stringResource(R.string.tap_pause), { Prefs.updateTapPause(!Prefs.tapPause) },
            subtitle = stringResource(R.string.tap_pause_hint), trailing = { Toggle(Prefs.tapPause) },
        )
    }
    ListRow(
        stringResource(R.string.seek_step), { dialog = "seek" },
        trailing = { Value(stringResource(R.string.seconds, Prefs.seekSeconds.value)) },
    )
    if (!isTv) {
        Switch(R.string.hold_speed, Prefs.holdSpeed, R.string.hold_hint)
        Switch(R.string.gestures, Prefs.gestures, R.string.gestures_hint)
        if (Prefs.gestures.value) Switch(R.string.swap_gestures, Prefs.swapGestures, R.string.swap_hint)
    }

    Switch(R.string.loop, Prefs.loop, R.string.loop_hint) { Player.applyLoop() }
    ButtonSwitch(R.string.loop, Prefs.buttonLoop)

    Switch(R.string.background, Prefs.background, R.string.background_hint) { enabled ->
        if (enabled) {
            // The playback notification needs permission on Android 13 and newer.
            if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            if (Player.active) PlaybackService.start(context)
        } else {
            PlaybackService.stop(context)
        }
    }
    ButtonSwitch(R.string.background, Prefs.buttonBackground)

    if (pipSupported) {
        Switch(R.string.pip, Prefs.pip, R.string.pip_hint)
        ButtonSwitch(R.string.pip, Prefs.buttonPip)
    }

    Switch(R.string.comments_setting, Prefs.comments, R.string.comments_setting_hint)
    Switch(R.string.chat_setting, Prefs.chat, R.string.chat_setting_hint)

    Switch(R.string.clock, Prefs.clock, R.string.clock_hint)
    if (Prefs.clock.value) {
        ListRow(
            stringResource(R.string.clock_opacity), { dialog = "opacity" },
            trailing = { Value("${Prefs.clockOpacity.value}%") },
        )
    }

    when (dialog) {
        "seek" -> ChoiceDialog(
            stringResource(R.string.seek_step),
            listOf(1, 3, 5, 10, 15, 20, 30, 60).map { it.toString() to stringResource(R.string.seconds, it) },
            Prefs.seekSeconds.value.toString(),
            { Prefs.seekSeconds.set(it.toInt()) },
        ) { dialog = null }
        "opacity" -> ChoiceDialog(
            stringResource(R.string.clock_opacity),
            listOf(20, 30, 40, 50, 60, 70, 80, 90, 100).map { it.toString() to "$it%" },
            Prefs.clockOpacity.value.toString(),
            { Prefs.clockOpacity.set(it.toInt()) },
        ) { dialog = null }
    }
}

@Composable
fun SettingsScreen(isTv: Boolean, pipSupported: Boolean, onSignIn: () -> Unit, onBack: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    val first = rememberInitialFocus(isTv)
    BackHandler(onBack = onBack)

    val languageNames = mapOf("en" to "English", "uk" to "Українська", "de" to "Deutsch", "es" to "Español", "it" to "Italiano")
    val systemLabel = stringResource(R.string.language_system)
    val themeLabels = mapOf(
        "auto" to stringResource(R.string.theme_auto),
        "light" to stringResource(R.string.theme_light),
        "dark" to stringResource(R.string.theme_dark),
    )
    val bestLabel = stringResource(R.string.quality_best)
    val quality = { q: String ->
        when (q) {
            "best" -> bestLabel
            "2160" -> "2160p (4K)"
            else -> "${q}p"
        }
    }
    val language = Prefs.language

    @Composable
    fun Value(text: String) = Text(text, color = p.textSecondary, fontSize = 14.sp)

    Column(Modifier.fillMaxSize().pageBackground().systemBarsPadding()) {
        PageHeader(stringResource(R.string.settings), onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp)) {
                SectionTitle(stringResource(R.string.section_general))
                ListRow(
                    stringResource(R.string.language), { dialog = "language" },
                    Modifier.focusRequester(first),
                    trailing = { Value(languageNames[language] ?: systemLabel) },
                )
                ListRow(stringResource(R.string.appearance), { dialog = "theme" }, trailing = { Value(themeLabels[Prefs.theme] ?: "") })
                ListRow(stringResource(R.string.quality), { dialog = "quality" }, trailing = { Value(quality(Prefs.quality)) })
                ListRow(
                    stringResource(R.string.hwdec), { Prefs.updateHwdec(!Prefs.hwdec) },
                    subtitle = stringResource(R.string.hwdec_hint), trailing = { Toggle(Prefs.hwdec) },
                )
                // Signing in opens Google's page; a second press signs out.
                ListRow(
                    stringResource(R.string.youtube_account),
                    { if (YouTubeAccount.signedIn) YouTubeAccount.signOut(context) else onSignIn() },
                    subtitle = stringResource(R.string.account_hint),
                    icon = R.drawable.ic_account,
                    trailing = {
                        Value(
                            if (YouTubeAccount.signedIn) {
                                stringResource(R.string.account_signed_in) + " · " + stringResource(R.string.sign_out)
                            } else {
                                stringResource(R.string.sign_in)
                            }
                        )
                    },
                )
                ListRow(
                    stringResource(R.string.debug_log), { Prefs.updateDebugLog(!Prefs.debugLog) },
                    subtitle = stringResource(R.string.debug_log_hint), trailing = { Toggle(Prefs.debugLog) },
                )
                SectionTitle(stringResource(R.string.section_player))
                PlayerSettingRows(isTv, pipSupported)
                Spacer(Modifier.height(18.dp))
                Text(
                    stringResource(R.string.about, BuildConfig.VERSION_NAME) + "\n" + stringResource(R.string.developed_by),
                    color = p.textSecondary, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }

    when (dialog) {
        "language" -> ChoiceDialog(
            stringResource(R.string.language),
            listOf("" to systemLabel) + Prefs.languages.map { it to languageNames.getValue(it) },
            if (language in Prefs.languages) language else "",
            Prefs::updateLanguage,
        ) { dialog = null }
        "theme" -> ChoiceDialog(
            stringResource(R.string.appearance),
            themeLabels.toList(), Prefs.theme, Prefs::updateTheme,
        ) { dialog = null }
        "quality" -> ChoiceDialog(
            stringResource(R.string.quality),
            Prefs.qualities.map { it to quality(it) }, Prefs.quality, Prefs::updateQuality,
        ) { dialog = null }
    }
}
