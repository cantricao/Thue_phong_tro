package com.example.caotri.mapapplication

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationDisclosureTest {

    @Test
    fun showsRoutingDisclosureWhenPermissionGrantedWithoutPriorDisclosure() {
        assertTrue(
            MapsActivity.shouldShowRoutingDisclosure(
                hasPermission = true,
                disclosureAccepted = false
            )
        )
    }

    @Test
    fun skipsRoutingDisclosureWhenAlreadyAccepted() {
        assertFalse(
            MapsActivity.shouldShowRoutingDisclosure(
                hasPermission = true,
                disclosureAccepted = true
            )
        )
    }

    @Test
    fun skipsRoutingDisclosureWhenPermissionNotYetGranted() {
        assertFalse(
            MapsActivity.shouldShowRoutingDisclosure(
                hasPermission = false,
                disclosureAccepted = false
            )
        )
    }
}
