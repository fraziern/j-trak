package dev.jtrack.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/** The app's benchmark build: its own application ID, so the app you play with is left alone. */
internal const val PACKAGE = "net.nickfrazier.jtrak.benchmark"
private const val WAIT_MS = 20_000L

internal fun MacrobenchmarkScope.allowCamera() {
    device.executeShellCommand("pm grant $PACKAGE android.permission.CAMERA")
}

private fun MacrobenchmarkScope.find(what: BySelector): UiObject2 =
    checkNotNull(device.wait(Until.findObject(what), WAIT_MS)) { "not on the screen: $what" }

/** Starts the app and waits for the controls, which show with the first camera picture. */
internal fun MacrobenchmarkScope.openWithCamera() {
    startActivityAndWait()
    find(By.desc("Start"))
}

/** Edit targets on and off makes the default targets, so a round can start with nobody juggling. */
internal fun MacrobenchmarkScope.makeTargets() {
    find(By.desc("Edit targets")).click()
    device.waitForIdle()
    find(By.desc("Edit targets")).click()
}

/** The countdown and [sec] seconds of an untimed or longer round, then Stop. */
internal fun MacrobenchmarkScope.playRound(sec: Int) {
    find(By.desc("Start")).click()
    find(By.textEndsWith(" pts"))
    Thread.sleep(sec * 1000L)
    // A detector that does not run (R8 took something the native code needs) shows as an error on the picture.
    check(!device.hasObject(By.textStartsWith("error:"))) { "the app reports an error" }
    find(By.desc("Stop")).click()
}
