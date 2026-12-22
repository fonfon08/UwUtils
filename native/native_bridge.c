#include "uwutils_native.h"

#include <bcrypt.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

static SRWLOCK g_capture_lock = SRWLOCK_INIT;
static jclass g_capture_class = NULL;
static unsigned char *g_capture_bytes = NULL;
static jint g_capture_length = 0;

/* Persistent ClassFileLoadHook state for classes that load after injection
 * (main-menu injection: World, NetHandlerPlayClient, EntityPlayerSP). The
 * hook routes game-loader loads through RuntimeTransformer.transformOnLoad. */
static jobject g_game_loader = NULL;
static jclass g_hook_class = NULL;
static jmethodID g_hook_transform = NULL;
static volatile LONG g_load_hook_active = 0;
static volatile LONG g_hook_depth_tls = (LONG)TLS_OUT_OF_INDEXES;

/*
 * Win32 TLS instead of __thread: the DLL is manual-mapped, so the Windows
 * loader never assigns a static TLS slot and _tls_index stays -1. Touching a
 * __thread variable from the ClassFileLoadHook crashes on the first hook call.
 */
static DWORD hook_depth_slot(void) {
    LONG slot = InterlockedCompareExchange(&g_hook_depth_tls, 0, 0);
    if (slot == (LONG)TLS_OUT_OF_INDEXES) {
        DWORD allocated = TlsAlloc();
        if (allocated == TLS_OUT_OF_INDEXES) {
            return TLS_OUT_OF_INDEXES;
        }
        slot = InterlockedCompareExchange(&g_hook_depth_tls,
                (LONG)allocated, (LONG)TLS_OUT_OF_INDEXES);
        if (slot != (LONG)TLS_OUT_OF_INDEXES) {
            TlsFree(allocated);
        } else {
            slot = (LONG)allocated;
        }
    }
    return (DWORD)slot;
}

static int current_hook_depth(void) {
    DWORD slot = hook_depth_slot();
    if (slot == TLS_OUT_OF_INDEXES) {
        return 0;
    }
    return (int)(intptr_t)TlsGetValue(slot);
}

static void set_hook_depth(int depth) {
    DWORD slot = hook_depth_slot();
    if (slot != TLS_OUT_OF_INDEXES) {
        TlsSetValue(slot, (LPVOID)(intptr_t)depth);
    }
}

static int is_payload_class(const char *name) {
    return strncmp(name, "xyz/uwutils/", 14) == 0
            || strncmp(name, "org/spongepowered/asm/", 22) == 0
            || strncmp(name, "net/minecraftforge/", 19) == 0;
}

/* Last JVMTI failure, readable from Java so transform failures land in the
 * runtime log with the exact JVMTI error name and class signature. */
static SRWLOCK g_last_error_lock = SRWLOCK_INIT;
static wchar_t g_last_error[UWUTILS_STATUS_MESSAGE_CAPACITY];

