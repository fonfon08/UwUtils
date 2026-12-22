#ifndef UWUTILS_STATUS_H
#define UWUTILS_STATUS_H

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>

/*
 * Shared-memory channel between UwUtilsInjector.exe and the manually mapped
 * UwUtilsNative.dll. The injector creates the mapping before calling the
 * DLL entry point; the DLL opens it by PID and reports Java bootstrap stages.
 * No files are written to disk.
 */
#define UWUTILS_STATUS_MAGIC 0x55575554u
#define UWUTILS_STATUS_RUNNING 0
#define UWUTILS_STATUS_SUCCESS 1
#define UWUTILS_STATUS_FAILURE 2
#define UWUTILS_STATUS_MESSAGE_CAPACITY 256

typedef struct uwutils_shared_status {
    volatile LONG magic;
    volatile LONG percent;
    volatile LONG state;
    volatile LONG reserved;
    wchar_t message[UWUTILS_STATUS_MESSAGE_CAPACITY];
} uwutils_shared_status;

#endif /* UWUTILS_STATUS_H */
