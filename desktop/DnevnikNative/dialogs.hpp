#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <commdlg.h>
#include <string>
#include <vector>
#include <functional>
#include <algorithm>
#include "models_and_net.hpp"

namespace dnevnik {

// Borderless dark Win32 modal dialogs (zero white title bar, clean dark Edit/Combo/Buttons)
class DarkDialogBase {
protected:
    HWND hwnd_ = nullptr;
    HFONT fontTitle_ = nullptr;
    HFONT fontUi_ = nullptr;
    HBRUSH brBg_ = nullptr;
    HBRUSH brInput_ = nullptr;
    HBRUSH brBorder_ = nullptr;
    HBRUSH brBtnAlt_ = nullptr;
    HBRUSH brAccent_ = nullptr;
    bool finished_ = false;
    bool accepted_ = false;

    static constexpr int ID_BTN_CLOSE = 9001;
    static constexpr int ID_BTN_CANCEL = 9002;
    static constexpr int ID_BTN_OK = 9003;

    void create_fonts_and_brushes() {
        fontTitle_ = CreateFontW(-16, 0, 0, 0, FW_SEMIBOLD, FALSE, FALSE, FALSE,
            DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH, L"Manrope");
        fontUi_ = CreateFontW(-13, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
            DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH, L"Manrope");
        brBg_ = CreateSolidBrush(RGB(28, 30, 34));
        brInput_ = CreateSolidBrush(RGB(20, 22, 26));
        brBorder_ = CreateSolidBrush(RGB(52, 56, 65));
        brBtnAlt_ = CreateSolidBrush(RGB(38, 41, 48));
        brAccent_ = CreateSolidBrush(RGB(245, 245, 247));
    }

    ~DarkDialogBase() {
        if (fontTitle_) DeleteObject(fontTitle_);
        if (fontUi_) DeleteObject(fontUi_);
        if (brBg_) DeleteObject(brBg_);
        if (brInput_) DeleteObject(brInput_);
        if (brBorder_) DeleteObject(brBorder_);
        if (brBtnAlt_) DeleteObject(brBtnAlt_);
        if (brAccent_) DeleteObject(brAccent_);
    }

    HWND make_label(const std::wstring& txt, int x, int y, int w, int h, bool dim = false, bool title = false) {
        HWND lbl = CreateWindowExW(0, L"STATIC", txt.c_str(), WS_CHILD | WS_VISIBLE | SS_LEFT,
            x, y, w, h, hwnd_, reinterpret_cast<HMENU>(dim ? 8100 : 8101), nullptr, nullptr);
        SendMessageW(lbl, WM_SETFONT, reinterpret_cast<WPARAM>(title ? fontTitle_ : fontUi_), TRUE);
        return lbl;
    }

    HWND make_edit(const std::wstring& txt, int id, int x, int y, int w, int h, bool multiline = false) {
        DWORD st = WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL;
        if (multiline) st = WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_MULTILINE | ES_WANTRETURN | ES_AUTOVSCROLL | WS_VSCROLL;
        HWND ed = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", txt.c_str(), st,
            x, y, w, h, hwnd_, reinterpret_cast<HMENU>((INT_PTR)id), nullptr, nullptr);
        SendMessageW(ed, WM_SETFONT, reinterpret_cast<WPARAM>(fontUi_), TRUE);
        return ed;
    }

    HWND make_button(const std::wstring& txt, int id, int x, int y, int w, int h) {
        HWND b = CreateWindowExW(0, L"BUTTON", txt.c_str(), WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_OWNERDRAW,
            x, y, w, h, hwnd_, reinterpret_cast<HMENU>((INT_PTR)id), nullptr, nullptr);
        SendMessageW(b, WM_SETFONT, reinterpret_cast<WPARAM>(fontUi_), TRUE);
        return b;
    }

    static std::wstring get_win_text(HWND h) {
        int len = GetWindowTextLengthW(h);
        std::wstring s(len + 1, 0);
        GetWindowTextW(h, s.data(), len + 1);
        s.resize(len);
        return s;
    }

    virtual void on_create(int w, int h) = 0;
    virtual bool on_command(int id, int notify) = 0;
    virtual LRESULT on_custom_msg(UINT msg, WPARAM wp, LPARAM lp) { return 0; }
    virtual void on_paint_extra(HDC hdc) {}
    virtual bool is_primary_btn(int id) { return id == ID_BTN_OK; }

