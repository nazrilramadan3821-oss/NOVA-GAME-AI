package com.novagame.ai.shizuku

import com.novagame.ai.monitor.ShellParsers
import com.novagame.ai.monitor.ShellSampler

/**
 * Laporan diagnostik FPS/CPU/GPU: menampilkan keluaran mentah tiap perintah supaya terlihat
 * bagian mana yang gagal di perangkat ini. Panggil dari thread latar belakang (ada jeda ~1,5 dtk).
 */
object Diagnostics {

    fun build(
        run: (String) -> String?,
        profilePackage: String?,
        ownPackage: String,
        refreshHz: Float?
    ): String {
        val out = StringBuilder()

        fun section(title: String, command: String, limit: Int = 700): String {
            val result = run(command)?.trim().orEmpty()
            out.appendLine("# $title")
            out.appendLine(if (result.isEmpty()) "(kosong / tidak terbaca)" else result.take(limit))
            out.appendLine()
            return result
        }

        section(
            "Perangkat",
            "getprop ro.product.model; getprop ro.build.version.release; getprop ro.build.version.sdk; " +
                "getprop ro.board.platform; getprop ro.hardware"
        )
        out.appendLine("# Refresh rate layar (BUKAN FPS game)")
        out.appendLine(refreshHz?.let { "${Math.round(it)} Hz" } ?: "tidak terbaca")
        out.appendLine()

        section("CPU (/proc/stat)", "head -n 1 /proc/stat")
        val gpu = section("GPU: file sensor yang terbaca", ShellSampler.GPU_COMMAND)
        out.appendLine("# GPU: persen yang dikenali")
        out.appendLine(ShellParsers.parseGpuPercent(gpu)?.let { "$it%" } ?: "tidak ada (format belum dikenal / tidak terbaca)")
        out.appendLine()
        section(
            "GPU: pencarian file kandidat",
            "for f in \$(find -L /sys/class /sys/kernel /sys/devices/platform -maxdepth 4 " +
                "\\( -iname '*gpu*util*' -o -iname '*gpu*busy*' -o -iname '*gpu*load*' -o -iname 'utili*ation' " +
                "-o -iname '*gpu_loading*' \\) 2>/dev/null | head -n 15); do echo \"== \$f\"; " +
                "cat \"\$f\" 2>/dev/null | head -n 3; done",
            limit = 900
        )
        section("Node MediaTek GED", "ls /sys/kernel/ged/hal 2>&1 | head -n 30")
        section("Daftar devfreq", "ls /sys/class/devfreq 2>&1 | head -n 20")

        val focus = section("Fokus layar", ShellSampler.FOCUS_COMMAND)
        val pkg = profilePackage
            ?: ShellParsers.parseFocusedPackage(focus)?.takeIf { it != ownPackage }
        if (pkg == null) {
            out.appendLine("# FPS: buka game dulu (atau pilih profil dengan package ID), lalu jalankan lagi.")
            return out.toString()
        }
        out.appendLine("# Paket target: $pkg")
        out.appendLine()

        val list = section("Layer SurfaceFlinger milik $pkg", "${ShellSampler.LIST_COMMAND} | grep '$pkg'")
        val candidates = ShellParsers.pickLayerCandidates(run(ShellSampler.LIST_COMMAND).orEmpty(), pkg)
        if (candidates.isEmpty()) {
            out.appendLine("# FPS: tidak ada layer untuk $pkg. Pastikan game sedang tampil di layar.")
        }
        for (name in candidates.filter { !it.contains('\'') }.take(2)) {
            val latency = run("dumpsys SurfaceFlinger --latency '$name'").orEmpty()
            val fps = ShellParsers.parseFpsFromLatency(latency)
            out.appendLine("# --latency '$name'")
            out.appendLine(latency.lineSequence().take(5).joinToString("\n").ifEmpty { "(kosong)" })
            out.appendLine("=> FPS: " + (fps?.let { "${Math.round(it)} (perkiraan)" } ?: "tidak terbaca"))
            out.appendLine()
        }

        // timestats: dua pembacaan berjarak ~1,5 detik
        run(ShellSampler.TIMESTATS_ENABLE)
        val first = run(ShellSampler.TIMESTATS_DUMP).orEmpty()
        val t1 = System.currentTimeMillis()
        Thread.sleep(1500)
        val second = run(ShellSampler.TIMESTATS_DUMP).orEmpty()
        val seconds = (System.currentTimeMillis() - t1) / 1000f
        run(ShellSampler.TIMESTATS_DISABLE)

        val a = ShellParsers.parseTimeStats(first).filterKeys { it.contains(pkg) }
        val b = ShellParsers.parseTimeStats(second).filterKeys { it.contains(pkg) }
        out.appendLine("# timestats (layer cocok: ${b.size})")
        if (b.isEmpty()) {
            out.appendLine(second.lineSequence().take(12).joinToString("\n").ifEmpty { "(kosong)" })
        }
        var best = 0f
        for ((name, frames) in b) {
            val before = a[name] ?: continue
            if (frames > before) best = maxOf(best, (frames - before) / seconds)
        }
        out.appendLine("=> FPS: " + (if (best >= 1f) "${Math.round(best)} (perkiraan)" else "tidak terbaca"))
        out.appendLine()
        out.appendLine(
            "Jika semua metode FPS 'tidak terbaca', kirim laporan ini ke pengembang agar metode " +
                "yang cocok untuk HP ini bisa ditambahkan."
        )
        if (list.isEmpty()) out.appendLine("(daftar layer kosong)")
        return out.toString()
    }
}
