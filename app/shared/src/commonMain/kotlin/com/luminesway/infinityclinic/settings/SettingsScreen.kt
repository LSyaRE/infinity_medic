package com.luminesway.infinityclinic.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.luminesway.infinityclinic.sync.SyncSection
import com.luminesway.infinityclinic.getPlatform
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings of the app on this device, in two tabs: language and look ([SETTINGS_TAB_GENERAL]), and the server it
 * talks to ([SETTINGS_TAB_SERVER]); the caller holds [tab], so the header's sync pill can open the server's.
 * [email] is the signed-in user's: the access log names them when they ask for a backup restore (R-22).
 */
@Composable
fun SettingsScreen(email: String, tab: Int, onTabChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 560.dp)) {
        SecondaryTabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 16.dp)) {
            listOf(Res.string.settings_tab_general, Res.string.settings_tab_server).forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { onTabChange(index) }, text = { Text(stringResource(title)) })
            }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            if (tab == SETTINGS_TAB_GENERAL) {
                GeneralSettings()
                // Only language and style live on this computer; the Servidor tab decides where the data goes.
                Text(
                    stringResource(Res.string.settings_saved_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else ServerSettings(email)
        }
    }
}

const val SETTINGS_TAB_GENERAL = 0
const val SETTINGS_TAB_SERVER = 1

/** Language and look. Every change applies at once and is saved. */
@Composable
private fun GeneralSettings() {
    val settings = LocalAppSettings.current
    // Unset values show what the system is giving right now.
    val language = settings.language ?: if (Locale.current.language == "en") "en" else "es"
    val style = settings.style ?: if (isSystemInDarkTheme()) ThemeStyle.DARK else ThemeStyle.LIGHT

    Section(Res.string.settings_language, Res.string.settings_language_body) {
        Choice(
            options = AppSettings.LANGUAGES,
            selected = language,
            // Each language in its own words, so it can be found whatever language is showing.
            label = { if (it == "es") "Español" else "English" },
            onSelect = settings::updateLanguage,
        )
    }
    Section(Res.string.settings_style, Res.string.settings_style_body) {
        val labels = mapOf(
            ThemeStyle.LIGHT to stringResource(Res.string.settings_style_light),
            ThemeStyle.DARK to stringResource(Res.string.settings_style_dark),
            ThemeStyle.CUSTOM to stringResource(Res.string.settings_style_custom),
        )
        Choice(ThemeStyle.entries, style, { labels.getValue(it) }, settings::updateStyle)
    }
    if (style == ThemeStyle.CUSTOM) {
        Section(Res.string.settings_color, Res.string.settings_color_body) {
            ColorPicker(settings.customColor, settings::updateCustomColor)
        }
        Section(Res.string.settings_base, null) {
            val labels = mapOf(
                false to stringResource(Res.string.settings_style_light),
                true to stringResource(Res.string.settings_style_dark),
            )
            Choice(listOf(false, true), settings.customDark, { labels.getValue(it) }, settings::updateCustomDark)
        }
    }
}

/**
 * The server URL. Applied on Save, not while typing, so a half-typed address never takes over the session.
 * R-23: data must travel over TLS, so a plain http:// address outside this computer can't be saved ([isAllowedServerUrl]).
 */
@Composable
private fun ServerSettings(email: String) {
    val settings = LocalAppSettings.current
    val platform = remember { getPlatform() }
    // On desktop the app always works on this computer's server; the URL is where its data is uploaded, none by default.
    val desktop = platform.hasLocalServer
    val default = if (desktop) null else platform.serverUrl
    var draft by rememberSaveable(settings.serverUrl) { mutableStateOf(settings.serverUrl ?: default.orEmpty()) }
    val normalized = normalizeServerUrl(draft)
    val invalid = normalized == null && draft.isNotBlank()
    val insecure = normalized != null && !isAllowedServerUrl(normalized)
    // D3: three groups on the desktop, a hairline between them: Servidor central · Sincronización · Respaldos.
    Section(
        if (desktop) Res.string.settings_sync_server else Res.string.settings_server_url,
        if (desktop) Res.string.settings_sync_server_body else Res.string.settings_server_body,
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = invalid || insecure,
            label = { Text(stringResource(Res.string.settings_server_url)) },
            supportingText = {
                when {
                    invalid -> Text(stringResource(Res.string.settings_server_invalid))
                    insecure -> Text(stringResource(Res.string.settings_server_https))
                    default != null -> Text(stringResource(Res.string.settings_server_default, default))
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Settings › Servidor keeps one filled button, «Sincronizar ahora» (desktop); the rest are outlined.
            OutlinedButton(
                onClick = { settings.updateServerUrl(normalized.takeIf { it != default }) },
                enabled = normalized != null && !insecure && normalized != (settings.serverUrl ?: default),
            ) { Text(stringResource(Res.string.settings_server_save)) }
            TextButton(
                onClick = { settings.updateServerUrl(null) },
                enabled = settings.serverUrl != null,
            ) { Text(stringResource(if (desktop) Res.string.settings_sync_remove else Res.string.settings_server_reset)) }
        }
    }
    if (desktop) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SyncSection()
    }
    platform.backups?.let {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        BackupSection(it, email)
    }
}

@Composable
private fun Section(title: StringResource, body: StringResource?, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            body?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(label(option)) }
        }
    }
}