static void set_last_error(const wchar_t *detail) {
    AcquireSRWLockExclusive(&g_last_error_lock);
    if (detail == NULL) {
        g_last_error[0] = L'\0';
    } else {
        wcsncpy(g_last_error, detail,
                UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
        g_last_error[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
    }
    ReleaseSRWLockExclusive(&g_last_error_lock);
}

/* One failure, three sinks: the injector console (status channel), the
 * target's stderr, and the OutputDebugString stream. */
static void report_failure(const wchar_t *detail) {
    set_last_error(detail);
    uwutils_log(L"%ls", detail);
    uwutils_status_note(detail);
    fprintf(stderr, "[uwutils-native] %ls\n", detail);
    fflush(stderr);
}

typedef NTSTATUS (WINAPI *bcrypt_open_fn)(BCRYPT_ALG_HANDLE *, LPCWSTR, LPCWSTR, ULONG);
typedef NTSTATUS (WINAPI *bcrypt_get_property_fn)(BCRYPT_ALG_HANDLE, LPCWSTR,
        PUCHAR, ULONG, ULONG *, ULONG);
typedef NTSTATUS (WINAPI *bcrypt_create_hash_fn)(BCRYPT_ALG_HANDLE, BCRYPT_HASH_HANDLE *,
        PUCHAR, ULONG, PUCHAR, ULONG, ULONG);
typedef NTSTATUS (WINAPI *bcrypt_hash_data_fn)(BCRYPT_HASH_HANDLE, PUCHAR, ULONG, ULONG);
typedef NTSTATUS (WINAPI *bcrypt_finish_hash_fn)(BCRYPT_HASH_HANDLE, PUCHAR, ULONG, ULONG);
typedef NTSTATUS (WINAPI *bcrypt_destroy_hash_fn)(BCRYPT_HASH_HANDLE);
typedef NTSTATUS (WINAPI *bcrypt_close_fn)(BCRYPT_ALG_HANDLE);

static int compute_sha256_hex(const unsigned char *data, size_t length,
        char *output, size_t capacity) {
    HMODULE bcrypt = LoadLibraryW(L"bcrypt.dll");
    bcrypt_open_fn open_algorithm;
    bcrypt_get_property_fn get_property;
    bcrypt_create_hash_fn create_hash;
    bcrypt_hash_data_fn hash_data;
    bcrypt_finish_hash_fn finish_hash;
    bcrypt_destroy_hash_fn destroy_hash;
    bcrypt_close_fn close_algorithm;
    BCRYPT_ALG_HANDLE algorithm = NULL;
    BCRYPT_HASH_HANDLE hash = NULL;
    PUCHAR object = NULL;
    ULONG object_size = 0;
    ULONG result_size = 0;
    unsigned char digest[32];
    static const char HEX[] = "0123456789abcdef";
    int ok = 0;
    size_t index;

    if (bcrypt == NULL || capacity < 65) {
        return 0;
    }
    open_algorithm = (bcrypt_open_fn)(void *)GetProcAddress(bcrypt, "BCryptOpenAlgorithmProvider");
    get_property = (bcrypt_get_property_fn)(void *)GetProcAddress(bcrypt, "BCryptGetProperty");
    create_hash = (bcrypt_create_hash_fn)(void *)GetProcAddress(bcrypt, "BCryptCreateHash");
    hash_data = (bcrypt_hash_data_fn)(void *)GetProcAddress(bcrypt, "BCryptHashData");
    finish_hash = (bcrypt_finish_hash_fn)(void *)GetProcAddress(bcrypt, "BCryptFinishHash");
    destroy_hash = (bcrypt_destroy_hash_fn)(void *)GetProcAddress(bcrypt, "BCryptDestroyHash");
    close_algorithm = (bcrypt_close_fn)(void *)GetProcAddress(bcrypt, "BCryptCloseAlgorithmProvider");
    if (open_algorithm == NULL || get_property == NULL || create_hash == NULL
            || hash_data == NULL || finish_hash == NULL || destroy_hash == NULL
            || close_algorithm == NULL) {
        return 0;
    }
    if (open_algorithm(&algorithm, BCRYPT_SHA256_ALGORITHM, NULL, 0) < 0) {
        return 0;
    }
    if (get_property(algorithm, BCRYPT_OBJECT_LENGTH, (PUCHAR)&object_size,
            sizeof(object_size), &result_size, 0) < 0 || object_size == 0) {
        close_algorithm(algorithm);
        return 0;
    }
    object = (PUCHAR)malloc(object_size);
    if (object == NULL) {
        close_algorithm(algorithm);
        return 0;
    }
    if (create_hash(algorithm, &hash, object, object_size, NULL, 0, 0) >= 0
            && hash_data(hash, (PUCHAR)data, (ULONG)length, 0) >= 0
            && finish_hash(hash, digest, (ULONG)sizeof(digest), 0) >= 0) {
        for (index = 0; index < sizeof(digest); ++index) {
            output[index * 2] = HEX[digest[index] >> 4];
            output[index * 2 + 1] = HEX[digest[index] & 0x0F];
        }
        output[64] = '\0';
        ok = 1;
    }
    if (hash != NULL) {
        destroy_hash(hash);
    }
    free(object);
    close_algorithm(algorithm);
    return ok;
}

static int read_machine_guid(wchar_t *guid, DWORD capacity) {
    HKEY key = NULL;
    DWORD type = 0;
    DWORD bytes = capacity * sizeof(wchar_t);
    LONG result = RegOpenKeyExW(HKEY_LOCAL_MACHINE,
            L"SOFTWARE\\Microsoft\\Cryptography", 0,
            KEY_READ | KEY_WOW64_64KEY, &key);
    if (result != ERROR_SUCCESS) {
        return 0;
    }
    result = RegQueryValueExW(key, L"MachineGuid", NULL, &type,
            (LPBYTE)guid, &bytes);
    RegCloseKey(key);
    if (result != ERROR_SUCCESS || (type != REG_SZ && type != REG_EXPAND_SZ)
            || bytes < sizeof(wchar_t)) {
        return 0;
    }
    guid[capacity - 1] = L'\0';
    return guid[0] != L'\0';
}

static void lowercase_ascii(wchar_t *value) {
    for (; *value != L'\0'; ++value) {
        if (*value >= L'A' && *value <= L'Z') {
            *value = (wchar_t)(*value - L'A' + L'a');
        }
    }
}

static jstring JNICALL native_hwid(JNIEnv *env, jclass bridge) {
    wchar_t guid[128];
    wchar_t canonical[256];
    DWORD serial = 0;
    char bytes[512];
    char hex[65];
    int length;
    (void)bridge;
    guid[0] = L'\0';
    if (!read_machine_guid(guid, (DWORD)(sizeof(guid) / sizeof(guid[0])))) {
        wcscpy(guid, L"unknown-guid");
    }
    lowercase_ascii(guid);
    GetVolumeInformationW(L"C:\\", NULL, 0, &serial, NULL, NULL, NULL, 0);
    swprintf(canonical, sizeof(canonical) / sizeof(canonical[0]),
            L"uwutils-hwid|%ls|%08X", guid, (unsigned int)serial);
    length = WideCharToMultiByte(CP_UTF8, 0, canonical, -1, bytes,
            (int)sizeof(bytes), NULL, NULL);
    if (length <= 1 || !compute_sha256_hex((const unsigned char *)bytes,
            (size_t)(length - 1), hex, sizeof(hex))) {
        return NULL;
    }
    return (*env)->NewStringUTF(env, hex);
}

static void log_jvmti_failure(const wchar_t *operation, jvmtiError error,
        jclass target, const wchar_t *extra) {
    char *error_name = NULL;
    char *class_signature = NULL;
    const char *resolved_error_name = "unknown";
    const char *resolved_class_signature = "<unknown>";
    wchar_t detail[UWUTILS_STATUS_MESSAGE_CAPACITY];
    if (g_jvmti == NULL || error == JVMTI_ERROR_NONE) {
        return;
    }
    if ((*g_jvmti)->GetErrorName(g_jvmti, error, &error_name)
            == JVMTI_ERROR_NONE && error_name != NULL) {
        resolved_error_name = error_name;
    }
    if (target != NULL && (*g_jvmti)->GetClassSignature(g_jvmti, target,
            &class_signature, NULL) == JVMTI_ERROR_NONE
            && class_signature != NULL) {
        resolved_class_signature = class_signature;
    }
    swprintf(detail, sizeof(detail) / sizeof(detail[0]),
            L"%ls failed: jvmti=%d (%hs), target=%hs%ls", operation,
            error, resolved_error_name, resolved_class_signature,
            extra != NULL ? extra : L"");
    report_failure(detail);
    if (error_name != NULL) {
        (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)error_name);
    }
    if (class_signature != NULL) {
        (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)class_signature);
    }
}

