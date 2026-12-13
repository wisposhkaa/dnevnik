#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <windowsx.h>
#include <d2d1.h>
#include <dwrite.h>
#include <wrl/client.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <functional>
#include <string>
#include <thread>
#include <vector>
#include "models_and_net.hpp"
#include "desktop_layer.hpp"
#include "d2d_engine.hpp"

using Microsoft::WRL::ComPtr;

namespace dnevnik {

// -----------------------------------------------------------------------------
// Pure Direct2D Rounded Borderless Modal Window (zero legacy Win32 controls!)
// -----------------------------------------------------------------------------
class D2dModalDialog {
protected:
    D2dEngine& d2d_;
    HWND hwnd_ = nullptr;
    ComPtr<ID2D1HwndRenderTarget> rt_;
    std::wstring title_;
    int widthDip_ = 380;
    int heightDip_ = 280;
    bool finished_ = false;
    bool accepted_ = false;
    bool caretVisible_ = true;

    struct DialogHit {
        D2D1_RECT_F rect{};
        int id = 0;
    };
    std::vector<DialogHit> hits_;
    int hoverId_ = 0;
    int draggingId_ = 0;

    static constexpr int DLG_ID_CLOSE = -1;
    static constexpr int DLG_ID_CANCEL = -2;
    static constexpr int DLG_ID_OK = -3;
    static constexpr UINT_PTR TIMER_CARET = 50;
    static constexpr UINT_PTR TIMER_OPEN_ANIM = 51;

    ULONGLONG openAnimStartMs_ = 0;
    int animTargetX_ = 0;
    int animTargetY_ = 0;
    int animWidthPx_ = 0;
    int animHeightPx_ = 0;
    bool openAnimActive_ = false;

    struct TextInputModel {
        std::wstring text;
        std::wstring placeholder;
        size_t caret = 0;
        bool multiline = false;
        size_t maxLen = 400;
        float scrollY = 0.0f;
        D2D1_RECT_F rect{};
        int id = 0;

        void insert_char(wchar_t ch) {
            if (text.size() >= maxLen) return;
            if (ch == L'\r') {
                if (!multiline) return;
                ch = L'\n';
            }
            text.insert(text.begin() + (ptrdiff_t)caret, ch);
            ++caret;
        }
        void backspace() {
            if (caret > 0 && !text.empty()) {
                text.erase(text.begin() + (ptrdiff_t)(caret - 1));
                --caret;
            }
        }
        void del() {
            if (caret < text.size()) text.erase(text.begin() + (ptrdiff_t)caret);
        }
        void paste_clipboard(HWND hwnd) {
            if (!OpenClipboard(hwnd)) return;
            HANDLE hData = GetClipboardData(CF_UNICODETEXT);
            if (hData) {
                if (const wchar_t* p = static_cast<const wchar_t*>(GlobalLock(hData))) {
                    std::wstring clip(p);
                    GlobalUnlock(hData);
                    for (wchar_t ch : clip) {
                        if (ch == L'\r') continue;
                        if (ch == L'\n' && !multiline) continue;
                        insert_char(ch);
                    }
                }
            }
            CloseClipboard();
        }
    };

    int focusedInputId_ = 0;

    float dpi_scale() const {
        UINT dpi = hwnd_ ? GetDpiForWindow(hwnd_) : 96;
        return (dpi > 0 ? dpi : 96) / 96.0f;
    }

    static D2D1_COLOR_F col(uint32_t rgb, float a = 1.0f) {
        return D2D1::ColorF(((rgb >> 16) & 0xFF) / 255.0f, ((rgb >> 8) & 0xFF) / 255.0f, (rgb & 0xFF) / 255.0f, a);
    }

    void draw_button(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, D2D1_RECT_F rc, int id,
                     const std::wstring& label, bool primary, bool enabled = true) {
        bool hov = (hoverId_ == id) && enabled;
        D2D1_COLOR_F bg = primary ? col(0xF5F5F7, enabled ? (hov ? 0.90f : 1.0f) : 0.45f)
                                  : col(hov ? 0x2F333C : 0x25282E, 1.0f);
        D2D1_COLOR_F fg = primary ? col(0x14161A, 1.0f) : col(enabled ? 0xE5E7EB : 0x6E737D, 1.0f);
        br->SetColor(bg);
        rt->FillRoundedRectangle(D2D1::RoundedRect(rc, 10, 10), br);
        if (!primary) {
            br->SetColor(col(0x363A44));
            rt->DrawRoundedRectangle(D2D1::RoundedRect(rc, 10, 10), br, 1.0f);
        }
        br->SetColor(fg);
        D2D1_RECT_F tr = rc;
        tr.top += std::max(0.0f, (rc.bottom - rc.top - 16.0f) * 0.5f);
        rt->DrawTextW(label.c_str(), (UINT32)label.size(), d2d_.fmt_btn(), tr, br);
        if (enabled) hits_.push_back({ rc, id });
    }

    void draw_text_input(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, TextInputModel& inp, bool focused) {
        br->SetColor(col(0x14161A));
        rt->FillRoundedRectangle(D2D1::RoundedRect(inp.rect, 11, 11), br);
        br->SetColor(focused ? col(0xD1D5DB) : col(0x323640));
        rt->DrawRoundedRectangle(D2D1::RoundedRect(inp.rect, 11, 11), br, focused ? 1.3f : 1.0f);

        D2D1_RECT_F inner{ inp.rect.left + 11.0f, inp.rect.top + 8.0f, inp.rect.right - 11.0f, inp.rect.bottom - 8.0f };
        rt->PushAxisAlignedClip(inner, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);

        bool empty = inp.text.empty();
        const std::wstring& shown = empty ? inp.placeholder : inp.text;
        br->SetColor(empty ? col(0x6E737D) : col(0xF5F5F7));

        ComPtr<IDWriteTextLayout> lay;
        float layW = std::max(10.0f, inner.right - inner.left - (inp.multiline ? 8.0f : 0.0f));
        if (SUCCEEDED(d2d_.dwrite()->CreateTextLayout(shown.c_str(), (UINT32)shown.size(), d2d_.fmt_hw(),
                                                      layW, inp.multiline ? 2000.0f : 30.0f, &lay))) {
            if (!inp.multiline) lay->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
            DWRITE_TEXT_METRICS tm{};
            lay->GetMetrics(&tm);
            float viewH = inner.bottom - inner.top;
            float maxScr = std::max(0.0f, tm.height - viewH);
            inp.scrollY = std::clamp(inp.scrollY, 0.0f, maxScr);

            rt->DrawTextLayout(D2D1::Point2F(inner.left, inner.top - inp.scrollY), lay.Get(), br);

            if (focused && caretVisible_) {
                float cx = 0.0f, cy = 0.0f;
                DWRITE_HIT_TEST_METRICS htm{};
                UINT32 pos = empty ? 0 : (UINT32)std::min(inp.caret, inp.text.size());
                lay->HitTestTextPosition(pos, FALSE, &cx, &cy, &htm);
                float xPos = inner.left + (empty ? 0.0f : cx);
                float yPos = inner.top - inp.scrollY + (empty ? 0.0f : cy);
                float chH = htm.height > 4.0f ? htm.height : 16.0f;
                br->SetColor(col(0xF5F5F7));
                rt->DrawLine({ xPos, yPos + 1 }, { xPos, yPos + chH - 1 }, br, 1.4f);
            }

            // Styled thin rounded scrollbar for multiline inputs
            if (inp.multiline && maxScr > 1.0f) {
                float trackH = viewH;
                float thumbH = std::max(20.0f, trackH * (viewH / tm.height));
                float thumbY = inner.top + (inp.scrollY / maxScr) * (trackH - thumbH);
                D2D1_RECT_F tb{ inner.right - 4.0f, thumbY, inner.right, thumbY + thumbH };
                br->SetColor(col(0x525763));
                rt->FillRoundedRectangle(D2D1::RoundedRect(tb, 2, 2), br);
            }
        }
        rt->PopAxisAlignedClip();
        hits_.push_back({ inp.rect, inp.id });
    }

