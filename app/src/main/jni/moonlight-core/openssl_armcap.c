// Keeps OpenSSL's CPU feature setup from executing SVE instructions on a CPU without SVE.
//
// The prebuilt libcrypto (crypto/armcap.c) runs OPENSSL_cpuid_setup() as a library constructor. Up to OpenSSL
// 4.0.2 it took HWCAP2_SVE2 at its word and then executed the SVE instruction `cntb` to size its SVE2 Poly1305
// code, without checking HWCAP_SVE. OpenSSL 4.0.4 checks both; this guard stays until the app has started on the
// emulator without it. Some kernels report SVE2 without SVE (the Android
// emulator on Apple M-series hosts does: those CPUs have SME, not SVE), and `cntb` then raises SIGILL while
// libmoonlight-core.so loads, before any of our code can react.
//
// OpenSSL's only hook that runs before that point is its documented OPENSSL_armcap environment override,
// which replaces the whole capability mask. When the kernel's report is inconsistent, this constructor hands
// OpenSSL the mask its getauxval() path would have built (same HWCAP bits, same order), minus the SVE bits.
// Lost on such systems: OpenSSL's per-core tuning (UNROLL/EOR3, RSA "neonized"), which only affects speed.
// Consistent systems are left alone. The explicit priority runs this before OpenSSL's unprioritised
// constructor in the same library.

#if defined(__aarch64__)

#include <asm/hwcap.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/auxv.h>

// OpenSSL 4.0.4 crypto/arm_arch.h capability bits (internal header, not shipped in include/)
#define OSSL_ARMV7_NEON (1u << 0)
#define OSSL_ARMV8_AES (1u << 2)
#define OSSL_ARMV8_SHA1 (1u << 3)
#define OSSL_ARMV8_SHA256 (1u << 4)
#define OSSL_ARMV8_PMULL (1u << 5)
#define OSSL_ARMV8_SHA512 (1u << 6)
#define OSSL_ARMV8_CPUID (1u << 7)
#define OSSL_ARMV8_RNG (1u << 8)
#define OSSL_ARMV8_SM3 (1u << 9)
#define OSSL_ARMV8_SM4 (1u << 10)
#define OSSL_ARMV8_SHA3 (1u << 11)

__attribute__((constructor(101))) static void delos_openssl_armcap_guard(void) {
    unsigned long hwcap = getauxval(AT_HWCAP);
    unsigned long hwcap2 = getauxval(AT_HWCAP2);

    if (!(hwcap2 & HWCAP2_SVE2) || (hwcap & HWCAP_SVE) || getenv("OPENSSL_armcap") != NULL) {
        return;
    }

    unsigned int caps = 0;
    if (hwcap & HWCAP_ASIMD) {
        caps |= OSSL_ARMV7_NEON;
        if (hwcap & HWCAP_AES) caps |= OSSL_ARMV8_AES;
        if (hwcap & HWCAP_PMULL) caps |= OSSL_ARMV8_PMULL;
        if (hwcap & HWCAP_SHA1) caps |= OSSL_ARMV8_SHA1;
        if (hwcap & HWCAP_SHA2) caps |= OSSL_ARMV8_SHA256;
        if (hwcap & HWCAP_SM4) caps |= OSSL_ARMV8_SM4;
        if (hwcap & HWCAP_SHA512) caps |= OSSL_ARMV8_SHA512;
        if (hwcap & HWCAP_CPUID) caps |= OSSL_ARMV8_CPUID;
        if (hwcap & HWCAP_SM3) caps |= OSSL_ARMV8_SM3;
        if (hwcap & HWCAP_SHA3) caps |= OSSL_ARMV8_SHA3;
    }
    if (hwcap2 & HWCAP2_RNG) caps |= OSSL_ARMV8_RNG;

    char value[16];
    snprintf(value, sizeof(value), "0x%x", caps);
    setenv("OPENSSL_armcap", value, 0);
}

#endif
