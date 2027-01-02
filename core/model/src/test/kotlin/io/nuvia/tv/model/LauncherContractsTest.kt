package io.nuvia.tv.model

import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertFailsWith

class LauncherContractsTest {
    @Test fun activitiesInSamePackageHaveDistinctIdentity() {
        assertNotEquals(AppId("example.app", "example.app.A"), AppId("example.app", "example.app.B"))
    }
    @Test fun blankPackageRejected() {
        assertFailsWith<IllegalArgumentException> { AppId("", "Activity") }
    }
    @Test fun emptyCatalogIsNotFailure() {
        val empty: CatalogSnapshot = CatalogSnapshot.Ready(emptyList())
        val failure: CatalogSnapshot = CatalogSnapshot.Unavailable(CatalogFailure.ACCESS_DENIED)
        assertNotEquals(empty, failure)
    }
}