static void JNICALL class_file_load_hook(
        jvmtiEnv *jvmti_env,
        JNIEnv *env,
        jclass class_being_redefined,
        jobject loader,
        const char *name,
        jobject protection_domain,
        jint class_data_len,
        const unsigned char *class_data,
        jint *new_class_data_len,
        unsigned char **new_class_data) {
    unsigned char *copy;
    (void)jvmti_env;
    (void)protection_domain;
    if (new_class_data_len != NULL) {
        *new_class_data_len = 0;
    }
    if (new_class_data != NULL) {
        *new_class_data = NULL;
    }
    if (env == NULL || class_data == NULL || class_data_len <= 0) {
        return;
    }
    if (class_being_redefined != NULL && g_capture_class != NULL
            && (*env)->IsSameObject(env, class_being_redefined,
                    g_capture_class)) {
        copy = (unsigned char *)HeapAlloc(GetProcessHeap(), 0,
                (SIZE_T)class_data_len);
        if (copy == NULL) {
            return;
        }
        memcpy(copy, class_data, (size_t)class_data_len);
        if (g_capture_bytes != NULL) {
            HeapFree(GetProcessHeap(), 0, g_capture_bytes);
        }
        g_capture_bytes = copy;
        g_capture_length = class_data_len;
        return;
    }
    if (InterlockedCompareExchange(&g_load_hook_active, 0, 0) == 0
            || class_being_redefined != NULL
            || name == NULL
            || is_payload_class(name)
            || g_hook_class == NULL || g_hook_transform == NULL
            || current_hook_depth() >= 8
            || new_class_data == NULL || new_class_data_len == NULL) {
        return;
    }
    if (g_game_loader != NULL
            && (loader == NULL
                    || !(*env)->IsSameObject(env, loader, g_game_loader))) {
        return;
    }

    {
        static volatile LONG hook_trace_count = 0;
        if (InterlockedIncrement(&hook_trace_count) <= 12) {
            fprintf(stderr, "[uwutils-native] hook #%ld %s len=%d\n",
                    (long)hook_trace_count, name, (int)class_data_len);
            fflush(stderr);
        }
    }
    set_hook_depth(current_hook_depth() + 1);
    {
        jbyteArray original = (*env)->NewByteArray(env, class_data_len);
        jstring class_name = original == NULL ? NULL : (*env)->NewStringUTF(env, name);
        jbyteArray transformed = NULL;
        if (original != NULL) {
            (*env)->SetByteArrayRegion(env, original, 0, class_data_len,
                    (const jbyte *)class_data);
        }
        if (original != NULL && class_name != NULL) {
            transformed = (jbyteArray)(*env)->CallStaticObjectMethod(env,
                    g_hook_class, g_hook_transform, class_name, original);
        }
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            transformed = NULL;
        }
        if (class_name != NULL) {
            (*env)->DeleteLocalRef(env, class_name);
        }
        if (original != NULL) {
            (*env)->DeleteLocalRef(env, original);
        }
        if (transformed != NULL) {
            jsize transformed_length = (*env)->GetArrayLength(env, transformed);
            unsigned char *allocated = NULL;
            if (transformed_length > 0
                    && (*g_jvmti)->Allocate(g_jvmti,
                            (jlong)transformed_length, &allocated) == JVMTI_ERROR_NONE
                    && allocated != NULL) {
                (*env)->GetByteArrayRegion(env, transformed, 0,
                        transformed_length, (jbyte *)allocated);
                *new_class_data = allocated;
                *new_class_data_len = transformed_length;
            }
            (*env)->DeleteLocalRef(env, transformed);
        }
    }
    set_hook_depth(current_hook_depth() - 1);
}

