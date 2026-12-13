#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <dwmapi.h>
#include <shellapi.h>
#include <vector>
#include <string>
#include <cstring>

namespace dnevnik {

constexpr UINT WM_APP_TRAY         = WM_APP + 10;
constexpr UINT WM_APP_HOOK_CLICK   = WM_APP + 11;
constexpr UINT WM_APP_HOOK_WHEEL   = WM_APP + 12;
constexpr UINT WM_APP_SYNC_DONE    = WM_APP + 13;
constexpr UINT WM_APP_MUTATION_OK  = WM_APP + 14;
constexpr UINT WM_APP_PHONE_PUSH   = WM_APP + 15;
constexpr UINT WM_APP_UPDATE_FOUND = WM_APP + 16;

inline void suppress_dwm_border(HWND hwnd) {
    // DWMWA_BORDER_COLOR = 34, DWMWA_COLOR_NONE = 0xFFFFFFFE
    DWORD colorNone = 0xFFFFFFFEu;
    DwmSetWindowAttribute(hwnd, 34, &colorNone, sizeof(colorNone));
}

inline HWND find_desktop_shell_host() {
    HWND progman = FindWindowW(L"Progman", nullptr);
    if (progman) {
        SendMessageTimeoutW(progman, 0x052C, 0xD, 1, SMTO_NORMAL, 800, nullptr);
        if (FindWindowExW(progman, nullptr, L"SHELLDLL_DefView", nullptr)) {
            return progman;
        }
    }
    HWND found = nullptr;
    EnumWindows([](HWND hwnd, LPARAM lp) -> BOOL {
        if (FindWindowExW(hwnd, nullptr, L"SHELLDLL_DefView", nullptr)) {
            *reinterpret_cast<HWND*>(lp) = hwnd;
            return FALSE;
        }
        return TRUE;
    }, reinterpret_cast<LPARAM>(&found));
    return found ? found : progman;
}

inline void attach_widget_to_desktop_layer(HWND hwnd) {
    LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    SetWindowLongPtrW(hwnd, GWL_EXSTYLE, ex | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE);
    suppress_dwm_border(hwnd);
    if (HWND host = find_desktop_shell_host()) {
        SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, reinterpret_cast<LONG_PTR>(host));
    }
    SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
}

inline void restore_widget_if_hidden(HWND hwnd, bool suppress) {
    if (suppress || !hwnd) return;
    if (IsIconic(hwnd) || !IsWindowVisible(hwnd)) {
        ShowWindow(hwnd, SW_SHOWNOACTIVATE);
        SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
    }
}

inline bool file_exists_w(const std::wstring& path) {
    if (path.empty()) return false;
    DWORD attr = GetFileAttributesW(path.c_str());
    return attr != INVALID_FILE_ATTRIBUTES && !(attr & FILE_ATTRIBUTE_DIRECTORY);
}

inline std::wstring resolve_restorable_wallpaper(const std::wstring& savedPath) {
    if (savedPath.empty()) return {};
    if (file_exists_w(savedPath)) return savedPath;
    wchar_t appData[MAX_PATH]{};
    DWORD len = GetEnvironmentVariableW(L"APPDATA", appData, MAX_PATH);
    if (len > 0 && len < MAX_PATH) {
        std::wstring transcoded = std::wstring(appData) + L"\\Microsoft\\Windows\\Themes\\TranscodedWallpaper";
        if (file_exists_w(transcoded)) return transcoded;
    }
    return {};
}

struct WallpaperAttachInfo {
    bool behindIcons = false;
    HWND hostHwnd = nullptr;
    std::wstring savedWallpaperPath;
};

