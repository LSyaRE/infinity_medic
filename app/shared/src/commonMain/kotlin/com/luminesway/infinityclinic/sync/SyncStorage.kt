package com.luminesway.infinityclinic.sync

/** Small text files next to the local database, for the sync state. */
interface SyncStorage {
    fun read(name: String): String?
    fun write(name: String, text: String)
}
