package com.recthor.torchplayer.core.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.core.refresh.AutoRefresher
import com.recthor.torchplayer.core.reminders.ProgramReminder
import com.recthor.torchplayer.core.reminders.ReminderStore
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.playback.SleepTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ViewerAndReminderStoresTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `viewers persist and the main viewer can never be a kid or removed`() {
        val store = UserProfileStore(context)
        assertEquals(listOf(UserProfileStore.MAIN_USER_ID), store.profiles.value.map { it.id })
        val kid = store.add("Ece", 3, isKid = true)
        store.setActive(kid.id)
        assertTrue(store.activeIsKid.value)

        val reloaded = UserProfileStore(context)
        assertEquals(kid.id, reloaded.activeId.value)
        assertTrue(reloaded.activeIsKid.value)
        reloaded.update(reloaded.profiles.value.first().copy(isKid = true))
        assertFalse(reloaded.profiles.value.first().isKid)
        reloaded.remove(UserProfileStore.MAIN_USER_ID)
        assertEquals(2, reloaded.profiles.value.size)

        reloaded.remove(kid.id)
        assertEquals(UserProfileStore.MAIN_USER_ID, reloaded.activeId.value)
        assertFalse(reloaded.activeIsKid.value)
    }

    @Test
    fun `category choices are kept per viewer`() {
        val viewer = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val store = CategoryPreferencesStore(context, viewer)
        store.setHidden(1, ContentType.LIVE, "spor", true)
        viewer.value = 2
        assertTrue(store.hiddenNow(1, ContentType.LIVE).isEmpty())
        store.setPinned(1, ContentType.LIVE, "haber", true)
        viewer.value = 0
        assertEquals(setOf("spor"), store.hiddenNow(1, ContentType.LIVE))
        assertTrue(store.pinnedNow(1, ContentType.LIVE).isEmpty())
    }

    @Test
    fun `reminders are stored sorted and pruned after they end`() {
        val store = ReminderStore(context)
        val later = ProgramReminder(1, "XTREAM", 10, "Kanal", "Film", 5_000, 6_000)
        val sooner = later.copy(title = "Haber", startMs = 1_000, endMs = 2_000)
        store.add(later)
        store.add(sooner)
        assertEquals(listOf("Haber", "Film"), ReminderStore(context).reminders.value.map { it.title })
        assertTrue(store.isSet(later.key))
        store.prune(nowMs = 3_000)
        assertEquals(listOf("Film"), store.reminders.value.map { it.title })
        store.remove(later.key)
        assertNull(store.find(later.key))
    }

    @Test
    fun `app settings only accept offered values`() {
        val settings = AppSettingsStore(context)
        assertTrue(settings.autoRefresh.value)
        settings.setAutoRefreshHours(24)
        settings.setReminderLeadMinutes(10)
        val reloaded = AppSettingsStore(context)
        assertEquals(24, reloaded.autoRefreshHours.value)
        assertEquals(10, reloaded.reminderLeadMinutes.value)
        assertTrue(runCatching { settings.setAutoRefreshHours(5) }.isFailure)
    }

    @Test
    fun `auto refresh is due when never synced or older than the interval`() {
        val hour = 3_600_000L
        assertTrue(AutoRefresher.isDue(null, 10 * hour, 6 * hour))
        assertTrue(AutoRefresher.isDue(2 * hour, 9 * hour, 6 * hour))
        assertFalse(AutoRefresher.isDue(5 * hour, 9 * hour, 6 * hour))
    }

    @Test
    fun `sleep timer counts down and fires once`() = kotlinx.coroutines.runBlocking {
        var now = 1_000_000L
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        val timer = SleepTimer(scope) { now }
        timer.start(1)
        kotlinx.coroutines.delay(100)
        assertEquals(60_000L, timer.remainingMs.value)
        now += 61_000L
        kotlinx.coroutines.withTimeout(3_000) { while (timer.expired.value == 0) kotlinx.coroutines.delay(20) }
        assertEquals(1, timer.expired.value)
        assertNull(timer.endsAt.value)

        timer.start(1)
        timer.cancel()
        now += 120_000L
        kotlinx.coroutines.delay(1_200)
        assertEquals(1, timer.expired.value)
        assertNull(timer.remainingMs.value)
    }
}