inline WallpaperAttachInfo attach_as_wallpaper(HWND hwnd) {
    int wPx = GetSystemMetrics(SM_CXSCREEN);
    int hPx = GetSystemMetrics(SM_CYSCREEN);

    wchar_t wpPath[1024]{};
    SystemParametersInfoW(SPI_GETDESKWALLPAPER, 1024, wpPath, 0);

    LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    SetWindowLongPtrW(hwnd, GWL_EXSTYLE, ex | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE);
    suppress_dwm_border(hwnd);

    HWND progman = FindWindowW(L"Progman", nullptr);
    if (progman) {
        SendMessageTimeoutW(progman, 0x052C, 0xD, 1, SMTO_NORMAL, 1000, nullptr);

        // Windows 10 / 11 <= 23H2: SHELLDLL_DefView inside top-level WorkerW; next WorkerW sits behind icons
        HWND behind = nullptr;
        EnumWindows([](HWND w, LPARAM lp) -> BOOL {
            if (FindWindowExW(w, nullptr, L"SHELLDLL_DefView", nullptr)) {
                *reinterpret_cast<HWND*>(lp) = FindWindowExW(nullptr, w, L"WorkerW", nullptr);
                return FALSE;
            }
            return TRUE;
        }, reinterpret_cast<LPARAM>(&behind));

        if (behind) {
            if (!IsWindowVisible(behind)) ShowWindow(behind, SW_SHOWNOACTIVATE);
            LONG_PTR st = GetWindowLongPtrW(hwnd, GWL_STYLE);
            SetWindowLongPtrW(hwnd, GWL_STYLE, (st & ~WS_POPUP) | WS_CHILD | WS_VISIBLE);
            SetParent(hwnd, behind);
            SetWindowPos(hwnd, nullptr, 0, 0, wPx, hPx, SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_FRAMECHANGED);
            return { true, behind, wpPath };
        }

        // Windows 11 24H2+: SHELLDLL_DefView & WorkerW live inside Progman
        if (HWND defView = FindWindowExW(progman, nullptr, L"SHELLDLL_DefView", nullptr)) {
            HWND childWorker = FindWindowExW(progman, defView, L"WorkerW", nullptr);
            LONG_PTR st = GetWindowLongPtrW(hwnd, GWL_STYLE);
            SetWindowLongPtrW(hwnd, GWL_STYLE, (st & ~WS_POPUP) | WS_CHILD | WS_VISIBLE);
            if (childWorker) {
                if (!IsWindowVisible(childWorker)) ShowWindow(childWorker, SW_SHOWNOACTIVATE);
                SetParent(hwnd, childWorker);
                SetWindowPos(hwnd, nullptr, 0, 0, wPx, hPx, SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_FRAMECHANGED);
                return { true, childWorker, wpPath };
            }
            SetParent(hwnd, progman);
            SetWindowPos(hwnd, defView, 0, 0, wPx, hPx, SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_FRAMECHANGED);
            return { true, progman, wpPath };
        }
    }

    attach_widget_to_desktop_layer(hwnd);
    SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, wPx, hPx, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    return { false, nullptr, wpPath };
}

inline void detach_and_destroy_wallpaper(HWND& hwnd, const WallpaperAttachInfo& info) {
    if (!hwnd) return;
    ShowWindow(hwnd, SW_HIDE);
    LONG_PTR st = GetWindowLongPtrW(hwnd, GWL_STYLE);
    SetWindowLongPtrW(hwnd, GWL_STYLE, (st & ~WS_CHILD) | WS_POPUP);
    SetParent(hwnd, nullptr);
    DestroyWindow(hwnd);
    hwnd = nullptr;

    HWND progman = FindWindowW(L"Progman", nullptr);
    if (info.behindIcons && info.hostHwnd && info.hostHwnd != progman) {
        // Hide the spawned WorkerW host so stale pixels never cover Progman during/after restore
        ShowWindow(info.hostHwnd, SW_HIDE);
    }
    if (progman) {
        RedrawWindow(progman, nullptr, nullptr, RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_UPDATENOW);
    }
    // Use existing source file or cached TranscodedWallpaper (missing source paths toggle black on Win10)
    std::wstring restorePath = resolve_restorable_wallpaper(info.savedWallpaperPath);
    if (!restorePath.empty()) {
        SystemParametersInfoW(SPI_SETDESKWALLPAPER, 0, const_cast<wchar_t*>(restorePath.c_str()), SPIF_SENDCHANGE);
    }
}

inline bool is_point_over_desktop_shell(POINT pt, HWND ownWallpaper) {
    HWND w = WindowFromPoint(pt);
    if (!w || w == ownWallpaper) return false;
    wchar_t cls[64]{};
    GetClassNameW(w, cls, 64);
    return wcscmp(cls, L"SysListView32") == 0 ||
           wcscmp(cls, L"SHELLDLL_DefView") == 0 ||
           wcscmp(cls, L"WorkerW") == 0 ||
           wcscmp(cls, L"Progman") == 0;
}

