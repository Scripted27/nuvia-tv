package io.nuvia.tv.feature.provisioning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProvisioningOperationsTest {
    @Test fun consentNeedsAcceptanceScopeAndTime() {
        val req = ConsentRequest(listOf("install"), "MiBox", 1000, deviceId = "mibox", operation = OperationKind.INSTALL_ASSISTED)
        assertTrue(ConsentRequestPolicy.valid(req, true, 500))
        assertFalse(ConsentRequestPolicy.valid(req, false, 500))
        assertFalse(ConsentRequestPolicy.valid(req, true, 1500))
        assertFalse(ConsentRequestPolicy.valid(req.copy(scope = emptyList()), true, 500))
    }
    @Test fun refusalKeepsClassicMode() {
        val r = ConsentRequestPolicy.refusalRecord("MiBox", 42)
        assertEquals(OperationOutcome.REFUSED_BY_USER, r.outcome)
    }
    @Test fun onlyVerifiedJustifiedPermissionsUsable() {
        val checks = listOf(
            PermissionCheck("A", true, "besoin prouvé", "classique"),
            PermissionCheck("B", false, "besoin", "classique"),
            PermissionCheck("C", true, "", "classique"))
        assertEquals(listOf("A"), PermissionVerifier.usable(checks).map { it.name })
        assertEquals(listOf("B"), PermissionVerifier.missing(checks).map { it.name })
    }
    @Test fun manufacturerComponentsProtected() {
        assertFalse(PreservationPolicy.mayTouch("com.xiaomi.tv"))
        assertFalse(PreservationPolicy.mayTouch("com.hikeen.menu"))
        assertTrue(PreservationPolicy.mayTouch("io.nuvia.tv"))
    }
    @Test fun journalReportBounded() {
        val j = OperationJournal(2)
        repeat(3) { j.add(OperationRecord(OperationKind.DETECT, "MiBox",
            OperationOutcome.SUCCESS, "ok", it.toLong())) }
        assertEquals(2, j.all().size); assertEquals(2, j.report().size)
    }
}
