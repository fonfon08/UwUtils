#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <tlhelp32.h>

#include <conio.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

#include "uwutils_status.h"

#define MAX_CANDIDATES 256
#define WINDOW_TITLE_CAPACITY 256
#define REFRESH_INTERVAL_MS 750
#define EMBEDDED_DLL_RESOURCE_ID 426
#define MAX_TLS_CALLBACKS 32
#define MAX_IMAGE_SIZE (256u * 1024u * 1024u)
#define JAVA_BOOTSTRAP_TIMEOUT_MS 120000u
#define UWUTILS_VERSION L"1.0.0"

#define PANEL_W 62
#define CONTENT_W 58
#define LIST_ROWS 10

/* ---- ANSI palette (truecolor; Windows 10+ VT) --------------------------- */
#define C_RESET   L"\x1b[0m"
#define C_BOLD    L"\x1b[1m"
#define C_ACCENT  L"\x1b[38;2;110;168;254m"
#define C_ACCENT2 L"\x1b[38;2;158;200;255m"
#define C_TEXT    L"\x1b[38;2;232;238;248m"
#define C_DIM     L"\x1b[38;2;150;160;180m"
#define C_MUTED   L"\x1b[38;2;88;96;114m"
#define C_GREEN   L"\x1b[38;2;125;211;160m"
#define C_RED     L"\x1b[38;2;255;138;133m"
#define C_GOLD    L"\x1b[38;2;246;214;120m"
#define C_PURPLE  L"\x1b[38;2;178;166;255m"
#define C_ORANGE  L"\x1b[38;2;255;178;120m"
#define C_MINT    L"\x1b[38;2;132;220;186m"
#define C_SELBG   L"\x1b[48;2;27;42;76m"
#define C_ERRBG   L"\x1b[48;2;54;24;28m"

enum {
    CLIENT_JAVA = 0,
    CLIENT_VANILLA,
    CLIENT_FORGE,
    CLIENT_LUNAR,
    CLIENT_CMPACK,
    CLIENT_ONECLIENT
};

typedef struct process_candidate {
    DWORD process_id;
    wchar_t executable[MAX_PATH];
    wchar_t title[WINDOW_TITLE_CAPACITY];
    int client;
} process_candidate;

typedef struct window_search_context {
    process_candidate *candidates;
    size_t count;
} window_search_context;

static HANDLE g_out = NULL;
static int g_is_console = 0;
static int g_cols = 90;
static const wchar_t *g_row_bg = L"";
static int g_row_used = 0;

static uwutils_shared_status *g_progress_shared = NULL;
static int g_progress_last_percent = -1;
static wchar_t g_error_text[1024];
static wchar_t g_target_desc[160];
static int g_spinner = 0;

/* ---- low level output ---------------------------------------------------- */

static void tui_write(const wchar_t *text) {
    if (text == NULL) {
        return;
    }
    if (g_is_console) {
        DWORD written = 0;
        WriteConsoleW(g_out, text, (DWORD)wcslen(text), &written, NULL);
    } else {
        char buffer[4096];
        int length = WideCharToMultiByte(CP_UTF8, 0, text, -1, buffer,
                (int)sizeof(buffer), NULL, NULL);
        if (length > 1) {
            fwrite(buffer, 1, (size_t)(length - 1), stdout);
        }
    }
}

static void tui_printf(const wchar_t *format, ...) {
    wchar_t buffer[2048];
    va_list arguments;
    buffer[0] = L'\0';
    va_start(arguments, format);
    _vsnwprintf_s(buffer, sizeof(buffer) / sizeof(buffer[0]),
            _TRUNCATE, format, arguments);
    va_end(arguments);
    tui_write(buffer);
}

static void enable_vt_mode(void) {
    DWORD mode = 0;
    g_out = GetStdHandle(STD_OUTPUT_HANDLE);
    if (g_out != NULL && g_out != INVALID_HANDLE_VALUE
            && GetConsoleMode(g_out, &mode)) {
        g_is_console = 1;
        SetConsoleMode(g_out, mode | 0x0004 /* VT processing */
                | 0x0001 /* processed output */);
    }
}

static void enable_debug_privilege(void) {
    HANDLE token = NULL;
    LUID luid;
    TOKEN_PRIVILEGES privileges;
    if (!OpenProcessToken(GetCurrentProcess(),
            TOKEN_ADJUST_PRIVILEGES | TOKEN_QUERY, &token)) {
        return;
    }
    if (LookupPrivilegeValueW(NULL, SE_DEBUG_NAME, &luid)) {
        privileges.PrivilegeCount = 1;
        privileges.Privileges[0].Luid = luid;
        privileges.Privileges[0].Attributes = SE_PRIVILEGE_ENABLED;
        AdjustTokenPrivileges(token, FALSE, &privileges, 0, NULL, NULL);
    }
    CloseHandle(token);
}

static int console_width(void) {
    CONSOLE_SCREEN_BUFFER_INFO info;
    if (g_is_console && GetConsoleScreenBufferInfo(g_out, &info)) {
        int width = info.srWindow.Right - info.srWindow.Left + 1;
        if (width < 40) width = 40;
        if (width > 240) width = 240;
        return width;
    }
    return 92;
}

static void pad_out(void) {
    int margin = (g_cols - (PANEL_W + 2)) / 2;
    int index;
    if (margin < 2) margin = 2;
    for (index = 0; index < margin; ++index) {
        tui_write(L" ");
    }
}

static void frame_begin(void) {
    g_cols = console_width();
    tui_write(L"\x1b[H");
}

static void frame_end(void) {
    tui_write(L"\x1b[J");
}

static void cursor(int visible) {
    tui_write(visible ? L"\x1b[?25h" : L"\x1b[?25l");
}

/* ---- shared error sink --------------------------------------------------- */

static void errorf(const wchar_t *format, ...) {
    wchar_t buffer[512];
    va_list arguments;
    buffer[0] = L'\0';
    va_start(arguments, format);
    _vsnwprintf_s(buffer, sizeof(buffer) / sizeof(buffer[0]),
            _TRUNCATE, format, arguments);
    va_end(arguments);
    if (g_error_text[0] == L'\0') {
        wcsncpy(g_error_text, buffer, 1023);
        g_error_text[1023] = L'\0';
    }
    OutputDebugStringW(buffer);
}

static void print_last_error(const wchar_t *operation) {
    DWORD error = GetLastError();
    wchar_t *message = NULL;
    FormatMessageW(FORMAT_MESSAGE_ALLOCATE_BUFFER
                    | FORMAT_MESSAGE_FROM_SYSTEM
                    | FORMAT_MESSAGE_IGNORE_INSERTS,
            NULL, error, 0, (wchar_t *)&message, 0, NULL);
    errorf(L"%ls failed (%lu): %ls", operation,
            (unsigned long)error,
            message == NULL ? L"unknown error" : message);
    if (message != NULL) {
        LocalFree(message);
    }
}

/* ---- panel drawing ------------------------------------------------------- */

static void ui_rule(const wchar_t *left, const wchar_t *right) {
    int index;
    pad_out();
    tui_write(C_ACCENT);
    tui_write(left);
    for (index = 0; index < PANEL_W; ++index) {
        tui_write(L"\u2500");
    }
    tui_write(right);
    tui_write(C_RESET);
    tui_write(L"\n");
}

static void row_begin(const wchar_t *background) {
    const wchar_t *bg = background == NULL ? L"" : background;
    pad_out();
    if (bg[0] != L'\0') {
        tui_write(bg);
    }
    tui_write(C_ACCENT);
    tui_write(L"\u2502");
    tui_write(C_RESET);
    if (bg[0] != L'\0') {
        tui_write(bg);
    }
    tui_write(L" ");
    g_row_bg = bg;
    g_row_used = 0;
}

static void paint(const wchar_t *color, const wchar_t *text) {
    if (text == NULL) {
        return;
    }
    if (color != NULL && color[0] != L'\0') {
        tui_write(color);
    }
    tui_write(text);
    tui_write(C_RESET);
    if (g_row_bg[0] != L'\0') {
        tui_write(g_row_bg);
    }
    g_row_used += (int)wcslen(text);
}

