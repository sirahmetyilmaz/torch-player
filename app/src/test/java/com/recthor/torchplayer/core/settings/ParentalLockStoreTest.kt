package com.recthor.torchplayer.core.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ParentalLockStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `pin is verified across instances and can be removed`() {
        val store = ParentalLockStore(context)
        assertFalse(store.hasPin.value)
        assertTrue("no pin means nothing to check", store.verify("0000"))

        store.setPin("4821")
        val reloaded = ParentalLockStore(context)
        assertTrue(reloaded.hasPin.value)
        assertTrue(reloaded.verify("4821"))
        assertFalse(reloaded.verify("1234"))
        assertFalse(
            "only a hash is stored",
            context.getSharedPreferences("parental_lock", Context.MODE_PRIVATE).all.values.any { it == "4821" },
        )

        reloaded.clearPin()
        assertFalse(ParentalLockStore(context).hasPin.value)
    }

    @Test
    fun `only four digit pins are valid`() {
        assertTrue(ParentalLockStore.isValidPin("0007"))
        assertFalse(ParentalLockStore.isValidPin("123"))
        assertFalse(ParentalLockStore.isValidPin("12a4"))
        assertFalse(ParentalLockStore.isValidPin("12345"))
    }
}
