package com.hypercat.ai.rear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RearCallerVerifierTest {
    @Test fun acceptsOnlyKnownXiaomiRearScreenHosts() {
        assertTrue(RearCallerVerifier.isTrustedPackageName("com.android.thememanager"))
        assertTrue(RearCallerVerifier.isTrustedPackageName("com.xiaomi.subscreencenter"))
    }

    @Test fun rejectsOtherPackagesEvenWhenTheyClaimToBeSystemCallers() {
        assertFalse(RearCallerVerifier.isTrustedPackageName("com.example.fake.subscreencenter"))
        assertFalse(RearCallerVerifier.isTrustedPackageName("com.android.settings"))
        assertFalse(RearCallerVerifier.isTrustedPackageName("com.hypercat.ai"))
    }
}
