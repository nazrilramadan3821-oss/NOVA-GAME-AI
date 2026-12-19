package com.novagame.ai.access

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DumpAccessTest {

    @Test
    fun allowsOnlyTheDumpsysCommandsNovaUses() {
        assertTrue(DumpAccess.isAllowed("dumpsys window | grep mCurrentFocus"))
        assertTrue(DumpAccess.isAllowed("dumpsys SurfaceFlinger --list"))
        assertTrue(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -enable"))
        assertTrue(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -disable"))
        assertTrue(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -dump -maxlayers 30"))
        assertTrue(DumpAccess.isAllowed("dumpsys SurfaceFlinger --list | grep 'com.dts.freefireth'"))
        assertTrue(
            DumpAccess.isAllowed("dumpsys SurfaceFlinger --latency 'SurfaceView[com.x/com.x.Main](BLAST)#0'")
        )
    }

    @Test
    fun rejectsEverythingElse() {
        assertFalse(DumpAccess.isAllowed("cat /proc/stat"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -enable; id"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -dump -maxlayers 30 && id"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --timestats -clear"))
        assertFalse(DumpAccess.isAllowed("head -n 1 /proc/stat"))
        assertFalse(DumpAccess.isAllowed("dumpsys battery"))
        assertFalse(DumpAccess.isAllowed("dumpsys window; rm -rf /sdcard"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --list && id"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --list | grep 'a; id'"))
        assertFalse(DumpAccess.isAllowed("dumpsys SurfaceFlinger --latency 'a' ; id"))
        assertFalse(DumpAccess.isAllowed(""))
    }

    @Test
    fun grantCommandTargetsNovaPackage() {
        assertTrue(DumpAccess.GRANT_COMMAND.endsWith("com.novagame.ai android.permission.DUMP"))
    }
}
