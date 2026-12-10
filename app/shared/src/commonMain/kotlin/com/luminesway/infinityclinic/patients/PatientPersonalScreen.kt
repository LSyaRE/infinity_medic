package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.consultations.localDay
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.LabeledValue
import com.luminesway.infinityclinic.ui.SectionHeader
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** One line of the personal section. [valueLabel], when set, is shown translated instead of [value] (sex, document type). */
internal data class PersonalFact(val label: StringResource, val value: String, val valueLabel: StringResource? = null)

/** The personal section's groups, in reading order, with their titles. */
internal enum class PersonalGroup(val title: StringResource) {
    IDENTITY(Res.string.new_patient_step_identity),
    CONTACT(Res.string.new_patient_step_contact),
    EMERGENCY(Res.string.new_patient_step_emergency),
    REPRESENTATIVE(Res.string.new_patient_step_representative),
}

/**
 * The patient's personal data by group, blank fields left out. Never clinical data: that is the baseline section,
 * for the health chain only (R-21). R-08: a catastrophic patient's name is left out until [nameShown]; the document
 * identifies them. R-32: an erased contact is one fact saying so, not empty fields that look forgotten.
 */
internal fun personalFacts(p: PatientSummary, nameShown: Boolean): Map<PersonalGroup, List<PersonalFact>> {
    fun facts(vararg pairs: Pair<StringResource, String?>) = pairs.mapNotNull { (label, value) ->
        value?.takeIf { it.isNotBlank() }?.let { PersonalFact(label, it) }
    }
    val identity = facts(Res.string.personal_name to (if (nameShown || !p.catastrophic) p.fullName else null)) +
        listOfNotNull(p.documentType?.let { PersonalFact(Res.string.personal_document_type, it.name, it.label) }) +
        facts(Res.string.personal_document to p.document, Res.string.personal_birth_date to p.birthDate.display()) +
        listOfNotNull(p.sex?.let { PersonalFact(Res.string.personal_sex, it.name, it.label) }) +
        facts(Res.string.personal_branch to p.branchName)
    val erased = p.contactErasedAt?.let { listOf(PersonalFact(Res.string.personal_contact_erased, localDay(it).display())) }
    return mapOf(
        PersonalGroup.IDENTITY to identity,
        PersonalGroup.CONTACT to (erased ?: facts(
            Res.string.new_patient_phone to p.phone, Res.string.new_patient_email to p.email, Res.string.new_patient_address to p.address,
        )),
        PersonalGroup.EMERGENCY to facts(
            Res.string.new_patient_emergency_name to p.emergencyName,
            Res.string.new_patient_emergency_relation to p.emergencyRelation,
            Res.string.new_patient_emergency_phone to p.emergencyPhone,
        ),
        PersonalGroup.REPRESENTATIVE to facts(
            Res.string.personal_name to p.representativeName,
            Res.string.personal_document to p.representativeDocument,
            Res.string.new_patient_emergency_relation to p.representativeRelation,
            Res.string.new_patient_phone to p.representativePhone,
        ),
    )
}

private val Sex.label: StringResource get() = if (this == Sex.MALE) Res.string.new_patient_sex_male else Res.string.new_patient_sex_female

/**
 * The «Personal data» section of a patient's record: identity, contact, emergency contact and legal representative,
 * read-only (see [personalFacts] for what is left out and why).
 *
 * The representative group only shows when there is one; the others say so when empty.
 *
 * @param patient the record as the server returned it on opening (that read is the logged one, R-22).
 * @param onBack back to the patient overview.
 * @param onEdit opens the patient form; null where the patient can't be edited from here (a sharing clinic's).
 */
@Composable
fun PatientPersonalScreen(
    patient: PatientSummary,
    nameShown: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(Res.string.option_personal_title), onBack) {
            onEdit?.let { Button(onClick = it) { Text(stringResource(Res.string.action_edit)) } }
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            personalFacts(patient, nameShown).forEach { (group, facts) ->
                if (group == PersonalGroup.REPRESENTATIVE && facts.isEmpty()) return@forEach
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerLowest,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(group.title), style = MaterialTheme.typography.titleMedium)
                        if (facts.isEmpty()) {
                            Text(stringResource(Res.string.personal_group_empty), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        facts.forEach { fact ->
                            LabeledValue(fact.label, fact.valueLabel?.let { stringResource(it) } ?: fact.value)
                        }
                    }
                }
            }
        }
    }
}
