#ifndef UWUTILS_NATIVE_H
#define UWUTILS_NATIVE_H

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <jni.h>
#include <jvmti.h>
#include "uwutils_status.h"

#ifdef __cplusplus
extern "C" {
#endif

#define UWUTILS_PAYLOAD_RESOURCE_ID 421
#define UWUTILS_BRIDGE_CLASS "xyz/uwutils/runtime/NativeBridge"

extern JavaVM *g_vm;
extern jvmtiEnv *g_jvmti;
extern HMODULE g_module;

void uwutils_log(const wchar_t *format, ...);
void uwutils_log_pending_exception(JNIEnv *env, const wchar_t *context);
jint uwutils_initialize_jvmti(JavaVM *vm);
jint uwutils_register_native_bridge(JNIEnv *env, jclass bridge_class);
void uwutils_release_native_bridge(JNIEnv *env);
void uwutils_status_attach(void);
void uwutils_status_update(int percent, const wchar_t *message);
void uwutils_status_finish(int success, const wchar_t *message);
/* Replaces the status message without touching percent or state, so a
 * mid-bootstrap failure detail reaches the injector console immediately. */
void uwutils_status_note(const wchar_t *message);

#ifdef __cplusplus
}
#endif

#endif /* UWUTILS_NATIVE_H */