    static void draw_scrollbar(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, D2D1_RECT_F area, float contentH, float scrollY) {
        float viewH = area.bottom - area.top;
        if (contentH <= viewH + 1.0f || viewH <= 10.0f) return;
        float maxScr = contentH - viewH;
        float thumbH = std::max(22.0f, viewH * (viewH / contentH));
        float thumbY = area.top + (scrollY / maxScr) * (viewH - thumbH);
        D2D1_RECT_F tb{ area.right - 5.0f, thumbY + 2.0f, area.right - 1.0f, thumbY + thumbH - 2.0f };
        br->SetColor(col(0x4E5360));
        rt->FillRoundedRectangle(D2D1::RoundedRect(tb, 2, 2), br);
    }

    virtual void on_paint(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float w, float h) = 0;
    virtual void on_click(int id, float dipX, float dipY) = 0;
    virtual void on_drag(int id, float dipX, float dipY) {}
    virtual void on_wheel(float dipX, float dipY, int delta) {}
    virtual bool on_key(UINT vk) { return false; }
    virtual TextInputModel* active_input() { return nullptr; }
    virtual void on_input_changed(int id) {}
    virtual LRESULT on_custom(UINT msg, WPARAM wp, LPARAM lp) { return 0; }

    void close_dialog(bool ok) {
        accepted_ = ok;
        finished_ = true;
        KillTimer(hwnd_, TIMER_CARET);
        rt_.Reset();
        DestroyWindow(hwnd_);
    }

    LRESULT handle_msg(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
        switch (msg) {
            case WM_NCCALCSIZE:
                if (wp == TRUE) return 0;
                break;
            case WM_NCACTIVATE:
                return TRUE;
            case WM_SIZE: {
                UINT w = LOWORD(lp), h = HIWORD(lp);
                if (rt_) rt_->Resize(D2D1::SizeU(std::max(1u, w), std::max(1u, h)));
                float sc = dpi_scale();
                SetWindowRgn(hwnd, CreateRoundRectRgn(0, 0, (int)w + 1, (int)h + 1, (int)(32 * sc), (int)(32 * sc)), TRUE);
                return 0;
            }
            case WM_NCHITTEST: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                ScreenToClient(hwnd, &pt);
                float sc = dpi_scale();
                float dx = pt.x / sc, dy = pt.y / sc;
                if (dy <= 44.0f && dx < widthDip_ - 44.0f) return HTCAPTION;
                return HTCLIENT;
            }
            case WM_ERASEBKGND:
                return 1;
            case WM_PAINT: {
                PAINTSTRUCT ps{}; BeginPaint(hwnd, &ps);
                RECT rc{}; GetClientRect(hwnd, &rc);
                UINT wPx = std::max<UINT>(1, rc.right - rc.left);
                UINT hPx = std::max<UINT>(1, rc.bottom - rc.top);
                if (!rt_) rt_ = d2d_.create_target(hwnd, wPx, hPx);
                if (rt_) {
                    float sc = dpi_scale();
                    float w = wPx / sc, h = hPx / sc;
                    hits_.clear();
                    ComPtr<ID2D1SolidColorBrush> br;
                    rt_->CreateSolidColorBrush(col(0x1C1E22), &br);
                    rt_->BeginDraw();
                    rt_->Clear(col(0x1C1E22));
                    br->SetColor(col(0x323640));
                    rt_->DrawRoundedRectangle(D2D1::RoundedRect({ 0.5f, 0.5f, w - 0.5f, h - 0.5f }, 16, 16), br.Get(), 1.2f);

                    // Title + close X
                    br->SetColor(col(0xF5F5F7));
                    d2d_.draw_ellipsis(rt_.Get(), title_, d2d_.fmt_title(), { 18.0f, 15.0f, w - 50.0f, 38.0f }, br.Get());
                    D2D1_RECT_F xBtn{ w - 42.0f, 12.0f, w - 14.0f, 38.0f };
                    br->SetColor(col(hoverId_ == DLG_ID_CLOSE ? 0x353944 : 0x25282E));
                    rt_->FillRoundedRectangle(D2D1::RoundedRect(xBtn, 8, 8), br.Get());
                    br->SetColor(col(0xC5C9D2));
                    float cx = (xBtn.left + xBtn.right) * 0.5f, cy = (xBtn.top + xBtn.bottom) * 0.5f;
                    rt_->DrawLine({ cx - 4, cy - 4 }, { cx + 4, cy + 4 }, br.Get(), 1.6f);
                    rt_->DrawLine({ cx + 4, cy - 4 }, { cx - 4, cy + 4 }, br.Get(), 1.6f);
                    hits_.push_back({ xBtn, DLG_ID_CLOSE });

                    on_paint(rt_.Get(), br.Get(), w, h);
                    rt_->EndDraw();
                }
                EndPaint(hwnd, &ps);
                return 0;
            }
            case WM_MOUSEMOVE: {
                float sc = dpi_scale();
                float dx = GET_X_LPARAM(lp) / sc, dy = GET_Y_LPARAM(lp) / sc;
                if (draggingId_ != 0) {
                    on_drag(draggingId_, dx, dy);
                    InvalidateRect(hwnd, nullptr, FALSE);
                    return 0;
                }
                int nh = 0;
                for (int i = (int)hits_.size() - 1; i >= 0; --i) {
                    const auto& r = hits_[i].rect;
                    if (dx >= r.left && dx <= r.right && dy >= r.top && dy <= r.bottom) { nh = hits_[i].id; break; }
                }
                if (nh != hoverId_) { hoverId_ = nh; InvalidateRect(hwnd, nullptr, FALSE); }
                return 0;
            }
            case WM_LBUTTONDOWN: {
                SetCapture(hwnd);
                float sc = dpi_scale();
                float dx = GET_X_LPARAM(lp) / sc, dy = GET_Y_LPARAM(lp) / sc;
                for (int i = (int)hits_.size() - 1; i >= 0; --i) {
                    const auto& r = hits_[i].rect;
                    if (dx >= r.left && dx <= r.right && dy >= r.top && dy <= r.bottom) {
                        draggingId_ = hits_[i].id;
                        on_drag(draggingId_, dx, dy);
                        InvalidateRect(hwnd, nullptr, FALSE);
                        break;
                    }
                }
                return 0;
            }
            case WM_LBUTTONUP: {
                if (GetCapture() == hwnd) ReleaseCapture();
                int wasDrag = draggingId_;
                draggingId_ = 0;
                float sc = dpi_scale();
                float dx = GET_X_LPARAM(lp) / sc, dy = GET_Y_LPARAM(lp) / sc;
                int hitId = 0;
                for (int i = (int)hits_.size() - 1; i >= 0; --i) {
                    const auto& r = hits_[i].rect;
                    if (dx >= r.left && dx <= r.right && dy >= r.top && dy <= r.bottom) { hitId = hits_[i].id; break; }
                }
                if (hitId == DLG_ID_CLOSE || hitId == DLG_ID_CANCEL) { close_dialog(false); return 0; }
                if (hitId != 0 || wasDrag == 0) {
                    on_click(hitId, dx, dy);
                    InvalidateRect(hwnd, nullptr, FALSE);
                }
                return 0;
            }
            case WM_MOUSEWHEEL: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                ScreenToClient(hwnd, &pt);
                float sc = dpi_scale();
                on_wheel(pt.x / sc, pt.y / sc, GET_WHEEL_DELTA_WPARAM(wp));
                InvalidateRect(hwnd, nullptr, FALSE);
                return 0;
            }
            case WM_KEYDOWN: {
                if (wp == VK_ESCAPE) { close_dialog(false); return 0; }
                bool ctrl = (GetKeyState(VK_CONTROL) & 0x8000) != 0;
                if (auto* inp = active_input()) {
                    if (ctrl && wp == 'V') { inp->paste_clipboard(hwnd); on_input_changed(inp->id); InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_BACK) { inp->backspace(); on_input_changed(inp->id); InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_DELETE) { inp->del(); on_input_changed(inp->id); InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_LEFT) { if (inp->caret > 0) --inp->caret; InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_RIGHT) { if (inp->caret < inp->text.size()) ++inp->caret; InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_HOME) { inp->caret = 0; InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                    if (wp == VK_END) { inp->caret = inp->text.size(); InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                }
                if (on_key((UINT)wp)) { InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                break;
            }
            case WM_CHAR: {
                if (auto* inp = active_input()) {
                    wchar_t ch = (wchar_t)wp;
                    if (ch >= 32 || (ch == L'\r' && inp->multiline)) {
                        inp->insert_char(ch);
                        on_input_changed(inp->id);
                        caretVisible_ = true;
                        InvalidateRect(hwnd, nullptr, FALSE);
                    }
                    return 0;
                }
                break;
            }
            case WM_TIMER:
                if (wp == TIMER_CARET) { caretVisible_ = !caretVisible_; InvalidateRect(hwnd, nullptr, FALSE); return 0; }
                if (wp == TIMER_OPEN_ANIM && openAnimActive_) {
                    float p = std::min(1.0f, (float)(GetTickCount64() - openAnimStartMs_) / 160.0f);
                    float inv = 1.0f - p;
                    float ease = 1.0f - inv * inv * inv;
                    BYTE alpha = (BYTE)std::clamp((int)std::round(255.0f * ease), 30, 255);
                    int yOff = (int)std::round(12.0f * (1.0f - ease));
                    SetLayeredWindowAttributes(hwnd, 0, alpha, LWA_ALPHA);
                    SetWindowPos(hwnd, nullptr, animTargetX_, animTargetY_ + yOff, 0, 0,
                                 SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE);
                    if (p >= 1.0f) {
                        openAnimActive_ = false;
                        KillTimer(hwnd, TIMER_OPEN_ANIM);
                        SetLayeredWindowAttributes(hwnd, 0, 255, LWA_ALPHA);
                    }
                    return 0;
                }
                break;
            case WM_CLOSE:
                close_dialog(false);
                return 0;
            default: {
                LRESULT r = on_custom(msg, wp, lp);
                if (r) return r;
            }
        }
        return DefWindowProcW(hwnd, msg, wp, lp);
    }

    static LRESULT CALLBACK static_proc(HWND h, UINT m, WPARAM w, LPARAM l) {
        if (m == WM_NCCREATE) {
            SetWindowLongPtrW(h, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(reinterpret_cast<CREATESTRUCTW*>(l)->lpCreateParams));
        }
        auto* self = reinterpret_cast<D2dModalDialog*>(GetWindowLongPtrW(h, GWLP_USERDATA));
        if (self) { self->hwnd_ = h; return self->handle_msg(h, m, w, l); }
        return DefWindowProcW(h, m, w, l);
    }

public:
    explicit D2dModalDialog(D2dEngine& d2d, std::wstring title, int w, int h)
        : d2d_(d2d), title_(std::move(title)), widthDip_(w), heightDip_(h) {}
    virtual ~D2dModalDialog() = default;

    bool run_modal(const RECT* anchorScreen = nullptr) {
        static bool reg = false;
        if (!reg) {
            WNDCLASSEXW wc{ sizeof(wc) };
            wc.lpfnWndProc = static_proc;
            wc.hInstance = GetModuleHandleW(nullptr);
            wc.lpszClassName = L"DnevnikD2dModal";
            wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
            RegisterClassExW(&wc);
            reg = true;
        }
        UINT dpi = GetDpiForSystem();
        float sc = (dpi > 0 ? dpi : 96) / 96.0f;
        int wPx = (int)(widthDip_ * sc), hPx = (int)(heightDip_ * sc);

        RECT work{};
        SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0);
        int sx = (work.left + work.right - wPx) / 2;
        int sy = (work.top + work.bottom - hPx) / 2;

        if (anchorScreen) {
            // Position right next to/below the clicked button inside the monitor work area
            int candX = anchorScreen->right + 10;
            if (candX + wPx > work.right - 12) candX = anchorScreen->left - wPx - 10;
            if (candX < work.left + 12) candX = anchorScreen->left;
            int candY = anchorScreen->top - 8;
            if (candY + hPx > work.bottom - 12) candY = anchorScreen->bottom + 8 - hPx;
            sx = std::clamp(candX, (int)work.left + 12, std::max((int)work.left + 12, (int)work.right - wPx - 12));
            sy = std::clamp(candY, (int)work.top + 12, std::max((int)work.top + 12, (int)work.bottom - hPx - 12));
        }

        animTargetX_ = sx;
        animTargetY_ = sy;
        animWidthPx_ = wPx;
        animHeightPx_ = hPx;
        openAnimStartMs_ = GetTickCount64();
        openAnimActive_ = true;

        hwnd_ = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_LAYERED, L"DnevnikD2dModal", title_.c_str(),
            WS_POPUP | WS_VISIBLE, sx, sy + 12, wPx, hPx, nullptr, nullptr, GetModuleHandleW(nullptr), this);
        SetLayeredWindowAttributes(hwnd_, 0, 35, LWA_ALPHA);
        suppress_dwm_border(hwnd_);
        SetWindowRgn(hwnd_, CreateRoundRectRgn(0, 0, wPx + 1, hPx + 1, (int)(32 * sc), (int)(32 * sc)), TRUE);
        SetForegroundWindow(hwnd_);
        SetFocus(hwnd_);
        SetTimer(hwnd_, TIMER_CARET, 530, nullptr);
        SetTimer(hwnd_, TIMER_OPEN_ANIM, 16, nullptr);