jint uwutils_initialize_jvmti(JavaVM *vm) {
    jvmtiCapabilities potential;
    jvmtiCapabilities requested;
    jvmtiEventCallbacks callbacks;
    jint get_env_result;
    jvmtiError error;

    if (vm == NULL) {
        return JNI_ERR;
    }
    g_vm = vm;
    get_env_result = (*vm)->GetEnv(vm, (void **)&g_jvmti, JVMTI_VERSION_1_2);
    if (get_env_result != JNI_OK || g_jvmti == NULL) {
        uwutils_log(L"JVMTI 1.2 is unavailable: %d", get_env_result);
        g_jvmti = NULL;
        return JNI_ERR;
    }

    memset(&potential, 0, sizeof(potential));
    memset(&requested, 0, sizeof(requested));
    error = (*g_jvmti)->GetPotentialCapabilities(g_jvmti, &potential);
    if (error != JVMTI_ERROR_NONE) {
        uwutils_log(L"GetPotentialCapabilities failed: %d", error);
        return JNI_ERR;
    }
    requested.can_redefine_classes = potential.can_redefine_classes;
    requested.can_redefine_any_class = potential.can_redefine_any_class;
    requested.can_retransform_classes = potential.can_retransform_classes;
    requested.can_retransform_any_class = potential.can_retransform_any_class;
    error = (*g_jvmti)->AddCapabilities(g_jvmti, &requested);
    if (error != JVMTI_ERROR_NONE) {
        uwutils_log(L"AddCapabilities failed: %d", error);
        return JNI_ERR;
    }

    memset(&callbacks, 0, sizeof(callbacks));
    callbacks.ClassFileLoadHook = class_file_load_hook;
    error = (*g_jvmti)->SetEventCallbacks(g_jvmti, &callbacks,
            (jint)sizeof(callbacks));
    if (error != JVMTI_ERROR_NONE) {
        uwutils_log(L"SetEventCallbacks failed: %d", error);
        return JNI_ERR;
    }
    return JNI_OK;
}

