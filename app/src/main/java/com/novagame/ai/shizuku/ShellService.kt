package com.novagame.ai.shizuku

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Berjalan di proses terpisah milik Shizuku (uid shell). Hanya dipakai membaca statistik
 * sistem (dumpsys, /proc, /sys). NOVA tidak menyentuh memori atau file game.
 */
class ShellService : IShellService.Stub() {

    private val executor = Executors.newCachedThreadPool()

    override fun destroy() {
        executor.shutdownNow()
        System.exit(0)
    }

    override fun run(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val reader = executor.submit<String> {
                process.inputStream.bufferedReader().use { it.readText() }
            }
            try {
                reader.get(5, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                process.destroy()
                ""
            } finally {
                process.destroy()
            }
        } catch (e: Exception) {
            ""
        }
    }
}
