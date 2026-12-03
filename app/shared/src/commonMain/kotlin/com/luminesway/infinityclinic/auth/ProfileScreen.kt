package com.luminesway.infinityclinic.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.*
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PasswordField
import demo1.app.shared.generated.resources.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.io.encoding.Base64

/** The person's photo, or their initials on a neutral circle. Decorative: the name is always next to it. */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = remember(profile.photo) { profile.photoBytes()?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } }
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(CircleShape))
    } else {
        // Neutral on purpose: the clinic is the colored mark in the bar, and primary stays for actions.
        Box(modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Text(
                profile.initials.ifEmpty { "?" },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = (size.value * 0.4f).sp,
            )
        }
    }
}

/**
 * "Mi perfil": who the team sees (photo, name, phone, job and professional registration), then security (password)
 * and the account (sign-in e-mail, closing it). Same form language as the clinic editor: titled sections, one save
 * for the profile, errors after the first attempt. Security changes have their own confirmation instead of Guardar.
 * [profile] null = still loading (or failed: [onRetry]). [onSaved] gets what the server stored.
 */
@Composable
fun ProfileScreen(
    session: AuthResponse,
    clinic: Clinic,
    profile: Profile?,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onSaved: (Profile) -> Unit,
    onDirtyChange: (Boolean) -> Unit,
    saveRequests: Int,
    notify: (String) -> Unit, // shown by the caller: this form is rebuilt from the saved profile
    onDeleteAccount: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    when {
        profile != null -> key(profile) {
            ProfileForm(session, clinic, profile, onSaved, onDirtyChange, saveRequests, notify, onDeleteAccount, onSessionExpired)
        }
        loadFailed -> Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(Res.string.profile_load_failed), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text(stringResource(Res.string.server_retry)) }
        }
        else -> Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileForm(
    session: AuthResponse,
    clinic: Clinic,
    initial: Profile,
    onSaved: (Profile) -> Unit,
    onDirtyChange: (Boolean) -> Unit,
    saveRequests: Int,
    notify: (String) -> Unit, // shown by the caller: this form is rebuilt from the saved profile
    onDeleteAccount: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { AuthApi() }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone.orEmpty()) }
    var title by remember { mutableStateOf(initial.title.orEmpty()) }
    var license by remember { mutableStateOf(initial.acessRegistration.orEmpty()) }
    var cedula by remember { mutableStateOf(initial.cedula.orEmpty()) }
    var profession by remember { mutableStateOf(initial.profession) }
    var specialty by remember { mutableStateOf(initial.specialty.orEmpty()) }
    var photo by remember { mutableStateOf(initial.photo) }
    var submitted by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var readingImage by remember { mutableStateOf(false) }
    var unreadableImage by remember { mutableStateOf(false) }
    var changingPassword by remember { mutableStateOf(false) }

    val draft = initial.copy(
        name = name, phone = phone, title = title, acessRegistration = license, photo = photo,
        cedula = cedula, profession = profession, specialty = specialty,
    )
    val errors = draft.validate()
    val dirty = draft.cleaned() != initial.cleaned()
    LaunchedEffect(dirty) { onDirtyChange(dirty) }
    // "Máximo %d caracteres" for a field, only once the user has tried to save.
    @Composable
    fun message(error: ProfileError, max: Int): String? =
        if (submitted && error in errors) stringResource(Res.string.profile_too_long, max) else null

    val submit = {
        submitted = true
        if (errors.isEmpty() && dirty && !saving && !readingImage) {
            saving = true
            scope.launch {
                val result = api.saveProfile(session.token, draft.cleaned())
                saving = false
                when (result) {
                    is ApiResult.Ok -> { val saved = getString(Res.string.profile_saved); onSaved(result.value); notify(saved) }
                    ApiResult.SessionExpired -> onSessionExpired()
                    else -> notify(getString(Res.string.profile_save_failed))
                }
            }
        }
    }
    val requestsAtOpen = remember { saveRequests }
    LaunchedEffect(saveRequests) { if (saveRequests > requestsAtOpen) submit() }

    val picker = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) scope.launch {
            readingImage = true
            val bytes = shrinkLogo(file)
            readingImage = false
            unreadableImage = bytes == null
            if (bytes != null) photo = Base64.encode(bytes)
        }
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 24.dp, bottom = 96.dp)) {
            BoxWithConstraints(Modifier.widthIn(max = 720.dp)) {
                val wide = maxWidth >= TWO_COLUMNS
                Column(Modifier.fillMaxWidth()) {
                    // Who this is, as the team sees it: updates live while typing.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(contentAlignment = Alignment.Center) {
                            ProfileAvatar(draft.cleaned(), 72.dp)
                            if (readingImage) CircularProgressIndicator(Modifier.size(32.dp))
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    draft.cleaned().displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(12.dp))
                                RoleTag(clinic.role)
                            }
                            val work = draft.cleaned().title
                            val place = placeLine(clinic)
                            Text(
                                listOfNotNull(work, place).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(32.dp))

                    FormSection(Res.string.profile_section_personal, Res.string.profile_section_personal_hint, first = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { picker.launch() }, enabled = !readingImage) {
                                Text(stringResource(if (photo == null) Res.string.profile_photo_pick else Res.string.profile_photo_change))
                            }
                            if (photo != null) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { photo = null; unreadableImage = false }) { Text(stringResource(Res.string.profile_photo_remove)) }
                            }
                        }
                        val photoProblem = unreadableImage || ProfileError.PHOTO_NOT_IMAGE in errors || ProfileError.PHOTO_TOO_BIG in errors
                        Text(
                            stringResource(if (photoProblem) Res.string.clinic_logo_invalid else Res.string.profile_photo_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (photoProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                        )
                        FieldPair(
                            wide, firstWeight = 1.6f,
                            first = { ClinicField(name, { name = it }, Res.string.profile_name, it, error = message(ProfileError.NAME_TOO_LONG, MAX_PERSON_NAME)) },
                            second = {
                                ClinicField(
                                    phone, { phone = phoneChars(it) }, Res.string.profile_phone, it, keyboardType = KeyboardType.Phone,
                                )
                            },
                        )
                    }

                    FormSection(Res.string.profile_section_work, Res.string.profile_section_work_hint) {
                        val tooLong = message(ProfileError.FIELD_TOO_LONG, MAX_CONTACT)
                        // R-42: what prescriptions, certificates and PDFs print to identify the professional.
                        Text(
                            stringResource(Res.string.profile_profession),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Profession.entries.forEach { value ->
                                // Tap again to clear: reception staff have no profession.
                                FilterChip(
                                    selected = profession == value,
                                    onClick = { profession = if (profession == value) null else value },
                                    label = { Text(stringResource(value.label)) },
                                )
                            }
                        }
                        FieldPair(
                            wide,
                            first = { ClinicField(specialty, { specialty = it }, Res.string.profile_specialty, it, error = tooLong?.takeIf { specialty.trim().length > MAX_CONTACT }) },
                            second = { ClinicField(title, { title = it }, Res.string.profile_job, it, error = tooLong?.takeIf { title.trim().length > MAX_CONTACT }) },
                        )
                        FieldPair(
                            wide,
                            first = {
                                ClinicField(
                                    cedula, { cedula = it.filter(Char::isDigit).take(10) }, Res.string.profile_cedula, it,
                                    keyboardType = KeyboardType.Number,
                                    error = if (submitted && ProfileError.CEDULA_INVALID in errors) stringResource(Res.string.profile_cedula_invalid) else null,
                                )
                            },
                            second = { ClinicField(license, { license = it }, Res.string.profile_license, it, error = tooLong?.takeIf { license.trim().length > MAX_CONTACT }) },
                        )
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        if (dirty) {
                            Text(
                                stringResource(Res.string.clinic_unsaved),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 16.dp),
                            )
                        }
                        LoadingButton(
                            stringResource(Res.string.profile_save),
                            loading = saving,
                            onClick = submit,
                            enabled = dirty && !readingImage,
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    FormSection(Res.string.profile_section_security) {
                        SettingRow(Res.string.profile_password, Res.string.profile_password_hint) {
                            OutlinedButton(onClick = { changingPassword = true }) { Text(stringResource(Res.string.password_change)) }
                        }
                    }

                    FormSection(Res.string.profile_section_account) {
                        SettingRow(Res.string.profile_email, Res.string.profile_email_hint, value = initial.email) {}
                        Spacer(Modifier.height(8.dp))
                        SettingRow(Res.string.account_delete, Res.string.profile_delete_hint, destructive = true) {
                            OutlinedButton(
                                onClick = onDeleteAccount,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) { Text(stringResource(Res.string.account_delete)) }
                        }
                    }
                }
            }
        }
        if (scroll.value > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }

    if (changingPassword) {
        ChangePasswordDialog(
            session,
            onDismiss = { changingPassword = false },
            onChanged = { changingPassword = false; scope.launch { notify(getString(Res.string.password_changed)) } },
            onSessionExpired = onSessionExpired,
        )
    }
}

