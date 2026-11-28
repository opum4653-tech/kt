package com.google.android.ext.syshelper

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

class GameScraper(private val onFrame: (FrameState) -> Unit) {
    companion object {
        const val MAX_ENEMIES = 48
        private const val GAME_PKG = "com.dts.freefiremax"
        private const val SPAN_START = 0x70
        private const val SPAN_END = 0x860
        private const val SPAN_SIZE = SPAN_END - SPAN_START
    }

    class Enemy {
        var addr: Long = 0L
        var headX: Float = 0f; var headY: Float = 0f; var headZ: Float = 0f
        var toeX: Float = 0f;  var toeY: Float = 0f;  var toeZ: Float = 0f
        var distance: Float = 0f
        var hp: Int = 0
        var maxHp: Int = 200
        var isBot: Boolean = false
        var isKnocked: Boolean = false
        var isVisible: Boolean = true
        var hpValid: Boolean = false
        var name: String = ""
    }

    class FrameState {
        var inMatch: Boolean = false
        var localFiring: Boolean = false
        var localSighted: Boolean = false
        var localPlayer: Long = 0L
        val viewMatrix = FloatArray(16)
        val camPos = FloatArray(3)
        val curRot = FloatArray(4)
        var enemyCount: Int = 0
        val enemies = Array(MAX_ENEMIES) { Enemy() }
    }

    private val pool = arrayOf(FrameState(), FrameState())
    private var poolIdx = 0
    @Volatile var latestFrame: FrameState? = null
        private set

    @Volatile private var running = false
    private var worker: Thread? = null

    private var cachedPid = -1
    private var il2cppBase = 0L
    private var lastBaseAttemptMs = 0L
    private var lastIdleCheckMs = 0L
    private var lastSuPidAttemptMs = 0L
    private var lastLogMs = 0L
    private var lastLoggedStage = ""

    private fun maybeLog(nowMs: Long, msg: String) {
        if (ModConfig.diagStage != lastLoggedStage || nowMs - lastLogMs >= 1000L) {
            lastLoggedStage = ModConfig.diagStage
            lastLogMs = nowMs
            AutoLogger.log(msg)
        }
    }

    private fun resolveGamePid(nowMs: Long): Int {
        var pid = KpmNative.nativeGetPid(GAME_PKG)
        if (pid > 0) return pid
        if (cachedPid > 0 && nowMs - lastSuPidAttemptMs < 2000L) return cachedPid
        if (nowMs - lastSuPidAttemptMs >= 2000L) {
            lastSuPidAttemptMs = nowMs
            pid = KpmNative.resolvePidSu(GAME_PKG)
        }
        return pid
    }

    // Reusable scratch buffers (only touched by worker thread)
    private val spanBuf = ByteArray(SPAN_SIZE)
    private val spanBB = ByteBuffer.wrap(spanBuf).order(ByteOrder.LITTLE_ENDIAN)
    private val dictBuf = ByteArray(64 * Offsets.Dict.ENTRY_STRIDE)
    private val dictBB = ByteBuffer.wrap(dictBuf).order(ByteOrder.LITTLE_ENDIAN)
    private val matBuf = ByteArray(64)
    private val matBB = ByteBuffer.wrap(matBuf).order(ByteOrder.LITTLE_ENDIAN)
    private val tmBuf = ByteArray(48)
    private val tmBB = ByteBuffer.wrap(tmBuf).order(ByteOrder.LITTLE_ENDIAN)
    private val rotBuf = ByteArray(16)
    private val rotBB = ByteBuffer.wrap(rotBuf).order(ByteOrder.LITTLE_ENDIAN)
    private val strBuf = ByteArray(128)
    private val tmpPos = FloatArray(3)
    private val tmpHead = FloatArray(3)
    private val tmpToe = FloatArray(3)
    private val hpPair = IntArray(2)
    private val fsProbeVm = FloatArray(16)

    fun start() {
        if (running) return
        running = true
        worker = Thread({ loop() }, "new-kpm-scraper").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        worker?.interrupt()
        worker = null
    }