static void row_gap(int cells) {
    int index;
    for (index = 0; index < cells; ++index) {
        tui_write(L" ");
    }
    g_row_used += cells;
}

static void row_end(void) {
    int padCount = CONTENT_W - g_row_used;
    while (padCount-- > 0) {
        tui_write(L" ");
    }
    tui_write(C_RESET);
    tui_write(C_ACCENT);
    tui_write(L"\u2502");
    tui_write(C_RESET);
    tui_write(L"\x1b[K\n");
    g_row_bg = L"";
    g_row_used = 0;
}

static void blank_row(void) {
    row_begin(NULL);
    row_end();
}

static void banner_line(const wchar_t *color, const wchar_t *text) {
    int length = (int)wcslen(text);
    int left = (PANEL_W - length) / 2;
    int index;
    if (left < 0) {
        left = 0;
    }
    pad_out();
    for (index = 0; index < left; ++index) {
        tui_write(L" ");
    }
    tui_write(color);
    tui_write(text);
    tui_write(C_RESET);
    tui_write(L"\n");
}

static void draw_banner(void) {
    banner_line(C_ACCENT2, L"| |      | | _|_ o |  _");
    banner_line(C_ACCENT, L"|_| \\/\\/ |_|  |_| | | _>");
    banner_line(C_MUTED, L"made by fonfon with much <3   \u00b7   v" UWUTILS_VERSION);
}

static void copy_truncated(wchar_t *destination, size_t capacity,
        const wchar_t *source, int max_cells) {
    size_t length;
    if (capacity == 0) {
        return;
    }
    if (source == NULL) {
        destination[0] = L'\0';
        return;
    }
    length = wcslen(source);
    if (max_cells < 0) {
        max_cells = 0;
    }
    if (length > (size_t)max_cells) {
        length = (size_t)max_cells;
    }
    if (length >= capacity) {
        length = capacity - 1;
    }
    wcsncpy(destination, source, length);
    destination[length] = L'\0';
}

/* ---- process inspection -------------------------------------------------- */

static int contains_case_insensitive(const wchar_t *haystack,
        const wchar_t *needle) {
    size_t length;
    if (haystack == NULL || needle == NULL) {
        return 0;
    }
    length = wcslen(needle);
    if (length == 0) {
        return 1;
    }
    for (; *haystack != L'\0'; ++haystack) {
        if (_wcsnicmp(haystack, needle, length) == 0) {
            return 1;
        }
    }
    return 0;
}

static int looks_like_game_process(const wchar_t *name) {
    return _wcsicmp(name, L"java.exe") == 0
            || _wcsicmp(name, L"javaw.exe") == 0
            || contains_case_insensitive(name, L"lunar")
            || contains_case_insensitive(name, L"minecraft")
            || contains_case_insensitive(name, L"feather")
            || contains_case_insensitive(name, L"badlion")
            || contains_case_insensitive(name, L"prism")
            || contains_case_insensitive(name, L"multimc")
            || contains_case_insensitive(name, L"curse")
            || contains_case_insensitive(name, L"gdlauncher")
            || contains_case_insensitive(name, L"tlauncher")
            || contains_case_insensitive(name, L"oneclient")
            || contains_case_insensitive(name, L"cmpack")
            || contains_case_insensitive(name, L"cmclient");
}

