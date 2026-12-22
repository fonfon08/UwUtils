#include "uwutils_native.h"

#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>

JavaVM *g_vm = NULL;
jvmtiEnv *g_jvmti = NULL;
HMODULE g_module = NULL;

static volatile LONG g_loaded_by_jni = 0;
static HANDLE g_bootstrap_mutex = NULL;
static HANDLE g_status_mapping = NULL;
static uwutils_shared_status *g_status = NULL;
static volatile LONG g_status_lock = 0;
static LONG g_status_last_percent = 0;

static void status_lock(void) {
    while (InterlockedCompareExchange(&g_status_lock, 1, 0) != 0) {
        Sleep(0);
    }
}

static void status_unlock(void) {
    InterlockedExchange(&g_status_lock, 0);
}

static void status_write(int percent, int state, const wchar_t *message) {
    if (g_status == NULL) {
        return;
    }
    if (percent < 0) percent = 0;
    if (percent > 100) percent = 100;
    status_lock();
    if (message == NULL) {
        g_status->message[0] = L'\0';
    } else {
        wcsncpy(g_status->message, message,
                UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
        g_status->message[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
    }
    MemoryBarrier();
    InterlockedExchange(&g_status->percent, (LONG)percent);
    if (state != UWUTILS_STATUS_RUNNING) {
        InterlockedExchange(&g_status->state, (LONG)state);
    }
    status_unlock();
}

void uwutils_status_attach(void) {
    wchar_t name[64];
    if (g_status != NULL) {
        return;
    }
    swprintf(name, sizeof(name) / sizeof(name[0]),
            L"Local\\UwUtilsStatus-%lu",
            (unsigned long)GetCurrentProcessId());
    g_status_mapping = OpenFileMappingW(FILE_MAP_ALL_ACCESS, FALSE, name);
    if (g_status_mapping == NULL) {
        return;
    }
    g_status = (uwutils_shared_status *)MapViewOfFile(g_status_mapping,
            FILE_MAP_ALL_ACCESS, 0, 0, sizeof(uwutils_shared_status));
    if (g_status == NULL) {
        CloseHandle(g_status_mapping);
        g_status_mapping = NULL;
        return;
    }
    if (g_status->magic != UWUTILS_STATUS_MAGIC) {
        UnmapViewOfFile(g_status);
        CloseHandle(g_status_mapping);
        g_status = NULL;
        g_status_mapping = NULL;
    }
}

void uwutils_status_update(int percent, const wchar_t *message) {
    if (percent < 0) percent = 0;
    if (percent > 100) percent = 100;
    g_status_last_percent = percent;
    status_write(percent, UWUTILS_STATUS_RUNNING, message);
}

void uwutils_status_note(const wchar_t *message) {
    if (g_status == NULL || message == NULL) {
        return;
    }
    status_lock();
    wcsncpy(g_status->message, message,
            UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
    g_status->message[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
    status_unlock();
}

void uwutils_status_finish(int success, const wchar_t *message) {
    int percent = success ? 100 : (int)g_status_last_percent;
    status_write(percent, success ? UWUTILS_STATUS_SUCCESS
            : UWUTILS_STATUS_FAILURE, message);
}

void uwutils_log(const wchar_t *format, ...) {
    wchar_t message[2048];
    wchar_t line[2304];
    SYSTEMTIME now;
    va_list arguments;

    message[0] = L'\0';
    va_start(arguments, format);
    vswprintf(message, 2048, format, arguments);
    va_end(arguments);
    GetLocalTime(&now);
    swprintf(line, 2304,
            L"[%04u-%02u-%02u %02u:%02u:%02u.%03u] %ls\r\n",
            now.wYear, now.wMonth, now.wDay, now.wHour, now.wMinute,
            now.wSecond, now.wMilliseconds, message);
    OutputDebugStringW(line);
    {
        wchar_t temp[MAX_PATH];
        wchar_t log_path[MAX_PATH];
        DWORD temp_length = GetTempPathW(MAX_PATH, temp);
        if (temp_length > 0 && temp_length < MAX_PATH) {
            swprintf(log_path, MAX_PATH, L"%lsuwutils-native.log", temp);
            {
                HANDLE log_file = CreateFileW(log_path, FILE_APPEND_DATA,
                        FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_ALWAYS,
                        FILE_ATTRIBUTE_NORMAL, NULL);
                if (log_file != INVALID_HANDLE_VALUE) {
                    char utf8[8192];
                    int utf8_length = WideCharToMultiByte(CP_UTF8, 0, line, -1,
                            utf8, (int)sizeof(utf8), NULL, NULL);
                    DWORD written = 0;
                    if (utf8_length > 1) {
                        WriteFile(log_file, utf8, (DWORD)(utf8_length - 1),
                                &written, NULL);
                    }
                    CloseHandle(log_file);
                }
            }
        }
    }
}

/*
 * Reads a resource from this module's own PE image. Works for a normally
 * loaded DLL and for the injector's manual mapping, where the Win32 resource
 * APIs cannot see the image.
 */
static int read_own_resource(DWORD resource_id, const unsigned char **data,
        DWORD *size) {
    const unsigned char *base = (const unsigned char *)g_module;
    DWORD pe_offset;
    const IMAGE_NT_HEADERS64 *nt;
    const IMAGE_DATA_DIRECTORY *directory;
    const unsigned char *resource_base;
    const IMAGE_RESOURCE_DIRECTORY *root;
    const IMAGE_RESOURCE_DIRECTORY_ENTRY *entries;
    const IMAGE_RESOURCE_DIRECTORY *level;
    DWORD index;
    DWORD count;
    DWORD offset;

    if (base == NULL || data == NULL || size == NULL) {
        return 0;
    }
    if (base[0] != 'M' || base[1] != 'Z') {
        return 0;
    }
    pe_offset = *(const DWORD *)(base + 0x3C);
    nt = (const IMAGE_NT_HEADERS64 *)(base + pe_offset);
    if (nt->Signature != IMAGE_NT_SIGNATURE
            || nt->OptionalHeader.Magic != IMAGE_NT_OPTIONAL_HDR64_MAGIC) {
        return 0;
    }
    directory = &nt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_RESOURCE];
    if (directory->VirtualAddress == 0 || directory->Size == 0) {
        return 0;
    }
    resource_base = base + directory->VirtualAddress;
    root = (const IMAGE_RESOURCE_DIRECTORY *)resource_base;
    entries = (const IMAGE_RESOURCE_DIRECTORY_ENTRY *)(root + 1);
    count = root->NumberOfNamedEntries + root->NumberOfIdEntries;

    level = NULL;
    for (index = 0; index < count; ++index) {
        if (entries[index].NameIsString == 0
                && entries[index].Id == (DWORD)(uintptr_t)RT_RCDATA
                && entries[index].DataIsDirectory != 0) {
            offset = entries[index].OffsetToDirectory & 0x7FFFFFFF;
            level = (const IMAGE_RESOURCE_DIRECTORY *)(resource_base + offset);
            break;
        }
    }
    if (level == NULL) {
        return 0;
    }
    entries = (const IMAGE_RESOURCE_DIRECTORY_ENTRY *)(level + 1);
    count = level->NumberOfNamedEntries + level->NumberOfIdEntries;
    level = NULL;
    for (index = 0; index < count; ++index) {
        if (entries[index].NameIsString == 0
                && entries[index].Id == resource_id
                && entries[index].DataIsDirectory != 0) {
            offset = entries[index].OffsetToDirectory & 0x7FFFFFFF;
            level = (const IMAGE_RESOURCE_DIRECTORY *)(resource_base + offset);
            break;
        }
    }
    if (level == NULL) {
        return 0;
    }
    entries = (const IMAGE_RESOURCE_DIRECTORY_ENTRY *)(level + 1);
    count = level->NumberOfNamedEntries + level->NumberOfIdEntries;
    for (index = 0; index < count; ++index) {
        if (entries[index].DataIsDirectory == 0) {
            const IMAGE_RESOURCE_DATA_ENTRY *entry =
                    (const IMAGE_RESOURCE_DATA_ENTRY *)(resource_base
                            + entries[index].OffsetToData);
            *data = base + entry->OffsetToData;
            *size = entry->Size;
            return *size > 0;
        }
    }
    return 0;
}

void uwutils_log_pending_exception(JNIEnv *env, const wchar_t *context) {
    jthrowable throwable;
    jclass throwable_class;
    jmethodID to_string;
    jstring text;
    const jchar *characters;
    jsize length;
    wchar_t buffer[1024];
    if (env == NULL || !(*env)->ExceptionCheck(env)) {
        uwutils_log(L"%ls failed without a Java exception", context);
        return;
    }
    throwable = (*env)->ExceptionOccurred(env);
    (*env)->ExceptionClear(env);
    throwable_class = (*env)->FindClass(env, "java/lang/Throwable");
    to_string = throwable_class == NULL ? NULL : (*env)->GetMethodID(
            env, throwable_class, "toString", "()Ljava/lang/String;");
    text = to_string == NULL ? NULL : (jstring)(*env)->CallObjectMethod(
            env, throwable, to_string);
    if (text == NULL || (*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        uwutils_log(L"%ls raised an unreadable Java exception", context);
        return;
    }
    characters = (*env)->GetStringChars(env, text, NULL);
    length = (*env)->GetStringLength(env, text);
    if (characters != NULL) {
        size_t copied = (size_t)length < 1023 ? (size_t)length : 1023;
        memcpy(buffer, characters, copied * sizeof(wchar_t));
        buffer[copied] = L'\0';
        (*env)->ReleaseStringChars(env, text, characters);
        uwutils_log(L"%ls: %ls", context, buffer);
    }
}

static jclass define_bootstrap_class(JNIEnv *env, DWORD resource_id,
        const char *name) {
    const unsigned char *bytes = NULL;
    DWORD size = 0;
    jclass result;
    if (!read_own_resource(resource_id, &bytes, &size)) {
        uwutils_log(L"bootstrap class resource %lu is missing", resource_id);
        return NULL;
    }
    result = (*env)->DefineClass(env, name, NULL, (const jbyte *)bytes,
            (jsize)size);
    if (result == NULL || (*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"DefineClass PayloadLoader");
        return NULL;
    }
    return result;
}

static jclass define_bootstrap_classes(JNIEnv *env) {
    jclass payload = define_bootstrap_class(env, 422, "PayloadLoader");
    jclass memory_loader;
    jclass stream_handler;
    jclass connection;
    if (payload == NULL) {
        return NULL;
    }
    memory_loader = define_bootstrap_class(env, 423, "PayloadLoader$MemoryLoader");
    stream_handler = define_bootstrap_class(env, 424, "PayloadLoader$MemoryURLStreamHandler");
    connection = define_bootstrap_class(env, 425, "PayloadLoader$MemoryURLConnection");
    if (memory_loader == NULL || stream_handler == NULL || connection == NULL) {
        return NULL;
    }
    (*env)->DeleteLocalRef(env, memory_loader);
    (*env)->DeleteLocalRef(env, stream_handler);
    (*env)->DeleteLocalRef(env, connection);
    return payload;
}

static jobject create_payload_loader(JNIEnv *env, jclass payload_class,
        jobject game_loader) {
    const unsigned char *jar = NULL;
    DWORD jar_size = 0;
    jmethodID install;
    jbyteArray bytes;
    jobject loader;
    if (!read_own_resource(UWUTILS_PAYLOAD_RESOURCE_ID, &jar, &jar_size)) {
        uwutils_log(L"embedded payload resource %d is missing",
                UWUTILS_PAYLOAD_RESOURCE_ID);
        return NULL;
    }
    if (jar_size < 4 || jar[0] != 'P' || jar[1] != 'K') {
        uwutils_log(L"embedded payload resource is invalid");
        return NULL;
    }
    install = (*env)->GetStaticMethodID(env, payload_class, "install",
            "([BLjava/lang/ClassLoader;)Ljava/lang/ClassLoader;");
    if (install == NULL) {
        uwutils_log_pending_exception(env, L"resolve PayloadLoader.install");
        return NULL;
    }
    bytes = (*env)->NewByteArray(env, (jsize)jar_size);
    if (bytes == NULL) {
        uwutils_log(L"could not allocate payload byte array");
        return NULL;
    }
    (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)jar_size,
            (const jbyte *)jar);
    loader = (*env)->CallStaticObjectMethod(env, payload_class, install,
            bytes, game_loader);
    (*env)->DeleteLocalRef(env, bytes);
    if (loader == NULL || (*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"PayloadLoader.install");
        return NULL;
    }
    uwutils_log(L"loaded in-memory payload (%lu bytes)", jar_size);
    return loader;
}

static jobject find_client_thread_loader(JNIEnv *env) {
    jint thread_count = 0;
    jthread *threads = NULL;
    jobject result = NULL;
    jint index;
    if (g_jvmti == NULL) {
        return NULL;
    }
    if ((*g_jvmti)->GetAllThreads(g_jvmti, &thread_count, &threads)
            != JVMTI_ERROR_NONE || threads == NULL) {
        return NULL;
    }
    for (index = 0; index < thread_count; ++index) {
        jvmtiThreadInfo info;
        memset(&info, 0, sizeof(info));
        if (result == NULL
                && (*g_jvmti)->GetThreadInfo(g_jvmti, threads[index], &info)
                        == JVMTI_ERROR_NONE) {
            if (info.name != NULL && strcmp(info.name, "Client thread") == 0
                    && info.context_class_loader != NULL) {
                result = (*env)->NewLocalRef(env, info.context_class_loader);
            }
            if (info.name != NULL) {
                (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)info.name);
            }
            if (info.thread_group != NULL) {
                (*env)->DeleteLocalRef(env, info.thread_group);
            }
            if (info.context_class_loader != NULL) {
                (*env)->DeleteLocalRef(env, info.context_class_loader);
            }
        }
        if (threads[index] != NULL) {
            (*env)->DeleteLocalRef(env, threads[index]);
        }
    }
    (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)threads);
    return result;
}

static jobject find_game_class_loader(JNIEnv *env) {
    jint class_count = 0;
    jclass *classes = NULL;
    jobject result = NULL;
    jobject fallback = NULL;
    jobject lunar = NULL;
    jobject context = NULL;
    jvmtiError error;
    jint index;

    /* On Lunar's named runtime the client thread's context loader is the
     * active game loader even before any net.minecraft class is loaded. */
    context = find_client_thread_loader(env);
    if (context != NULL) {
        jclass loader_class = (*env)->FindClass(env, "java/lang/ClassLoader");
        jmethodID load_class = loader_class == NULL ? NULL
                : (*env)->GetMethodID(env, loader_class, "loadClass",
                        "(Ljava/lang/String;)Ljava/lang/Class;");
        if (load_class != NULL) {
            jstring name = (*env)->NewStringUTF(env,
                    "net.minecraft.client.Minecraft");
            jclass minecraft = name == NULL ? NULL : (jclass)(*env)->CallObjectMethod(
                    env, context, load_class, name);
            if ((*env)->ExceptionCheck(env)) {
                (*env)->ExceptionClear(env);
                minecraft = NULL;
            }
            if (name != NULL) {
                (*env)->DeleteLocalRef(env, name);
            }
            if (minecraft != NULL) {
                jobject defining = NULL;
                if ((*g_jvmti)->GetClassLoader(g_jvmti, minecraft, &defining)
                        == JVMTI_ERROR_NONE && defining != NULL) {
                    result = defining;
                    uwutils_log(L"located Minecraft loader via client thread");
                }
                (*env)->DeleteLocalRef(env, minecraft);
            }
        }
        if (loader_class != NULL) {
            (*env)->DeleteLocalRef(env, loader_class);
        }
        (*env)->DeleteLocalRef(env, context);
        if (result != NULL) {
            return result;
        }
    }
    if (g_jvmti == NULL) {
        return NULL;
    }
    error = (*g_jvmti)->GetLoadedClasses(g_jvmti, &class_count, &classes);
    if (error != JVMTI_ERROR_NONE || classes == NULL) {
        uwutils_log(L"GetLoadedClasses failed: %d", error);
        return NULL;
    }
    for (index = 0; index < class_count; ++index) {
        if (result == NULL) {
            char *signature = NULL;
            if ((*g_jvmti)->GetClassSignature(g_jvmti, classes[index],
                    &signature, NULL) == JVMTI_ERROR_NONE
                    && signature != NULL) {
                int is_minecraft = strcmp(signature,
                        "Lnet/minecraft/client/Minecraft;") == 0;
                int is_minecraft_class = strncmp(signature,
                        "Lnet/minecraft/", 15) == 0;
                int is_lunar_class = strncmp(signature,
                        "Lcom/moonsworth/lunar/", 22) == 0;
                int candidate = is_minecraft
                        || (is_minecraft_class && fallback == NULL)
                        || (is_lunar_class && lunar == NULL);
                if (candidate) {
                    jobject loader = NULL;
                    if ((*g_jvmti)->GetClassLoader(g_jvmti, classes[index],
                            &loader) == JVMTI_ERROR_NONE && loader != NULL) {
                        if (is_minecraft) {
                            result = loader;
                            uwutils_log(L"located Minecraft class loader (exact)");
                        } else if (is_minecraft_class) {
                            fallback = loader;
                        } else {
                            lunar = loader;
                        }
                    }
                }
                (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)signature);
            }
        }
        (*env)->DeleteLocalRef(env, classes[index]);
    }
    (*g_jvmti)->Deallocate(g_jvmti, (unsigned char *)classes);
    if (result == NULL && fallback != NULL) {
        result = fallback;
        fallback = NULL;
        uwutils_log(L"using loader of a loaded Minecraft class");
    }
    if (result == NULL && lunar != NULL) {
        result = lunar;
        lunar = NULL;
        uwutils_log(L"using Lunar class loader");
    }
    if (fallback != NULL) {
        (*env)->DeleteLocalRef(env, fallback);
    }
    if (lunar != NULL) {
        (*env)->DeleteLocalRef(env, lunar);
    }
    return result;
}

