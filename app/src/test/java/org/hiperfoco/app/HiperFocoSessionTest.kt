package org.hiperfoco.app

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HiperFocoSessionTest {
    @Test
    fun keepsReminderUntilDismissedAndStartsEachSessionFromZero() {
        val model = HiperFocoViewModel(ApplicationProvider.getApplicationContext<Application>())
        val looper = shadowOf(Looper.getMainLooper())
        try {
            model.startSession()
            looper.idleFor(Duration.ofMinutes(15))
            assertEquals(900L, model.timerSeconds.value)
            assertTrue(model.breakReminder.value)

            looper.idleFor(Duration.ofSeconds(2))
            assertTrue(model.breakReminder.value)
            model.dismissBreakReminder()
            assertFalse(model.breakReminder.value)

            model.stopTimer()
            looper.idleFor(Duration.ofSeconds(3))
            assertEquals(902L, model.timerSeconds.value)

            model.startSession()
            assertEquals(0L, model.timerSeconds.value)
            assertFalse(model.breakReminder.value)
            looper.idleFor(Duration.ofSeconds(1))
            assertEquals(1L, model.timerSeconds.value)
        } finally {
            model.resetTimer()
        }
    }
}
