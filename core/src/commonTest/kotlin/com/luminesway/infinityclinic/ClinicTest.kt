package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicError.*
import com.luminesway.infinityclinic.clinics.MAX_LOGO_BYTES
import com.luminesway.infinityclinic.clinics.cleaned
import com.luminesway.infinityclinic.clinics.validate
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.clinics.MemberError
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Role
import kotlinx.datetime.LocalDate
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClinicTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val one = listOf(Branch(name = "Matriz", address = "Av. Amazonas 100"))
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private fun withLogo(bytes: ByteArray) = Clinic(branches = one, name = "Norte", logo = Base64.encode(bytes)).validate()

    @Test
    fun nameIsRequiredCleanedAndCapped() {
        assertEquals(setOf(NAME_REQUIRED), Clinic(branches = one, name = "   ").validate())
        assertEquals(setOf(NAME_TOO_LONG), Clinic(branches = one, name = "x".repeat(81)).validate())
        assertEquals("Clínica Norte", Clinic(name = "  Clínica   Norte ").cleaned().name)
    }

    @Test
    fun aClinicNeedsAtLeastOneBranch() {
        assertEquals(setOf(BRANCH_REQUIRED), Clinic(name = "Norte").validate())
        assertEquals(emptySet(), Clinic(name = "Norte", branches = one).validate())
    }

    @Test
    fun logoMustBeASmallPngOrJpeg() {
        assertEquals(emptySet(), withLogo(png))
        assertEquals(emptySet(), withLogo(jpeg))
        assertEquals(setOf(LOGO_NOT_IMAGE), withLogo("<svg onload=x>".encodeToByteArray()))
        assertEquals(setOf(LOGO_NOT_IMAGE), Clinic(branches = one, name = "Norte", logo = "%%no-base64%%").validate())
        assertEquals(setOf(LOGO_TOO_BIG), withLogo(png + ByteArray(MAX_LOGO_BYTES)))
    }

    @Test
    fun branchNamesAreRequiredCappedAndDistinct() {
        fun branches(vararg names: String) = Clinic(name = "Norte", branches = names.map { Branch(name = it, address = "Av. Amazonas 100") })
        assertEquals(emptySet(), branches("Centro", "Valle").validate())
        assertEquals(setOf(BRANCH_NAME_REQUIRED), branches("Centro", "  ").validate())
        assertEquals(setOf(BRANCH_NAME_TOO_LONG), branches("x".repeat(81)).validate())
        assertEquals(setOf(BRANCH_DUPLICATE), branches("Centro", " centro ").validate())
        assertEquals(listOf("Valle Sur"), branches("  Valle   Sur ").cleaned().branches.map { it.name })
    }

    @Test
    fun branchNeedsAnAddressAndContactDataIsChecked() {
        assertEquals(setOf(BRANCH_ADDRESS_REQUIRED), Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "  "))).validate())
        assertEquals(setOf(EMAIL_INVALID), Clinic(branches = one, name = "Norte", email = "no-es-correo").validate())
        assertEquals(setOf(CONTACT_TOO_LONG), Clinic(branches = one, name = "Norte", phone = "1".repeat(81)).validate())
        assertEquals(setOf(TAX_ID_INVALID), Clinic(branches = one, name = "Norte", taxId = "179001234500").validate()) // 12 digits
        assertEquals(setOf(TAX_ID_INVALID), Clinic(branches = one, name = "Norte", taxId = "179001234500A").validate())
        assertEquals(emptySet(), Clinic(branches = one, name = "Norte", taxId = "1790012345001").validate())
        assertEquals("1790012345001", com.luminesway.infinityclinic.clinics.taxIdChars("1790-0123-45001-99"))
        assertEquals("+593 (2) 245-6789 ", com.luminesway.infinityclinic.clinics.phoneChars("+593 (2) 245-6789 ext"))
        val cleaned = Clinic(name = "Norte", phone = "  ", branches = listOf(Branch(name = "Centro", address = " Av. 1 ", city = " "))).cleaned()
        assertEquals(null, cleaned.phone)
        assertEquals(Branch(name = "Centro", address = "Av. 1"), cleaned.branches.single())
    }

    @Test
    fun theFormAsksEveryBranchForItsProvinceButNotTheServer() {
        // R-44 (C32): the province sets the zone of the branch's document dates.
        val new = Branch(name = "Centro", address = "Av. 1")
        assertEquals(setOf(BRANCH_PROVINCE_REQUIRED), Clinic(name = "Norte", branches = listOf(new)).validate(requireProvince = true))
        assertEquals(emptySet(), new.validate()) // the server: older apps and synced branches send none
        assertEquals(emptySet(), new.copy(province = Province.GALAPAGOS).validate(requireProvince = true))
        val old = new.copy(id = 7) // saved before provinces existed
        assertEquals(setOf(BRANCH_PROVINCE_REQUIRED), old.validate(requireProvince = true)) // editing asks for it
        assertEquals(emptySet(), old.validate()) // the server still takes it as it is
        assertEquals(24, Province.entries.size)
    }

    @Test
    fun adminManagesHeadsAndWorkersHeadsOnlyTheirWorkersWorkersNobody() {
        val branches = listOf(Branch(id = 1, name = "Centro", address = "Av. 1"), Branch(id = 2, name = "Valle", address = "Av. 2"))
        val admin = Clinic(name = "Norte", branches = branches)
        val head = admin.copy(role = Role.BRANCH_HEAD, myBranchId = 1)
        val worker = admin.copy(role = Role.WORKER, myBranchId = 1)

        assertTrue(admin.canManage(Role.BRANCH_HEAD, 2) && admin.canManage(Role.WORKER, 1))
        assertFalse(admin.canManage(Role.ADMIN, 1)) // one administrator: the creator
        assertFalse(admin.canManage(Role.WORKER, 99)) // a branch of another clinic
        assertTrue(head.canManage(Role.WORKER, 1))
        assertFalse(head.canManage(Role.WORKER, 2)) // another branch
        assertFalse(head.canManage(Role.BRANCH_HEAD, 1)) // only workers
        assertFalse(worker.canManage(Role.WORKER, 1))
        assertEquals(listOf(true, true, false), listOf(admin, head, worker).map { it.managesTeam })

        assertEquals(emptySet(), Member("ana@clinica.com", Role.WORKER, 1).validate(head))
        assertEquals(setOf(MemberError.EMAIL_INVALID, MemberError.NOT_ALLOWED), Member("ana", Role.WORKER, 2).validate(head))
    }

    @Test
    fun permitWarningStartsThirtyDaysBeforeItExpiresAndStaysOnceExpired() { // R-50
        val today = LocalDate(2026, 12, 2)
        fun expiring(on: LocalDate?) = Branch(name = "Centro", permitExpiresOn = on).permitNeedsRenewal(today)
        assertFalse(expiring(null))
        assertFalse(expiring(LocalDate(2027, 1, 2))) // 31 days
        assertTrue(expiring(LocalDate(2027, 1, 1))) // 30 days
        assertTrue(expiring(today))
        assertTrue(expiring(LocalDate(2026, 6, 1))) // already expired
    }
}
