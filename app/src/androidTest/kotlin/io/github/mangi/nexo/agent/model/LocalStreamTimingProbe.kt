package io.github.mangi.nexo.agent.model

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Debug
import java.security.MessageDigest

class LocalStreamTimingProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val report = Bundle()
        try {
            val input = listOf("<thi", "nk>", "正在", "核算", " 42", " 项。", "</th", "ink>", "结果", "为 ", "123", "。", "<", "5", "\n")
            val trace = StringBuilder()
            val example = LocalThinkingStreamSplitter { kind, delta ->
                trace.append(kind.name).append(':').append(delta.length).append(':').append(delta)
            }
            input.forEach(example::accept)
            example.finish()
            val digest = MessageDigest.getInstance("SHA-256").digest(trace.toString().toByteArray())
            report.putString("trace_sha256", digest.joinToString("") { "%02x".format(it) })
            var length = 0
            fun measure(): Long {
                val splitter = LocalThinkingStreamSplitter { _, delta -> length += delta.length }
                val start = Debug.threadCpuTimeNanos()
                repeat(1_000) { input.forEach(splitter::accept) }
                splitter.finish()
                return Debug.threadCpuTimeNanos() - start
            }
            repeat(4) { measure() }
            val samples = List(9) { measure() }
            report.putString("samples_cpu_ns", samples.joinToString(","))
            report.putLong("median_cpu_ns", samples.sorted()[samples.size / 2])
            report.putInt("chunks_per_sample", input.size * 1_000)
            report.putInt("total_emitted_chars", length)
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("error", android.util.Log.getStackTraceString(failure))
            finish(Activity.RESULT_CANCELED, report)
        }
    }
}
