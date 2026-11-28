#pragma once
// ============================================================================
// PURE JNI ZERO-COPY SHARED STATE (4-SLOT LOCK-FREE RING BUFFER)
// ============================================================================
#include <atomic>
#include <cstddef>
#include <cstdint>

static constexpr int kMaxEnemies = 48;
static constexpr int kNumSlots   = 4;

enum DiagCode : uint8_t {
    DIAG_IDLE     = 0,
    DIAG_NO_KPM   = 1,
    DIAG_NO_PID   = 2,
    DIAG_NO_BASE  = 3,
    DIAG_NO_CHAIN = 4,
    DIAG_NO_LP    = 5,
    DIAG_NO_DICT  = 6,
    DIAG_NO_VM    = 7,
    DIAG_OK       = 8
};

#pragma pack(push, 1)
struct EnemyEntry {
    float    headX, headY, headZ;
    float    toeX, toeY, toeZ;
    float    distance;
    int32_t  hp;
    int32_t  maxHp;
    uint8_t  isBot;
    uint8_t  isKnocked;
    uint8_t  isVisible;
    uint8_t  hpValid;
    char     name[32];
    uint64_t addr;
};

struct SharedFrame {
    uint32_t   seq;
    uint8_t    kpmOk;
    uint8_t    physOk;
    uint8_t    inMatch;
    uint8_t    localFiring;
    uint8_t    localSighted;
    uint8_t    diagCode;
    uint16_t   enemyCount;
    int32_t    gamePid;
    uint64_t   il2cppBase;
    uint64_t   baseGame;
    uint64_t   matchPtr;
    uint64_t   localPlayer;
    uint64_t   bestDict;
    float      viewMatrix[16];
    float      camPos[3];
    float      curRot[4];
    uint32_t   loopMs;
    EnemyEntry enemies[kMaxEnemies];
};
#pragma pack(pop)

static_assert(sizeof(EnemyEntry) == 80, "EnemyEntry must be 80 bytes");
static_assert(offsetof(SharedFrame, enemies) == 152, "SharedFrame header must be 152 bytes");

struct EngineConfig {
    std::atomic<bool>  espActive{false};
    std::atomic<bool>  needHp{false};
    std::atomic<bool>  needKnocked{false};
    std::atomic<bool>  needName{false};

    std::atomic<bool>  aimEnabled{false};
    std::atomic<float> aimFov{140.0f};
    std::atomic<float> aimSmooth{0.35f};
    std::atomic<int>   aimTrigger{1};
    std::atomic<int>   aimBone{0};
    std::atomic<bool>  aimIgnoreKnocked{true};
    std::atomic<bool>  aimIgnoreBots{false};
    std::atomic<float> aimMaxDist{200.0f};

    std::atomic<int>   screenW{0};
    std::atomic<int>   screenH{0};
};

struct SharedHub {
    SharedFrame        slots[kNumSlots]{};
    std::atomic<int>   activeSlot{0};
    float              liveVm[kNumSlots][16]{};
    std::atomic<int>   activeVmSlot{0};
    EngineConfig       cfg{};
};

extern SharedHub g_hub;

void engine_start();
void engine_stop();
void engine_set_target(int pid, uint64_t il2cppBase);
void engine_set_callbacks(void* jvm, void* espCallbackObj);