        MSG m{};
        while (!finished_ && GetMessageW(&m, nullptr, 0, 0)) {
            TranslateMessage(&m);
            DispatchMessageW(&m);
        }
        return accepted_;
    }
};

// -----------------------------------------------------------------------------
// Styled Rounded Connection Dialog (non-blocking async discovery!)
// -----------------------------------------------------------------------------
class ConnectionDialog : public D2dModalDialog {
    static constexpr UINT WM_CONN_RESULT = WM_APP + 101;
    TextInputModel pinInput_;
    std::wstring statusText_;
    bool connecting_ = false;

    struct ConnRes { bool ok = false; bool badPin = false; std::string pin; std::string ip; int port = 8765; std::string dev; };

    void start_connect() {
        std::string pin = trim_str(to_utf8(pinInput_.text));
        if (pin.empty()) { statusText_ = L"Введи 4-значный код"; return; }
        connecting_ = true;
        statusText_ = L"Поиск телефона в Wi-Fi...";
        HWND target = hwnd_;
        std::thread([pin, target]() {
            auto* res = new ConnRes();
            res->pin = pin;
            auto found = NetClient::discover_phone();
            if (found.has_value()) {
                std::string raw;
                Date td = Date::today();
                int st = NetClient::fetch_state(found->ip, found->port, pin, td, td.add_days(1), raw);
                res->ip = found->ip; res->port = found->port; res->dev = found->device;
                if (st == 401) res->badPin = true;
                else if (st == 200) res->ok = true;
            }
            if (IsWindow(target)) PostMessageW(target, WM_CONN_RESULT, 0, reinterpret_cast<LPARAM>(res));
            else delete res;
        }).detach();
    }

public:
    std::string pinResult;
    std::string discoveredIp;
    int discoveredPort = 8765;

    ConnectionDialog(D2dEngine& d2d, const std::string& curPin)
        : D2dModalDialog(d2d, L"Подключение к телефону", 370, 236) {
        pinInput_.id = 1;
        pinInput_.text = to_wide(curPin);
        pinInput_.caret = pinInput_.text.size();
        pinInput_.placeholder = L"Например: 1234";
        pinInput_.maxLen = 8;
        focusedInputId_ = 1;
    }

    TextInputModel* active_input() override { return &pinInput_; }

    bool on_key(UINT vk) override {
        if (vk == VK_RETURN && !connecting_) { start_connect(); return true; }
        return false;
    }

