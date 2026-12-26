package com.example.websitetopk

import java.security.MessageDigest

/** Verify the current signer of both apps against the permanent release certificate. */
internal object UpdateSigning {
    const val PIN = "e7c284fbfa22da02eba66f98a4fbd3488eb7e7c3589334a3ab9c43bc268331ee"
    enum class Result { MATCH, INSTALLED_UNAVAILABLE, ARCHIVE_UNAVAILABLE, INSTALLED_UNTRUSTED, ARCHIVE_UNTRUSTED }
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun validate(installed: Set<String>, archive: Set<String>): Result = when {
        installed.isEmpty() -> Result.INSTALLED_UNAVAILABLE
        installed != setOf(PIN) -> Result.INSTALLED_UNTRUSTED
        archive.isEmpty() -> Result.ARCHIVE_UNAVAILABLE
        archive != installed -> Result.ARCHIVE_UNTRUSTED
        else -> Result.MATCH
    }
}
