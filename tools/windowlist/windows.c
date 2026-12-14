// One-shot Wine window inventory for sessions without usable compositor metadata.
// The Android side launches a uniquely named copy and reads <basename>.win.
typedef unsigned short WCHAR;
typedef unsigned int DWORD;
typedef void *HANDLE;
typedef unsigned long long UINT_PTR;
#define IMPORT __declspec(dllimport)
IMPORT DWORD GetModuleFileNameW(HANDLE, WCHAR *, DWORD);
IMPORT HANDLE CreateFileW(const WCHAR *, DWORD, DWORD, void *, DWORD, DWORD, HANDLE);
IMPORT int WriteFile(HANDLE, const void *, DWORD, DWORD *, void *);
IMPORT int CloseHandle(HANDLE);
IMPORT void ExitProcess(DWORD);
IMPORT int EnumWindows(int (*)(HANDLE, UINT_PTR), UINT_PTR);
IMPORT int IsWindowVisible(HANDLE);
IMPORT HANDLE GetShellWindow(void);
IMPORT HANDLE GetDesktopWindow(void);
IMPORT int GetWindowTextW(HANDLE, WCHAR *, int);
IMPORT DWORD GetWindowThreadProcessId(HANDLE, DWORD *);

static WCHAR path[512], title[512];
static HANDLE output;
static int write_bytes(const void *src, DWORD len) {
    DWORD written;
    return WriteFile(output, src, len, &written, 0) && written == len;
}

static int visit(HANDLE hwnd, UINT_PTR unused) {
    (void)unused;
    if (!IsWindowVisible(hwnd) || hwnd == GetDesktopWindow() || hwnd == GetShellWindow()) return 1;
    DWORD length = GetWindowTextW(hwnd, title, 512);
    if (!length) return 1;
    DWORD pid = 0;
    GetWindowThreadProcessId(hwnd, &pid);
    DWORD header[] = {(DWORD)(UINT_PTR)hwnd, pid, length};
    return write_bytes(header, sizeof(header)) && write_bytes(title, length * sizeof(WCHAR));
}

void entry(void) {
    DWORD n = GetModuleFileNameW(0, path, 512);
    if (n < 4 || n >= 512) ExitProcess(1);
    path[n-3] = 'w'; path[n-2] = 'i'; path[n-1] = 'n';
    output = CreateFileW(path, 0x40000000, 0, 0, 1, 0x80, 0); // GENERIC_WRITE, CREATE_NEW
    if (output == (HANDLE)-1) ExitProcess(1);
    DWORD end = 0;
    if (EnumWindows(visit, 0)) write_bytes(&end, sizeof(end));
    CloseHandle(output);
    ExitProcess(0);
}
