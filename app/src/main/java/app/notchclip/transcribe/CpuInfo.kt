package app.notchclip.transcribe

import java.io.File

object CpuInfo {
    /**
     * Number of threads for whisper.cpp: the count of "performance" cores (max frequency
     * at least 80% of the fastest core), clamped to 2..4. Using efficiency cores as well
     * usually slows whisper down on big.LITTLE phones.
     */
    fun whisperThreads(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until cores).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }
        val perf = if (freqs.size == cores && freqs.isNotEmpty()) {
            val max = freqs.max()
            freqs.count { it >= max * 0.8 }.coerceAtLeast(2)
        } else {
            cores / 2
        }
        return perf.coerceIn(2, 4)
    }
}