/** "Centro · Clinica Andes": where the account works in the active clinic. The role is the [RoleTag] beside the name. */
private val Profession.label: StringResource get() = when (this) {
    Profession.MEDICINE -> Res.string.profile_profession_medicine
    Profession.DENTISTRY -> Res.string.profile_profession_dentistry
    Profession.OBSTETRICS -> Res.string.profile_profession_obstetrics
    Profession.NURSING -> Res.string.profile_profession_nursing
    Profession.PSYCHOLOGY -> Res.string.profile_profession_psychology
    Profession.OTHER -> Res.string.profile_profession_other
}

private fun placeLine(clinic: Clinic): String =
    listOfNotNull(clinic.branches.firstOrNull { it.id == clinic.myBranchId }?.name, clinic.name).joinToString(" · ")

/** A labelled line of the security/account sections: what it is and what it does, its control at the end. */
@Composable
private fun SettingRow(
    label: StringResource,
    hint: StringResource,
    value: String? = null,
    destructive: Boolean = false,
    action: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(label), style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        action()
    }
}

/**
 * Current password, then the new one twice. The current one proves it's them (an unattended session can't lock
 * them out); a wrong one stays here with its error. Afterwards the account's other sessions are signed out.
 */
@Composable
private fun ChangePasswordDialog(session: AuthResponse, onDismiss: () -> Unit, onChanged: () -> Unit, onSessionExpired: () -> Unit) {
    val api = remember { AuthApi() }
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var wrongCurrent by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val tooShort = new.length < MIN_PASSWORD_LENGTH
    val mismatch = repeat != new
    val confirm = {
        submitted = true
        if (current.isNotEmpty() && !tooShort && !mismatch && !sending) {
            sending = true
            failed = false
            scope.launch {
                val result = api.changePassword(session.token, current, new)
                sending = false
                when (result) {
                    is ApiResult.Ok -> onChanged()
                    ApiResult.Rejected -> { wrongCurrent = true; current = "" }
                    ApiResult.SessionExpired -> onSessionExpired()
                    else -> failed = true
                }
            }
        }
    }
    @Composable
    fun field(value: String, onChange: (String) -> Unit, label: StringResource, error: String?, modifier: Modifier = Modifier) =
        PasswordField(value, onChange, stringResource(label), modifier, supportingText = error.orEmpty(), isError = error != null)
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(stringResource(Res.string.password_change)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp)) {
                field(
                    current, { current = it; wrongCurrent = false }, Res.string.password_current,
                    when {
                        wrongCurrent -> stringResource(Res.string.password_wrong)
                        submitted && current.isEmpty() -> stringResource(Res.string.password_required)
                        else -> null
                    },
                    Modifier.focusRequester(focus),
                )
                field(new, { new = it }, Res.string.password_new, stringResource(Res.string.password_short, MIN_PASSWORD_LENGTH).takeIf { submitted && tooShort })
                field(repeat, { repeat = it }, Res.string.password_repeat, stringResource(Res.string.password_mismatch).takeIf { submitted && mismatch })
                Text(
                    stringResource(if (failed) Res.string.password_failed else Res.string.profile_password_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            LoadingButton(stringResource(Res.string.password_change), loading = sending, onClick = confirm)
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !sending) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