// -----------------------------------------------------------------------------
// Zero-lag WH_MOUSE_LL hook:
//  - NEVER touches WM_MOUSEMOVE (returns immediately)
//  - Checks fast workspace bounding rect BEFORE calling WindowFromPoint
//  - Posts asynchronous WM_APP_HOOK_CLICK / WHEEL via PostMessage (never blocks OS)
// -----------------------------------------------------------------------------
class FastWallpaperMouseHook {
    inline static FastWallpaperMouseHook* s_inst = nullptr;
    HHOOK hook_ = nullptr;
    HWND targetHwnd_ = nullptr;
    bool active_ = false;
    bool hasModal_ = false;
    bool pressedDown_ = false;
    RECT fastBounds_{};
    RECT calBounds_{};
    bool calOpen_ = false;
    std::vector<RECT> interactiveRects_;
    std::vector<RECT> scrollRects_;

    static bool hit_any(const std::vector<RECT>& list, POINT pt) {
        for (const RECT& r : list) {
            if (PtInRect(&r, pt)) return true;
        }
        return false;
    }

    static LRESULT CALLBACK proc(int code, WPARAM wp, LPARAM lp) {
        if (code < 0 || !s_inst || !s_inst->active_ || s_inst->hasModal_) {
            return CallNextHookEx(nullptr, code, wp, lp);
        }
        // CRITICAL: Never do any work on WM_MOUSEMOVE -> zero global OS lag!
        if (wp != WM_LBUTTONDOWN && wp != WM_LBUTTONUP && wp != WM_MOUSEWHEEL) {
            return CallNextHookEx(nullptr, code, wp, lp);
        }

        const auto* ms = reinterpret_cast<const MSLLHOOKSTRUCT*>(lp);
        POINT pt = ms->pt;

        if (wp == WM_LBUTTONUP) {
            if (s_inst->pressedDown_) {
                s_inst->pressedDown_ = false;
                PostMessageW(s_inst->targetHwnd_, WM_APP_HOOK_CLICK, 0, MAKELPARAM(pt.x, pt.y));
                return 1;
            }
            return CallNextHookEx(nullptr, code, wp, lp);
        }

        // Fast integer rect check before any Win32 API calls
        bool inBox = PtInRect(&s_inst->fastBounds_, pt) || (s_inst->calOpen_ && PtInRect(&s_inst->calBounds_, pt));

        if (wp == WM_LBUTTONDOWN) {
            if (s_inst->calOpen_ && !PtInRect(&s_inst->calBounds_, pt) &&
                is_point_over_desktop_shell(pt, s_inst->targetHwnd_)) {
                PostMessageW(s_inst->targetHwnd_, WM_APP_HOOK_CLICK, 0, MAKELPARAM(pt.x, pt.y));
            }
            if (!inBox) return CallNextHookEx(nullptr, code, wp, lp);
            if (!is_point_over_desktop_shell(pt, s_inst->targetHwnd_)) return CallNextHookEx(nullptr, code, wp, lp);
            if (hit_any(s_inst->interactiveRects_, pt)) {
                s_inst->pressedDown_ = true;
                return 1;
            }
        } else if (wp == WM_MOUSEWHEEL) {
            if (!inBox) return CallNextHookEx(nullptr, code, wp, lp);
            if (!is_point_over_desktop_shell(pt, s_inst->targetHwnd_)) return CallNextHookEx(nullptr, code, wp, lp);
            if (hit_any(s_inst->scrollRects_, pt)) {
                short delta = (short)HIWORD(ms->mouseData);
                PostMessageW(s_inst->targetHwnd_, WM_APP_HOOK_WHEEL, (WPARAM)(int)delta, MAKELPARAM(pt.x, pt.y));
                return 1;
            }
        }
        return CallNextHookEx(nullptr, code, wp, lp);
    }

public:
    void install(HWND wallpaperHwnd) {
        s_inst = this;
        targetHwnd_ = wallpaperHwnd;
        active_ = (wallpaperHwnd != nullptr);
        if (!hook_) {
            hook_ = SetWindowsHookExW(WH_MOUSE_LL, proc, GetModuleHandleW(nullptr), 0);
        }
    }

    void uninstall() {
        active_ = false;
        pressedDown_ = false;
        targetHwnd_ = nullptr;
        if (hook_) {
            UnhookWindowsHookEx(hook_);
            hook_ = nullptr;
        }
    }

    void set_modal(bool modal) { hasModal_ = modal; if (modal) pressedDown_ = false; }