static jclass load_bridge_class(JNIEnv *env, jobject loader) {
    jclass loader_class = (*env)->FindClass(env, "java/lang/ClassLoader");
    jmethodID load_class = loader_class == NULL ? NULL
            : (*env)->GetMethodID(env, loader_class, "loadClass",
                    "(Ljava/lang/String;)Ljava/lang/Class;");
    char binary_name[256];
    size_t length = strlen(UWUTILS_BRIDGE_CLASS);
    size_t index;
    jstring name;
    jclass result;
    if (loader_class == NULL || load_class == NULL) {
        uwutils_log_pending_exception(env, L"resolve ClassLoader.loadClass");
        return NULL;
    }
    if (length >= sizeof(binary_name)) {
        uwutils_log(L"bridge class name is too long");
        return NULL;
    }
    /* ClassLoader.loadClass takes a binary name; JNI FindClass takes slashes. */
    for (index = 0; index < length; ++index) {
        char character = UWUTILS_BRIDGE_CLASS[index];
        binary_name[index] = character == '/' ? '.' : character;
    }
    binary_name[length] = '\0';
    name = (*env)->NewStringUTF(env, binary_name);
    if (name == NULL) {
        uwutils_log_pending_exception(env, L"allocate NativeBridge class name");
        return NULL;
    }
    result = (jclass)(*env)->CallObjectMethod(env, loader, load_class, name);
    (*env)->DeleteLocalRef(env, name);
    if (result == NULL || (*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"load NativeBridge");
        return NULL;
    }
    return result;
}

