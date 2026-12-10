package com.luminesway.infinityclinic.consultations

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.WireJson
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_discard
import com.luminesway.infinityclinic.resources.draft_found
import com.luminesway.infinityclinic.resources.draft_recover
import com.luminesway.infinityclinic.sync.SyncStorage
import com.luminesway.infinityclinic.sync.displayTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** One autosaved form: its fields as JSON and when they were last written (epoch millis). */
@Serializable
data class LocalDraft(val json: String, val savedAt: Long)

/**
 * H16: drafts of a new consultation or a new prescription, written while typing so that closing the dialog, leaving
 * the patient or a crash doesn't lose them. Keyed by [draftKey]; cleared when the form is saved or discarded.
 *
 * Drafts never leave this device and are not clinical records: nothing reaches the server, or the history, until the
 * form is saved, so R-12 (records are never edited) doesn't apply to them. R-23: they hold clinical text, so they go to
 * disk only through [disk], the desktop's encrypted store (AES-GCM, key from the local database's,
 * [com.luminesway.infinityclinic.Platform.syncStorage]). Where there is none (web, Android, iOS) [disk] is null and
 * they live in memory only: they survive closing the dialog, not closing the app.
 *
 * H18: a draft older than [DRAFT_MAX_AGE_MS] (7 days, by [now]) is abandoned typing: it is dropped when the store
 * opens and never offered, so clinical text doesn't stay on the computer for good.
 */
class DraftStore(private val disk: SyncStorage?, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    // Best effort: a file that doesn't read (another key, damaged) starts empty rather than stopping the form.
    private val drafts: MutableMap<String, LocalDraft> =
        (runCatching { disk?.read(FILE)?.let { WireJson.decodeFromString(Format, it) } }.getOrNull()?.toMutableMap() ?: mutableMapOf())
            .also { read -> if (read.entries.removeAll { it.value.stale() }) flush(read) }

    operator fun get(key: String): LocalDraft? = drafts[key]?.takeUnless { it.stale() }

    private fun LocalDraft.stale() = now() - savedAt > DRAFT_MAX_AGE_MS

    fun put(key: String, json: String, savedAt: Long) {
        drafts[key] = LocalDraft(json, savedAt)
        flush()
    }

    fun clear(key: String) {
        if (drafts.remove(key) != null) flush()
    }

    private fun flush(all: Map<String, LocalDraft> = drafts) { runCatching { disk?.write(FILE, WireJson.encodeToString(Format, all)) } }

    companion object {
        /** H18: 7 days. */
        const val DRAFT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val FILE = "drafts.json"
        private val Format = MapSerializer(String.serializer(), LocalDraft.serializer())
    }
}

/**
 * Whose draft of what: the signed-in account ([email]), so on a shared computer nobody is offered someone else's
 * typing, the clinic, the patient ([document]) and, for a prescription, its consultation.
 */
fun draftKey(kind: String, email: String, clinicId: Long, document: String, consultationId: Long? = null): String =
    listOfNotNull(kind, email, clinicId.toString(), document, consultationId?.toString()).joinToString("|")

/** The app's drafts; created on first use, once the desktop has set the key of its encrypted store. */
val localDrafts: DraftStore by lazy { DraftStore(getPlatform().syncStorage) }

/**
 * «Tienes un borrador de las HH:mm · Recuperar · Descartar» at the top of a form's first step (H16), while a draft
 * found on opening waits for an answer. The time carries its date when the draft is from another day.
 *
 * @param onRecover fills the form with the draft.
 * @param onDiscard drops the draft for good.
 */
@Composable
internal fun DraftNotice(savedAt: Long, onRecover: () -> Unit, onDiscard: () -> Unit, modifier: Modifier = Modifier) {
    val now = Clock.System.now().toEpochMilliseconds()
    val time = if (localDay(savedAt) == localDay(now)) displayTime(savedAt).takeLast(5) else displayTime(savedAt)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.draft_found, time), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            TextButton(onClick = onRecover) { Text(stringResource(Res.string.draft_recover)) }
            TextButton(onClick = onDiscard) { Text(stringResource(Res.string.action_discard)) }
        }
    }
}
