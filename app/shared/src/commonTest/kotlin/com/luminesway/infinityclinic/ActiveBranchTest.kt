package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.activeBranch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActiveBranchTest {
    private val branches = listOf(Branch(1, "Matriz"), Branch(2, "Cumbayá"))

    @Test
    fun adminDefaultsToAllAndKeepsAnExistingPick() {
        val admin = Clinic(10, "Norte", branches = branches, role = Role.ADMIN, myBranchId = 1)
        assertNull(admin.activeBranch(null))
        assertEquals(2, admin.activeBranch(2)?.id)
    }

    @Test
    fun aStoredBranchThatNoLongerExistsFallsBackToAll() {
        val admin = Clinic(10, "Norte", branches = branches, role = Role.ADMIN)
        assertNull(admin.activeBranch(99))
    }

    @Test
    fun headsAndWorkersStayInTheirBranchWhateverIsStored() {
        for (role in listOf(Role.BRANCH_HEAD, Role.WORKER)) {
            val clinic = Clinic(10, "Norte", branches = branches, role = role, myBranchId = 2)
            assertEquals(2, clinic.activeBranch(null)?.id)
            assertEquals(2, clinic.activeBranch(1)?.id)
        }
    }

    @Test
    fun aSingleBranchIsAlwaysTheActiveOne() {
        val admin = Clinic(10, "Norte", branches = branches.take(1), role = Role.ADMIN)
        assertEquals(1, admin.activeBranch(null)?.id)
    }
}