    void on_paint(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float w, float h) override {
        br->SetColor(col(0x8E929B));
        std::wstring info = L"Настройки → Синхронизация с ПК (если VPN активен — включи Bypass LAN).";
        rt->DrawTextW(info.c_str(), (UINT32)info.size(), d2d_.fmt_meta(), { 18, 48, w - 18, 86 }, br);

        br->SetColor(col(0xD4D7DD));
        rt->DrawTextW(L"Код с телефона:", 15, d2d_.fmt_meta(), { 18, 92, w - 18, 112 }, br);

        pinInput_.rect = { 18, 114, w - 18, 152 };
        draw_text_input(rt, br, pinInput_, focusedInputId_ == 1);

        if (!statusText_.empty()) {
            br->SetColor(col(0xA3C1E0));
            rt->DrawTextW(statusText_.c_str(), (UINT32)statusText_.size(), d2d_.fmt_meta(), { 18, 160, w - 18, 184 }, br);
        }

        draw_button(rt, br, { w - 140, h - 50, w - 18, h - 16 }, DLG_ID_OK,
                    connecting_ ? L"Поиск..." : L"Подключить", true, !connecting_);
    }

    void on_click(int id, float, float) override {
        if (id == 1) focusedInputId_ = 1;
        else if (id == DLG_ID_OK && !connecting_) start_connect();
    }

    LRESULT on_custom(UINT msg, WPARAM, LPARAM lp) override {
        if (msg == WM_CONN_RESULT && lp) {
            auto* res = reinterpret_cast<ConnRes*>(lp);
            connecting_ = false;
            if (res->badPin) {
                statusText_ = L"Найден " + to_wide(res->dev) + L", но код неверный.";
                delete res;
                InvalidateRect(hwnd_, nullptr, FALSE);
                return 1;
            }
            pinResult = res->pin;
            discoveredIp = res->ip;
            discoveredPort = res->port;
            delete res;
            close_dialog(true);
            return 1;
        }
        return 0;
    }
};

// -----------------------------------------------------------------------------
// Styled Rounded Homework Dialog (rounded dropdown + custom scrollbar + no box glyph)
// -----------------------------------------------------------------------------
class HomeworkDialog : public D2dModalDialog {
public:
    enum class HwMode { EditSlot, NextLesson, CustomNote };

private:
    static constexpr int ID_INP_SUBJ = 10;
    static constexpr int ID_BTN_DROP = 11;
    static constexpr int ID_INP_HW   = 12;
    static constexpr int ID_TOG_DONE = 13;
    static constexpr int ID_BTN_CLR  = 14;
    static constexpr int ID_DROP_ITEM_BASE = 100;

    HwMode mode_;
    bool doneState_;
    bool dropOpen_ = false;
    float dropScrollY_ = 0.0f;
    float dropMaxScrollY_ = 0.0f;
    D2D1_RECT_F dropArea_{};

    std::vector<std::string> allSubjects_;
    std::vector<std::wstring> filtered_;
    TextInputModel subjInput_;
    TextInputModel hwInput_;

    bool showsSubjectPicker() const { return mode_ != HwMode::EditSlot; }

    void refresh_filter() {
        filtered_.clear();
        std::string q = lower_ascii_utf8(trim_str(to_utf8(subjInput_.text)));
        for (const auto& s : allSubjects_) {
            if (q.empty() || lower_ascii_utf8(s).find(q) != std::string::npos) {
                filtered_.push_back(to_wide(s));
            }
        }
        dropScrollY_ = 0.0f;
    }

public:
    std::string subjectResult;
    std::string homeworkResult;
    bool isDoneResult = false;

    HomeworkDialog(D2dEngine& d2d, const std::string& subject, const std::string& hwText,
                   bool isDone, HwMode mode, std::vector<std::string> subjects,
                   std::wstring customTitle = L"")
        : D2dModalDialog(d2d,
              mode == HwMode::NextLesson ? L"ДЗ на ближайший урок" :
              (mode == HwMode::CustomNote ? (customTitle.empty() ? L"Новая заметка" : customTitle) : to_wide(subject)),
              400, mode == HwMode::EditSlot ? 280 : 335),
          mode_(mode), doneState_(isDone), allSubjects_(std::move(subjects)) {
        subjInput_.id = ID_INP_SUBJ;
        subjInput_.text = to_wide(subject);
        subjInput_.caret = subjInput_.text.size();
        subjInput_.placeholder = mode == HwMode::CustomNote ? L"Название / предмет..." : L"Начни вводить предмет...";
        subjInput_.maxLen = 80;

        hwInput_.id = ID_INP_HW;
        hwInput_.text = to_wide(hwText);
        hwInput_.caret = hwInput_.text.size();
        hwInput_.placeholder = mode == HwMode::CustomNote ? L"Текст заметки..." : L"Текст домашнего задания...";
        hwInput_.multiline = true;
        hwInput_.maxLen = 1500;

        focusedInputId_ = showsSubjectPicker() ? ID_INP_SUBJ : ID_INP_HW;
        refresh_filter();
    }

    TextInputModel* active_input() override {
        if (focusedInputId_ == ID_INP_SUBJ && showsSubjectPicker()) return &subjInput_;
        if (focusedInputId_ == ID_INP_HW) return &hwInput_;
        return nullptr;
    }

    void on_input_changed(int id) override {
        if (id == ID_INP_SUBJ) { refresh_filter(); dropOpen_ = !filtered_.empty(); }
    }

    bool on_key(UINT vk) override {
        if (vk == VK_RETURN && (!showsSubjectPicker() || focusedInputId_ != ID_INP_SUBJ) && (GetKeyState(VK_CONTROL) & 0x8000)) {
            subjectResult = showsSubjectPicker() ? trim_str(to_utf8(subjInput_.text)) : title_to_utf8();
            homeworkResult = trim_str(to_utf8(hwInput_.text));
            isDoneResult = doneState_;
            close_dialog(true);
            return true;
        }
        return false;
    }

    std::string title_to_utf8() const { return to_utf8(title_); }

