package com.google.android.ext.syshelper

object ModConfig {
    // Master Switch (all features OFF by default, matching crack_master cfg.hpp)
    @Volatile var masterEnabled = false

    // ESP
    @Volatile var espBox      = false
    @Volatile var espLine     = false
    @Volatile var espLineMode = 0 // 0=Top, 1=Center, 2=Bottom
    @Volatile var espHealth   = false
    @Volatile var espDistance = false
    @Volatile var espName     = false
    @Volatile var espCount    = false
    @Volatile var espShowBots = true
    @Volatile var espMaxDist  = 300f

    // AimBot & AimFOV
    @Volatile var aimEnabled       = false
    @Volatile var aimShowFov       = false
    @Volatile var aimFov           = 140f
    @Volatile var aimSmooth        = 0.35f
    @Volatile var aimTrigger       = 1 // 0=Always, 1=Fire, 2=Scope, 3=Fire|Scope
    @Volatile var aimBone          = 0 // 0=Head, 1=Neck, 2=Chest
    @Volatile var aimIgnoreKnocked = true
    @Volatile var aimIgnoreBots    = false
    @Volatile var aimMaxDist       = 200f

    // System
    @Volatile var logShieldEnabled = false

    // Live Telemetry
    @Volatile var kpmActive       = false
    @Volatile var physWalk        = false
    @Volatile var gamePid         = -1
    @Volatile var il2cppBase      = 0L
    @Volatile var suDenied        = false
    @Volatile var inMatch         = false
    @Volatile var logShieldActive = false
    @Volatile var enemyCount      = 0

    fun anyFeatureEnabled(): Boolean {
        if (!masterEnabled) return false
        return aimEnabled || espBox || espLine || espHealth || espDistance || espName || espCount
    }
}
