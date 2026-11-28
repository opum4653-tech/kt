package com.google.android.ext.syshelper

import java.io.BufferedReader
import java.io.InputStreamReader

object KpmNative {
    init {
        System.loadLibrary("nin_jni")
    }

    @JvmStatic external fun nativeTestKpm(): Int
    @JvmStatic external fun nativeGetPid(pkg: String): Int
    @JvmStatic external fun nativeReadBuf(pid: Int, addr: Long, outBuf: ByteArray, size: Int): Boolean
    @JvmStatic external fun nativeReadLong(pid: Int, addr: Long): Long
    @JvmStatic external fun nativeReadInt(pid: Int, addr: Long): Int
    @JvmStatic external fun nativeReadByte(pid: Int, addr: Long): Int
    @JvmStatic external fun nativeWriteFloats(pid: Int, addr: Long, values: FloatArray): Boolean

    fun isValidPtr(ptr: Long): Boolean = ptr > 0x10000L && ptr < 0x0000FFFFFFFFFFFFL

    fun resolveModuleBase(pid: Int, moduleName: String): Long {
        if (pid <= 0) return 0L
        return try {
            val cmd = "grep -m 1 '$moduleName' /proc/$pid/maps"
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            val line = reader.readLine()
            reader.close()
            proc.waitFor()
            if (line.isNullOrBlank()) return 0L
            val dash = line.indexOf('-')
            if (dash <= 0) return 0L
            line.substring(0, dash).trim().toLong(16)
        } catch (_: Exception) {
            0L
        }
    }

    fun applyLogShield(enable: Boolean): Boolean {
        return try {
            val cmd = if (enable) {
                """
                UID=$(awk '/^com\.dts\.freefiremax[[:space:]]/{print $2; exit}' /data/system/packages.list)
                [ -z "${'$'}UID" ] && exit 1
                echo "${'$'}UID" > /data/local/tmp/.ff_uid
                iptables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j SYS_NET_FILTER 2>/dev/null || true
                iptables -N SYS_NET_FILTER 2>/dev/null || true
                iptables -F SYS_NET_FILTER
                for d in crashsight.qq.com h.crashsight.qq.com bugly.qq.com android.bugly.qq.com tpns.qq.com sdk.tpns.qq.com beacons.gvt2.com app-measurement.com firebaselogging.googleapis.com crashlyticsreports-pa.googleapis.com log-sdk.garena.com dl.dir.freefiremobile.com; do
                    iptables -A SYS_NET_FILTER -m string --string "${'$'}d" --algo bm -j DROP 2>/dev/null
                done
                iptables -A SYS_NET_FILTER -j RETURN
                iptables -I OUTPUT 1 -m owner --uid-owner "${'$'}UID" -j SYS_NET_FILTER
                """.trimIndent()
            } else {
                """
                UID=$(cat /data/local/tmp/.ff_uid 2>/dev/null)
                [ -n "${'$'}UID" ] && iptables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j SYS_NET_FILTER 2>/dev/null || true
                iptables -F SYS_NET_FILTER 2>/dev/null || true
                iptables -X SYS_NET_FILTER 2>/dev/null || true
                """.trimIndent()
            }
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            proc.waitFor() == 0 && enable
        } catch (_: Exception) {
            false
        }
    }

    fun resetGuestAccount() {
        try {
            val cmd = """
                am force-stop com.dts.freefiremax 2>/dev/null
                rm -f /sdcard/com.garena.msdk/guest100067.dat 2>/dev/null
                rm -f /storage/emulated/0/com.garena.msdk/guest100067.dat 2>/dev/null
                rm -f /data/data/com.dts.freefiremax/shared_prefs/com.garena.msdk*.xml 2>/dev/null
                rm -f /data/user/0/com.dts.freefiremax/shared_prefs/com.garena.msdk*.xml 2>/dev/null
            """.trimIndent()
            Runtime.getRuntime().exec(arrayOf("su", "-c", cmd)).waitFor()
        } catch (_: Exception) {
        }
    }
}