    LRESULT handle_msg(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
        switch (msg) {
            case WM_NCCALCSIZE:
                if (wp == TRUE) return 0;
                break;
            case WM_NCHITTEST: {
                POINT pt{ (short)LOWORD(lp), (short)HIWORD(lp) };
                ScreenToClient(hwnd, &pt);
                RECT rc{}; GetClientRect(hwnd, &rc);
                if (pt.y <= 44 && pt.x < rc.right - 44) return HTCAPTION;
                return HTCLIENT;
            }
            case WM_ERASEBKGND:
                return 1;
            case WM_PAINT: {
                PAINTSTRUCT ps{};
                HDC hdc = BeginPaint(hwnd, &ps);
                RECT rc{}; GetClientRect(hwnd, &rc);
                FillRect(hdc, &rc, brBg_);
                FrameRect(hdc, &rc, brBorder_);
                on_paint_extra(hdc);
                EndPaint(hwnd, &ps);
                return 0;
            }
            case WM_CTLCOLORSTATIC: {
                HDC hdc = reinterpret_cast<HDC>(wp);
                int id = GetDlgCtrlID(reinterpret_cast<HWND>(lp));
                SetBkColor(hdc, RGB(28, 30, 34));
                SetTextColor(hdc, id == 8100 ? RGB(150, 155, 166) : RGB(242, 244, 248));
                return reinterpret_cast<LRESULT>(brBg_);
            }
            case WM_CTLCOLOREDIT:
            case WM_CTLCOLORLISTBOX: {
                HDC hdc = reinterpret_cast<HDC>(wp);
                SetBkColor(hdc, RGB(20, 22, 26));
                SetTextColor(hdc, RGB(245, 245, 247));
                return reinterpret_cast<LRESULT>(brInput_);
            }
            case WM_DRAWITEM: {
                auto* di = reinterpret_cast<DRAWITEMSTRUCT*>(lp);
                if (di->CtlType == ODT_BUTTON) {
                    bool primary = is_primary_btn((int)di->CtlID);
                    bool pressed = (di->itemState & ODS_SELECTED) != 0;
                    HBRUSH fill = primary ? brAccent_ : (pressed ? brBorder_ : brBtnAlt_);
                    FillRect(di->hDC, &di->rcItem, fill);
                    FrameRect(di->hDC, &di->rcItem, brBorder_);
                    wchar_t buf[128]{};
                    GetWindowTextW(di->hwndItem, buf, 128);
                    SetBkMode(di->hDC, TRANSPARENT);
                    SetTextColor(di->hDC, primary ? RGB(20, 22, 26) : RGB(236, 238, 242));
                    HGDIOBJ old = SelectObject(di->hDC, fontUi_);
                    DrawTextW(di->hDC, buf, -1, &di->rcItem, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
                    SelectObject(di->hDC, old);
                    return TRUE;
                }
                break;
            }
            case WM_COMMAND: {
                int id = LOWORD(wp), notify = HIWORD(wp);
                if (id == ID_BTN_CLOSE || id == ID_BTN_CANCEL) {
                    accepted_ = false;
                    finished_ = true;
                    DestroyWindow(hwnd);
                    return 0;
                }
                if (on_command(id, notify)) return 0;
                break;
            }
            case WM_CLOSE:
                accepted_ = false;
                finished_ = true;
                DestroyWindow(hwnd);
                return 0;
            default: {
                LRESULT r = on_custom_msg(msg, wp, lp);
                if (r) return r;
            }
        }
        return DefWindowProcW(hwnd, msg, wp, lp);
    }

    static LRESULT CALLBACK wnd_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
        if (msg == WM_NCCREATE) {
            auto* cs = reinterpret_cast<CREATESTRUCTW*>(lp);
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(cs->lpCreateParams));
        }
        auto* self = reinterpret_cast<DarkDialogBase*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
        if (self) {
            self->hwnd_ = hwnd;
            return self->handle_msg(hwnd, msg, wp, lp);
        }
        return DefWindowProcW(hwnd, msg, wp, lp);
    }