    fun writeRotation(q: FloatArray) {
        val pid = cachedPid
        val lp = latestFrame?.localPlayer ?: 0L
        if (pid <= 0 || !KpmNative.isValidPtr(lp)) return
        val n = sqrt((q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]).toDouble()).toFloat()
        if (n < 0.9f || n > 1.1f) return
        KpmNative.nativeWriteFloats(pid, lp + Offsets.Player.ROTATION, q)
    }

    private fun loop() {
        while (running) {
            val t0 = System.nanoTime()
            try {
                scrapeOnce()
            } catch (_: Throwable) {
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            val sleepMs = 16L - elapsedMs
            if (sleepMs > 0L) {
                try {
                    Thread.sleep(sleepMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun scrapeOnce() {
        val nowMs = System.currentTimeMillis()
        if (!ModConfig.anyFeatureEnabled()) {
            if (nowMs - lastIdleCheckMs >= 500L) {
                lastIdleCheckMs = nowMs
                val kpmBits = KpmNative.nativeTestKpm()
                ModConfig.kpmActive = (kpmBits and 1) != 0
                ModConfig.physWalk = (kpmBits and 2) != 0
                if (ModConfig.kpmActive) {
                    val p = resolveGamePid(nowMs)
                    if (p != cachedPid) {
                        cachedPid = p
                        il2cppBase = 0L
                    }
                    if (cachedPid > 0 && il2cppBase == 0L && nowMs - lastBaseAttemptMs >= 3000L) {
                        lastBaseAttemptMs = nowMs
                        il2cppBase = KpmNative.resolveModuleBase(cachedPid, "libil2cpp.so")
                        ModConfig.suDenied = (il2cppBase == 0L)
                    }
                    ModConfig.gamePid = cachedPid
                    ModConfig.il2cppBase = il2cppBase
                    if (cachedPid > 0 && il2cppBase > 0L) {
                        val c = resolveChain(cachedPid, il2cppBase)
                        val vmOk = KpmNative.isValidPtr(c[0]) && KpmNative.isValidPtr(c[2]) &&
                                resolveViewMatrix(cachedPid, c[0], c[2], fsProbeVm)
                        maybeLog(nowMs, "IDLE kpm=1 phys=${ModConfig.physWalk} pid=$cachedPid base=0x${il2cppBase.toString(16)} bg=0x${c[0].toString(16)} match=0x${c[1].toString(16)} lp=0x${c[2].toString(16)} dict=0x${c[3].toString(16)} vm=$vmOk")
                    } else {
                        maybeLog(nowMs, "IDLE kpm=1 phys=${ModConfig.physWalk} pid=$cachedPid base=0x${il2cppBase.toString(16)} suDenied=${ModConfig.suDenied}")
                    }
                } else {
                    cachedPid = -1
                    il2cppBase = 0L
                    ModConfig.gamePid = -1
                    ModConfig.il2cppBase = 0L
                    maybeLog(nowMs, "IDLE kpm=0")
                }
            }
            ModConfig.diagStage = "IDLE"
            val fs = pool[poolIdx]
            poolIdx = 1 - poolIdx
            fs.inMatch = false
            fs.enemyCount = 0
            fs.localPlayer = 0L
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            latestFrame = fs
            onFrame(fs)
            return
        }

        val kpmBits = KpmNative.nativeTestKpm()
        val kpmOk = (kpmBits and 1) != 0
        val physOk = (kpmBits and 2) != 0
        ModConfig.kpmActive = kpmOk
        ModConfig.physWalk = physOk

        val fs = pool[poolIdx]
        poolIdx = 1 - poolIdx
        fs.inMatch = false
        fs.enemyCount = 0
        fs.localPlayer = 0L

        if (!kpmOk) {
            cachedPid = -1
            il2cppBase = 0L
            ModConfig.gamePid = -1
            ModConfig.il2cppBase = 0L
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = "NO_KPM"
            latestFrame = fs
            onFrame(fs)
            return
        }

        val pid = resolveGamePid(nowMs)
        if (pid <= 0) {
            cachedPid = -1
            il2cppBase = 0L
            ModConfig.gamePid = -1
            ModConfig.il2cppBase = 0L
            ModConfig.suDenied = false
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = "NO_PID"
            latestFrame = fs
            onFrame(fs)
            return
        }

        if (pid != cachedPid) {
            cachedPid = pid
            il2cppBase = 0L
            lastBaseAttemptMs = 0L
        }
        if (il2cppBase == 0L && nowMs - lastBaseAttemptMs >= 3000L) {
            lastBaseAttemptMs = nowMs
            il2cppBase = KpmNative.resolveModuleBase(pid, "libil2cpp.so")
            ModConfig.suDenied = (il2cppBase == 0L)
        }
        ModConfig.gamePid = cachedPid
        ModConfig.il2cppBase = il2cppBase

        if (il2cppBase == 0L) {
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = "NO_BASE"
            latestFrame = fs
            onFrame(fs)
            return
        }

        val chain = resolveChain(pid, il2cppBase)
        val baseGame = chain[0]
        val matchPtr = chain[1]
        val localPlayer = chain[2]
        val playerDict = chain[3]
        if (!KpmNative.isValidPtr(baseGame) || !KpmNative.isValidPtr(matchPtr)) {
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = "NO_CHAIN"
            maybeLog(nowMs, "FAIL NO_CHAIN pid=$pid base=0x${il2cppBase.toString(16)}")
            latestFrame = fs
            onFrame(fs)
            return
        }

        val msMatch = KpmNative.nativeReadInt(pid, matchPtr + Offsets.Base.MATCH_IS_RUNNING)
        val msBase = KpmNative.nativeReadInt(pid, baseGame + Offsets.Base.MATCH_IS_RUNNING)
        val matchActive = KpmNative.isValidPtr(localPlayer) ||
                (msMatch == 1 || (msMatch != 4 && msMatch != 0)) ||
                (msBase == 1)
        if (!matchActive || !KpmNative.isValidPtr(localPlayer) || !KpmNative.isValidPtr(playerDict)) {
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = if (!KpmNative.isValidPtr(localPlayer)) "NO_LP" else if (!KpmNative.isValidPtr(playerDict)) "NO_DICT" else "LOBBY"
            maybeLog(nowMs, "FAIL ${ModConfig.diagStage} bg=0x${baseGame.toString(16)} match=0x${matchPtr.toString(16)} lp=0x${localPlayer.toString(16)} dict=0x${playerDict.toString(16)} ms=$msMatch/$msBase")
            latestFrame = fs
            onFrame(fs)
            return
        }

        if (!resolveViewMatrix(pid, baseGame, localPlayer, fs.viewMatrix)) {
            ModConfig.inMatch = false
            ModConfig.enemyCount = 0
            ModConfig.diagStage = "NO_VM"
            maybeLog(nowMs, "FAIL NO_VM bg=0x${baseGame.toString(16)} lp=0x${localPlayer.toString(16)}")
            latestFrame = fs
            onFrame(fs)
            return
        }

        fs.inMatch = true
        fs.localPlayer = localPlayer
        fs.localFiring = KpmNative.nativeReadByte(pid, localPlayer + Offsets.Player.IS_FIRING) > 0
        val weaponPtr = KpmNative.nativeReadLong(pid, localPlayer + Offsets.Player.WEAPON)
        fs.localSighted = KpmNative.isValidPtr(weaponPtr) &&
                KpmNative.nativeReadByte(pid, weaponPtr + Offsets.Weapon.IS_SIGHT) > 0

        if (KpmNative.nativeReadBuf(pid, localPlayer + Offsets.Player.ROTATION, rotBuf, 16)) {
            rotBB.position(0)
            for (i in 0 until 4) fs.curRot[i] = rotBB.float
        }

        // Camera position derived directly from ViewMatrix (exact match to crack_master math.hpp)
        if (!QuaternionMath.getCameraPosition(fs.viewMatrix, fs.camPos)) {
            val localHead = KpmNative.nativeReadLong(pid, localPlayer + Offsets.Player.HEAD_TF)
            if (!getNodePosition(pid, localHead, fs.camPos)) {
                fs.camPos[0] = 0f; fs.camPos[1] = 0f; fs.camPos[2] = 0f
            }
        }

        // Player dictionary iteration
        val entriesArr = KpmNative.nativeReadLong(pid, playerDict + Offsets.Dict.ENTRIES)
        var entryCount = KpmNative.nativeReadInt(pid, playerDict + Offsets.Dict.COUNT)
        if (!KpmNative.isValidPtr(entriesArr) || entryCount <= 0) {
            ModConfig.inMatch = true
            ModConfig.enemyCount = 0
            latestFrame = fs
            onFrame(fs)
            return
        }
        if (entryCount > 128) entryCount = 128

        var outCount = 0
        var cPtr = 0
        var cSpan = 0
        var cDead = 0
        var cTeam = 0
        var cHpZero = 0
        var cHeadFail = 0
        var baseIdx = 0
        while (baseIdx < entryCount && outCount < MAX_ENEMIES) {
            val batch = min(64, entryCount - baseIdx)
            val blockAddr = entriesArr + Offsets.Dict.ARRAY_HEADER + baseIdx.toLong() * Offsets.Dict.ENTRY_STRIDE
            if (!KpmNative.nativeReadBuf(pid, blockAddr, dictBuf, batch * Offsets.Dict.ENTRY_STRIDE)) {
                baseIdx += 64
                continue
            }

            for (i in 0 until batch) {
                if (outCount >= MAX_ENEMIES) break
                val off = i * Offsets.Dict.ENTRY_STRIDE
                val playerAddr = dictBB.getLong(off + 16)
                if (playerAddr < 0x100000000L || !KpmNative.isValidPtr(playerAddr) || playerAddr == localPlayer) continue
                cPtr++

                if (!KpmNative.nativeReadBuf(pid, playerAddr + SPAN_START, spanBuf, SPAN_SIZE)) continue
                cSpan++
                if (spanByte(Offsets.Player.IS_DEAD) != 0) {
                    cDead++
                    continue
                }

                // Teammate & visibility filter
                var isVisible = true
                var isTeammate = false
                val avatar = spanLong(Offsets.Player.AVATAR)
                if (KpmNative.isValidPtr(avatar)) {
                    val uma = KpmNative.nativeReadLong(pid, avatar + Offsets.Avatar.UMA)
                    if (KpmNative.isValidPtr(uma)) {
                        isVisible = KpmNative.nativeReadByte(pid, uma + Offsets.Avatar.UMA_VISIBLE) > 0
                        val umaData = KpmNative.nativeReadLong(pid, uma + Offsets.Avatar.UMA_DATA)
                        if (KpmNative.isValidPtr(umaData)) {
                            if (KpmNative.nativeReadByte(pid, umaData + Offsets.Avatar.UMA_DATA_TEAMMATE) > 0) {
                                isTeammate = true
                            }
                        }
                    }
                }
                if (isTeammate) {
                    cTeam++
                    continue
                }

                val hpValid = readHealth(pid, hpPair)
                if (hpValid && hpPair[0] <= 0) {
                    cHpZero++
                    continue
                }

                val headTF = spanLong(Offsets.Player.HEAD_TF)
                val footTF = spanLong(Offsets.Player.FOOT_TF)
                if (!getNodePosition(pid, headTF, tmpHead)) {
                    cHeadFail++
                    continue
                }
                if (!getNodePosition(pid, footTF, tmpToe)) {
                    tmpToe[0] = tmpHead[0]
                    tmpToe[1] = tmpHead[1] - 1.65f
                    tmpToe[2] = tmpHead[2]
                }

                val dx = tmpHead[0] - fs.camPos[0]
                val dy = tmpHead[1] - fs.camPos[1]
                val dz = tmpHead[2] - fs.camPos[2]
                val dist = sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
                if (!dist.isFinite() || dist > 600f) continue

                val phyX = KpmNative.nativeReadLong(pid, playerAddr + Offsets.Player.PHYX_DATA)
                val knocked = KpmNative.isValidPtr(phyX) &&
                        KpmNative.nativeReadByte(pid, phyX + Offsets.Player.PHYX_IS_KNOCKED) > 0

                val rec = fs.enemies[outCount++]
                rec.addr = playerAddr
                rec.headX = tmpHead[0]; rec.headY = tmpHead[1]; rec.headZ = tmpHead[2]
                rec.toeX = tmpToe[0];   rec.toeY = tmpToe[1];   rec.toeZ = tmpToe[2]
                rec.distance = dist
                rec.hp = if (hpValid) hpPair[0] else 200
                rec.maxHp = if (hpValid) hpPair[1] else 200
                rec.isBot = spanByte(Offsets.Player.IS_BOT) != 0
                rec.isKnocked = knocked
                rec.isVisible = isVisible
                rec.hpValid = hpValid
                rec.name = readName(pid)
            }
            baseIdx += 64
        }

        fs.enemyCount = outCount
        ModConfig.inMatch = true
        ModConfig.enemyCount = outCount
        ModConfig.diagStage = "OK($outCount)"
        val sample = if (outCount > 0) {
            val e0 = fs.enemies[0]
            " e0=(${e0.headX.toInt()},${e0.headY.toInt()},${e0.headZ.toInt()} hp=${e0.hp} d=${e0.distance.toInt()}m)"
        } else ""
        maybeLog(nowMs, "ACTIVE nv=$entryCount ptr=$cPtr span=$cSpan dead=$cDead team=$cTeam hp0=$cHpZero headFail=$cHeadFail out=$outCount$sample")
        latestFrame = fs
        onFrame(fs)
    }

    private fun spanLong(offset: Long): Long {
        val idx = (offset - SPAN_START).toInt()
        return if (idx in 0..(SPAN_SIZE - 8)) spanBB.getLong(idx) else 0L
    }

    private fun spanByte(offset: Long): Int {
        val idx = (offset - SPAN_START).toInt()
        return if (idx in 0 until SPAN_SIZE) (spanBuf[idx].toInt() and 0xFF) else 0
    }

    // Returns [baseGame, matchPtr, localPlayer, bestDict]
    private fun resolveChain(pid: Int, base: Long): LongArray {
        val out = LongArray(4)
        var bestScore = -1

        val facadeOffsets = longArrayOf(Offsets.Base.GAME_FACADE, Offsets.Base.GAME_FACADE_ALT)
        val staticOffsets = longArrayOf(0x0L, 0x8L)

        for (fOff in facadeOffsets) {
            val directCell = KpmNative.nativeReadLong(pid, base + fOff)
            if (!KpmNative.isValidPtr(directCell)) continue
            val classCandidates = longArrayOf(directCell, KpmNative.nativeReadLong(pid, directCell))

            for (gfClass in classCandidates) {
                if (!KpmNative.isValidPtr(gfClass)) continue
                val staticFields = KpmNative.nativeReadLong(pid, gfClass + Offsets.Base.GAME_FACADE_P2)
                if (!KpmNative.isValidPtr(staticFields)) continue

                for (sOff in staticOffsets) {
                    val bg = KpmNative.nativeReadLong(pid, staticFields + sOff)
                    if (!KpmNative.isValidPtr(bg)) continue
                    val match = KpmNative.nativeReadLong(pid, bg + Offsets.Base.BASE_GAME_MATCH)
                    if (!KpmNative.isValidPtr(match)) continue

                    val lp = KpmNative.nativeReadLong(pid, match + Offsets.Base.MATCH_LOCAL_PLAYER)
                    var score = if (KpmNative.isValidPtr(lp)) 1000 else 0

                    val dictCandidates = longArrayOf(
                        KpmNative.nativeReadLong(pid, bg + Offsets.Base.MATCH_PLAYER_DICT),
                        KpmNative.nativeReadLong(pid, bg + 0xC8L),
                        KpmNative.nativeReadLong(pid, match + Offsets.Base.MATCH_PLAYER_DICT),
                        KpmNative.nativeReadLong(pid, match + 0xC8L)
                    )
                    var bestDict = 0L
                    var bestDictScore = -1
                    var bestDictCount = 0
                    for (d in dictCandidates) {
                        if (!KpmNative.isValidPtr(d)) continue
                        val ent = KpmNative.nativeReadLong(pid, d + Offsets.Dict.ENTRIES)
                        val cnt = KpmNative.nativeReadInt(pid, d + Offsets.Dict.COUNT)
                        if (!KpmNative.isValidPtr(ent) || cnt !in 0..500) continue
                        var usable = 0
                        val sampleN = min(cnt, 24)
                        if (sampleN > 0 && KpmNative.nativeReadBuf(pid, ent + Offsets.Dict.ARRAY_HEADER, dictBuf, sampleN * Offsets.Dict.ENTRY_STRIDE)) {
                            for (si in 0 until sampleN) {
                                val ePtr = dictBB.getLong(si * Offsets.Dict.ENTRY_STRIDE + 16)
                                if (ePtr < 0x100000000L || !KpmNative.isValidPtr(ePtr) || ePtr == lp) continue
                                if (KpmNative.nativeReadByte(pid, ePtr + Offsets.Player.IS_DEAD) > 0) continue
                                if (KpmNative.isValidPtr(KpmNative.nativeReadLong(pid, ePtr + Offsets.Player.HEAD_TF))) {
                                    usable++
                                    if (usable >= 8) break
                                }
                            }
                        }
                        val dScore = usable * 100 + min(cnt, 50)
                        if (dScore > bestDictScore) {
                            bestDictScore = dScore
                            bestDict = d
                            bestDictCount = cnt
                        }
                    }
                    if (bestDictScore > 0) {
                        score += bestDictScore
                    }

                    val ms = KpmNative.nativeReadInt(pid, match + Offsets.Base.MATCH_IS_RUNNING)
                    if (ms == 1 || (ms != 0 && ms != 4)) score += 50

                    if (score > bestScore) {
                        bestScore = score
                        out[0] = bg
                        out[1] = match
                        out[2] = lp
                        out[3] = bestDict
                    }
                }
            }
        }
        return out
    }

    private fun tryMatrix(pid: Int, intPtr: Long, outM: FloatArray): Boolean {
        if (!KpmNative.isValidPtr(intPtr)) return false
        if (!KpmNative.nativeReadBuf(pid, intPtr + Offsets.Camera.MATRIX, matBuf, 64)) return false
        matBB.position(0)
        for (i in 0 until 16) {
            val v = matBB.float
            if (!v.isFinite()) return false
            outM[i] = v
        }
        val col1 = abs(outM[0]) + abs(outM[4]) + abs(outM[8])
        val col2 = abs(outM[1]) + abs(outM[5]) + abs(outM[9])
        val col4 = abs(outM[3]) + abs(outM[7]) + abs(outM[11]) + abs(outM[15])
        return col1 > 0.05f && col2 > 0.05f && col4 > 0.05f
    }

    private fun resolveViewMatrix(pid: Int, baseGame: Long, localPlayer: Long, outM: FloatArray): Boolean {
        val camObj = KpmNative.nativeReadLong(pid, localPlayer + Offsets.Player.CAMERA)
        if (KpmNative.isValidPtr(camObj)) {
            val follows = longArrayOf(Offsets.Camera.FOLLOW, Offsets.Camera.FOLLOW_ALT, 0x28L)
            for (fOff in follows) {
                val camPtr = KpmNative.nativeReadLong(pid, camObj + fOff)
                if (!KpmNative.isValidPtr(camPtr)) continue
                val intPtr = KpmNative.nativeReadLong(pid, camPtr + Offsets.Camera.INT_PTR)
                if (tryMatrix(pid, intPtr, outM)) return true
            }
        }
        val camMgr = KpmNative.nativeReadLong(pid, baseGame + 0xD8L)
        if (KpmNative.isValidPtr(camMgr)) {
            for (cOff in longArrayOf(0x20L, 0x28L)) {
                val c = KpmNative.nativeReadLong(pid, camMgr + cOff)
                if (KpmNative.isValidPtr(c)) {
                    val intPtr = KpmNative.nativeReadLong(pid, c + 0x10L)
                    if (tryMatrix(pid, intPtr, outM)) return true
                }
            }
        }
        return false
    }

    private fun readHealth(pid: Int, outPair: IntArray): Boolean {
        val hpObj = spanLong(Offsets.Player.HP)
        if (!KpmNative.isValidPtr(hpObj)) return false
        val datas = KpmNative.nativeReadLong(pid, hpObj + Offsets.HP.LIST)
        if (!KpmNative.isValidPtr(datas)) return false

        val elem0 = KpmNative.nativeReadLong(pid, datas + Offsets.HP.ENTRY)
        if (!KpmNative.isValidPtr(elem0)) return false
        val curHP = KpmNative.nativeReadInt(pid, elem0 + Offsets.HP.VALUE)

        var maxHP = 200
        var maxRead = false
        val elem1 = KpmNative.nativeReadLong(pid, datas + 0x28L)
        if (KpmNative.isValidPtr(elem1)) {
            val m = KpmNative.nativeReadInt(pid, elem1 + Offsets.HP.VALUE)
            if (m in 1..1000) {
                maxHP = m
                maxRead = true
            }
        }
        if (maxHP < curHP) maxHP = curHP
        if (maxHP <= 0) maxHP = if (curHP > 0) curHP else 200

        outPair[0] = curHP
        outPair[1] = maxHP
        return curHP in 0..10000 && (curHP > 0 || maxRead)
    }

    private fun readName(pid: Int): String {
        val sp = spanLong(Offsets.Player.NAME)
        if (!KpmNative.isValidPtr(sp)) return ""
        val len = KpmNative.nativeReadInt(pid, sp + 0x10L)
        if (len <= 0 || len > 64) return ""
        if (!KpmNative.nativeReadBuf(pid, sp + 0x14L, strBuf, len * 2)) return ""
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            val lo = strBuf[i * 2].toInt() and 0xFF
            val hi = strBuf[i * 2 + 1].toInt() and 0xFF
            val c = (hi shl 8) or lo
            if (c in 0x20..0x7E) sb.append(c.toChar())
        }
        return sb.toString()
    }

    private fun getNodePosition(pid: Int, nodePtr: Long, outPos: FloatArray): Boolean {
        if (!KpmNative.isValidPtr(nodePtr)) return false
        val tfPtr = KpmNative.nativeReadLong(pid, nodePtr + 0x10L)
        return KpmNative.isValidPtr(tfPtr) && getPosition(pid, tfPtr, outPos)
    }

    private fun getPosition(pid: Int, tfPtr: Long, outPos: FloatArray): Boolean {
        if (!KpmNative.isValidPtr(tfPtr)) return false
        val internal = KpmNative.nativeReadLong(pid, tfPtr + 0x10L)
        if (!KpmNative.isValidPtr(internal)) return false
        val hierarchy = KpmNative.nativeReadLong(pid, internal + 0x38L)
        if (!KpmNative.isValidPtr(hierarchy)) return false
        val index = KpmNative.nativeReadInt(pid, internal + 0x40L)
        if (index < 0 || index > 20000) return false

        val matrices = KpmNative.nativeReadLong(pid, hierarchy + 0x18L)
        val indices = KpmNative.nativeReadLong(pid, hierarchy + 0x20L)
        if (!KpmNative.isValidPtr(matrices) || !KpmNative.isValidPtr(indices)) return false

        if (!KpmNative.nativeReadBuf(pid, matrices + index.toLong() * 48L, tmBuf, 48)) return false
        var rx = tmBB.getFloat(0)
        var ry = tmBB.getFloat(4)
        var rz = tmBB.getFloat(8)

        var parentIdx = KpmNative.nativeReadInt(pid, indices + index.toLong() * 4L)
        var depth = 0
        while (depth < 50 && parentIdx in 0..20000) {
            if (!KpmNative.nativeReadBuf(pid, matrices + parentIdx.toLong() * 48L, tmBuf, 48)) break
            val px = tmBB.getFloat(0);  val py = tmBB.getFloat(4);  val pz = tmBB.getFloat(8)
            val qx = tmBB.getFloat(16); val qy = tmBB.getFloat(20); val qz = tmBB.getFloat(24); val qw = tmBB.getFloat(28)
            val sx = tmBB.getFloat(32); val sy = tmBB.getFloat(36); val sz = tmBB.getFloat(40)

            val vx = rx * sx
            val vy = ry * sy
            val vz = rz * sz

            val tx = 2f * (qy * vz - qz * vy)
            val ty = 2f * (qz * vx - qx * vz)
            val tz = 2f * (qx * vy - qy * vx)

            rx = px + vx + qw * tx + (qy * tz - qz * ty)
            ry = py + vy + qw * ty + (qz * tx - qx * tz)
            rz = pz + vz + qw * tz + (qx * ty - qy * tx)

            parentIdx = KpmNative.nativeReadInt(pid, indices + parentIdx.toLong() * 4L)
            depth++
        }

        if (!rx.isFinite() || !ry.isFinite() || !rz.isFinite()) return false
        outPos[0] = rx; outPos[1] = ry; outPos[2] = rz
        return true
    }
}
