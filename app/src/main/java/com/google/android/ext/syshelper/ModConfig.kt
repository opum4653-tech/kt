package com.google.android.ext.syshelper

object ModConfig {
    // ESP
    @Volatile var espEnabled  = true
    @Volatile var espBox      = true
    @Volatile var espLine     = true
    @Volatile var espLineMode = 0 // 0=Top, 1=Center, 2=Bottom
    @Volatile var espHealth   = true
    @Volatile var espDistance = true
    @Volatile var espName     = true
    @Volatile var espCount    = true
    @Volatile var espShowBots = true
    @Volatile var espMaxDist  = 300f

    // AimBot & AimFOV
    @Volatile var aimEnabled       = false
    @Volatile var aimShowFov       = true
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
    @Volatile var inMatch         = false
    @Volatile var logShieldActive = false
    @Volatile var enemyCount      = 0
}