    void on_paint(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float w, float h) override {
        float y = 50.0f;
        if (showsSubjectPicker()) {
            br->SetColor(col(0x9CA3AF));
            const wchar_t* sLbl = (mode_ == HwMode::CustomNote) ? L"Заголовок или предмет:" : L"Предмет:";
            rt->DrawTextW(sLbl, (UINT32)wcslen(sLbl), d2d_.fmt_meta(), { 18, y, w - 18, y + 18 }, br);
            y += 20.0f;
            subjInput_.rect = { 18, y, w - 54, y + 36 };
            draw_text_input(rt, br, subjInput_, focusedInputId_ == ID_INP_SUBJ);

            D2D1_RECT_F arrowBtn{ w - 48, y, w - 18, y + 36 };
            draw_button(rt, br, arrowBtn, ID_BTN_DROP, dropOpen_ ? L"▲" : L"▼", false);
            y += 46.0f;
        }

        br->SetColor(col(0x9CA3AF));
        const wchar_t* hwLbl = (mode_ == HwMode::CustomNote) ? L"Текст заметки:" : L"Домашнее задание:";
        rt->DrawTextW(hwLbl, (UINT32)wcslen(hwLbl), d2d_.fmt_meta(), { 18, y, w - 18, y + 18 }, br);
        y += 20.0f;
        float hwBottom = h - 64.0f;
        hwInput_.rect = { 18, y, w - 18, hwBottom };
        draw_text_input(rt, br, hwInput_, focusedInputId_ == ID_INP_HW);

        if (mode_ != HwMode::NextLesson) {
            D2D1_RECT_F tog{ 18, h - 50, 146, h - 16 };
            bool hov = (hoverId_ == ID_TOG_DONE);
            br->SetColor(col(doneState_ ? 0x2A3A33 : (hov ? 0x2F333C : 0x25282E)));
            rt->FillRoundedRectangle(D2D1::RoundedRect(tog, 10, 10), br);
            br->SetColor(col(doneState_ ? 0x99D1B3 : 0x363A44));
            rt->DrawRoundedRectangle(D2D1::RoundedRect(tog, 10, 10), br, 1.0f);

            D2D1_ELLIPSE el{ D2D1::Point2F(tog.left + 18, (tog.top + tog.bottom) * 0.5f), 7.0f, 7.0f };
            if (doneState_) {
                br->SetColor(col(0x99D1B3));
                rt->FillEllipse(el, br);
                br->SetColor(col(0x14161A));
                float cy = (tog.top + tog.bottom) * 0.5f;
                rt->DrawLine({ el.point.x - 3.2f, cy }, { el.point.x - 0.5f, cy + 2.8f }, br, 1.7f);
                rt->DrawLine({ el.point.x - 0.5f, cy + 2.8f }, { el.point.x + 3.8f, cy - 2.5f }, br, 1.7f);
            } else {
                br->SetColor(col(0x8E929B));
                rt->DrawEllipse(el, br, 1.4f);
            }
            br->SetColor(col(doneState_ ? 0xD3EFE0 : 0xE5E7EB));
            rt->DrawTextW(L"Выполнено", 9, d2d_.fmt_meta(), { tog.left + 32, tog.top + 9, tog.right - 8, tog.bottom }, br);
            hits_.push_back({ tog, ID_TOG_DONE });

            draw_button(rt, br, { 154, h - 50, 240, h - 16 }, ID_BTN_CLR, L"Очистить", false);
        }
        draw_button(rt, br, { w - 128, h - 50, w - 18, h - 16 }, DLG_ID_OK, L"Сохранить", true);

        if (showsSubjectPicker() && dropOpen_ && !filtered_.empty()) {
            float dropTop = subjInput_.rect.bottom + 4.0f;
            float maxH = std::min(180.0f, (float)filtered_.size() * 32.0f + 12.0f);
            dropArea_ = { 18, dropTop, w - 18, dropTop + maxH };
            br->SetColor(col(0x181A1E));
            rt->FillRoundedRectangle(D2D1::RoundedRect(dropArea_, 12, 12), br);
            br->SetColor(col(0x3D424E));
            rt->DrawRoundedRectangle(D2D1::RoundedRect(dropArea_, 12, 12), br, 1.2f);
            hits_.push_back({ dropArea_, 0 });

            D2D1_RECT_F clip{ dropArea_.left + 4, dropArea_.top + 4, dropArea_.right - 4, dropArea_.bottom - 4 };
            float contentH = (float)filtered_.size() * 32.0f;
            float viewH = clip.bottom - clip.top;
            dropMaxScrollY_ = std::max(0.0f, contentH - viewH);
            dropScrollY_ = std::clamp(dropScrollY_, 0.0f, dropMaxScrollY_);

            rt->PushAxisAlignedClip(clip, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
            float iy = clip.top - dropScrollY_;
            for (int i = 0; i < (int)filtered_.size(); ++i) {
                D2D1_RECT_F ir{ clip.left + 2, iy, clip.right - 10, iy + 30 };
                iy += 32.0f;
                if (ir.bottom < clip.top || ir.top > clip.bottom) continue;
                if (hoverId_ == ID_DROP_ITEM_BASE + i) {
                    br->SetColor(col(0x282C35));
                    rt->FillRoundedRectangle(D2D1::RoundedRect(ir, 8, 8), br);
                }
                br->SetColor(col(0xECEEF2));
                d2d_.draw_ellipsis(rt, filtered_[i], d2d_.fmt_meta(), { ir.left + 10, ir.top + 6, ir.right - 8, ir.bottom }, br);
                D2D1_RECT_F cHit{ ir.left, std::max(ir.top, clip.top), ir.right, std::min(ir.bottom, clip.bottom) };
                if (cHit.bottom > cHit.top) hits_.push_back({ cHit, ID_DROP_ITEM_BASE + i });
            }
            rt->PopAxisAlignedClip();
            draw_scrollbar(rt, br, clip, contentH, dropScrollY_);
        }
    }

    void on_click(int id, float, float) override {
        if (id == ID_INP_SUBJ) { focusedInputId_ = ID_INP_SUBJ; return; }
        if (id == ID_INP_HW) { focusedInputId_ = ID_INP_HW; dropOpen_ = false; return; }
        if (id == ID_BTN_DROP) { dropOpen_ = !dropOpen_; focusedInputId_ = ID_INP_SUBJ; return; }
        if (id >= ID_DROP_ITEM_BASE) {
            int idx = id - ID_DROP_ITEM_BASE;
            if (idx >= 0 && idx < (int)filtered_.size()) {
                subjInput_.text = filtered_[idx];
                subjInput_.caret = subjInput_.text.size();
                dropOpen_ = false;
                focusedInputId_ = ID_INP_HW;
            }
            return;
        }
        if (id == ID_TOG_DONE) { doneState_ = !doneState_; return; }
        if (id == ID_BTN_CLR) { hwInput_.text.clear(); hwInput_.caret = 0; focusedInputId_ = ID_INP_HW; return; }
        if (id == DLG_ID_OK) {
            subjectResult = showsSubjectPicker() ? trim_str(to_utf8(subjInput_.text)) : title_to_utf8();
            homeworkResult = trim_str(to_utf8(hwInput_.text));
            isDoneResult = doneState_;
            close_dialog(true);
        } else {
            dropOpen_ = false;
        }
    }

    void on_wheel(float dipX, float dipY, int delta) override {
        float step = -(delta / 120.0f) * 32.0f;
        if (showsSubjectPicker() && dropOpen_ && dipX >= dropArea_.left && dipX <= dropArea_.right &&
            dipY >= dropArea_.top && dipY <= dropArea_.bottom) {
            dropScrollY_ = std::clamp(dropScrollY_ + step, 0.0f, dropMaxScrollY_);
        } else if (dipX >= hwInput_.rect.left && dipX <= hwInput_.rect.right &&
                   dipY >= hwInput_.rect.top && dipY <= hwInput_.rect.bottom) {
            hwInput_.scrollY = std::max(0.0f, hwInput_.scrollY + step);
        }
    }
};

// -----------------------------------------------------------------------------
// Styled Rounded Direct2D Color Customizer (built-in HSV sliders, zero ChooseColorW, 0 lag!)
// -----------------------------------------------------------------------------
class ColorSettingsDialog : public D2dModalDialog {
    static constexpr int ID_ITEM_BASE = 200;
    static constexpr int ID_SLIDER_H  = 301;
    static constexpr int ID_SLIDER_S  = 302;
    static constexpr int ID_SLIDER_V  = 303;
    static constexpr int ID_INP_HEX   = 304;
    static constexpr int ID_PRESET_BW    = 310;
    static constexpr int ID_PRESET_SLATE = 311;
    static constexpr int ID_PRESET_LIGHT = 312;

    ThemeSettings working_;
    ThemeSettings original_;
    std::function<void(const ThemeSettings&)> livePreview_;
    int selectedIdx_ = 0;
    float hue_ = 0.0f, sat_ = 0.0f, val_ = 0.1f; // 0..360, 0..1, 0..1
    float listScrollY_ = 0.0f, listMaxScrollY_ = 0.0f;
    D2D1_RECT_F listArea_{}, rcH_{}, rcS_{}, rcV_{};
    TextInputModel hexInput_;
    ULONGLONG lastPreviewMs_ = 0;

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

    static void rgb_to_hsv(uint32_t rgb, float& h, float& s, float& v) {
        float r = ((rgb >> 16) & 0xFF) / 255.0f, g = ((rgb >> 8) & 0xFF) / 255.0f, b = (rgb & 0xFF) / 255.0f;
        float mx = std::max({r, g, b}), mn = std::min({r, g, b}), d = mx - mn;
        v = mx;
        s = (mx > 0.0001f) ? (d / mx) : 0.0f;
        if (d < 0.0001f) h = 0.0f;
        else if (mx == r) h = 60.0f * std::fmod(((g - b) / d) + 6.0f, 6.0f);
        else if (mx == g) h = 60.0f * (((b - r) / d) + 2.0f);
        else h = 60.0f * (((r - g) / d) + 4.0f);
    }

