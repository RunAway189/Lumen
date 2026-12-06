package dev.odinportal.lumen.home.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreCrossfadeTest {
    @Test
    fun theStoreAndItsGamePagesCrossfade() {
        assertTrue(storeCrossfade(Destination.Store, Destination.StoreGame("steam", "1")))
        assertTrue(storeCrossfade(Destination.StoreGame("steam", "1"), Destination.Store))
        assertTrue(storeCrossfade(Destination.StoreGame("steam", "1"), Destination.StoreGame("steam", "2")))
        assertTrue("the first currency pick opens the Store", storeCrossfade(Destination.StoreCurrency, Destination.Store))
    }

    @Test
    fun everythingElseSlides() {
        assertFalse(storeCrossfade(Destination.Home, Destination.Store))
        assertFalse(storeCrossfade(Destination.Store, Destination.StoreCurrency))
        assertFalse(storeCrossfade(Destination.Store, Destination.StoreApps))
        assertFalse(storeCrossfade(Destination.Store, Destination.Home))
    }
}
