#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <string.h>
#include <sys/syscall.h>
#include <unistd.h>

#ifndef __NR_prctl
#define __NR_prctl 167
#endif

#define NA_PRCTL_MAGIC   0x4E41
#define NA_PRCTL_AUTH    0x4E494E4D4F445331ULL
#define NA_CMD_READ_MEM  1
#define NA_CMD_WRITE_MEM 2
#define NA_CMD_GET_PID   5
#define NA_MAX_RW_SIZE   4096
#define NA_MAX_PKG_NAME  256

struct na_cmd {
    uint32_t op;
    uint32_t pid;
    uint64_t addr;
    uint32_t size;
    int32_t  result;
    int32_t  screen_w;
    int32_t  screen_h;
    char     pkg[NA_MAX_PKG_NAME];
    uint8_t  data[NA_MAX_RW_SIZE];
};

static int kpm_read_raw(uint32_t pid, uint64_t addr, void* dst, uint32_t size) {
    if (pid == 0 || addr < 0x10000ULL || !dst || size == 0) return 0;
    uint8_t* out = (uint8_t*)dst;
    uint32_t rem = size;
    uint64_t cur = addr;

    while (rem > 0) {
        uint32_t chunk = (rem > NA_MAX_RW_SIZE) ? NA_MAX_RW_SIZE : rem;
        struct na_cmd cmd;
        memset(&cmd, 0, sizeof(cmd));
        cmd.op   = NA_CMD_READ_MEM;
        cmd.pid  = pid;
        cmd.addr = cur;
        cmd.size = chunk;

        long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_READ_MEM,
                         (unsigned long)&cmd, NA_PRCTL_AUTH, 0);
        if (r != 0 || cmd.result != 0) {
            memset(&cmd, 0, sizeof(cmd));
            return 0;
        }
        memcpy(out, cmd.data, chunk);
        memset(&cmd, 0, sizeof(cmd));
        out += chunk;
        cur += chunk;
        rem -= chunk;
    }
    return 1;
}

static int kpm_write_raw(uint32_t pid, uint64_t addr, const void* src, uint32_t size) {
    if (pid == 0 || addr < 0x10000000ULL || addr > 0x7FFFFFFFFFFFULL || !src || size == 0) return 0;
    const uint8_t* in = (const uint8_t*)src;
    uint32_t rem = size;
    uint64_t cur = addr;

    while (rem > 0) {
        uint32_t chunk = (rem > NA_MAX_RW_SIZE) ? NA_MAX_RW_SIZE : rem;
        struct na_cmd cmd;
        memset(&cmd, 0, sizeof(cmd));
        cmd.op   = NA_CMD_WRITE_MEM;
        cmd.pid  = pid;
        cmd.addr = cur;
        cmd.size = chunk;
        memcpy(cmd.data, in, chunk);

        long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_WRITE_MEM,
                         (unsigned long)&cmd, NA_PRCTL_AUTH, 0);
        int32_t res = cmd.result;
        memset(&cmd, 0, sizeof(cmd));
        if (r != 0 || res != 0) return 0;
        in  += chunk;
        cur += chunk;
        rem -= chunk;
    }
    return 1;
}

JNIEXPORT jint JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeTestKpm(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    volatile uint32_t canary = 0x5A5A1234U;
    uint32_t out = 0;
    struct na_cmd cmd;
    memset(&cmd, 0, sizeof(cmd));
    cmd.op   = NA_CMD_READ_MEM;
    cmd.pid  = (uint32_t)getpid();
    cmd.addr = (uint64_t)(uintptr_t)&canary;
    cmd.size = sizeof(canary);

    long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_READ_MEM,
                     (unsigned long)&cmd, NA_PRCTL_AUTH, 0);
    if (r == 0 && cmd.result == 0) {
        memcpy(&out, cmd.data, sizeof(out));
    }
    int phys = (cmd.screen_w == 1) ? 2 : 0;
    memset(&cmd, 0, sizeof(cmd));
    int ok = (r == 0 && out == canary) ? 1 : 0;
    return (jint)(ok | phys);
}