static int set_current_context_class_loader(JNIEnv *env, jobject loader) {
    jclass thread_class = (*env)->FindClass(env, "java/lang/Thread");
    jmethodID current_thread;
    jmethodID set_context_loader;
    jobject thread;
    if (thread_class == NULL) {
        uwutils_log_pending_exception(env, L"resolve java.lang.Thread");
        return 0;
    }
    current_thread = (*env)->GetStaticMethodID(env, thread_class,
            "currentThread", "()Ljava/lang/Thread;");
    set_context_loader = (*env)->GetMethodID(env, thread_class,
            "setContextClassLoader", "(Ljava/lang/ClassLoader;)V");
    if (current_thread == NULL || set_context_loader == NULL) {
        uwutils_log_pending_exception(env, L"resolve Thread context loader");
        return 0;
    }
    thread = (*env)->CallStaticObjectMethod(env, thread_class, current_thread);
    if (thread == NULL || (*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"Thread.currentThread");
        return 0;
    }
    (*env)->CallVoidMethod(env, thread, set_context_loader, loader);
    if ((*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"Thread.setContextClassLoader");
        return 0;
    }
    return 1;
}

static int pin_native_module(void) {
    HMODULE pinned = NULL;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS
                    | GET_MODULE_HANDLE_EX_FLAG_PIN,
            (LPCWSTR)(const void *)&g_module, &pinned)) {
        /* Manual mapping is not in the loader list; nothing can unload it. */
        uwutils_log(L"manual map detected (loader pin skipped): %lu",
                GetLastError());
    }
    return 1;
}