    void update_hit_regions(RECT fastBounds, bool calOpen, RECT calBounds,
                            std::vector<RECT> interactive, std::vector<RECT> scroll) {
        fastBounds_ = fastBounds;
        calOpen_ = calOpen;
        calBounds_ = calBounds;
        interactiveRects_ = std::move(interactive);
        scrollRects_ = std::move(scroll);
    }
};

// -----------------------------------------------------------------------------
// Autostart & Minimal Monochrome Tray Icon
// -----------------------------------------------------------------------------
inline bool is_autostart_enabled() {
    HKEY k = nullptr;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Run", 0, KEY_READ, &k) != ERROR_SUCCESS)
        return false;
    DWORD type = 0, sz = 0;
    bool ok = (RegQueryValueExW(k, L"DnevnikDesktopWidget", nullptr, &type, nullptr, &sz) == ERROR_SUCCESS);
    RegCloseKey(k);
    return ok;
}

inline void set_autostart(bool enabled) {
    HKEY k = nullptr;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Run", 0, KEY_SET_VALUE, &k) != ERROR_SUCCESS)
        return;
    if (enabled) {
        wchar_t path[MAX_PATH]{};
        DWORD len = GetModuleFileNameW(nullptr, path, MAX_PATH);
        if (len > 0) {
            std::wstring val = L"\"" + std::wstring(path) + L"\"";
            RegSetValueExW(k, L"DnevnikDesktopWidget", 0, REG_SZ,
                           reinterpret_cast<const BYTE*>(val.c_str()),
                           (DWORD)((val.size() + 1) * sizeof(wchar_t)));
        }
    } else {
        RegDeleteValueW(k, L"DnevnikDesktopWidget");
    }
    RegCloseKey(k);
}

inline HICON create_minimal_tray_icon() {
    HDC screen = GetDC(nullptr);
    BITMAPV5HEADER bi{};
    bi.bV5Size = sizeof(bi);
    bi.bV5Width = 32;
    bi.bV5Height = -32;
    bi.bV5Planes = 1;
    bi.bV5BitCount = 32;
    bi.bV5Compression = BI_BITFIELDS;
    bi.bV5RedMask = 0x00FF0000;
    bi.bV5GreenMask = 0x0000FF00;
    bi.bV5BlueMask = 0x000000FF;
    bi.bV5AlphaMask = 0xFF000000;
    void* bits = nullptr;
    HBITMAP colorBmp = CreateDIBSection(screen, reinterpret_cast<BITMAPINFO*>(&bi), DIB_RGB_COLORS, &bits, nullptr, 0);
    ReleaseDC(nullptr, screen);
    if (!colorBmp || !bits) return LoadIconW(nullptr, IDI_APPLICATION);

    auto* px = static_cast<uint32_t*>(bits);
    auto set_px = [&](int x, int y, uint32_t argb) {
        if (x >= 0 && x < 32 && y >= 0 && y < 32) px[y * 32 + x] = argb;
    };

    // Rounded dark square badge with crisp white "d" stem + loop
    for (int y = 0; y < 32; ++y) {
        for (int x = 0; x < 32; ++x) {
            bool in = (x >= 2 && x <= 29 && y >= 2 && y <= 29);
            int dx = 0, dy = 0;
            if (x < 8) dx = 8 - x; else if (x > 23) dx = x - 23;
            if (y < 8) dy = 8 - y; else if (y > 23) dy = y - 23;
            if (dx * dx + dy * dy > 36) in = false;
            set_px(x, y, in ? 0xFF16171Bu : 0x00000000u);
        }
    }
    for (int y = 8; y <= 23; ++y) { set_px(20, y, 0xFFF4F5F7u); set_px(21, y, 0xFFF4F5F7u); }
    for (int y = 14; y <= 23; ++y) {
        for (int x = 10; x <= 21; ++x) {
            int cx = x - 15, cy = y - 18;
            int d2 = cx * cx + cy * cy;
            if (d2 >= 9 && d2 <= 25) set_px(x, y, 0xFFF4F5F7u);
        }
    }

    HBITMAP maskBmp = CreateBitmap(32, 32, 1, 1, nullptr);
    ICONINFO ii{ TRUE, 0, 0, maskBmp, colorBmp };
    HICON hIcon = CreateIconIndirect(&ii);
    DeleteObject(colorBmp);
    DeleteObject(maskBmp);
    return hIcon;
}

// -----------------------------------------------------------------------------
// Owner-drawn Dark Win32 Tray Context Menu (no white native Windows bar)
// -----------------------------------------------------------------------------
struct DarkMenuItem {
    UINT id = 0;
    std::wstring text;
    bool checked = false;
    bool disabled = false;
    bool separator = false;
};

