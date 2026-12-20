/*
 * Minimal LAME 3.100 configuration for the Android build.
 *
 * LAME's libmp3lame + mpglib read very few configure results: the header
 * set below, STDC_HEADERS (machine.h's clean path), HAVE_MPGLIB (the
 * decode-interface shim in mpglib_interface.c links against mpglib/) and
 * the ieee754_float32_t typedef the generated config.h would add. No
 * architecture macros are defined, so the generic C paths build on ARM;
 * this exact file host-compiles the full source list on Linux.
 */
#ifndef LAME_CONFIG_H
#define LAME_CONFIG_H
#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_MEMCPY 1
#define HAVE_MPGLIB 1
#define HAVE_STDINT_H 1
#define HAVE_STRCHR 1
#define STDC_HEADERS 1
#ifndef HAVE_IEEE754_FLOAT32_T
typedef float ieee754_float32_t;
#endif
#define PACKAGE_VERSION "3.100"
#define VERSION "3.100"
#endif
