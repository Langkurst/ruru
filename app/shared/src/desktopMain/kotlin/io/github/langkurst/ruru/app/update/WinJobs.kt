package io.github.langkurst.ruru.app.update

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference

/** Diagnostics for the handover check: whether this process sits in a Windows job object, and what closing the job does. */
object WinJobs {
    private interface Kernel32Jobs : Library {
        fun GetCurrentProcess(): Pointer
        fun IsProcessInJob(process: Pointer, job: Pointer?, result: IntByReference): Boolean
        fun QueryInformationJobObject(job: Pointer?, infoClass: Int, info: Pointer, length: Int, returned: IntByReference?): Boolean
    }

    /** "not in a job object", or the job's limit flags (0x2000 is kill-on-close: everything in the job dies with its last handle). */
    fun report(): String = runCatching {
        val k = Native.load("kernel32", Kernel32Jobs::class.java)
        val inJob = IntByReference()
        k.IsProcessInJob(k.GetCurrentProcess(), null, inJob)
        if (inJob.value == 0) return@runCatching "not in a job object"
        val info = Memory(144)
        info.clear()
        if (!k.QueryInformationJobObject(null, 9, info, 144, null)) "in a job object (limits unreadable)"
        else "in a job object, limit flags 0x%x".format(info.getInt(16))
    }.getOrElse { "job check failed: ${it.message}" }
}