class DarkTrayMenu {
    inline static std::vector<DarkMenuItem>* s_items = nullptr;
    inline static HFONT s_font = nullptr;

    static HFONT get_font() {
        if (!s_font) {
            s_font = CreateFontW(-14, 0, 0, 0, FW_MEDIUM, FALSE, FALSE, FALSE,
                DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
                DEFAULT_PITCH | FF_SWISS, L"Manrope");
        }
        return s_font;
    }

public:
    static bool handle_measure(LPARAM lp) {
        if (!s_items) return false;
        auto* mi = reinterpret_cast<MEASUREITEMSTRUCT*>(lp);
        if (mi->CtlType != ODT_MENU) return false;
        const auto& item = (*s_items)[mi->itemData];
        if (item.separator) { mi->itemWidth = 220; mi->itemHeight = 9; return true; }
        HDC hdc = GetDC(nullptr);
        HGDIOBJ old = SelectObject(hdc, get_font());
        SIZE sz{};
        GetTextExtentPoint32W(hdc, item.text.c_str(), (int)item.text.size(), &sz);
        SelectObject(hdc, old);
        ReleaseDC(nullptr, hdc);
        mi->itemWidth = std::max<UINT>(210, (UINT)sz.cx + 48);
        mi->itemHeight = 30;
        return true;
    }

    static bool handle_draw(LPARAM lp) {
        if (!s_items) return false;
        auto* di = reinterpret_cast<DRAWITEMSTRUCT*>(lp);
        if (di->CtlType != ODT_MENU) return false;
        const auto& item = (*s_items)[di->itemData];
        HDC hdc = di->hDC;
        RECT r = di->rcItem;

        HBRUSH bg = CreateSolidBrush((di->itemState & ODS_SELECTED) && !item.disabled && !item.separator
                                     ? RGB(44, 48, 56) : RGB(24, 26, 30));
        FillRect(hdc, &r, bg);
        DeleteObject(bg);

        if (item.separator) {
            RECT line{ r.left + 10, (r.top + r.bottom) / 2, r.right - 10, (r.top + r.bottom) / 2 + 1 };
            HBRUSH sep = CreateSolidBrush(RGB(50, 54, 62));
            FillRect(hdc, &line, sep);
            DeleteObject(sep);
            return true;
        }

        if (item.checked) {
            HBRUSH dot = CreateSolidBrush(RGB(245, 245, 247));
            HGDIOBJ oldBr = SelectObject(hdc, dot);
            HGDIOBJ oldPen = SelectObject(hdc, GetStockObject(NULL_PEN));
            int cy = (r.top + r.bottom) / 2;
            Ellipse(hdc, r.left + 11, cy - 4, r.left + 19, cy + 4);
            SelectObject(hdc, oldBr);
            SelectObject(hdc, oldPen);
            DeleteObject(dot);
        }

        SetBkMode(hdc, TRANSPARENT);
        SetTextColor(hdc, item.disabled ? RGB(118, 122, 132) : RGB(242, 244, 248));
        HGDIOBJ oldF = SelectObject(hdc, get_font());
        RECT tr{ r.left + 28, r.top, r.right - 12, r.bottom };
        DrawTextW(hdc, item.text.c_str(), -1, &tr, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
        SelectObject(hdc, oldF);
        return true;
    }

    static UINT show(HWND owner, POINT screenPt, std::vector<DarkMenuItem>& items) {
        s_items = &items;
        HMENU menu = CreatePopupMenu();
        for (size_t i = 0; i < items.size(); ++i) {
            UINT flags = MF_OWNERDRAW;
            if (items[i].separator) flags |= MF_SEPARATOR;
            if (items[i].disabled) flags |= MF_GRAYED;
            AppendMenuW(menu, flags, items[i].id, reinterpret_cast<LPCWSTR>(i));
        }
        SetForegroundWindow(owner);
        UINT cmd = (UINT)TrackPopupMenuEx(menu, TPM_RETURNCMD | TPM_RIGHTBUTTON | TPM_NONOTIFY,
                                          screenPt.x, screenPt.y, owner, nullptr);
        PostMessageW(owner, WM_NULL, 0, 0);
        DestroyMenu(menu);
        s_items = nullptr;
        return cmd;
    }
};

} // namespace dnevnik
