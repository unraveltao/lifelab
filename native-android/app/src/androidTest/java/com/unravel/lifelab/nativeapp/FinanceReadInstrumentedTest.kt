package com.unravel.lifelab.nativeapp

import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FinanceReadInstrumentedTest {
    @Test fun periodAndAccountChangesCannotRenderThePreviousResult() {
        val changes = mutableStateOf(0 to "December")
        val observed = LinkedBlockingQueue<String>()
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                activity.setContent {
                    val (balance, month) = changes.value
                    val expected = "$balance/$month"
                    FinanceRead(balance, month, source = { flowOf(expected) }) { value ->
                        SideEffect { observed.offer("$expected=$value") }
                    }
                }
            }
            for (next in listOf(0 to "December", 2000 to "December", 2000 to "January", 4480 to "December")) {
                screen.onActivity { changes.value = next }
                val key = next.first.toString() + "/" + next.second
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
                var received: String?
                do {
                    received = observed.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                } while (received != null && !received.startsWith("$key=") && System.nanoTime() < deadline)
                assertEquals("$key=$key", received)
            }
        }
    }
}
