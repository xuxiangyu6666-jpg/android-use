package dev.pegoku.androiduse.device

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class DesktopAccessTest {
    @Test fun lockedStartIsDeniedByDefault() = runBlocking {
        val policy = DesktopAccess({ true }, { false })
        assertFalse(policy.allowLocked)
        val result = runCatching { policy.monitor { error("must not start") } }
        assertTrue(result.exceptionOrNull() is DesktopStopped)
    }

    @Test fun lockInterruptsAnOngoingWait() = runBlocking {
        var locked = false
        val policy = DesktopAccess({ locked }, { false })
        val result = runCatching {
            withTimeout(3000) {
                policy.monitor {
                    locked = true
                    awaitCancellation()
                }
            }
        }
        assertTrue(result.exceptionOrNull() is DesktopStopped)
    }

    @Test fun optInAllowsLockedTasksAndRevocationStopsThem() = runBlocking<Unit> {
        var enabled = true
        val policy = DesktopAccess({ true }, { enabled })
        assertTrue(policy.allowLocked)
        assertEquals(42, policy.monitor { 42 })
        enabled = false
        assertThrows(DesktopStopped::class.java) { policy.checkAccess() }
    }

    @Test fun enablingTheSwitchDoesNotUpgradeAnExistingDisplay() {
        var enabled = false
        var locked = false
        val policy = DesktopAccess({ locked }, { enabled })
        policy.checkAccess()
        enabled = true
        locked = true
        assertThrows(DesktopStopped::class.java) { policy.checkAccess() }
    }
}