static jint JNICALL native_scb(
        JNIEnv *env, jclass bridge, jclass target, jbyteArray class_bytes) {
    jvmtiClassDefinition definition;
    jbyte *bytes;
    jsize length;
    jvmtiError error;
    (void)bridge;
    set_last_error(NULL);
    if (g_jvmti == NULL) {
        report_failure(L"scb RedefineClasses failed: JVMTI is unavailable");
        return JVMTI_ERROR_INVALID_ENVIRONMENT;
    }
    if (target == NULL || class_bytes == NULL) {
        report_failure(L"scb RedefineClasses failed: null target or bytes");
        return JVMTI_ERROR_ILLEGAL_ARGUMENT;
    }
    length = (*env)->GetArrayLength(env, class_bytes);
    bytes = (*env)->GetByteArrayElements(env, class_bytes, NULL);
    if (bytes == NULL) {
        report_failure(L"scb RedefineClasses failed: out of memory");
        return JVMTI_ERROR_OUT_OF_MEMORY;
    }
    definition.klass = target;
    definition.class_byte_count = length;
    definition.class_bytes = (const unsigned char *)bytes;
    error = (*g_jvmti)->RedefineClasses(g_jvmti, 1, &definition);
    (*env)->ReleaseByteArrayElements(env, class_bytes, bytes, JNI_ABORT);
    if (error != JVMTI_ERROR_NONE) {
        wchar_t extra[64];
        swprintf(extra, sizeof(extra) / sizeof(extra[0]),
                L", bytes=%d", (int)length);
        log_jvmti_failure(L"scb RedefineClasses", error, target, extra);
    }
    return (jint)error;
}

static jbyteArray JNICALL native_gcb(
        JNIEnv *env, jclass bridge, jclass target) {
    jbyteArray result = NULL;
    jvmtiError error = JVMTI_ERROR_NONE;
    (void)bridge;
    set_last_error(NULL);
    if (g_jvmti == NULL) {
        report_failure(L"gcb RetransformClasses failed: JVMTI is unavailable");
        return NULL;
    }
    if (target == NULL) {
        report_failure(L"gcb RetransformClasses failed: null target class");
        return NULL;
    }

    AcquireSRWLockExclusive(&g_capture_lock);
    if (g_capture_bytes != NULL) {
        HeapFree(GetProcessHeap(), 0, g_capture_bytes);
        g_capture_bytes = NULL;
    }
    g_capture_length = 0;
    g_capture_class = (jclass)(*env)->NewGlobalRef(env, target);
    if (g_capture_class == NULL) {
        ReleaseSRWLockExclusive(&g_capture_lock);
        report_failure(L"gcb RetransformClasses failed: NewGlobalRef failed");
        return NULL;
    }

    if (InterlockedCompareExchange(&g_load_hook_active, 0, 0) == 0) {
        error = (*g_jvmti)->SetEventNotificationMode(g_jvmti, JVMTI_ENABLE,
                JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, NULL);
    }
    if (error == JVMTI_ERROR_NONE) {
        error = (*g_jvmti)->RetransformClasses(g_jvmti, 1, &target);
        if (InterlockedCompareExchange(&g_load_hook_active, 0, 0) == 0) {
            (*g_jvmti)->SetEventNotificationMode(g_jvmti, JVMTI_DISABLE,
                    JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, NULL);
        }
    }
    if (error == JVMTI_ERROR_NONE && g_capture_bytes != NULL
            && g_capture_length > 0) {
        result = (*env)->NewByteArray(env, g_capture_length);
        if (result != NULL) {
            (*env)->SetByteArrayRegion(env, result, 0, g_capture_length,
                    (const jbyte *)g_capture_bytes);
        } else {
            report_failure(L"gcb RetransformClasses failed: NewByteArray "
                    L"returned null");
        }
    } else {
        wchar_t extra[80];
        swprintf(extra, sizeof(extra) / sizeof(extra[0]),
                L", captured=%d bytes", (int)g_capture_length);
        if (error != JVMTI_ERROR_NONE) {
            log_jvmti_failure(L"gcb RetransformClasses", error, target, extra);
        } else {
            wchar_t detail[UWUTILS_STATUS_MESSAGE_CAPACITY];
            swprintf(detail, sizeof(detail) / sizeof(detail[0]),
                    L"gcb RetransformClasses returned no class file bytes "
                    L"for the target%ls", extra);
            report_failure(detail);
        }
    }

    (*env)->DeleteGlobalRef(env, g_capture_class);
    g_capture_class = NULL;
    if (g_capture_bytes != NULL) {
        HeapFree(GetProcessHeap(), 0, g_capture_bytes);
        g_capture_bytes = NULL;
    }
    g_capture_length = 0;
    ReleaseSRWLockExclusive(&g_capture_lock);
    return result;
}

