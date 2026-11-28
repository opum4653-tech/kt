package com.google.android.ext.syshelper

object Offsets {
    object Base {
        const val GAME_FACADE       = 0xAD68E18L
        const val GAME_FACADE_ALT   = 0xAD6DC18L
        const val GAME_FACADE_P2    = 0xB8L
        const val BASE_GAME_MATCH   = 0x90L
        const val MATCH_IS_RUNNING  = 0xCCL
        const val MATCH_PLAYER_DICT = 0xC0L
        const val MATCH_LOCAL_PLAYER = 0xD8L
    }

    object Dict {
        const val ENTRIES      = 0x18L
        const val COUNT        = 0x20L
        const val ARRAY_HEADER = 0x20L
        const val ENTRY_STRIDE = 0x18
    }

    object Player {
        const val ROTATION        = 0x61CL
        const val HEAD_TF         = 0x6A8L
        const val FOOT_TF         = 0x6F0L
        const val CAMERA          = 0x698L
        const val IS_FIRING       = 0x850L
        const val HP              = 0x70L
        const val IS_DEAD         = 0x7CL
        const val AVATAR          = 0x778L
        const val IS_BOT          = 0x4A8L
        const val NAME            = 0x498L
        const val WEAPON          = 0x608L
        const val PHYX_DATA       = 0x1D60L
        const val PHYX_MAYBE_DEAD = 0x20L
        const val PHYX_IS_KNOCKED = 0x10L
    }

    object Weapon {
        const val IS_SIGHT = 0x8A0L
    }

    object Avatar {
        const val UMA               = 0x138L
        const val UMA_VISIBLE       = 0x101L
        const val UMA_DATA          = 0x28L
        const val UMA_DATA_TEAMMATE = 0x81L
    }

    object Camera {
        const val FOLLOW     = 0x20L
        const val FOLLOW_ALT = 0x30L
        const val INT_PTR    = 0x10L
        const val MATRIX     = 0x100L
    }

    object HP {
        const val LIST  = 0x10L
        const val ENTRY = 0x20L
        const val VALUE = 0x18L
    }
}