public:
    bool run_modal(int w, int h, const std::wstring& title) {
        create_fonts_and_brushes();
        static bool reg = false;
        if (!reg) {
            WNDCLASSEXW wc{ sizeof(wc) };
            wc.lpfnWndProc = wnd_proc;
            wc.hInstance = GetModuleHandleW(nullptr);
            wc.lpszClassName = L"DnevnikDarkDialog";
            wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
            RegisterClassExW(&wc);
            reg = true;
        }
        int sx = (GetSystemMetrics(SM_CXSCREEN) - w) / 2;
        int sy = (GetSystemMetrics(SM_CYSCREEN) - h) / 2;
        hwnd_ = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW, L"DnevnikDarkDialog", title.c_str(),
            WS_POPUP | WS_VISIBLE, sx, sy, w, h, nullptr, nullptr, GetModuleHandleW(nullptr), this);
        make_label(title, 18, 14, w - 64, 24, false, true);
        make_button(L"✕", ID_BTN_CLOSE, w - 42, 12, 26, 26);
        on_create(w, h);

        MSG m{};
        while (!finished_ && GetMessageW(&m, nullptr, 0, 0)) {
            if (m.message == WM_KEYDOWN && m.wParam == VK_ESCAPE) {
                accepted_ = false;
                finished_ = true;
                DestroyWindow(hwnd_);
                break;
            }
            if (!IsDialogMessageW(hwnd_, &m)) {
                TranslateMessage(&m);
                DispatchMessageW(&m);
            }
        }
        return accepted_;
    }
};

// -----------------------------------------------------------------------------
// PIN Connection Dialog
// -----------------------------------------------------------------------------
class ConnectionDialog : public DarkDialogBase {
    static constexpr int ID_EDIT_PIN = 101;
    static constexpr int ID_STATUS = 102;
    HWND edPin_ = nullptr;
    HWND lblStatus_ = nullptr;
    std::string initPin_;
public:
    std::string pinResult;
    std::string discoveredIp;
    int discoveredPort = 8765;

    explicit ConnectionDialog(std::string currentPin) : initPin_(std::move(currentPin)) {}

    void on_create(int w, int h) override {
        make_label(L"Включи на телефоне: Настройки → Синхронизация с ПК по Wi-Fi.\nЕсли активен VPN, включи в нём Bypass LAN.", 18, 48, w - 36, 36, true);
        make_label(L"4-значный код с телефона:", 18, 92, w - 36, 20);
        edPin_ = make_edit(to_wide(initPin_), ID_EDIT_PIN, 18, 116, w - 36, 32);
        lblStatus_ = CreateWindowExW(0, L"STATIC", L"", WS_CHILD | WS_VISIBLE, 18, 156, w - 36, 34, hwnd_, reinterpret_cast<HMENU>(ID_STATUS), nullptr, nullptr);
        SendMessageW(lblStatus_, WM_SETFONT, reinterpret_cast<WPARAM>(fontUi_), TRUE);
        make_button(L"Подключить", ID_BTN_OK, w - 134, h - 48, 116, 32);
        SetFocus(edPin_);
    }

    bool on_command(int id, int notify) override {
        if (id == ID_BTN_OK) {
            std::string pin = trim_str(to_utf8(get_win_text(edPin_)));
            if (pin.empty()) {
                SetWindowTextW(lblStatus_, L"Введи код из настроек телефона");
                return true;
            }
            SetWindowTextW(lblStatus_, L"Поиск телефона в Wi-Fi...");
            UpdateWindow(hwnd_);
            auto found = NetClient::discover_phone();
            if (found.has_value()) {
                std::string raw;
                Date td = Date::today();
                int st = NetClient::fetch_state(found->ip, found->port, pin, td, td.add_days(1), raw);
                if (st == 401) {
                    SetWindowTextW(lblStatus_, (L"Телефон найден (" + to_wide(found->device) + L"), но код неверный.").c_str());
                    return true;
                }
                if (st == 200) {
                    pinResult = pin;
                    discoveredIp = found->ip;
                    discoveredPort = found->port;
                    accepted_ = true;
                    finished_ = true;
                    DestroyWindow(hwnd_);
                    return true;
                }
            }
            pinResult = pin;
            accepted_ = true;
            finished_ = true;
            DestroyWindow(hwnd_);
            return true;
        }
        return false;
    }
};

// -----------------------------------------------------------------------------
// Homework Dialog (+ ДЗ or edit slot HW)
// -----------------------------------------------------------------------------
class HomeworkDialog : public DarkDialogBase {
    static constexpr int ID_CB_SUBJ = 201;
    static constexpr int ID_ED_HW = 202;
    static constexpr int ID_BTN_DONE_TOG = 203;
    static constexpr int ID_BTN_CLEAR = 204;

    bool nextMode_;
    std::string initSubj_;
    std::string initText_;
    bool doneState_;
    std::vector<std::string> subjects_;

    HWND cbSubj_ = nullptr;
    HWND edHw_ = nullptr;
    HWND btnDone_ = nullptr;

public:
    std::string subjectResult;
    std::string homeworkResult;
    bool isDoneResult = false;

    HomeworkDialog(std::string subject, std::string hwText, bool isDone, bool isNextMode, std::vector<std::string> subjects)
        : nextMode_(isNextMode), initSubj_(std::move(subject)), initText_(std::move(hwText)),
          doneState_(isDone), subjects_(std::move(subjects)) {}