static jint JNICALL native_enable_load_hook(
        JNIEnv *env, jclass bridge, jobject loader, jclass hook_class) {
    jmethodID transform;
    jvmtiError error;
    jobject loader_ref;
    jclass hook_ref;
    (void)bridge;
    set_last_error(NULL);
    if (g_jvmti == NULL) {
        report_failure(L"enableLoadHook failed: JVMTI is unavailable");
        return JNI_ERR;
    }
    if (loader == NULL || hook_class == NULL) {
        report_failure(L"enableLoadHook failed: null loader or hook class");
        return JNI_ERR;
    }
    transform = (*env)->GetStaticMethodID(env, hook_class, "transformOnLoad",
            "(Ljava/lang/String;[B)[B");
    if (transform == NULL) {
        uwutils_log_pending_exception(env,
                L"enableLoadHook resolve transformOnLoad");
        report_failure(L"enableLoadHook failed: transformOnLoad not found");
        return JNI_ERR;
    }
    loader_ref = (*env)->NewGlobalRef(env, loader);
    hook_ref = (jclass)(*env)->NewGlobalRef(env, hook_class);
    if (loader_ref == NULL || hook_ref == NULL) {
        if (loader_ref != NULL) (*env)->DeleteGlobalRef(env, loader_ref);
        if (hook_ref != NULL) (*env)->DeleteGlobalRef(env, hook_ref);
        report_failure(L"enableLoadHook failed: NewGlobalRef failed");
        return JNI_ERR;
    }
    if (g_game_loader != NULL) {
        (*env)->DeleteGlobalRef(env, g_game_loader);
    }
    if (g_hook_class != NULL) {
        (*env)->DeleteGlobalRef(env, g_hook_class);
    }
    g_game_loader = loader_ref;
    g_hook_class = hook_ref;
    g_hook_transform = transform;
    InterlockedExchange(&g_load_hook_active, 1);
    error = (*g_jvmti)->SetEventNotificationMode(g_jvmti, JVMTI_ENABLE,
            JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, NULL);
    if (error != JVMTI_ERROR_NONE) {
        InterlockedExchange(&g_load_hook_active, 0);
        log_jvmti_failure(L"enableLoadHook SetEventNotificationMode",
                error, NULL, NULL);
        return (jint)error;
    }
    uwutils_log(L"persistent ClassFileLoadHook enabled");
    return JNI_OK;
}