static int process_has_module(DWORD process_id, const wchar_t *module_name) {
    HANDLE snapshot;
    MODULEENTRY32W entry;
    int found = 0;
    snapshot = CreateToolhelp32Snapshot(
            TH32CS_SNAPMODULE | TH32CS_SNAPMODULE32, process_id);
    if (snapshot == INVALID_HANDLE_VALUE) {
        return 0;
    }
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    if (Module32FirstW(snapshot, &entry)) {
        do {
            if (_wcsicmp(entry.szModule, module_name) == 0) {
                found = 1;
                break;
            }
        } while (Module32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
    return found;
}

static int read_process_command_line(DWORD process_id, wchar_t *output,
        size_t capacity) {
    typedef LONG (NTAPI *nt_query_information_process_fn)(
            HANDLE, ULONG, PVOID, ULONG, PULONG);
    typedef struct {
        LONG status;
        PVOID peb_base_address;
        ULONG_PTR reserved1;
        ULONG_PTR reserved2;
        ULONG_PTR unique_process_id;
        PVOID reserved3;
    } basic_info;
    typedef struct {
        USHORT length;
        USHORT maximum_length;
        PWSTR buffer;
    } unicode_string_local;
    HMODULE ntdll;
    nt_query_information_process_fn query;
    HANDLE process;
    basic_info info;
    ULONG returned = 0;
    SIZE_T read = 0;
    PVOID parameters = NULL;
    unicode_string_local command;
    wchar_t *buffer;
    int ok = 0;

    if (output == NULL || capacity == 0) {
        return 0;
    }
    output[0] = L'\0';
    ntdll = GetModuleHandleW(L"ntdll.dll");
    query = ntdll == NULL ? NULL : (nt_query_information_process_fn)
            (void *)GetProcAddress(ntdll, "NtQueryInformationProcess");
    if (query == NULL) {
        return 0;
    }
    process = OpenProcess(PROCESS_QUERY_INFORMATION | PROCESS_VM_READ, FALSE,
            process_id);
    if (process == NULL) {
        return 0;
    }
    memset(&info, 0, sizeof(info));
    if (query(process, 0, &info, sizeof(info), &returned) >= 0
            && info.peb_base_address != NULL
            && ReadProcessMemory(process,
                    (const unsigned char *)info.peb_base_address + 0x20,
                    &parameters, sizeof(parameters), &read)
            && parameters != NULL
            && ReadProcessMemory(process,
                    (const unsigned char *)parameters + 0x70,
                    &command, sizeof(command), &read)
            && command.buffer != NULL && command.length > 0
            && command.length < 32768) {
        buffer = (wchar_t *)HeapAlloc(GetProcessHeap(), 0,
                (SIZE_T)command.length + sizeof(wchar_t));
        if (buffer != NULL
                && ReadProcessMemory(process, command.buffer, buffer,
                        command.length, &read)) {
            buffer[command.length / sizeof(wchar_t)] = L'\0';
            copy_truncated(output, capacity, buffer, 1023);
            ok = 1;
        }
        if (buffer != NULL) {
            HeapFree(GetProcessHeap(), 0, buffer);
        }
    }
    CloseHandle(process);
    return ok;
}

static DWORD parent_process_id(DWORD process_id) {
    HANDLE snapshot;
    PROCESSENTRY32W entry;
    DWORD parent = 0;
    snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE) {
        return 0;
    }
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    if (Process32FirstW(snapshot, &entry)) {
        do {
            if (entry.th32ProcessID == process_id) {
                parent = entry.th32ParentProcessID;
                break;
            }
        } while (Process32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
    return parent;
}

/*
 * CMPack and OneClient spawn the game JVM from their launcher process rather
 * than passing a recognisable client name on the command line. Walk the
 * parent chain and classify by launcher executable when one is present.
 */
static int ancestor_launcher_client(DWORD process_id) {
    DWORD current = process_id;
    int depth;
    for (depth = 0; depth < 8; ++depth) {
        DWORD parent = parent_process_id(current);
        wchar_t path[MAX_PATH];
        DWORD length = MAX_PATH;
        HANDLE process;
        const wchar_t *base;
        if (parent == 0 || parent == current) {
            break;
        }
        process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, parent);
        if (process != NULL) {
            if (QueryFullProcessImageNameW(process, 0, path, &length)) {
                base = wcsrchr(path, L'\\');
                base = base == NULL ? path : base + 1;
                if (contains_case_insensitive(base, L"cmclient")
                        || contains_case_insensitive(base, L"cmlauncher")
                        || contains_case_insensitive(base, L"cmpack")) {
                    CloseHandle(process);
                    return CLIENT_CMPACK;
                }
                if (contains_case_insensitive(base, L"oneclient")) {
                    CloseHandle(process);
                    return CLIENT_ONECLIENT;
                }
                if (contains_case_insensitive(base, L"lunar")) {
                    CloseHandle(process);
                    return CLIENT_LUNAR;
                }
            }
            CloseHandle(process);
        }
        current = parent;
    }
    return -1;
}

static int refine_client_with_ancestors(DWORD process_id, int base_client) {
    int ancestor = ancestor_launcher_client(process_id);
    return ancestor >= 0 ? ancestor : base_client;
}

static int classify_client(const wchar_t *executable,
        const wchar_t *title, const wchar_t *command_line) {
    if (contains_case_insensitive(command_line, L"lunar")
            || contains_case_insensitive(title, L"lunar")) {
        return CLIENT_LUNAR;
    }
    if (contains_case_insensitive(command_line, L"cmpack")
            || contains_case_insensitive(command_line, L"cmclient")
            || contains_case_insensitive(command_line, L"cmlauncher")
            || contains_case_insensitive(title, L"cmpack")
            || contains_case_insensitive(title, L"cmclient")
            || contains_case_insensitive(executable, L"cmpack")) {
        return CLIENT_CMPACK;
    }
    if (contains_case_insensitive(command_line, L"oneclient")
            || contains_case_insensitive(title, L"oneclient")
            || contains_case_insensitive(executable, L"oneclient")) {
        return CLIENT_ONECLIENT;
    }
    if (contains_case_insensitive(command_line, L"forge")
            || contains_case_insensitive(title, L"forge")) {
        return CLIENT_FORGE;
    }
    if (contains_case_insensitive(executable, L"java")) {
        return CLIENT_VANILLA;
    }
    return CLIENT_JAVA;
}

static const wchar_t *client_badge(int client) {
    switch (client) {
        case CLIENT_LUNAR: return L"LUNAR";
        case CLIENT_CMPACK: return L"CMPACK";
        case CLIENT_ONECLIENT: return L"ONECLIENT";
        case CLIENT_FORGE: return L"FORGE";
        case CLIENT_VANILLA: return L"VANILLA";
        default: return L"JAVA";
    }
}

static const wchar_t *client_color(int client) {
    switch (client) {
        case CLIENT_LUNAR: return C_PURPLE;
        case CLIENT_CMPACK: return C_ORANGE;
        case CLIENT_ONECLIENT: return C_MINT;
        case CLIENT_FORGE: return C_ACCENT;
        case CLIENT_VANILLA: return C_TEXT;
        default: return C_DIM;
    }
}

static BOOL CALLBACK capture_window_title(HWND window, LPARAM parameter) {
    window_search_context *context = (window_search_context *)parameter;
    wchar_t title[WINDOW_TITLE_CAPACITY];
    DWORD process_id = 0;
    size_t index;
    if (!IsWindowVisible(window) || GetWindowTextLengthW(window) == 0) {
        return TRUE;
    }
    GetWindowThreadProcessId(window, &process_id);
    if (process_id == 0
            || GetWindowTextW(window, title, WINDOW_TITLE_CAPACITY) == 0) {
        return TRUE;
    }
    for (index = 0; index < context->count; ++index) {
        process_candidate *candidate = &context->candidates[index];
        if (candidate->process_id == process_id
                && candidate->title[0] == L'\0') {
            wcsncpy(candidate->title, title, WINDOW_TITLE_CAPACITY - 1);
            break;
        }
    }
    return TRUE;
}

static int compare_candidates(const void *left, const void *right) {
    const process_candidate *a = (const process_candidate *)left;
    const process_candidate *b = (const process_candidate *)right;
    if (a->client != b->client) return a->client - b->client;
    if (a->process_id < b->process_id) return -1;
    if (a->process_id > b->process_id) return 1;
    return 0;
}

static size_t enumerate_candidates(
        process_candidate *candidates, size_t capacity) {
    HANDLE snapshot;
    PROCESSENTRY32W entry;
    size_t count = 0;
    size_t read_index;
    size_t write_index = 0;
    window_search_context context;
    DWORD self = GetCurrentProcessId();

    snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE) {
        return 0;
    }
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    if (Process32FirstW(snapshot, &entry)) {
        do {
            if (count < capacity && entry.th32ProcessID != 0
                    && entry.th32ProcessID != self
                    && looks_like_game_process(entry.szExeFile)) {
                process_candidate *candidate = &candidates[count++];
                memset(candidate, 0, sizeof(*candidate));
                candidate->process_id = entry.th32ProcessID;
                wcsncpy(candidate->executable, entry.szExeFile, MAX_PATH - 1);
            }
        } while (Process32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);

    context.candidates = candidates;
    context.count = count;
    EnumWindows(capture_window_title, (LPARAM)&context);

    /* Keep only processes with a visible window and a live JVM. */
    for (read_index = 0; read_index < count; ++read_index) {
        process_candidate *candidate = &candidates[read_index];
        wchar_t command_line[1024];
        if (candidate->title[0] == L'\0') {
            continue;
        }
        if (!process_has_module(candidate->process_id, L"jvm.dll")) {
            continue;
        }
        command_line[0] = L'\0';
        read_process_command_line(candidate->process_id, command_line,
                sizeof(command_line) / sizeof(command_line[0]));
        candidate->client = refine_client_with_ancestors(
                candidate->process_id,
                classify_client(candidate->executable, candidate->title,
                        command_line));
        if (write_index != read_index) {
            candidates[write_index] = *candidate;
        }
        ++write_index;
    }
    qsort(candidates, write_index, sizeof(*candidates), compare_candidates);
    return write_index;
}

static int describe_process(DWORD process_id, process_candidate *out) {
    HANDLE process;
    wchar_t path[MAX_PATH];
    DWORD path_length = MAX_PATH;
    wchar_t command_line[1024];
    memset(out, 0, sizeof(*out));
    out->process_id = process_id;
    out->client = CLIENT_JAVA;
    process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE,
            process_id);
    if (process != NULL) {
        if (QueryFullProcessImageNameW(process, 0, path, &path_length)) {
            const wchar_t *base = wcsrchr(path, L'\\');
            copy_truncated(out->executable, MAX_PATH,
                    base == NULL ? path : base + 1, 63);
        }
        CloseHandle(process);
    }
    command_line[0] = L'\0';
    read_process_command_line(process_id, command_line,
            sizeof(command_line) / sizeof(command_line[0]));
    out->client = refine_client_with_ancestors(process_id,
            classify_client(out->executable, L"", command_line));
    return out->executable[0] != L'\0';
}

/* ---- progress channel and drawing ---------------------------------------- */

static void progress_init(void) {
    enable_vt_mode();
    enable_debug_privilege();
    g_cols = console_width();
    cursor(0);
}

static void build_progress_frame(int percent, const wchar_t *message,
        int finished, int success) {
    const int bar_width = 34;
    int filled;
    wchar_t bar_fill[64];
    wchar_t bar_empty[64];
    wchar_t line[160];
    int index;
    int dot = g_spinner % 4;

    if (percent < 0) percent = 0;
    if (percent > 100) percent = 100;
    filled = (percent * bar_width) / 100;
    for (index = 0; index < bar_width; ++index) {
        bar_fill[index] = index < filled ? L'\u2588' : L'\u2591';
    }
    bar_fill[bar_width] = L'\0';
    (void)bar_empty;

    frame_begin();
    draw_banner();
    tui_write(L"\n");
    ui_rule(L"\u256d", L"\u256e");

    row_begin(NULL);
    paint(C_BOLD C_ACCENT, L"INJECTING");
    row_gap(3);
    paint(C_TEXT, g_target_desc[0] != L'\0' ? g_target_desc : L"UwUtils runtime");
    row_end();

    ui_rule(L"\u251c", L"\u2524");

    row_begin(NULL);
    {
        wchar_t trimmed[CONTENT_W + 1];
        copy_truncated(trimmed, sizeof(trimmed) / sizeof(trimmed[0]),
                message == NULL ? L"" : message, CONTENT_W);
        paint(finished ? (success ? C_GREEN : C_RED) : C_TEXT, trimmed);
    }
    row_end();
    blank_row();

    row_begin(NULL);
    paint(finished ? (success ? C_GREEN : C_RED) : C_ACCENT, bar_fill);
    paint(C_MUTED, L"  ");
    _snwprintf_s(line, sizeof(line) / sizeof(line[0]), _TRUNCATE,
            L"%3d%%", percent);
    paint(C_TEXT, line);
    if (finished) {
        paint(success ? C_GREEN : C_RED, success ? L"  \u2713 done" : L"  \u2717 failed");
    } else {
        row_gap(4);
        {
            wchar_t spinner[5];
            spinner[0] = L"|/-\\"[dot];
            spinner[1] = L'\0';
            paint(C_GOLD, spinner);
        }
    }
    row_end();

    ui_rule(L"\u2570", L"\u256f");
    if (finished && !success && g_error_text[0] != L'\0') {
        tui_write(L"\n");
        pad_out();
        tui_write(C_RED);
        {
            wchar_t detail[200];
            copy_truncated(detail, sizeof(detail) / sizeof(detail[0]),
                    g_error_text, 150);
            tui_printf(L"  %ls", detail);
        }
        tui_write(C_RESET);
        tui_write(L"\n");
    }
    frame_end();
}

static void progress_report(int percent, const wchar_t *message) {
    if (percent < 0) percent = 0;
    if (percent > 100) percent = 100;
    if (message == NULL) message = L"";
    if (g_progress_shared != NULL) {
        wcsncpy(g_progress_shared->message, message,
                UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
        g_progress_shared->message[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
        MemoryBarrier();
        InterlockedExchange(&g_progress_shared->percent, (LONG)percent);
        InterlockedExchange(&g_progress_shared->state,
                UWUTILS_STATUS_RUNNING);
    }
    g_progress_last_percent = percent;
    g_spinner++;
    build_progress_frame(percent, message, 0, 0);
}

static void progress_show(int percent, const wchar_t *message) {
    if (percent == g_progress_last_percent) {
        return;
    }
    g_progress_last_percent = percent;
    g_spinner++;
    build_progress_frame(percent, message, 0, 0);
}

static void progress_finish(int success, const wchar_t *message) {
    int percent = success ? 100
            : (g_progress_last_percent < 0 ? 0 : g_progress_last_percent);
    if (message == NULL) {
        message = success ? L"Injection complete" : L"Injection failed";
    }
    if (g_progress_shared != NULL) {
        wcsncpy(g_progress_shared->message, message,
                UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
        g_progress_shared->message[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
        MemoryBarrier();
        InterlockedExchange(&g_progress_shared->percent, (LONG)percent);
        InterlockedExchange(&g_progress_shared->state,
                success ? UWUTILS_STATUS_SUCCESS
                        : UWUTILS_STATUS_FAILURE);
    }
    build_progress_frame(percent, message, 1, success);
    cursor(1);
}

/* ---- target selector ----------------------------------------------------- */

static void render_selector(const process_candidate *candidates, size_t count,
        size_t selected) {
    size_t start = 0;
    size_t index;
    wchar_t line[256];
    int dot = g_spinner % 4;

    frame_begin();
    draw_banner();
    tui_write(L"\n");
    ui_rule(L"\u256d", L"\u256e");

    row_begin(NULL);
    paint(C_BOLD C_TEXT, L"Targets");
    {
        wchar_t status[48];
        wchar_t dotsy[5];
        dotsy[0] = dotsy[1] = dotsy[2] = L'.';
        dotsy[3] = L'\0';
        int ndots = count == 0 ? dot + 1 : 0;
        dotsy[ndots] = L'\0';
        _snwprintf_s(status, sizeof(status) / sizeof(status[0]), _TRUNCATE,
                L"%ls %zu live%ls", count == 0 ? L"\u25cb" : L"\u25cf",
                count, count == 0 ? dotsy : L"");
        row_gap(CONTENT_W - g_row_used - (int)wcslen(status));
        paint(count == 0 ? C_GOLD : C_GREEN, status);
    }
    row_end();

    ui_rule(L"\u251c", L"\u2524");

    if (count == 0) {
        blank_row();
        row_begin(NULL);
        paint(C_DIM, L"Waiting for a Java game window...");
        row_end();
        row_begin(NULL);
        paint(C_MUTED, L"Forge  \u00b7  Lunar  \u00b7  CMPack  \u00b7  OneClient");
        row_end();
        blank_row();
    } else {
        if (selected >= LIST_ROWS) {
            start = selected - (LIST_ROWS - 1);
        }
        for (index = start; index < count && index < start + LIST_ROWS;
                ++index) {
            const process_candidate *candidate = &candidates[index];
            int is_selected = index == selected;
            wchar_t badge[16];
            wchar_t exe[16];
            wchar_t title[40];
            const wchar_t *badgeText = client_badge(candidate->client);
            _snwprintf_s(badge, sizeof(badge) / sizeof(badge[0]), _TRUNCATE,
                    L"%-9ls", badgeText);
            copy_truncated(exe, sizeof(exe) / sizeof(exe[0]),
                    candidate->executable, 13);
            copy_truncated(title, sizeof(title) / sizeof(title[0]),
                    candidate->title, 22);

            row_begin(is_selected ? C_SELBG : NULL);
            paint(is_selected ? C_ACCENT : C_MUTED,
                    is_selected ? L"\u25b8 " : L"  ");
            _snwprintf_s(line, sizeof(line) / sizeof(line[0]), _TRUNCATE,
                    L"%5lu", (unsigned long)candidate->process_id);
            paint(is_selected ? C_TEXT : C_DIM, line);
            row_gap(2);
            paint(client_color(candidate->client), badge);
            row_gap(1);
            paint(is_selected ? C_TEXT : C_DIM, exe);
            row_gap(13 - (int)wcslen(exe) + 1);
            paint(is_selected ? C_TEXT : C_MUTED, title);
            row_end();
        }
        if (count > LIST_ROWS) {
            row_begin(NULL);
            _snwprintf_s(line, sizeof(line) / sizeof(line[0]), _TRUNCATE,
                    L"%zu/%zu targets", selected + 1, count);
            paint(C_MUTED, line);
            row_end();
        }
    }

    ui_rule(L"\u251c", L"\u2524");
    row_begin(NULL);
    paint(C_ACCENT2, L"\u2191\u2193");
    row_gap(1);
    paint(C_DIM, L"select");
    row_gap(3);
    paint(C_ACCENT2, L"ENTER");
    row_gap(1);
    paint(C_DIM, L"inject");
    row_gap(3);
    paint(C_ACCENT2, L"R");
    row_gap(1);
    paint(C_DIM, L"refresh");
    row_gap(3);
    paint(C_ACCENT2, L"Q");
    row_gap(1);
    paint(C_DIM, L"quit");
    row_end();
    ui_rule(L"\u2570", L"\u256f");
    frame_end();
}

static DWORD select_process(void) {
    process_candidate candidates[MAX_CANDIDATES];
    size_t count = 0;
    size_t selected = 0;
    DWORD selected_process_id = 0;
    ULONGLONG next_refresh = 0;
    ULONGLONG next_spin = 0;

    for (;;) {
        ULONGLONG now = GetTickCount64();
        if (now >= next_refresh) {
            DWORD previous_id = count == 0 ? 0 : candidates[selected].process_id;
            size_t index;
            count = enumerate_candidates(candidates, MAX_CANDIDATES);
            selected = 0;
            for (index = 0; index < count; ++index) {
                if (candidates[index].process_id == previous_id) {
                    selected = index;
                    break;
                }
            }
            render_selector(candidates, count, selected);
            next_refresh = now + REFRESH_INTERVAL_MS;
            next_spin = now + 350;
        } else if (now >= next_spin) {
            g_spinner++;
            render_selector(candidates, count, selected);
            next_spin = now + 350;
        }
        if (_kbhit()) {
            int key = _getwch();
            if (key == 0 || key == 0xe0) {
                key = _getwch();
                if (key == 72 && count != 0) {
                    selected = selected == 0 ? count - 1 : selected - 1;
                    render_selector(candidates, count, selected);
                } else if (key == 80 && count != 0) {
                    selected = (selected + 1) % count;
                    render_selector(candidates, count, selected);
                }
            } else if (key == L'w' || key == L'W') {
                if (count != 0) {
                    selected = selected == 0 ? count - 1 : selected - 1;
                    render_selector(candidates, count, selected);
                }
            } else if (key == L's' || key == L'S') {
                if (count != 0) {
                    selected = (selected + 1) % count;
                    render_selector(candidates, count, selected);
                }
            } else if (key == 13 && count != 0) {
                selected_process_id = candidates[selected].process_id;
                _snwprintf_s(g_target_desc, sizeof(g_target_desc) / sizeof(g_target_desc[0]),
                        _TRUNCATE, L"PID %lu \u00b7 %ls",
                        (unsigned long)selected_process_id,
                        client_badge(candidates[selected].client));
                break;
            } else if (key == L'r' || key == L'R') {
                next_refresh = 0;
            } else if (key == 27 || key == L'q' || key == L'Q') {
                break;
            }
        }
        Sleep(20);
    }
    return selected_process_id;
}

static uintptr_t remote_module_base(DWORD process_id, const wchar_t *module_name) {
    HANDLE snapshot;
    MODULEENTRY32W entry;
    uintptr_t result = 0;
    snapshot = CreateToolhelp32Snapshot(
            TH32CS_SNAPMODULE | TH32CS_SNAPMODULE32, process_id);
    if (snapshot == INVALID_HANDLE_VALUE) {
        return 0;
    }
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    if (Module32FirstW(snapshot, &entry)) {
        do {
            if (_wcsicmp(entry.szModule, module_name) == 0) {
                result = (uintptr_t)entry.modBaseAddr;
                break;
            }
        } while (Module32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
    return result;
}

static int require_x64_target(HANDLE process) {
    typedef BOOL (WINAPI *is_wow64_process2_fn)(HANDLE, USHORT *, USHORT *);
    is_wow64_process2_fn is_wow64_process2 =
            (is_wow64_process2_fn)GetProcAddress(
                    GetModuleHandleW(L"kernel32.dll"), "IsWow64Process2");
    if (is_wow64_process2 != NULL) {
        USHORT process_machine = IMAGE_FILE_MACHINE_UNKNOWN;
        USHORT native_machine = IMAGE_FILE_MACHINE_UNKNOWN;
        if (!is_wow64_process2(process, &process_machine, &native_machine)) {
            return 0;
        }
        return process_machine != IMAGE_FILE_MACHINE_ARM64
                && native_machine == IMAGE_FILE_MACHINE_AMD64;
    }
    {
        BOOL wow64 = FALSE;
        if (!IsWow64Process(process, &wow64)) {
            return 0;
        }
        return !wow64 && sizeof(void *) == 8;
    }
}

/* --------------------------------------------------------------- manual map */

static uint16_t read_u16(const unsigned char *p) {
    uint16_t value;
    memcpy(&value, p, sizeof(value));
    return value;
}

static uint32_t read_u32(const unsigned char *p) {
    uint32_t value;
    memcpy(&value, p, sizeof(value));
    return value;
}

static uint64_t read_u64(const unsigned char *p) {
    uint64_t value;
    memcpy(&value, p, sizeof(value));
    return value;
}

static void write_u32(unsigned char *p, uint32_t value) {
    memcpy(p, &value, sizeof(value));
}

static void write_u64(unsigned char *p, uint64_t value) {
    memcpy(p, &value, sizeof(value));
}

static uintptr_t remote_owner_offset(DWORD process_id, FARPROC local_proc) {
    HMODULE local_owner = NULL;
    if (local_proc == NULL) {
        return 0;
    }
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS
                    | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(const void *)local_proc, &local_owner)) {
        return 0;
    }
    {
        wchar_t owner_path[MAX_PATH];
        wchar_t *owner_name;
        uintptr_t remote_owner;
        DWORD length = GetModuleFileNameW(local_owner, owner_path, MAX_PATH);
        if (length == 0 || length >= MAX_PATH) {
            return 0;
        }
        owner_name = wcsrchr(owner_path, L'\\');
        owner_name = owner_name == NULL ? owner_path : owner_name + 1;
        remote_owner = remote_module_base(process_id, owner_name);
        if (remote_owner == 0) {
            return 0;
        }
        return remote_owner + ((uintptr_t)local_proc - (uintptr_t)local_owner);
    }
}

static uintptr_t remote_load_library(HANDLE process, DWORD process_id,
        const wchar_t *module_name) {
    HMODULE local_kernel;
    FARPROC local_load_library;
    uintptr_t remote_load_library_address;
    SIZE_T bytes = (wcslen(module_name) + 1) * sizeof(wchar_t);
    LPVOID remote_name = NULL;
    HANDLE thread = NULL;
    SIZE_T written = 0;
    uintptr_t result = 0;
    DWORD wait_result;

    if (remote_module_base(process_id, module_name) != 0) {
        return remote_module_base(process_id, module_name);
    }
    local_kernel = GetModuleHandleW(L"kernel32.dll");
    local_load_library = local_kernel == NULL ? NULL
            : GetProcAddress(local_kernel, "LoadLibraryW");
    remote_load_library_address =
            remote_owner_offset(process_id, local_load_library);
    if (local_load_library == NULL || remote_load_library_address == 0) {
        return 0;
    }
    remote_name = VirtualAllocEx(process, NULL, bytes,
            MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (remote_name == NULL) {
        return 0;
    }
    if (!WriteProcessMemory(process, remote_name, module_name, bytes,
            &written) || written != bytes) {
        VirtualFreeEx(process, remote_name, 0, MEM_RELEASE);
        return 0;
    }
    thread = CreateRemoteThread(process, NULL, 0,
            (LPTHREAD_START_ROUTINE)remote_load_library_address,
            remote_name, 0, NULL);
    if (thread != NULL) {
        wait_result = WaitForSingleObject(thread, 15000);
        if (wait_result == WAIT_OBJECT_0) {
            result = remote_module_base(process_id, module_name);
        }
        CloseHandle(thread);
    }
    VirtualFreeEx(process, remote_name, 0, MEM_RELEASE);
    return result;
}

static uintptr_t resolve_remote_proc(HANDLE process, DWORD process_id,
        FARPROC local_proc) {
    uintptr_t remote = remote_owner_offset(process_id, local_proc);
    if (remote != 0) {
        return remote;
    }
    if (local_proc == NULL) {
        return 0;
    }
    {
        HMODULE local_owner = NULL;
        wchar_t owner_path[MAX_PATH];
        wchar_t *owner_name;
        DWORD length;
        if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS
                        | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                (LPCWSTR)(const void *)local_proc, &local_owner)) {
            return 0;
        }
        length = GetModuleFileNameW(local_owner, owner_path, MAX_PATH);
        if (length == 0 || length >= MAX_PATH) {
            return 0;
        }
        owner_name = wcsrchr(owner_path, L'\\');
        owner_name = owner_name == NULL ? owner_path : owner_name + 1;
        if (remote_load_library(process, process_id, owner_name) == 0) {
            return 0;
        }
        return remote_owner_offset(process_id, local_proc);
    }
}

static int invoke_remote(HANDLE process, LPVOID stub, uintptr_t function,
        uint64_t rcx, uint32_t edx, uint32_t r8d, DWORD *exit_code) {
    unsigned char code[64];
    size_t p = 0;
    SIZE_T written = 0;
    HANDLE thread;
    DWORD wait_result;
    DWORD code_result = 0;

    /* mov rcx, imm64; mov edx, imm32; mov r8d, imm32 */
    code[p++] = 0x48; code[p++] = 0xB9;
    write_u64(code + p, rcx); p += 8;
    code[p++] = 0xBA;
    write_u32(code + p, edx); p += 4;
    code[p++] = 0x41; code[p++] = 0xB8;
    write_u32(code + p, r8d); p += 4;
    /* sub rsp, 0x28; mov rax, imm64; call rax; add rsp, 0x28; ret */
    code[p++] = 0x48; code[p++] = 0x83; code[p++] = 0xEC; code[p++] = 0x28;
    code[p++] = 0x48; code[p++] = 0xB8;
    write_u64(code + p, (uint64_t)function); p += 8;
    code[p++] = 0xFF; code[p++] = 0xD0;
    code[p++] = 0x48; code[p++] = 0x83; code[p++] = 0xC4; code[p++] = 0x28;
    code[p++] = 0xC3;

    if (!WriteProcessMemory(process, stub, code, p, &written)
            || written != p) {
        print_last_error(L"WriteProcessMemory(stub)");
        return 0;
    }
    FlushInstructionCache(process, stub, p);
    thread = CreateRemoteThread(process, NULL, 0,
            (LPTHREAD_START_ROUTINE)stub, NULL, 0, NULL);
    if (thread == NULL) {
        print_last_error(L"CreateRemoteThread");
        return 0;
    }
    wait_result = WaitForSingleObject(thread, 30000);
    if (wait_result == WAIT_OBJECT_0) {
        GetExitCodeThread(thread, &code_result);
    }
    CloseHandle(thread);
    if (wait_result != WAIT_OBJECT_0) {
        errorf(L"Remote thread did not finish within 30 seconds.\n");
        return 0;
    }
    if (exit_code != NULL) {
        *exit_code = code_result;
    }
    return 1;
}

static int decode_section_protection(DWORD characteristics) {
    int execute = (characteristics & IMAGE_SCN_MEM_EXECUTE) != 0;
    int read = (characteristics & IMAGE_SCN_MEM_READ) != 0;
    int write = (characteristics & IMAGE_SCN_MEM_WRITE) != 0;
    if (execute && write) return PAGE_EXECUTE_READWRITE;
    if (execute && read) return PAGE_EXECUTE_READ;
    if (execute) return PAGE_EXECUTE;
    if (write) return PAGE_READWRITE;
    if (read) return PAGE_READONLY;
    return PAGE_NOACCESS;
}

static int apply_base_relocations(unsigned char *image, size_t image_size,
        uint32_t reloc_rva, uint32_t reloc_size, int64_t delta) {
    uint32_t offset = 0;
    if (delta == 0) {
        return 1;
    }
    if (reloc_rva == 0 || reloc_size == 0) {
        return 0;
    }
    while (offset + 8 <= reloc_size) {
        uint32_t block_rva;
        uint32_t block_size;
        uint32_t entry_offset;
        if ((size_t)reloc_rva + offset + 8 > image_size) {
            return 0;
        }
        block_rva = read_u32(image + reloc_rva + offset);
        block_size = read_u32(image + reloc_rva + offset + 4);
        if (block_size < 8 || offset + block_size > reloc_size
                || (size_t)block_rva + block_size > image_size) {
            return 0;
        }
        for (entry_offset = 8; entry_offset + 2 <= block_size;
                entry_offset += 2) {
            uint16_t entry = read_u16(image + reloc_rva + offset + entry_offset);
            uint32_t type = entry >> 12;
            uint32_t target = block_rva + (entry & 0x0FFF);
            if (type == IMAGE_REL_BASED_ABSOLUTE) {
                continue;
            }
            if ((size_t)target + 8 > image_size) {
                return 0;
            }
            if (type == IMAGE_REL_BASED_DIR64) {
                uint64_t value = read_u64(image + target);
                write_u64(image + target, value + (uint64_t)delta);
            } else if (type == IMAGE_REL_BASED_HIGHLOW) {
                uint32_t value = read_u32(image + target);
                write_u32(image + target, value + (uint32_t)delta);
            } else if (type == IMAGE_REL_BASED_HIGH) {
                uint16_t value = read_u16(image + target);
                value = (uint16_t)(value + (uint16_t)((uint64_t)delta >> 16));
                memcpy(image + target, &value, sizeof(value));
            } else if (type == IMAGE_REL_BASED_LOW) {
                uint16_t value = read_u16(image + target);
                value = (uint16_t)(value + (uint16_t)delta);
                memcpy(image + target, &value, sizeof(value));
            } else {
                return 0;
            }
        }
        offset += block_size;
    }
    return 1;
}

static int resolve_imports(HANDLE process, DWORD process_id,
        unsigned char *image, size_t image_size, uint32_t import_rva,
        uint32_t import_size) {
    uint32_t offset = 0;
    if (import_rva == 0 || import_size == 0) {
        return 1;
    }
    while (offset + 20 <= import_size) {
        const unsigned char *descriptor;
        uint32_t original_first_thunk;
        uint32_t name_rva;
        uint32_t first_thunk;
        const char *dll_name;
        HMODULE local_module;
        uint32_t index;
        if ((size_t)import_rva + offset + 20 > image_size) {
            return 0;
        }
        descriptor = image + import_rva + offset;
        original_first_thunk = read_u32(descriptor);
        name_rva = read_u32(descriptor + 12);
        first_thunk = read_u32(descriptor + 16);
        if (original_first_thunk == 0 && name_rva == 0 && first_thunk == 0) {
            return 1;
        }
        if (name_rva == 0 || first_thunk == 0
                || (size_t)name_rva >= image_size) {
            return 0;
        }
        dll_name = (const char *)(image + name_rva);
        if (!memchr(dll_name, 0, image_size - name_rva)) {
            return 0;
        }
        local_module = LoadLibraryA(dll_name);
        if (local_module == NULL) {
            return 0;
        }
        if (original_first_thunk == 0) {
            original_first_thunk = first_thunk;
        }
        for (index = 0; ; ++index) {
            uint32_t thunk_rva = original_first_thunk + index * 8;
            uint32_t iat_rva = first_thunk + index * 8;
            uint64_t thunk;
            FARPROC local_proc;
            uintptr_t remote_proc;
            if ((size_t)thunk_rva + 8 > image_size
                    || (size_t)iat_rva + 8 > image_size) {
                return 0;
            }
            thunk = read_u64(image + thunk_rva);
            if (thunk == 0) {
                break;
            }
            if ((thunk & 0x8000000000000000ULL) != 0) {
                WORD ordinal = (WORD)(thunk & 0xFFFF);
                local_proc = GetProcAddress(local_module,
                        (LPCSTR)(uintptr_t)ordinal);
            } else {
                uint32_t hint_rva = (uint32_t)(thunk & 0x7FFFFFFF);
                const char *name;
                if ((size_t)hint_rva + 2 >= image_size) {
                    return 0;
                }
                name = (const char *)(image + hint_rva + 2);
                if (!memchr(name, 0, image_size - hint_rva - 2)) {
                    return 0;
                }
                local_proc = GetProcAddress(local_module, name);
            }
            if (local_proc == NULL) {
                return 0;
            }
            remote_proc = resolve_remote_proc(process, process_id, local_proc);
            if (remote_proc == 0) {
                return 0;
            }
            write_u64(image + iat_rva, (uint64_t)remote_proc);
        }
        offset += 20;
    }
    return 1;
}

static int gather_tls_callbacks(unsigned char *image, size_t image_size,
        uint32_t tls_rva, uint64_t remote_base,
        uint64_t *callbacks, size_t capacity, size_t *callback_count) {
    uint64_t callbacks_va;
    uint64_t offset;
    size_t count = 0;
    *callback_count = 0;
    if (tls_rva == 0 || (size_t)tls_rva + 40 > image_size) {
        return 1;
    }
    /* IMAGE_TLS_DIRECTORY64 layout: Start, End, Index, Callbacks, ZeroFill, Chars */
    callbacks_va = read_u64(image + tls_rva + 24);
    if (callbacks_va < remote_base) {
        return 1;
    }
    offset = callbacks_va - remote_base;
    while (offset + 8 <= image_size && count < capacity) {
        uint64_t callback = read_u64(image + (size_t)offset);
        if (callback == 0) {
            break;
        }
        callbacks[count++] = callback;
        offset += 8;
    }
    *callback_count = count;
    return 1;
}

static int map_and_start(DWORD process_id) {
    const unsigned char *raw = NULL;
    DWORD raw_size = 0;
    HRSRC resource;
    HGLOBAL loaded;
    HANDLE process = NULL;
    unsigned char *image = NULL;
    size_t image_size = 0;
    uint32_t import_rva, import_size, reloc_rva, reloc_size, tls_rva;
    uint32_t entry_rva, size_of_headers;
    uint64_t preferred_base, remote_base = 0;
    int64_t delta;
    uintptr_t entry_point;
    uint16_t section_count;
    uint16_t index;
    const unsigned char *section_table;
    uint64_t tls_callbacks[MAX_TLS_CALLBACKS];
    size_t tls_callback_count = 0;
    LPVOID stub = NULL;
    int mapped = 0;
    int entry_called = 0;
    int result = 0;
    DWORD entry_exit = 0;

    progress_report(4, L"Reading embedded DLL");
    resource = FindResourceW(NULL, MAKEINTRESOURCEW(EMBEDDED_DLL_RESOURCE_ID),
            RT_RCDATA);
    if (resource == NULL) {
        errorf(L"Embedded UwUtilsNative.dll resource is missing.\n");
        return 0;
    }
    raw_size = SizeofResource(NULL, resource);
    loaded = LoadResource(NULL, resource);
    raw = loaded == NULL ? NULL : (const unsigned char *)LockResource(loaded);
    if (raw == NULL || raw_size < sizeof(IMAGE_DOS_HEADER)
            || raw[0] != 'M' || raw[1] != 'Z') {
        errorf(L"Embedded DLL image is invalid.\n");
        return 0;
    }

    progress_report(10, L"Opening target process");
    process = OpenProcess(PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION
                    | PROCESS_VM_OPERATION | PROCESS_VM_WRITE | PROCESS_VM_READ,
            FALSE, process_id);
    if (process == NULL) {
        print_last_error(L"OpenProcess");
        return 0;
    }
    progress_report(18, L"Validating target process");
    if (!require_x64_target(process)) {
        errorf(L"Target process is not x64; injection refused.\n");
        goto cleanup;
    }

    {
        uint32_t pe_offset = read_u32(raw + 0x3C);
        const unsigned char *nt;
        uint16_t magic;
        IMAGE_DATA_DIRECTORY directory;
        if ((size_t)pe_offset + sizeof(IMAGE_NT_HEADERS64) > raw_size) {
            errorf(L"Embedded DLL has a truncated PE header.\n");
            goto cleanup;
        }
        nt = raw + pe_offset;
        if (read_u32(nt) != IMAGE_NT_SIGNATURE) {
            errorf(L"Embedded DLL has no PE signature.\n");
            goto cleanup;
        }
        if (read_u16(nt + 4) != IMAGE_FILE_MACHINE_AMD64) {
            errorf(L"Embedded DLL is not x64.\n");
            goto cleanup;
        }
        section_count = read_u16(nt + 6);
        if (section_count == 0 || section_count > 96) {
            errorf(L"Embedded DLL has an invalid section count.\n");
            goto cleanup;
        }
        magic = read_u16(nt + 24);
        if (magic != IMAGE_NT_OPTIONAL_HDR64_MAGIC) {
            errorf(L"Embedded DLL is not PE32+.\n");
            goto cleanup;
        }
        size_of_headers = read_u32(nt + 24 + 60);
        image_size = read_u32(nt + 24 + 56);
        entry_rva = read_u32(nt + 24 + 16);
        preferred_base = read_u64(nt + 24 + 24);
        if (image_size == 0 || image_size > MAX_IMAGE_SIZE
                || size_of_headers > image_size || size_of_headers > raw_size) {
            errorf(L"Embedded DLL image layout is invalid.\n");
            goto cleanup;
        }
        directory = (IMAGE_DATA_DIRECTORY){(DWORD)read_u32(nt + 24 + 112 + 8),
                (DWORD)read_u32(nt + 24 + 112 + 12)};
        import_rva = directory.VirtualAddress;
        import_size = directory.Size;
        directory = (IMAGE_DATA_DIRECTORY){(DWORD)read_u32(nt + 24 + 112 + 5 * 8),
                (DWORD)read_u32(nt + 24 + 112 + 5 * 8 + 4)};
        reloc_rva = directory.VirtualAddress;
        reloc_size = directory.Size;
        directory = (IMAGE_DATA_DIRECTORY){(DWORD)read_u32(nt + 24 + 112 + 9 * 8),
                (DWORD)read_u32(nt + 24 + 112 + 9 * 8 + 4)};
        tls_rva = directory.VirtualAddress;
        section_table = nt + 24 + read_u16(nt + 20);
        if ((size_t)(section_table - raw) + (size_t)section_count * 40
                > raw_size) {
            errorf(L"Embedded DLL section table is truncated.\n");
            goto cleanup;
        }
    }

    progress_report(26, L"Allocating remote image");
    {
        uintptr_t preferred_result = (uintptr_t)VirtualAllocEx(process,
                (LPVOID)(uintptr_t)preferred_base, image_size,
                MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
        if (preferred_result != 0) {
            remote_base = preferred_result;
        } else {
            LPVOID anywhere = VirtualAllocEx(process, NULL, image_size,
                    MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
            if (anywhere == NULL) {
                print_last_error(L"VirtualAllocEx(image)");
                goto cleanup;
            }
            remote_base = (uint64_t)(uintptr_t)anywhere;
        }
    }
    mapped = 1;
    delta = (int64_t)(remote_base - preferred_base);

    progress_report(36, L"Building local image");
    image = (unsigned char *)HeapAlloc(GetProcessHeap(),
            HEAP_ZERO_MEMORY, image_size);
    if (image == NULL) {
        errorf(L"Local image allocation failed.\n");
        goto cleanup;
    }
    memcpy(image, raw, size_of_headers);
    for (index = 0; index < section_count; ++index) {
        const unsigned char *section = section_table + (size_t)index * 40;
        uint32_t virtual_size = read_u32(section + 8);
        uint32_t virtual_address = read_u32(section + 12);
        uint32_t raw_data_size = read_u32(section + 16);
        uint32_t raw_data_offset = read_u32(section + 20);
        uint32_t copy_size;
        if (virtual_size == 0) {
            virtual_size = raw_data_size;
        }
        if ((size_t)virtual_address + virtual_size > image_size) {
            errorf(L"Embedded DLL section exceeds image size.\n");
            goto cleanup;
        }
        copy_size = raw_data_size;
        if (copy_size > virtual_size) {
            copy_size = virtual_size;
        }
        if ((size_t)raw_data_offset + copy_size > raw_size) {
            errorf(L"Embedded DLL section raw data is truncated.\n");
            goto cleanup;
        }
        memcpy(image + virtual_address, raw + raw_data_offset, copy_size);
    }

    progress_report(48, L"Applying base relocations");
    if (!apply_base_relocations(image, image_size, reloc_rva, reloc_size,
            delta)) {
        errorf(L"Embedded DLL relocation failed (delta=%lld).\n",
                (long long)delta);
        goto cleanup;
    }
    progress_report(58, L"Resolving imports");
    if (!resolve_imports(process, process_id, image, image_size,
            import_rva, import_size)) {
        errorf(L"Embedded DLL import resolution failed.\n");
        goto cleanup;
    }
    gather_tls_callbacks(image, image_size, tls_rva, remote_base,
            tls_callbacks, MAX_TLS_CALLBACKS, &tls_callback_count);
    if (entry_rva == 0 || entry_rva >= image_size) {
        errorf(L"Embedded DLL has no valid entry point.\n");
        goto cleanup;
    }
    entry_point = (uintptr_t)(remote_base + entry_rva);

    progress_report(68, L"Writing image into target");
    {
        SIZE_T written = 0;
        if (!WriteProcessMemory(process, (LPVOID)(uintptr_t)remote_base,
                image, image_size, &written) || written != image_size) {
            print_last_error(L"WriteProcessMemory(image)");
            goto cleanup;
        }
    }
    for (index = 0; index < section_count; ++index) {
        const unsigned char *section = section_table + (size_t)index * 40;
        uint32_t virtual_size = read_u32(section + 8);
        uint32_t virtual_address = read_u32(section + 12);
        uint32_t raw_data_size = read_u32(section + 16);
        uint32_t characteristics = read_u32(section + 36);
        DWORD old_protection = 0;
        if (virtual_size == 0) {
            virtual_size = raw_data_size;
        }
        if (!VirtualProtectEx(process,
                (LPVOID)(uintptr_t)(remote_base + virtual_address),
                virtual_size,
                (DWORD)decode_section_protection(characteristics),
                &old_protection)) {
            print_last_error(L"VirtualProtectEx(section)");
            goto cleanup;
        }
    }
    {
        DWORD old_protection = 0;
        if (!VirtualProtectEx(process, (LPVOID)(uintptr_t)remote_base,
                size_of_headers, PAGE_READONLY, &old_protection)) {
            print_last_error(L"VirtualProtectEx(headers)");
            goto cleanup;
        }
    }
    FlushInstructionCache(process, (LPCVOID)(uintptr_t)remote_base,
            image_size);

    stub = VirtualAllocEx(process, NULL, 0x100,
            MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    if (stub == NULL) {
        print_last_error(L"VirtualAllocEx(stub)");
        goto cleanup;
    }

    /* TLS callbacks run before the DLL entry point, as the loader would. */
    progress_report(78, L"Running TLS callbacks");
    for (index = 0; index < (uint16_t)tls_callback_count; ++index) {
        DWORD callback_exit = 0;
        uintptr_t callback = (uintptr_t)tls_callbacks[index];
        if (callback == 0) {
            continue;
        }
        if (!invoke_remote(process, stub, callback, remote_base,
                DLL_PROCESS_ATTACH, 0, &callback_exit)) {
            errorf(L"TLS callback invocation failed.\n");
            goto cleanup;
        }
    }

    progress_report(84, L"Invoking DLL entry point");
    if (!invoke_remote(process, stub, entry_point, remote_base,
            DLL_PROCESS_ATTACH, 0, &entry_exit)) {
        errorf(L"DLL entry point invocation failed.\n");
        goto cleanup;
    }
    entry_called = 1;
    if (entry_exit == 0) {
        errorf(L"DLL entry point returned FALSE (%lu).\n",
                (unsigned long)entry_exit);
        goto cleanup;
    }
    result = 1;

cleanup:
    if (stub != NULL) {
        VirtualFreeEx(process, stub, 0, MEM_RELEASE);
    }
    if (image != NULL) {
        HeapFree(GetProcessHeap(), 0, image);
    }
    if (process != NULL) {
        if (mapped && !entry_called) {
            VirtualFreeEx(process, (LPVOID)(uintptr_t)remote_base, 0,
                    MEM_RELEASE);
        }
        CloseHandle(process);
    }
    return result;
}

static void usage(const wchar_t *program) {
    errorf(L"Usage: %ls [minecraft-pid]\n"
            L"Without a PID, an automatically refreshing window selector is shown.\n"
            L"The DLL and payload are embedded; everything runs from memory.\n",
            program);
}

static int create_status_channel(DWORD process_id, HANDLE *mapping_out,
        uwutils_shared_status **status_out) {
    wchar_t name[64];
    HANDLE mapping;
    uwutils_shared_status *status;
    *mapping_out = NULL;
    *status_out = NULL;
    swprintf(name, sizeof(name) / sizeof(name[0]),
            L"Local\\UwUtilsStatus-%lu", (unsigned long)process_id);
    mapping = CreateFileMappingW(INVALID_HANDLE_VALUE, NULL, PAGE_READWRITE,
            0, (DWORD)sizeof(uwutils_shared_status), name);
    if (mapping == NULL) {
        return 0;
    }
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        CloseHandle(mapping);
        mapping = OpenFileMappingW(FILE_MAP_ALL_ACCESS, FALSE, name);
        if (mapping == NULL) {
            return -1;
        }
        status = (uwutils_shared_status *)MapViewOfFile(mapping,
                FILE_MAP_ALL_ACCESS, 0, 0, sizeof(uwutils_shared_status));
        if (status == NULL) {
            CloseHandle(mapping);
            return 0;
        }
        memset(status, 0, sizeof(*status));
        status->magic = UWUTILS_STATUS_MAGIC;
        status->state = UWUTILS_STATUS_RUNNING;
        *mapping_out = mapping;
        *status_out = status;
        return 1;
    }
    status = (uwutils_shared_status *)MapViewOfFile(mapping,
            FILE_MAP_ALL_ACCESS, 0, 0, sizeof(uwutils_shared_status));
    if (status == NULL) {
        CloseHandle(mapping);
        return 0;
    }
    memset(status, 0, sizeof(*status));
    status->magic = UWUTILS_STATUS_MAGIC;
    status->percent = 0;
    status->state = UWUTILS_STATUS_RUNNING;
    *mapping_out = mapping;
    *status_out = status;
    return 1;
}

static void destroy_status_channel(HANDLE mapping,
        uwutils_shared_status *status) {
    if (status != NULL) {
        UnmapViewOfFile(status);
    }
    if (mapping != NULL) {
        CloseHandle(mapping);
    }
}

static int wait_for_java_bootstrap(uwutils_shared_status *status) {
    ULONGLONG deadline;
    if (status == NULL) {
        progress_finish(1, L"DLL entry invoked; Java bootstrap running");
        return 1;
    }
    deadline = GetTickCount64() + JAVA_BOOTSTRAP_TIMEOUT_MS;
    for (;;) {
        LONG state = status->state;
        LONG percent = status->percent;
        wchar_t message[UWUTILS_STATUS_MESSAGE_CAPACITY];
        wcsncpy(message, status->message,
                UWUTILS_STATUS_MESSAGE_CAPACITY - 1);
        message[UWUTILS_STATUS_MESSAGE_CAPACITY - 1] = L'\0';
        if (state == UWUTILS_STATUS_SUCCESS) {
            progress_finish(1, message[0] != L'\0' ? message
                    : L"Injection complete");
            return 1;
        }
        if (state == UWUTILS_STATUS_FAILURE) {
            progress_finish(0, message[0] != L'\0' ? message
                    : L"Injection failed");
            return 0;
        }
        if (message[0] == L'\0') {
            wcscpy(message, L"Waiting for the Java bootstrap");
        }
        progress_show((int)percent, message);
        if (GetTickCount64() >= deadline) {
            progress_finish(0, L"Timed out waiting for the Java runtime");
            return 0;
        }
        Sleep(40);
    }
}

int wmain(int argc, wchar_t **argv) {
    wchar_t *end = NULL;
    unsigned long process_id = 0;
    HANDLE status_mapping = NULL;
    uwutils_shared_status *status = NULL;
    int channel;

    if (argc < 1 || argc > 2) {
        usage(argc > 0 ? argv[0] : L"UwUtilsInjector.exe");
        return 2;
    }
    if (argc == 2) {
        process_id = wcstoul(argv[1], &end, 10);
        if (process_id == 0 || end == argv[1] || *end != L'\0') {
            errorf(L"Invalid process id: %ls\n", argv[1]);
            return 2;
        }
    }
    progress_init();
    if (argc == 2) {
        process_candidate described;
        describe_process((DWORD)process_id, &described);
        _snwprintf_s(g_target_desc, sizeof(g_target_desc) / sizeof(g_target_desc[0]),
                _TRUNCATE, L"PID %lu \u00b7 %ls", process_id,
                client_badge(described.client));
    } else {
        process_id = (unsigned long)select_process();
        if (process_id == 0) {
            cursor(1);
            return 1;
        }
    }

    channel = create_status_channel((DWORD)process_id, &status_mapping, &status);
    if (channel < 0) {
        progress_finish(0, L"UwUtils is already injecting into that process");
        return 4;
    }
    if (channel == 0) {
        errorf(L"Could not create the injector status channel.\n");
    }
    g_progress_shared = status;
    progress_report(2, L"Starting injection");
    if (!map_and_start((DWORD)process_id)) {
        progress_finish(0, L"Manual mapping failed");
        destroy_status_channel(status_mapping, status);
        return 3;
    }
    progress_report(88, L"Waiting for the Java runtime");
    if (!wait_for_java_bootstrap(status)) {
        destroy_status_channel(status_mapping, status);
        return 4;
    }
    destroy_status_channel(status_mapping, status);
    return 0;
}