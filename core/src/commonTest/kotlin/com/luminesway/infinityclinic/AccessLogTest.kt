package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.AccessAction.*
import com.luminesway.infinityclinic.audit.changesData
import kotlin.test.Test
import kotlin.test.assertEquals

class AccessLogTest {
    /** R-33 (C37): only actions that change exported data make an export stale. */
    @Test
    fun onlyWritesChangeData() {
        assertEquals(
            setOf(CREATE, UPDATE, DELETE, RESTORE, ERASE_CONTACT, MEMBER_ADD, MEMBER_UPDATE, MEMBER_REMOVE, LOG_BROKEN, NODE_LOG_BROKEN, DOCUMENT_CHANGED, SCHEDULE),
            AccessAction.entries.filter { it.changesData }.toSet(),
        )
    }
}
