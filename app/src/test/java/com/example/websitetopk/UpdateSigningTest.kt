package com.example.websitetopk

import org.junit.Test
import org.junit.Assert.assertEquals

class UpdateSigningTest {
    private val trusted=setOf(UpdateSigning.PIN)
    private val untrusted=setOf("not-the-official-certificate")
    @Test fun acceptsOnlyMatchingPermanentSigner() {
        assertEquals(UpdateSigning.Result.MATCH,UpdateSigning.validate(trusted,trusted))
        assertEquals(UpdateSigning.Result.INSTALLED_UNTRUSTED,UpdateSigning.validate(untrusted,untrusted))
        assertEquals(UpdateSigning.Result.ARCHIVE_UNTRUSTED,UpdateSigning.validate(trusted,untrusted))
        assertEquals(UpdateSigning.Result.ARCHIVE_UNTRUSTED,UpdateSigning.validate(trusted,trusted+untrusted))
    }
    @Test fun missingCertificatesAreNotMismatchesOrSuccesses() {
        assertEquals(UpdateSigning.Result.INSTALLED_UNAVAILABLE,UpdateSigning.validate(emptySet(),trusted))
        assertEquals(UpdateSigning.Result.ARCHIVE_UNAVAILABLE,UpdateSigning.validate(trusted,emptySet()))
    }
    @Test fun hashesCertificateBytesConsistently() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",UpdateSigning.sha256("abc".toByteArray()))
    }
}
