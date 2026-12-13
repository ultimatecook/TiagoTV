package com.tiagotv.androidtv

import android.app.ActivityManager
import android.content.Context

/** The device's memory, as the player's buffer and the pictures' size are chosen by it. */
object DeviceMemory {
    /** The RAM Android reports (895 MB on the M2e); Long.MAX_VALUE when it does not say. */
    fun totalBytes(context: Context): Long {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return Long.MAX_VALUE
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.totalMem.takeIf { it > 0 } ?: Long.MAX_VALUE
    }
}
