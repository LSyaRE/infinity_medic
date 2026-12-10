package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.auth.Credentials
import com.luminesway.infinityclinic.auth.UserResponse
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals

class TestClientsTest {
    @Test
    fun signUpGivesAnAuthenticatedJsonClient() = testApplication {
        application { module(testDatabase()) }
        val ana = signUp("ana@clinica.com")
        assertEquals(UserResponse("ana@clinica.com"), ana.get("/auth/me").body<UserResponse>())
        val login = jsonClient().postJson("/auth/login", Credentials("ana@clinica.com", TEST_PASSWORD))
        assertEquals(HttpStatusCode.OK, login.status)
    }

    @Test
    fun postJsonSendsJson() = testApplication {
        application { module(testDatabase()) }
        val ana = signUp("ana@clinica.com")
        val created = ana.postJson("/clinics", Clinic(name = "Norte", branches = listOf(Branch(name = "Centro", address = "Av. 1"))))
        assertEquals(HttpStatusCode.Created, created.status)
    }
}
