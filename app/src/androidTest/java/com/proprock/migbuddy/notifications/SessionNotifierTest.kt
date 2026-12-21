package com.proprock.migbuddy.notifications

import android.app.Notification
import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionNotifierTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val notifier = SessionNotifier(context)
    private val session = ActiveSession(SessionToken("notification-test"), AlertChoices(true, true, null))

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Test fun startingStatesDoNotClaimMonitoring() {
        for (state in listOf(SessionState.Countdown(session, 5, 5), SessionState.Registering(session))) {
            val notification = notifier.build(state)
            assertEquals("Starting monitoring…", notification.text())
            assertEquals("session", notification.channelId)
            assertEquals(listOf("Stop"), notification.actions.map { it.title.toString() })
        }
    }

    @Test fun monitoringNotificationHasStop() {
        val notification = notifier.build(SessionState.Monitoring(session, 0))
        assertTrue(notification.text().startsWith("Monitoring your movement."))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("Stop", notification.actions.single().title.toString())
        assertEquals(stopIntent(context, session.token), notification.actions.single().actionIntent)
    }

    @Test fun reminderUsesTheSpecifiedTextOnASilentHighImportanceChannel() {
        val notification = notifier.build(SessionState.Alerting(session, TransitionEvent(TransitionKind.WALKING_ENTER, 2)))
        assertEquals("You have left public transport. Remember to close your ticket in MigAppka.", notification.text())
        assertEquals("reminder", notification.channelId)
        assertEquals("Stop", notification.actions.single().title.toString())
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel("reminder")
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNull(channel.sound)
        assertEquals(false, channel.shouldVibrate())
    }

    @Test fun stopIntentsAreSessionSpecific() {
        assertTrue(stopIntent(context, SessionToken("a")) != stopIntent(context, SessionToken("b")))
    }
}