JNIEXPORT jint JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeGetPid(
        JNIEnv* env, jclass clazz, jstring pkg) {
    (void)clazz;
    if (!pkg) return -1;
    const char* cstr = (*env)->GetStringUTFChars(env, pkg, NULL);
    if (!cstr) return -1;

    struct na_cmd cmd;
    memset(&cmd, 0, sizeof(cmd));
    cmd.op = NA_CMD_GET_PID;
    strncpy(cmd.pkg, cstr, sizeof(cmd.pkg) - 1);
    (*env)->ReleaseStringUTFChars(env, pkg, cstr);

    long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_GET_PID,
                     (unsigned long)&cmd, NA_PRCTL_AUTH, 0);
    int found = (r == 0 && cmd.result == 0 && cmd.pid > 0) ? (int)cmd.pid : -1;
    memset(&cmd, 0, sizeof(cmd));
    return (jint)found;
}

JNIEXPORT jboolean JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeReadBuf(
        JNIEnv* env, jclass clazz, jint pid, jlong addr, jbyteArray outBuf, jint size) {
    (void)clazz;
    if (pid <= 0 || size <= 0 || !outBuf) return JNI_FALSE;
    jsize cap = (*env)->GetArrayLength(env, outBuf);
    if (size > cap) return JNI_FALSE;

    uint8_t stackBuf[4096];
    uint8_t* ptr = (size <= (jint)sizeof(stackBuf)) ? stackBuf : NULL;
    if (ptr) {
        if (!kpm_read_raw((uint32_t)pid, (uint64_t)addr, ptr, (uint32_t)size)) {
            return JNI_FALSE;
        }
        (*env)->SetByteArrayRegion(env, outBuf, 0, size, (const jbyte*)ptr);
        return JNI_TRUE;
    }

    jbyte* elems = (*env)->GetByteArrayElements(env, outBuf, NULL);
    if (!elems) return JNI_FALSE;
    int ok = kpm_read_raw((uint32_t)pid, (uint64_t)addr, elems, (uint32_t)size);
    (*env)->ReleaseByteArrayElements(env, outBuf, elems, ok ? 0 : JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeReadLong(
        JNIEnv* env, jclass clazz, jint pid, jlong addr) {
    (void)env;
    (void)clazz;
    int64_t v = 0;
    if (!kpm_read_raw((uint32_t)pid, (uint64_t)addr, &v, sizeof(v))) return 0L;
    return (jlong)v;
}

JNIEXPORT jint JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeReadInt(
        JNIEnv* env, jclass clazz, jint pid, jlong addr) {
    (void)env;
    (void)clazz;
    int32_t v = 0;
    if (!kpm_read_raw((uint32_t)pid, (uint64_t)addr, &v, sizeof(v))) return 0;
    return (jint)v;
}

JNIEXPORT jint JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeReadByte(
        JNIEnv* env, jclass clazz, jint pid, jlong addr) {
    (void)env;
    (void)clazz;
    uint8_t v = 0;
    if (!kpm_read_raw((uint32_t)pid, (uint64_t)addr, &v, sizeof(v))) return -1;
    return (jint)v;
}

JNIEXPORT jboolean JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeWriteFloats(
        JNIEnv* env, jclass clazz, jint pid, jlong addr, jfloatArray values) {
    (void)clazz;
    if (pid <= 0 || !values) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, values);
    if (len <= 0 || len > 16) return JNI_FALSE;

    jfloat buf[16];
    (*env)->GetFloatArrayRegion(env, values, 0, len, buf);
    int ok = kpm_write_raw((uint32_t)pid, (uint64_t)addr, buf, (uint32_t)(len * (jsize)sizeof(jfloat)));
    return ok ? JNI_TRUE : JNI_FALSE;
}

typedef struct {
    float px, py, pz, pw;
    float qx, qy, qz, qw;
    float sx, sy, sz, sw;
} unity_tm_t;

JNIEXPORT jboolean JNICALL
Java_com_google_android_ext_syshelper_KpmNative_nativeEvalTransform(
        JNIEnv* env, jclass clazz, jint pid, jlong matrices, jlong indices, jint index, jfloatArray outPos) {
    (void)clazz;
    if (pid <= 0 || matrices < 0x10000LL || indices < 0x10000LL ||
        index < 0 || index > 20000 || !outPos) {
        return JNI_FALSE;
    }

    // Fast batched path: 2 prctl syscalls total when rig fits inside 80 bones
    if (index < 80) {
        int32_t idxArr[80];
        if (kpm_read_raw((uint32_t)pid, (uint64_t)indices, idxArr, sizeof(idxArr))) {
            int chain[50];
            int count = 0;
            int minIdx = index;
            int maxIdx = index;
            int32_t cur = idxArr[index];
            int inRange = 1;
            while (count < 50 && cur >= 0 && cur <= 20000) {
                if (cur >= 80) { inRange = 0; break; }
                chain[count++] = cur;
                if (cur < minIdx) minIdx = cur;
                if (cur > maxIdx) maxIdx = cur;
                cur = idxArr[cur];
            }
            if (inRange && cur < 0 && (maxIdx - minIdx + 1) <= 84) {
                unity_tm_t batch[84];
                uint32_t spanBytes = (uint32_t)(maxIdx - minIdx + 1) * 48U;
                if (kpm_read_raw((uint32_t)pid, (uint64_t)matrices + (uint64_t)minIdx * 48ULL,
                                 batch, spanBytes)) {
                    float rx = batch[index - minIdx].px;
                    float ry = batch[index - minIdx].py;
                    float rz = batch[index - minIdx].pz;
                    for (int k = 0; k < count; k++) {
                        const unity_tm_t* b = &batch[chain[k] - minIdx];
                        float vx = rx * b->sx;
                        float vy = ry * b->sy;
                        float vz = rz * b->sz;

                        float tx = 2.0f * (b->qy * vz - b->qz * vy);
                        float ty = 2.0f * (b->qz * vx - b->qx * vz);
                        float tz = 2.0f * (b->qx * vy - b->qy * vx);

                        rx = b->px + vx + b->qw * tx + (b->qy * tz - b->qz * ty);
                        ry = b->py + vy + b->qw * ty + (b->qz * tx - b->qx * tz);
                        rz = b->pz + vz + b->qw * tz + (b->qx * ty - b->qy * tx);
                    }
                    if (__builtin_isfinite(rx) && __builtin_isfinite(ry) && __builtin_isfinite(rz)) {
                        jfloat res[3] = { rx, ry, rz };
                        (*env)->SetFloatArrayRegion(env, outPos, 0, 3, res);
                        return JNI_TRUE;
                    }
                }
            }
        }
    }

    unity_tm_t tm;
    if (!kpm_read_raw((uint32_t)pid, (uint64_t)matrices + (uint64_t)index * 48ULL, &tm, sizeof(tm))) {
        return JNI_FALSE;
    }
    float rx = tm.px, ry = tm.py, rz = tm.pz;

    int32_t parentIdx = -1;
    if (!kpm_read_raw((uint32_t)pid, (uint64_t)indices + (uint64_t)index * 4ULL, &parentIdx, sizeof(parentIdx))) {
        return JNI_FALSE;
    }

    for (int depth = 0; depth < 50 && parentIdx >= 0 && parentIdx <= 20000; depth++) {
        if (!kpm_read_raw((uint32_t)pid, (uint64_t)matrices + (uint64_t)parentIdx * 48ULL, &tm, sizeof(tm))) {
            break;
        }
        float vx = rx * tm.sx;
        float vy = ry * tm.sy;
        float vz = rz * tm.sz;

        float tx = 2.0f * (tm.qy * vz - tm.qz * vy);
        float ty = 2.0f * (tm.qz * vx - tm.qx * vz);
        float tz = 2.0f * (tm.qx * vy - tm.qy * vx);

        rx = tm.px + vx + tm.qw * tx + (tm.qy * tz - tm.qz * ty);
        ry = tm.py + vy + tm.qw * ty + (tm.qz * tx - tm.qx * tz);
        rz = tm.pz + vz + tm.qw * tz + (tm.qx * ty - tm.qy * tx);

        if (!kpm_read_raw((uint32_t)pid, (uint64_t)indices + (uint64_t)parentIdx * 4ULL, &parentIdx, sizeof(parentIdx))) {
            break;
        }
    }

    if (!__builtin_isfinite(rx) || !__builtin_isfinite(ry) || !__builtin_isfinite(rz)) return JNI_FALSE;
    jfloat res[3] = { rx, ry, rz };
    (*env)->SetFloatArrayRegion(env, outPos, 0, 3, res);
    return JNI_TRUE;
}