    void on_create(int w, int h) override {
        int y = 48;
        if (nextMode_) {
            make_label(L"Предмет (запишется на ближайший урок):", 18, y, w - 36, 20, true);
            y += 24;
            cbSubj_ = CreateWindowExW(0, L"COMBOBOX", L"", WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWN | CBS_AUTOHSCROLL | WS_VSCROLL,
                18, y, w - 36, 180, hwnd_, reinterpret_cast<HMENU>(ID_CB_SUBJ), nullptr, nullptr);
            SendMessageW(cbSubj_, WM_SETFONT, reinterpret_cast<WPARAM>(fontUi_), TRUE);
            for (const auto& s : subjects_) SendMessageW(cbSubj_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(to_wide(s).c_str()));
            SetWindowTextW(cbSubj_, to_wide(initSubj_).c_str());
            y += 38;
        }
        make_label(L"Домашнее задание:", 18, y, w - 36, 20, true);
        y += 24;
        edHw_ = make_edit(to_wide(initText_), ID_ED_HW, 18, y, w - 36, 94, true);
        y += 104;

        if (!nextMode_) {
            btnDone_ = make_button(doneState_ ? L"☑ Выполнено" : L"☐ Выполнено", ID_BTN_DONE_TOG, 18, y, 130, 30);
            make_button(L"Очистить", ID_BTN_CLEAR, 158, y, 88, 30);
        }
        make_button(L"Сохранить", ID_BTN_OK, w - 122, h - 48, 104, 32);
        SetFocus(nextMode_ ? cbSubj_ : edHw_);
    }

    bool on_command(int id, int notify) override {
        if (id == ID_BTN_DONE_TOG) {
            doneState_ = !doneState_;
            SetWindowTextW(btnDone_, doneState_ ? L"☑ Выполнено" : L"☐ Выполнено");
            return true;
        }
        if (id == ID_BTN_CLEAR) {
            SetWindowTextW(edHw_, L"");
            return true;
        }
        if (id == ID_BTN_OK) {
            subjectResult = nextMode_ ? trim_str(to_utf8(get_win_text(cbSubj_))) : initSubj_;
            homeworkResult = trim_str(to_utf8(get_win_text(edHw_)));
            isDoneResult = doneState_;
            accepted_ = true;
            finished_ = true;
            DestroyWindow(hwnd_);
            return true;
        }
        return false;
    }
};

// -----------------------------------------------------------------------------
// Color Customizer Dialog (ChooseColorW + Hex + Presets + Live Preview)
// -----------------------------------------------------------------------------
class ColorSettingsDialog : public DarkDialogBase {
    ThemeSettings working_;
    ThemeSettings original_;
    std::function<void(const ThemeSettings&)> livePreview_;
    std::vector<HWND> hexEdits_;
    std::vector<RECT> swatchRects_;

    static constexpr int ID_PRESET_BW = 301;
    static constexpr int ID_PRESET_SLATE = 302;
    static constexpr int ID_PRESET_LIGHT = 303;
    static constexpr int ID_EDIT_BASE = 400;

    std::string* field_ptr(ThemeSettings& t, int i) {
        switch (i) {
            case 0: return &t.WallpaperBg;
            case 1: return &t.WindowBg;
            case 2: return &t.CardBg;
            case 3: return &t.SurfaceAltBg;
            case 4: return &t.BorderColor;
            case 5: return &t.TextPrimary;
            case 6: return &t.TextSecondary;
            case 7: return &t.AccentBg;
            default: return &t.AccentFg;
        }
    }

    void sync_ui_from_working() {
        for (int i = 0; i < 9; ++i) {
            SetWindowTextW(hexEdits_[i], to_wide(*field_ptr(working_, i)).c_str());
        }
        InvalidateRect(hwnd_, nullptr, FALSE);
        if (livePreview_) livePreview_(working_);
    }

public:
    ThemeSettings resultTheme;

    ColorSettingsDialog(ThemeSettings current, std::function<void(const ThemeSettings&)> onPreview)
        : working_(current), original_(std::move(current)), livePreview_(std::move(onPreview)), resultTheme(working_) {}