static int call_bridge_start(JNIEnv *env, jclass bridge_class) {
    jmethodID start = (*env)->GetStaticMethodID(env, bridge_class, "start",
            "()V");
    if (start == NULL) {
        uwutils_log_pending_exception(env, L"resolve NativeBridge.start");
        return 0;
    }
    (*env)->CallStaticVoidMethod(env, bridge_class, start);
    if ((*env)->ExceptionCheck(env)) {
        uwutils_log_pending_exception(env, L"NativeBridge.start");
        return 0;
    }
    return 1;
}

static DWORD WINAPI bootstrap_thread(LPVOID parameter) {
    HMODULE jvm_module;
    FARPROC created_vms_address;
    typedef jint (JNICALL *get_created_vms_fn)(JavaVM **, jsize, jsize *);
    get_created_vms_fn get_created_vms;
    JavaVM *vm = NULL;
    JNIEnv *env = NULL;
    jsize vm_count = 0;
    jobject loader = NULL;
    jclass bridge_class = NULL;
    jclass payload_class = NULL;
    HANDLE singleton;
    int attached = 0;
    int active = 0;
    int attempt;
    (void)parameter;

    uwutils_status_attach();
    Sleep(150);
    if (g_bootstrap_mutex != NULL) {
        uwutils_log(L"native bootstrap already held by this process; skipped");
        uwutils_status_finish(1, L"Already injected in this process");
        return 0;
    }
    if (InterlockedCompareExchange(&g_loaded_by_jni, 0, 0) != 0) {
        uwutils_status_finish(1, L"Native library loaded by the JVM");
        return 0;
    }
    {
        wchar_t mutex_name[80];
        swprintf(mutex_name, sizeof(mutex_name) / sizeof(mutex_name[0]),
                L"Local\\UwUtilsNativeBootstrap-%lu",
                (unsigned long)GetCurrentProcessId());
        singleton = CreateMutexW(NULL, FALSE, mutex_name);
    }
    if (singleton != NULL && GetLastError() == ERROR_ALREADY_EXISTS) {
        CloseHandle(singleton);
        uwutils_log(L"native bootstrap already running; skipped");
        uwutils_status_finish(1, L"Already injected in this process");
        return 0;
    }
    /* Keep the handle open for the life of the process so a second inject skips. */
    g_bootstrap_mutex = singleton;
    uwutils_status_update(82, L"Waiting for the Java VM");
    for (attempt = 0; attempt < 150; ++attempt) {
        jvm_module = GetModuleHandleW(L"jvm.dll");
        if (jvm_module != NULL) {
            break;
        }
        Sleep(100);
    }
    if (jvm_module == NULL) {
        uwutils_log(L"jvm.dll is not loaded");
        uwutils_status_finish(0, L"jvm.dll is not loaded in the target");
        return 2;
    }
    created_vms_address = GetProcAddress(jvm_module,
            "JNI_GetCreatedJavaVMs");
    if (created_vms_address == NULL) {
        uwutils_log(L"JNI_GetCreatedJavaVMs export is unavailable");
        uwutils_status_finish(0, L"JNI_GetCreatedJavaVMs is unavailable");
        return 3;
    }
    get_created_vms = (get_created_vms_fn)created_vms_address;
    for (attempt = 0; attempt < 600; ++attempt) {
        if (get_created_vms(&vm, 1, &vm_count) == JNI_OK
                && vm != NULL && vm_count >= 1) {
            break;
        }
        vm = NULL;
        vm_count = 0;
        Sleep(100);
    }
    if (vm == NULL || vm_count < 1) {
        uwutils_log(L"JNI_GetCreatedJavaVMs returned no VM");
        uwutils_status_finish(0, L"The JVM did not expose a JavaVM");
        return 4;
    }
    uwutils_status_update(85, L"Attaching to the Java VM");
    if ((*vm)->AttachCurrentThreadAsDaemon(vm, (void **)&env, NULL) != JNI_OK
            || env == NULL) {
        uwutils_log(L"AttachCurrentThreadAsDaemon failed");
        uwutils_status_finish(0, L"Could not attach to the Java VM");
        return 5;
    }
    attached = 1;
    uwutils_status_update(88, L"Preparing the in-memory loader");
    if (uwutils_initialize_jvmti(vm) != JNI_OK) {
        uwutils_status_finish(0, L"JVMTI initialization failed");
        goto cleanup;
    }
    payload_class = define_bootstrap_classes(env);
    if (payload_class == NULL) {
        uwutils_status_finish(0, L"Could not define the in-memory loader");
        goto cleanup;
    }
    uwutils_status_update(90, L"Waiting for the Minecraft class loader");
    for (attempt = 0; attempt < 600 && loader == NULL; ++attempt) {
        loader = find_game_class_loader(env);
        if (loader == NULL) {
            Sleep(100);
        }
    }
    if (loader == NULL) {
        uwutils_log(L"Minecraft class was not loaded within 60 seconds");
        uwutils_status_finish(0, L"Minecraft class loader was not found");
        goto cleanup;
    }
    uwutils_status_update(93, L"Loading the in-memory payload");
    loader = create_payload_loader(env, payload_class, loader);
    if (loader == NULL) {
        uwutils_status_finish(0, L"Could not load the in-memory payload");
        goto cleanup;
    }
    if (!set_current_context_class_loader(env, loader)) {
        uwutils_status_finish(0, L"Could not set the payload class loader");
        goto cleanup;
    }
    uwutils_status_update(96, L"Linking NativeBridge");
    bridge_class = load_bridge_class(env, loader);
    if (bridge_class == NULL) {
        uwutils_status_finish(0, L"NativeBridge class failed to load");
        goto cleanup;
    }
    if (uwutils_register_native_bridge(env, bridge_class) != JNI_OK) {
        uwutils_log_pending_exception(env, L"RegisterNatives NativeBridge");
        uwutils_status_finish(0, L"NativeBridge native registration failed");
        goto cleanup;
    }
    pin_native_module();
    uwutils_log(L"NativeBridge linked from in-memory payload");
    uwutils_status_update(97, L"Starting the runtime");
    if (!call_bridge_start(env, bridge_class)) {
        uwutils_status_finish(0, L"NativeBridge.start failed");
        goto cleanup;
    }
    active = 1;
    uwutils_log(L"NativeBridge.start completed; injection is active");
    if (g_status == NULL || g_status->state == UWUTILS_STATUS_RUNNING) {
        uwutils_status_update(98, L"Runtime bootstrap scheduled");
    }

cleanup:
    if (!active && g_bootstrap_mutex != NULL) {
        CloseHandle(g_bootstrap_mutex);
        g_bootstrap_mutex = NULL;
    }
    if (attached) {
        (*vm)->DetachCurrentThread(vm);
    }
    return 0;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env = NULL;
    jclass bridge_class;
    (void)reserved;
    InterlockedExchange(&g_loaded_by_jni, 1);
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK
            || env == NULL) {
        return JNI_ERR;
    }
    if (uwutils_initialize_jvmti(vm) != JNI_OK) {
        return JNI_ERR;
    }
    bridge_class = (*env)->FindClass(env, UWUTILS_BRIDGE_CLASS);
    if (bridge_class == NULL
            || uwutils_register_native_bridge(env, bridge_class) != JNI_OK) {
        uwutils_log_pending_exception(env, L"JNI_OnLoad NativeBridge");
        return JNI_ERR;
    }
    uwutils_log(L"JNI_OnLoad completed");
    return JNI_VERSION_1_8;
}

JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    JNIEnv *env = NULL;
    (void)reserved;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) {
        uwutils_release_native_bridge(env);
    }
}

BOOL WINAPI DllMain(HINSTANCE instance, DWORD reason, LPVOID reserved) {
    HANDLE thread;
    (void)reserved;
    if (reason == DLL_PROCESS_ATTACH) {
        g_module = instance;
        DisableThreadLibraryCalls(instance);
        thread = CreateThread(NULL, 0, bootstrap_thread, instance, 0, NULL);
        if (thread != NULL) {
            CloseHandle(thread);
        }
    }
    return TRUE;
}