    static uint32_t hsv_to_rgb(float h, float s, float v) {
        h = std::fmod(std::max(0.0f, h), 360.0f);
        float c = v * s, x = c * (1.0f - std::fabs(std::fmod(h / 60.0f, 2.0f) - 1.0f)), m = v - c;
        float r = 0, g = 0, b = 0;
        if (h < 60) { r = c; g = x; }
        else if (h < 120) { r = x; g = c; }
        else if (h < 180) { g = c; b = x; }
        else if (h < 240) { g = x; b = c; }
        else if (h < 300) { r = x; b = c; }
        else { r = c; b = x; }
        return ((uint32_t)std::round((r + m) * 255.0f) << 16) |
               ((uint32_t)std::round((g + m) * 255.0f) << 8) |
               (uint32_t)std::round((b + m) * 255.0f);
    }

    void load_selected_to_hsv() {
        uint32_t rgb = parse_hex_rgb(*field_ptr(working_, selectedIdx_), 0x1C1E22);
        rgb_to_hsv(rgb, hue_, sat_, val_);
        hexInput_.text = to_wide(*field_ptr(working_, selectedIdx_));
        hexInput_.caret = hexInput_.text.size();
    }

    void commit_hsv(bool forcePreview = false) {
        uint32_t rgb = hsv_to_rgb(hue_, sat_, val_);
        std::string hex = rgb_to_hex(rgb);
        *field_ptr(working_, selectedIdx_) = hex;
        hexInput_.text = to_wide(hex);
        hexInput_.caret = hexInput_.text.size();
        ULONGLONG now = GetTickCount64();
        if (livePreview_ && (forcePreview || now - lastPreviewMs_ >= 40)) {
            lastPreviewMs_ = now;
            livePreview_(working_);
        }
    }

public:
    ThemeSettings resultTheme;

    ColorSettingsDialog(D2dEngine& d2d, ThemeSettings cur, std::function<void(const ThemeSettings&)> onPreview)
        : D2dModalDialog(d2d, L"Настройка цветов", 430, 520),
          working_(cur), original_(std::move(cur)), livePreview_(std::move(onPreview)), resultTheme(working_) {
        hexInput_.id = ID_INP_HEX;
        hexInput_.maxLen = 9;
        hexInput_.placeholder = L"#RRGGBB";
        load_selected_to_hsv();
    }

    TextInputModel* active_input() override { return focusedInputId_ == ID_INP_HEX ? &hexInput_ : nullptr; }

    void on_input_changed(int id) override {
        if (id == ID_INP_HEX) {
            std::string txt = trim_str(to_utf8(hexInput_.text));
            if (!txt.empty() && txt[0] != '#') txt = "#" + txt;
            if (txt.size() == 7) {
                uint32_t rgb = parse_hex_rgb(txt, 0);
                *field_ptr(working_, selectedIdx_) = rgb_to_hex(rgb);
                rgb_to_hsv(rgb, hue_, sat_, val_);
                if (livePreview_) livePreview_(working_);
            }
        }
    }

    void draw_slider_bar(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, D2D1_RECT_F rc, int id,
                         float ratio, uint32_t leftCol, uint32_t rightCol, bool rainbow) {
        if (rainbow) {
            static const uint32_t kHueCols[] = {0xFF3333, 0xFFFF33, 0x33FF33, 0x33FFFF, 0x3333FF, 0xFF33FF, 0xFF3333};
            float segW = (rc.right - rc.left) / 6.0f;
            for (int i = 0; i < 6; ++i) {
                ComPtr<ID2D1GradientStopCollection> stops;
                D2D1_GRADIENT_STOP gs[2] = { {0.0f, col(kHueCols[i])}, {1.0f, col(kHueCols[i + 1])} };
                rt->CreateGradientStopCollection(gs, 2, &stops);
                ComPtr<ID2D1LinearGradientBrush> lgb;
                rt->CreateLinearGradientBrush(D2D1::LinearGradientBrushProperties({rc.left + i * segW, rc.top}, {rc.left + (i + 1) * segW, rc.top}), stops.Get(), &lgb);
                rt->FillRectangle({ rc.left + i * segW, rc.top, rc.left + (i + 1) * segW + 0.5f, rc.bottom }, lgb.Get());
            }
        } else {
            ComPtr<ID2D1GradientStopCollection> stops;
            D2D1_GRADIENT_STOP gs[2] = { {0.0f, col(leftCol)}, {1.0f, col(rightCol)} };
            rt->CreateGradientStopCollection(gs, 2, &stops);
            ComPtr<ID2D1LinearGradientBrush> lgb;
            rt->CreateLinearGradientBrush(D2D1::LinearGradientBrushProperties({rc.left, rc.top}, {rc.right, rc.top}), stops.Get(), &lgb);
            rt->FillRoundedRectangle(D2D1::RoundedRect(rc, 6, 6), lgb.Get());
        }
        br->SetColor(col(0x3E424C));
        rt->DrawRoundedRectangle(D2D1::RoundedRect(rc, 6, 6), br, 1.0f);

        float kx = rc.left + std::clamp(ratio, 0.0f, 1.0f) * (rc.right - rc.left);
        float ky = (rc.top + rc.bottom) * 0.5f;
        br->SetColor(col(0xF5F5F7));
        rt->FillEllipse(D2D1::Ellipse({kx, ky}, 7.0f, 7.0f), br);
        br->SetColor(col(0x14161A));
        rt->DrawEllipse(D2D1::Ellipse({kx, ky}, 7.0f, 7.0f), br, 1.8f);
        hits_.push_back({ { rc.left - 6, rc.top - 4, rc.right + 6, rc.bottom + 4 }, id });
    }

