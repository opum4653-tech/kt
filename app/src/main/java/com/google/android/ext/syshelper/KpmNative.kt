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
    @JvmStatic external fun nativeEvalTransform(pid: Int, matrices: Long, indices: Long, index: Int, outPos: FloatArray): Boolean

    fun isValidPtr(ptr: Long): Boolean = ptr > 0x10000L && ptr < 0x0000FFFFFFFFFFFFL

    fun resolvePidSu(pkg: String): Int {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "ps -A -o PID,NAME 2>/dev/null || ps -A"))
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            var found = -1
            while (true) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (!trimmed.endsWith(" $pkg") && !trimmed.endsWith("\t$pkg")) continue
                val parts = trimmed.split(' ', '\t')
                for (part in parts) {
                    if (part.isEmpty()) continue
                    val p = part.toIntOrNull()
                    if (p != null && p > 0) {
                        found = p
                        break
                    }
                }
                if (found > 0) break
            }
            reader.close()
            proc.waitFor()
            found
        } catch (_: Exception) {
            -1
        }
    }

    fun resolveModuleBase(pid: Int, moduleName: String): Long {
        if (pid <= 0) return 0L
        return try {
            val cmd = "grep '$moduleName' /proc/$pid/maps"
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            val allLines = reader.readLines()
            reader.close()
            proc.waitFor()

            val elfCands = ArrayList<Long>()
            var firstMatch = 0L
            for (line in allLines) {
                val dash = line.indexOf('-')
                if (dash <= 0) continue
                val start = line.substring(0, dash).trim().toLongOrNull(16) ?: continue
                if (firstMatch == 0L) firstMatch = start
                if (!line.contains(" r") || !line.contains("p ")) continue
                val magic = nativeReadInt(pid, start)
                if (magic == 0x464C457F && !elfCands.contains(start)) {
                    elfCands.add(start)
                }
            }

            for (cand in elfCands) {
                val gf1 = nativeReadLong(pid, cand + Offsets.Base.GAME_FACADE)
                if (gf1 > 0x10000000L) return cand
                val gf2 = nativeReadLong(pid, cand + Offsets.Base.GAME_FACADE_ALT)
                if (gf2 > 0x10000000L) return cand
            }
            if (elfCands.isNotEmpty()) return elfCands[0]
            firstMatch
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
}
