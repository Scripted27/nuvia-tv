package io.nuvia.tv.feature.provisioning

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProvisioningHardeningTest {
    @Test fun consentBoundToDeviceAndOperation() {
        val c = BoundConsent("mibox", OperationKind.INSTALL_ASSISTED, listOf("install"), 1000)
        assertTrue(ProvisioningHardening.consentValid(c, "mibox", OperationKind.INSTALL_ASSISTED, true, 500))
        assertFalse(ProvisioningHardening.consentValid(c, "tv", OperationKind.INSTALL_ASSISTED, true, 500))
        assertFalse(ProvisioningHardening.consentValid(c, "mibox", OperationKind.REVOKE, true, 500))
        assertFalse(ProvisioningHardening.consentValid(c, "mibox", OperationKind.INSTALL_ASSISTED, true, 1500))
    }
    @Test fun defaultDenyPackages() {
        assertTrue(ProvisioningHardening.mayTouchStrict("io.nuvia.tv"))
        assertFalse(ProvisioningHardening.mayTouchStrict("com.example.app"))
        assertFalse(ProvisioningHardening.mayTouchStrict("com.xiaomi.tv"))
    }
    @Test fun targetValidation() {
        assertTrue(ProvisioningHardening.validTarget("io.nuvia.tv"))
        assertFalse(ProvisioningHardening.validTarget("pas un package"))
        assertFalse(ProvisioningHardening.validTarget(""))
    }
}