    void on_paint(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float w, float h) override {
        static const wchar_t* labels[9] = {
            L"Фон обоев", L"Фон виджета / панели", L"Фон карточек дней",
            L"Кнопки и текущий урок", L"Рамки и разделители", L"Основной текст",
            L"Вторичный текст", L"Акцент (кнопки)", L"Текст на акценте"
        };

        // Scrollable color element selector list (top half)
        listArea_ = { 18, 48, w - 18, 250 };
        br->SetColor(col(0x16181C));
        rt->FillRoundedRectangle(D2D1::RoundedRect(listArea_, 12, 12), br);
        br->SetColor(col(0x2D313A));
        rt->DrawRoundedRectangle(D2D1::RoundedRect(listArea_, 12, 12), br, 1.0f);

        D2D1_RECT_F clip{ listArea_.left + 6, listArea_.top + 6, listArea_.right - 6, listArea_.bottom - 6 };
        float rowH = 32.0f;
        float contentH = 9.0f * rowH;
        float viewH = clip.bottom - clip.top;
        listMaxScrollY_ = std::max(0.0f, contentH - viewH);
        listScrollY_ = std::clamp(listScrollY_, 0.0f, listMaxScrollY_);

        rt->PushAxisAlignedClip(clip, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
        float y = clip.top - listScrollY_;
        for (int i = 0; i < 9; ++i) {
            D2D1_RECT_F rr{ clip.left, y, clip.right - 10, y + rowH - 2 };
            y += rowH;
            if (rr.bottom < clip.top || rr.top > clip.bottom) continue;
            bool sel = (i == selectedIdx_), hov = (hoverId_ == ID_ITEM_BASE + i);
            if (sel || hov) {
                br->SetColor(col(sel ? 0x2A2E38 : 0x20232B));
                rt->FillRoundedRectangle(D2D1::RoundedRect(rr, 8, 8), br);
            }
            br->SetColor(col(sel ? 0xF5F5F7 : 0xD1D5DB));
            d2d_.draw_ellipsis(rt, labels[i], d2d_.fmt_meta(), { rr.left + 10, rr.top + 6, rr.right - 105, rr.bottom }, br);

            std::string& hexStr = *field_ptr(working_, i);
            std::wstring hw = to_wide(hexStr);
            br->SetColor(col(0x8E929B));
            rt->DrawTextW(hw.c_str(), (UINT32)hw.size(), d2d_.fmt_meta(), { rr.right - 100, rr.top + 6, rr.right - 34, rr.bottom }, br);

            uint32_t rgb = parse_hex_rgb(hexStr, 0x1C1E22);
            D2D1_RECT_F sw{ rr.right - 28, rr.top + 5, rr.right - 8, rr.bottom - 5 };
            br->SetColor(col(rgb));
            rt->FillRoundedRectangle(D2D1::RoundedRect(sw, 6, 6), br);
            br->SetColor(col(0x525763));
            rt->DrawRoundedRectangle(D2D1::RoundedRect(sw, 6, 6), br, 1.0f);

            D2D1_RECT_F cHit{ rr.left, std::max(rr.top, clip.top), rr.right, std::min(rr.bottom, clip.bottom) };
            if (cHit.bottom > cHit.top) hits_.push_back({ cHit, ID_ITEM_BASE + i });
        }
        rt->PopAxisAlignedClip();
        draw_scrollbar(rt, br, clip, contentH, listScrollY_);

        // Built-in HSV Sliders + HEX field for active color
        float sy = 264.0f;
        br->SetColor(col(0xD4D7DD));
        rt->DrawTextW(labels[selectedIdx_], (UINT32)wcslen(labels[selectedIdx_]), d2d_.fmt_body(), { 18, sy, w - 126, sy + 24 }, br);
        hexInput_.rect = { w - 118, sy - 4, w - 18, sy + 28 };
        draw_text_input(rt, br, hexInput_, focusedInputId_ == ID_INP_HEX);
        sy += 38.0f;

        auto draw_lbl = [&](const wchar_t* s, float yy) {
            br->SetColor(col(0x8E929B));
            rt->DrawTextW(s, (UINT32)wcslen(s), d2d_.fmt_meta(), { 18, yy - 1, 90, yy + 18 }, br);
        };
        draw_lbl(L"Оттенок", sy);
        rcH_ = { 96, sy + 2, w - 22, sy + 16 };
        draw_slider_bar(rt, br, rcH_, ID_SLIDER_H, hue_ / 360.0f, 0, 0, true);
        sy += 30.0f;

        draw_lbl(L"Насыщ.", sy);
        rcS_ = { 96, sy + 2, w - 22, sy + 16 };
        draw_slider_bar(rt, br, rcS_, ID_SLIDER_S, sat_, hsv_to_rgb(hue_, 0.0f, val_), hsv_to_rgb(hue_, 1.0f, val_), false);
        sy += 30.0f;

        draw_lbl(L"Яркость", sy);
        rcV_ = { 96, sy + 2, w - 22, sy + 16 };
        draw_slider_bar(rt, br, rcV_, ID_SLIDER_V, val_, 0x000000, hsv_to_rgb(hue_, sat_, 1.0f), false);
        sy += 36.0f;

        // Theme presets
        float pw = (w - 36.0f - 16.0f) / 3.0f;
        draw_button(rt, br, { 18, sy, 18 + pw, sy + 30 }, ID_PRESET_BW, L"Ч/Б стандарт", false);
        draw_button(rt, br, { 26 + pw, sy, 26 + pw * 2, sy + 30 }, ID_PRESET_SLATE, L"Синий сланец", false);
        draw_button(rt, br, { 34 + pw * 2, sy, w - 18, sy + 30 }, ID_PRESET_LIGHT, L"Светлая", false);

        // Footer actions
        draw_button(rt, br, { w - 224, h - 50, w - 134, h - 16 }, DLG_ID_CANCEL, L"Отмена", false);
        draw_button(rt, br, { w - 126, h - 50, w - 18, h - 16 }, DLG_ID_OK, L"Сохранить", true);
    }

    void on_drag(int id, float dipX, float) override {
        if (id == ID_SLIDER_H) {
            hue_ = std::clamp((dipX - rcH_.left) / (rcH_.right - rcH_.left), 0.0f, 1.0f) * 359.0f;
            commit_hsv();
        } else if (id == ID_SLIDER_S) {
            sat_ = std::clamp((dipX - rcS_.left) / (rcS_.right - rcS_.left), 0.0f, 1.0f);
            commit_hsv();
        } else if (id == ID_SLIDER_V) {
            val_ = std::clamp((dipX - rcV_.left) / (rcV_.right - rcV_.left), 0.0f, 1.0f);
            commit_hsv();
        }
    }

    void on_click(int id, float dipX, float) override {
        focusedInputId_ = (id == ID_INP_HEX) ? ID_INP_HEX : 0;
        if (id >= ID_ITEM_BASE && id < ID_ITEM_BASE + 9) {
            selectedIdx_ = id - ID_ITEM_BASE;
            load_selected_to_hsv();
            return;
        }
        if (id == ID_SLIDER_H || id == ID_SLIDER_S || id == ID_SLIDER_V) {
            on_drag(id, dipX, 0);
            commit_hsv(true);
            return;
        }
        if (id == ID_PRESET_BW) { working_ = ThemeSettings{}; load_selected_to_hsv(); if (livePreview_) livePreview_(working_); return; }
        if (id == ID_PRESET_SLATE) {
            working_ = ThemeSettings{ "#111622", "#192030", "#141A26", "#232D42", "#32415E", "#F1F5F9", "#94A3B8", "#93C5FD", "#0F172A" };
            load_selected_to_hsv(); if (livePreview_) livePreview_(working_); return;
        }
        if (id == ID_PRESET_LIGHT) {
            working_ = ThemeSettings{ "#E5E7EB", "#F4F5F7", "#FFFFFF", "#E8EAEE", "#D1D5DB", "#14161A", "#6B7280", "#14161A", "#F5F5F7" };
            load_selected_to_hsv(); if (livePreview_) livePreview_(working_); return;
        }
        if (id == DLG_ID_OK) {
            resultTheme = working_;
            close_dialog(true);
        }
    }

    void on_wheel(float dipX, float dipY, int delta) override {
        if (dipX >= listArea_.left && dipX <= listArea_.right && dipY >= listArea_.top && dipY <= listArea_.bottom) {
            listScrollY_ = std::clamp(listScrollY_ - (delta / 120.0f) * 32.0f, 0.0f, listMaxScrollY_);
        }
    }
};

// -----------------------------------------------------------------------------
// GitHub Auto-Update Dialog (startup prompt & manual check from tray)
// -----------------------------------------------------------------------------
class UpdateDialog : public D2dModalDialog {
    static constexpr UINT WM_UPD_CHECK_DONE = WM_APP + 111;
    static constexpr UINT WM_UPD_PROGRESS   = WM_APP + 112;
    static constexpr UINT WM_UPD_DL_DONE    = WM_APP + 113;

    static constexpr int ID_BTN_BROWSER = 10;
    static constexpr int ID_BTN_RETRY   = 11;

    std::optional<PcAvailableUpdate> update_;
    bool checking_ = false;
    bool downloading_ = false;
    float progress_ = 0.0f;
    std::wstring statusText_;
    std::wstring errorText_;

    struct CheckMsg { PcUpdateCheckResult res; };
    struct DlMsg { bool ok = false; std::wstring path; std::wstring err; };

    void start_check() {
        checking_ = true;
        errorText_.clear();
        statusText_ = L"Проверка обновлений на GitHub...";
        HWND target = hwnd_;
        std::thread([target]() {
            auto* m = new CheckMsg{ PcUpdater::check_for_update() };
            if (IsWindow(target)) PostMessageW(target, WM_UPD_CHECK_DONE, 0, reinterpret_cast<LPARAM>(m));
            else delete m;
        }).detach();
    }

    void start_download() {
        if (!update_.has_value() || downloading_) return;
        std::wstring selfPath = PcUpdater::self_exe_path();
        if (selfPath.empty()) { errorText_ = L"Не определён путь приложения."; return; }
        std::wstring destPath = selfPath + L".new";
        std::string url = update_->exeDownloadUrl;

        downloading_ = true;
        progress_ = 0.0f;
        errorText_.clear();
        statusText_ = L"Скачивание dnevnik-pc.exe...";
        HWND target = hwnd_;

        std::thread([url, destPath, target]() {
            auto* m = new DlMsg();
            std::string err;
            m->ok = PcUpdater::download_exe(url, destPath, [target](float p) {
                if (IsWindow(target)) PostMessageW(target, WM_UPD_PROGRESS, (WPARAM)std::clamp((int)(p * 1000.0f), 0, 1000), 0);
            }, err);
            m->path = destPath;
            m->err = to_wide(err);
            if (IsWindow(target)) PostMessageW(target, WM_UPD_DL_DONE, 0, reinterpret_cast<LPARAM>(m));
            else {
                if (m->ok) DeleteFileW(destPath.c_str());
                delete m;
            }
        }).detach();
    }

public:
    std::wstring downloadedExePath;