static jclass JNICALL native_find_loaded_class(
        JNIEnv *env, jclass bridge, jstring internal_name) {
    const char *name;
    size_t name_length;
    jint count = 0;
    jclass *classes = NULL;
    jclass result = NULL;
    jint index;
    jvmtiError loaded_error;
    (void)bridge;
    if (g_jvmti == NULL || internal_name == NULL) {
        return NULL;
    }
    name = (*env)->GetStringUTFChars(env, internal_name, NULL);
    if (name == NULL) {
        return NULL;
    }
    name_length = strlen(name);
    while (name_length > 0 && (name[name_length - 1] == '\r'
            || name[name_length - 1] == '\n')) {
        name_length--;
    }
    loaded_error = (*g_jvmti)->GetLoadedClasses(g_jvmti, &count, &classes);
    if (loaded_error != JVMTI_ERROR_NONE || classes == NULL) {
        wchar_t detail[96];
        swprintf(detail, sizeof(detail) / sizeof(detail[0]),
                L"findLoadedClass(%hs): GetLoadedClasses err=%d",
                name, (int)loaded_error);
        set_last_error(detail);
        (*env)->ReleaseStringUTFChars(env, internal_name, name);
        return NULL;
    }
    for (index = 0; index < count && result == NULL; ++index) {
        char *signature = NULL;
        if ((*g_jvmti)->GetClassSignature(g_jvmti, classes[index],
                &signature, NULL) == JVMTI_ERROR_NONE && signature != NULL) {
            size_t signature_length = strlen(signature);
            if (signature_length == name_length + 2 && signature[0] == 'L'
                    && signature[signature_length - 1] == ';'
                    && strncmp(signature + 1, name, name_length) == 0) {
                int loader_matches = 1;
                if (g_game_loader != NULL) {
                    jobject actual = NULL;
                    loader_matches = 0;
                    if ((*g_jvmti)->GetClassLoader(g_jvmti, classes[index],
                            &actual) == JVMTI_ERROR_NONE && actual != NULL) {
                        loader_matches = (*env)->IsSameObject(env, actual,
                                g_game_loader) ? 1 : 0;
                        (*env)->DeleteLocalRef(env, actual);
                    }
                }
                if (loader_matches) {
                    result = (jclass)(*env)->NewLocalRef(env, classes[index]);
                }
            }
            (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)signature);
        }
    }
    if (result == NULL) {
        wchar_t detail[128];
        swprintf(detail, sizeof(detail) / sizeof(detail[0]),
                L"findLoadedClass(%hs): not among %d loaded classes",
                name, (int)count);
        set_last_error(detail);
    }
    for (index = 0; index < count; ++index) {
        (*env)->DeleteLocalRef(env, classes[index]);
    }
    (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)classes);
    (*env)->ReleaseStringUTFChars(env, internal_name, name);
    return result;
}

static jboolean JNICALL native_is_loaded(
        JNIEnv *env, jclass bridge, jstring internal_name) {
    const char *name;
    size_t name_length;
    jint count = 0;
    jclass *classes = NULL;
    jboolean found = JNI_FALSE;
    jint index;
    jvmtiError loaded_error;
    (void)bridge;
    if (g_jvmti == NULL || internal_name == NULL) {
        return JNI_FALSE;
    }
    name = (*env)->GetStringUTFChars(env, internal_name, NULL);
    if (name == NULL) {
        return JNI_FALSE;
    }
    name_length = strlen(name);
    loaded_error = (*g_jvmti)->GetLoadedClasses(g_jvmti, &count, &classes);
    if (loaded_error != JVMTI_ERROR_NONE || classes == NULL) {
        wchar_t detail[96];
        swprintf(detail, sizeof(detail) / sizeof(detail[0]),
                L"isLoaded(%hs): GetLoadedClasses err=%d", name, (int)loaded_error);
        set_last_error(detail);
        (*env)->ReleaseStringUTFChars(env, internal_name, name);
        return JNI_FALSE;
    }
    for (index = 0; index < count && !found; ++index) {
        char *signature = NULL;
        if ((*g_jvmti)->GetClassSignature(g_jvmti, classes[index],
                &signature, NULL) == JVMTI_ERROR_NONE && signature != NULL) {
            size_t sig_len = strlen(signature);
            if (sig_len == name_length + 2 && signature[0] == 'L'
                    && signature[sig_len - 1] == ';'
                    && strncmp(signature + 1, name, name_length) == 0) {
                if (g_game_loader == NULL) {
                    found = JNI_TRUE;
                } else {
                    jobject actual = NULL;
                    if ((*g_jvmti)->GetClassLoader(g_jvmti, classes[index],
                            &actual) == JVMTI_ERROR_NONE && actual != NULL) {
                        if ((*env)->IsSameObject(env, actual, g_game_loader)) {
                            found = JNI_TRUE;
                        }
                        (*env)->DeleteLocalRef(env, actual);
                    }
                }
            }
            (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)signature);
        }
    }
    for (index = 0; index < count; ++index) {
        (*env)->DeleteLocalRef(env, classes[index]);
    }
    (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)classes);
    (*env)->ReleaseStringUTFChars(env, internal_name, name);
    return found;
}