    void on_create(int w, int h) override {
        static const wchar_t* labels[9] = {
            L"Фон обоев", L"Фон виджета / панели", L"Фон карточек дней",
            L"Кнопки и текущий урок", L"Рамки и разделители", L"Основной текст",
            L"Вторичный текст", L"Акцент (кнопки)", L"Текст на акценте"
        };
        make_label(L"Нажми на квадрат цвета или введи HEX (#RRGGBB):", 18, 46, w - 36, 20, true);
        int y = 74;
        for (int i = 0; i < 9; ++i) {
            make_label(labels[i], 18, y + 4, 210, 20);
            HWND ed = make_edit(to_wide(*field_ptr(working_, i)), ID_EDIT_BASE + i, 236, y, 92, 26);
            hexEdits_.push_back(ed);
            swatchRects_.push_back(RECT{ 338, y, 366, y + 26 });
            y += 34;
        }
        make_button(L"Ч/Б стандарт", ID_PRESET_BW, 18, y + 8, 112, 28);
        make_button(L"Синий сланец", ID_PRESET_SLATE, 138, y + 8, 112, 28);
        make_button(L"Светлая тема", ID_PRESET_LIGHT, 258, y + 8, 108, 28);

        make_button(L"Отмена", ID_BTN_CANCEL, w - 208, h - 46, 88, 32);
        make_button(L"Сохранить", ID_BTN_OK, w - 110, h - 46, 92, 32);
    }

    void on_paint_extra(HDC hdc) override {
        for (int i = 0; i < (int)swatchRects_.size(); ++i) {
            uint32_t rgb = parse_hex_rgb(*field_ptr(working_, i), 0x1C1E22);
            HBRUSH br = CreateSolidBrush(RGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF));
            FillRect(hdc, &swatchRects_[i], br);
            FrameRect(hdc, &swatchRects_[i], brBorder_);
            DeleteObject(br);
        }
    }

    LRESULT on_custom_msg(UINT msg, WPARAM wp, LPARAM lp) override {
        if (msg == WM_LBUTTONDOWN) {
            POINT pt{ (short)LOWORD(lp), (short)HIWORD(lp) };
            for (int i = 0; i < (int)swatchRects_.size(); ++i) {
                if (PtInRect(&swatchRects_[i], pt)) {
                    uint32_t rgb = parse_hex_rgb(*field_ptr(working_, i), 0x1C1E22);
                    static COLORREF custom[16]{};
                    CHOOSECOLORW cc{ sizeof(cc) };
                    cc.hwndOwner = hwnd_;
                    cc.rgbResult = RGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
                    cc.lpCustColors = custom;
                    cc.Flags = CC_FULLOPEN | CC_RGBINIT;
                    if (ChooseColorW(&cc)) {
                        uint32_t chosen = ((uint32_t)GetRValue(cc.rgbResult) << 16) |
                                          ((uint32_t)GetGValue(cc.rgbResult) << 8) |
                                          (uint32_t)GetBValue(cc.rgbResult);
                        *field_ptr(working_, i) = rgb_to_hex(chosen);
                        sync_ui_from_working();
                    }
                    return 1;
                }
            }
        }
        return 0;
    }

    bool on_command(int id, int notify) override {
        if (id >= ID_EDIT_BASE && id < ID_EDIT_BASE + 9 && notify == EN_CHANGE) {
            int i = id - ID_EDIT_BASE;
            std::string txt = trim_str(to_utf8(get_win_text(hexEdits_[i])));
            if (!txt.empty() && txt[0] != '#') txt = "#" + txt;
            if (txt.size() == 7) {
                *field_ptr(working_, i) = txt;
                InvalidateRect(hwnd_, &swatchRects_[i], FALSE);
                if (livePreview_) livePreview_(working_);
            }
            return true;
        }
        if (id == ID_PRESET_BW) { working_ = ThemeSettings{}; sync_ui_from_working(); return true; }
        if (id == ID_PRESET_SLATE) {
            working_ = ThemeSettings{ "#111622", "#192030", "#141A26", "#232D42", "#32415E", "#F1F5F9", "#94A3B8", "#93C5FD", "#0F172A" };
            sync_ui_from_working(); return true;
        }
        if (id == ID_PRESET_LIGHT) {
            working_ = ThemeSettings{ "#E5E7EB", "#F4F5F7", "#FFFFFF", "#E8EAEE", "#D1D5DB", "#14161A", "#6B7280", "#14161A", "#F5F5F7" };
            sync_ui_from_working(); return true;
        }
        if (id == ID_BTN_CANCEL || id == ID_BTN_CLOSE) {
            if (livePreview_) livePreview_(original_);
            return false;
        }
        if (id == ID_BTN_OK) {
            resultTheme = working_;
            accepted_ = true;
            finished_ = true;
            DestroyWindow(hwnd_);
            return true;
        }
        return false;
    }
};

} // namespace dnevnik