    explicit UpdateDialog(D2dEngine& d2d, std::optional<PcAvailableUpdate> preloaded = std::nullopt)
        : D2dModalDialog(d2d, preloaded.has_value() ? L"Доступно обновление" : L"Проверка обновлений", 400, 268),
          update_(std::move(preloaded)) {
        if (!update_.has_value()) {
            checking_ = true;
            statusText_ = L"Проверка обновлений на GitHub...";
        }
    }

    ~UpdateDialog() override = default;

    bool on_key(UINT vk) override {
        if (vk == VK_ESCAPE && downloading_) return true;
        if (vk == VK_RETURN && update_.has_value() && !downloading_ && !checking_) {
            start_download();
            return true;
        }
        return false;
    }

    void on_paint(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float w, float h) override {
        if (!hwnd_) return;
        if (checking_ && !update_.has_value()) {
            start_check_once();
        }

        if (update_.has_value()) {
            std::wstring verLine = L"Текущая версия: v" + to_wide(PC_APP_VERSION) +
                                   L"  →  новая: v" + to_wide(update_->versionName);
            br->SetColor(col(0xF5F5F7));
            rt->DrawTextW(verLine.c_str(), (UINT32)verLine.size(), d2d_.fmt_body(), { 18, 48, w - 18, 74 }, br);

            if (!update_->releaseNotes.empty()) {
                D2D1_RECT_F box{ 18, 78, w - 18, h - 108 };
                br->SetColor(col(0x16181C));
                rt->FillRoundedRectangle(D2D1::RoundedRect(box, 10, 10), br);
                br->SetColor(col(0x2A2D35));
                rt->DrawRoundedRectangle(D2D1::RoundedRect(box, 10, 10), br, 1.0f);

                std::wstring notes = to_wide(update_->releaseNotes);
                D2D1_RECT_F tr{ box.left + 10, box.top + 8, box.right - 10, box.bottom - 8 };
                rt->PushAxisAlignedClip(tr, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
                br->SetColor(col(0xB4B8C2));
                rt->DrawTextW(notes.c_str(), (UINT32)notes.size(), d2d_.fmt_meta(), tr, br);
                rt->PopAxisAlignedClip();
            } else {
                br->SetColor(col(0x8E929B));
                std::wstring hint = L"Новая версия дневника для ПК готова к установке.";
                rt->DrawTextW(hint.c_str(), (UINT32)hint.size(), d2d_.fmt_meta(), { 18, 84, w - 18, 120 }, br);
            }

            if (downloading_) {
                D2D1_RECT_F track{ 18, h - 92, w - 18, h - 84 };
                br->SetColor(col(0x282B32));
                rt->FillRoundedRectangle(D2D1::RoundedRect(track, 4, 4), br);
                float fillW = std::max(8.0f, (track.right - track.left) * std::clamp(progress_, 0.0f, 1.0f));
                D2D1_RECT_F fill{ track.left, track.top, std::min(track.right, track.left + fillW), track.bottom };
                br->SetColor(col(0xF5F5F7));
                rt->FillRoundedRectangle(D2D1::RoundedRect(fill, 4, 4), br);

                int pct = (int)(progress_ * 100.0f);
                std::wstring dlTxt = L"Скачивание dnevnik-pc.exe (" + std::to_wstring(pct) + L"%)...";
                br->SetColor(col(0xA3C1E0));
                rt->DrawTextW(dlTxt.c_str(), (UINT32)dlTxt.size(), d2d_.fmt_meta(), { 18, h - 76, w - 18, h - 54 }, br);
            } else if (!errorText_.empty()) {
                br->SetColor(col(0xF87171));
                rt->DrawTextW(errorText_.c_str(), (UINT32)errorText_.size(), d2d_.fmt_meta(), { 18, h - 96, w - 18, h - 56 }, br);
            }

            if (!downloading_) {
                if (!errorText_.empty()) {
                    draw_button(rt, br, { 18, h - 50, 114, h - 16 }, ID_BTN_BROWSER, L"Браузер", false);
                }
                draw_button(rt, br, { w - 224, h - 50, w - 134, h - 16 }, DLG_ID_CANCEL, L"Позже", false);
                draw_button(rt, br, { w - 126, h - 50, w - 18, h - 16 }, DLG_ID_OK, L"Обновить", true);
            } else {
                draw_button(rt, br, { w - 126, h - 50, w - 18, h - 16 }, DLG_ID_OK, L"Загрузка...", true, false);
            }
        } else {
            br->SetColor(col(!errorText_.empty() ? 0xF87171 : 0xD4D7DD));
            const std::wstring& msg = !errorText_.empty() ? errorText_ : statusText_;
            rt->DrawTextW(msg.c_str(), (UINT32)msg.size(), d2d_.fmt_body(), { 18, 66, w - 18, h - 72 }, br);

            if (!checking_) {
                if (!errorText_.empty()) {
                    draw_button(rt, br, { w - 234, h - 50, w - 134, h - 16 }, ID_BTN_RETRY, L"Повторить", false);
                }
                draw_button(rt, br, { w - 126, h - 50, w - 18, h - 16 }, DLG_ID_CANCEL, L"Закрыть", true);
            }
        }
    }

    void on_click(int id, float, float) override {
        if (id == DLG_ID_OK && update_.has_value() && !downloading_) {
            start_download();
        } else if (id == ID_BTN_RETRY && !checking_) {
            start_check();
        } else if (id == ID_BTN_BROWSER && update_.has_value()) {
            ShellExecuteW(nullptr, L"open", to_wide(update_->htmlUrl).c_str(), nullptr, nullptr, SW_SHOWNORMAL);
        }
    }

    LRESULT on_custom(UINT msg, WPARAM wp, LPARAM lp) override {
        if (msg == WM_SHOWWINDOW && wp == TRUE && checking_ && !update_.has_value()) {
            start_check_once();
            return 0;
        }
        if (msg == WM_UPD_CHECK_DONE && lp) {
            auto* m = reinterpret_cast<CheckMsg*>(lp);
            checking_ = false;
            if (m->res.update.has_value()) {
                update_ = std::move(m->res.update);
                statusText_.clear();
                errorText_.clear();
                SetWindowTextW(hwnd_, L"Доступно обновление");
                title_ = L"Доступно обновление";
            } else if (!m->res.errorMessage.empty()) {
                errorText_ = L"Не удалось проверить обновления: " + to_wide(m->res.errorMessage);
            } else {
                statusText_ = L"Установлена актуальная версия (v" + to_wide(PC_APP_VERSION) + L").";
            }
            delete m;
            InvalidateRect(hwnd_, nullptr, FALSE);
            return 1;
        }
        if (msg == WM_UPD_PROGRESS) {
            progress_ = std::clamp((int)wp / 1000.0f, 0.0f, 1.0f);
            InvalidateRect(hwnd_, nullptr, FALSE);
            return 1;
        }
        if (msg == WM_UPD_DL_DONE && lp) {
            auto* m = reinterpret_cast<DlMsg*>(lp);
            downloading_ = false;
            if (m->ok) {
                downloadedExePath = std::move(m->path);
                delete m;
                close_dialog(true);
            } else {
                errorText_ = m->err.empty() ? L"Не удалось скачать обновление. Попробуй открыть в браузере." : m->err;
                delete m;
                InvalidateRect(hwnd_, nullptr, FALSE);
            }
            return 1;
        }
        return 0;
    }

private:
    bool checkStarted_ = false;
    void start_check_once() {
        if (checkStarted_) return;
        checkStarted_ = true;
        start_check();
    }
};

} // namespace dnevnik
