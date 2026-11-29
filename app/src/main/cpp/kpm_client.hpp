#pragma once
// ============================================================================
// NINMODS KPM CLIENT (0x4E41 + PRCTL_AUTH_KEY)
// ============================================================================
#include <cstddef>
#include <cstdint>
#include <cstring>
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

class KpmClient {
public:
    bool test_connection(bool& physOut) {
        volatile uint32_t canary = 0x5A5A1234U;
        uint32_t out = 0;
        na_cmd cmd;
        std::memset(&cmd, 0, sizeof(cmd));
        cmd.op   = NA_CMD_READ_MEM;
        cmd.pid  = static_cast<uint32_t>(getpid());
        cmd.addr = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(&canary));
        cmd.size = sizeof(canary);
        long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_READ_MEM,
                         reinterpret_cast<unsigned long>(&cmd),
                         static_cast<unsigned long>(NA_PRCTL_AUTH), 0);
        if (r == 0 && cmd.result == 0) {
            std::memcpy(&out, cmd.data, sizeof(out));
        }
        physOut = (cmd.screen_w == 1);
        std::memset(&cmd, 0, sizeof(cmd));
        return (r == 0 && out == canary);
    }

    int get_pid_kpm(const char* pkg) {
        if (!pkg || !pkg[0]) return -1;
        na_cmd cmd;
        std::memset(&cmd, 0, sizeof(cmd));
        cmd.op = NA_CMD_GET_PID;
        std::strncpy(cmd.pkg, pkg, sizeof(cmd.pkg) - 1);
        long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_GET_PID,
                         reinterpret_cast<unsigned long>(&cmd),
                         static_cast<unsigned long>(NA_PRCTL_AUTH), 0);
        int found = (r == 0 && cmd.result == 0 && cmd.pid > 0) ? static_cast<int>(cmd.pid) : -1;
        std::memset(&cmd, 0, sizeof(cmd));
        return found;
    }

    bool read_mem(int pid, uint64_t addr, void* buf, size_t size) {
        if (pid <= 0 || addr < 0x10000ULL || !buf || size == 0) return false;
        auto* dst = reinterpret_cast<uint8_t*>(buf);
        size_t rem = size;
        uint64_t cur = addr;
        while (rem > 0) {
            size_t chunk = (rem > NA_MAX_RW_SIZE) ? NA_MAX_RW_SIZE : rem;
            na_cmd cmd;
            std::memset(&cmd, 0, sizeof(cmd));
            cmd.op   = NA_CMD_READ_MEM;
            cmd.pid  = static_cast<uint32_t>(pid);
            cmd.addr = cur;
            cmd.size = static_cast<uint32_t>(chunk);
            long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_READ_MEM,
                             reinterpret_cast<unsigned long>(&cmd),
                             static_cast<unsigned long>(NA_PRCTL_AUTH), 0);
            int32_t res = cmd.result;
            if (r == 0 && res == 0) {
                std::memcpy(dst, cmd.data, chunk);
                std::memset(&cmd, 0, sizeof(cmd));
                dst += chunk;
                cur += chunk;
                rem -= chunk;
                continue;
            }
            std::memset(&cmd, 0, sizeof(cmd));
            return false;
        }
        return true;
    }

    bool write_mem(int pid, uint64_t addr, const void* buf, size_t size) {
        if (pid <= 0 || addr < 0x10000000ULL || addr > 0x7FFFFFFFFFFFULL || !buf || size == 0) return false;
        const auto* src = reinterpret_cast<const uint8_t*>(buf);
        size_t rem = size;
        uint64_t cur = addr;
        while (rem > 0) {
            size_t chunk = (rem > NA_MAX_RW_SIZE) ? NA_MAX_RW_SIZE : rem;
            na_cmd cmd;
            std::memset(&cmd, 0, sizeof(cmd));
            cmd.op   = NA_CMD_WRITE_MEM;
            cmd.pid  = static_cast<uint32_t>(pid);
            cmd.addr = cur;
            cmd.size = static_cast<uint32_t>(chunk);
            std::memcpy(cmd.data, src, chunk);
            long r = syscall(__NR_prctl, NA_PRCTL_MAGIC, NA_CMD_WRITE_MEM,
                             reinterpret_cast<unsigned long>(&cmd),
                             static_cast<unsigned long>(NA_PRCTL_AUTH), 0);
            int32_t res = cmd.result;
            std::memset(&cmd, 0, sizeof(cmd));
            if (r == 0 && res == 0) {
                src += chunk;
                cur += chunk;
                rem -= chunk;
                continue;
            }
            return false;
        }
        return true;
    }

    template <typename T>
    T rpm(int pid, uint64_t addr) {
        T v{};
        read_mem(pid, addr, &v, sizeof(T));
        return v;
    }
};
