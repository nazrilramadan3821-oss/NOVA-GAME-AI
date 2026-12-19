package com.novagame.ai.access

import com.novagame.ai.shizuku.ShizukuState
import org.junit.Assert.assertEquals
import org.junit.Test

class DumpActivatorTest {

    @Test
    fun alreadyGrantedIsDoneWhateverShizukuSays() {
        ShizukuState.values().forEach {
            assertEquals(DumpActivator.Step.DONE, DumpActivator.nextStep(true, it))
        }
    }

    @Test
    fun walksThroughShizukuSetupInOrder() {
        assertEquals(DumpActivator.Step.INSTALL_SHIZUKU, DumpActivator.nextStep(false, ShizukuState.NOT_INSTALLED))
        assertEquals(DumpActivator.Step.START_SHIZUKU, DumpActivator.nextStep(false, ShizukuState.NOT_RUNNING))
        assertEquals(DumpActivator.Step.GRANT_SHIZUKU, DumpActivator.nextStep(false, ShizukuState.NO_PERMISSION))
        assertEquals(DumpActivator.Step.WAIT, DumpActivator.nextStep(false, ShizukuState.CONNECTING))
        assertEquals(DumpActivator.Step.READY_TO_GRANT, DumpActivator.nextStep(false, ShizukuState.READY))
    }

    @Test
    fun grantCommandTargetsOwnPackageAndDump() {
        assertEquals(
            "pm grant com.novagame.ai android.permission.DUMP",
            DumpActivator.grantCommand("com.novagame.ai")
        )
    }
}
