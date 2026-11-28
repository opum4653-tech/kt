package com.google.android.ext.syshelper

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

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

    fun resolvePidSu(pkg: String): Int {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "pidof $pkg"))
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            val line = reader.readLine()?.trim()
            reader.close()
            proc.waitFor()
            if (line.isNullOrBlank()) return -1
            line.split(' ')[0].toIntOrNull() ?: -1
        } catch (_: Exception) {
            -1
        }
    }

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

    private val logShieldDomains = arrayOf(
        "bdnetwork.ggpolarbear.com",
        "bdnetwork.ggblueshark.com",
        "bdevent.ggpolarbear.com",
        "jncgkt.inapps.appsflyersdk.com",
        "jncgkt.launches.appsflyersdk.com",
        "firebase-settings.crashlytics.com",
        "crashlyticsreports-pa.googleapis.com",
        "firebaselogging-pa.googleapis.com",
        "firebaselogging.googleapis.com",
        "app-measurement.com",
        "aaid.umeng.com",
        "ulogs.umeng.com"
    )

    fun applyLogShield(enable: Boolean): Boolean {
        return try {
            val cmd = if (enable) {
                val v4 = LinkedHashSet<String>()
                val v6 = LinkedHashSet<String>()
                for (dom in logShieldDomains) {
                    try {
                        for (addr in InetAddress.getAllByName(dom)) {
                            val host = addr.hostAddress ?: continue
                            when (addr) {
                                is Inet4Address -> v4.add(host)
                                is Inet6Address -> v6.add(host.substringBefore('%'))
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                val v4Rules = v4.joinToString("\n") { "iptables -A NIN_LOG_SHIELD -d $it -j DROP 2>/dev/null" }
                val v6Rules = v6.joinToString("\n") { "ip6tables -A NIN_LOG_SHIELD -d $it -j DROP 2>/dev/null" }
                """
                UID=$(awk '/^com\.dts\.freefiremax[[:space:]]/{print $2; exit}' /data/system/packages.list)
                [ -z "${'$'}UID" ] && exit 1
                echo "${'$'}UID" > /data/local/tmp/.ff_uid
                iptables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD 2>/dev/null || true
                iptables -N NIN_LOG_SHIELD 2>/dev/null || true
                iptables -F NIN_LOG_SHIELD
                $v4Rules
                iptables -A NIN_LOG_SHIELD -j RETURN
                iptables -I OUTPUT 1 -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD
                ip6tables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD 2>/dev/null || true
                ip6tables -N NIN_LOG_SHIELD 2>/dev/null || true
                ip6tables -F NIN_LOG_SHIELD
                $v6Rules
                ip6tables -A NIN_LOG_SHIELD -j RETURN
                ip6tables -I OUTPUT 1 -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD 2>/dev/null || true
                """.trimIndent()
            } else {
                """
                UID=$(cat /data/local/tmp/.ff_uid 2>/dev/null)
                [ -n "${'$'}UID" ] && iptables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD 2>/dev/null || true
                [ -n "${'$'}UID" ] && ip6tables -D OUTPUT -m owner --uid-owner "${'$'}UID" -j NIN_LOG_SHIELD 2>/dev/null || true
                iptables -F NIN_LOG_SHIELD 2>/dev/null || true
                iptables -X NIN_LOG_SHIELD 2>/dev/null || true
                ip6tables -F NIN_LOG_SHIELD 2>/dev/null || true
                ip6tables -X NIN_LOG_SHIELD 2>/dev/null || true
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