static void JNICALL native_progress(
        JNIEnv *env, jclass bridge, jint percent, jstring text) {
    wchar_t buffer[UWUTILS_STATUS_MESSAGE_CAPACITY];
    const jchar *characters = NULL;
    jsize length;
    jsize index;
    (void)bridge;
    buffer[0] = L'\0';
    if (text != NULL) {
        characters = (*env)->GetStringChars(env, text, NULL);
        if (characters != NULL) {
            length = (*env)->GetStringLength(env, text);
            if (length > (jsize)(UWUTILS_STATUS_MESSAGE_CAPACITY - 1)) {
                length = (jsize)(UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
            }
            for (index = 0; index < length; ++index) {
                buffer[index] = (wchar_t)characters[index];
            }
            buffer[length] = L'\0';
            (*env)->ReleaseStringChars(env, text, characters);
        }
    }
    if (percent < 0) {
        uwutils_status_finish(0, buffer[0] != L'\0' ? buffer
                : L"Runtime bootstrap failed");
    } else if (percent >= 100) {
        uwutils_status_finish(1, buffer[0] != L'\0' ? buffer
                : L"Injection complete");
    } else {
        uwutils_status_update((int)percent, buffer);
    }
}

static jstring JNICALL native_last_error(JNIEnv *env, jclass bridge) {
    wchar_t copy[UWUTILS_STATUS_MESSAGE_CAPACITY];
    jsize length;
    (void)bridge;
    AcquireSRWLockExclusive(&g_last_error_lock);
    wcsncpy(copy, g_last_error, UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
    copy[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
    ReleaseSRWLockExclusive(&g_last_error_lock);
    length = (jsize)wcslen(copy);
    return (*env)->NewString(env, (const jchar *)copy, length);
}

jint uwutils_register_native_bridge(JNIEnv *env, jclass bridge_class) {
    JNINativeMethod methods[] = {
        {"gcb", "(Ljava/lang/Class;)[B", (void *)native_gcb},
        {"scb", "(Ljava/lang/Class;[B)I", (void *)native_scb},
        {"hwid", "()Ljava/lang/String;", (void *)native_hwid},
        {"nativeProgress", "(ILjava/lang/String;)V", (void *)native_progress},
        {"lastError", "()Ljava/lang/String;", (void *)native_last_error},
        {"enableLoadHook", "(Ljava/lang/ClassLoader;Ljava/lang/Class;)I",
                (void *)native_enable_load_hook},
        {"isLoaded", "(Ljava/lang/String;)Z", (void *)native_is_loaded},
        {"findLoadedClass", "(Ljava/lang/String;)Ljava/lang/Class;",
                (void *)native_find_loaded_class},
    };
    return (*env)->RegisterNatives(env, bridge_class, methods,
            (jint)(sizeof(methods) / sizeof(methods[0])));
}

void uwutils_release_native_bridge(JNIEnv *env) {
    InterlockedExchange(&g_load_hook_active, 0);
    AcquireSRWLockExclusive(&g_capture_lock);
    if (g_capture_bytes != NULL) {
        HeapFree(GetProcessHeap(), 0, g_capture_bytes);
        g_capture_bytes = NULL;
    }
    g_capture_length = 0;
    ReleaseSRWLockExclusive(&g_capture_lock);
    if (env != NULL) {
        if (g_game_loader != NULL) {
            (*env)->DeleteGlobalRef(env, g_game_loader);
            g_game_loader = NULL;
        }
        if (g_hook_class != NULL) {
            (*env)->DeleteGlobalRef(env, g_hook_class);
            g_hook_class = NULL;
        }
    }
    g_hook_transform = NULL;
}
