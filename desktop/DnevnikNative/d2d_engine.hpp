#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <d2d1.h>
#include <dwrite.h>
#include <wrl/client.h>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>
#include <string>
#include "models_and_net.hpp"

using Microsoft::WRL::ComPtr;

namespace dnevnik {

// -----------------------------------------------------------------------------
// In-Memory DirectWrite Font Loader for embedded Manrope TTF resources (101..104)
// -----------------------------------------------------------------------------
class MemFontFileStream final : public IDWriteFontFileStream {
    ULONG ref_ = 1;
    const uint8_t* data_;
    uint64_t size_;
public:
    MemFontFileStream(const uint8_t* d, uint64_t s) : data_(d), size_(s) {}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (riid == __uuidof(IUnknown) || riid == __uuidof(IDWriteFontFileStream)) { *ppv = this; AddRef(); return S_OK; }
        *ppv = nullptr; return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++ref_; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG r = --ref_; if (!r) delete this; return r; }
    HRESULT STDMETHODCALLTYPE ReadFileFragment(void const** frag, UINT64 off, UINT64 sz, void** ctx) override {
        *ctx = nullptr;
        if (off + sz > size_) return E_BOUNDS;
        *frag = data_ + off;
        return S_OK;
    }
    void STDMETHODCALLTYPE ReleaseFileFragment(void*) override {}
    HRESULT STDMETHODCALLTYPE GetFileSize(UINT64* fs) override { *fs = size_; return S_OK; }
    HRESULT STDMETHODCALLTYPE GetLastWriteTime(UINT64* t) override { *t = 0; return E_NOTIMPL; }
};

struct EmbeddedFontBlob { const uint8_t* ptr = nullptr; DWORD size = 0; };

class MemFontLoader final : public IDWriteFontCollectionLoader, public IDWriteFontFileLoader, public IDWriteFontFileEnumerator {
    ULONG ref_ = 1;
    IDWriteFactory* factory_ = nullptr;
    std::vector<EmbeddedFontBlob> blobs_;
    size_t idx_ = 0;
    ComPtr<IDWriteFontFile> curFile_;
public:
    MemFontLoader(IDWriteFactory* f, std::vector<EmbeddedFontBlob> blobs) : factory_(f), blobs_(std::move(blobs)) {}

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID riid, void** ppv) override {
        if (riid == __uuidof(IUnknown) || riid == __uuidof(IDWriteFontCollectionLoader)) { *ppv = static_cast<IDWriteFontCollectionLoader*>(this); AddRef(); return S_OK; }
        if (riid == __uuidof(IDWriteFontFileLoader)) { *ppv = static_cast<IDWriteFontFileLoader*>(this); AddRef(); return S_OK; }
        if (riid == __uuidof(IDWriteFontFileEnumerator)) { *ppv = static_cast<IDWriteFontFileEnumerator*>(this); AddRef(); return S_OK; }
        *ppv = nullptr; return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++ref_; }
    ULONG STDMETHODCALLTYPE Release() override { ULONG r = --ref_; if (!r) delete this; return r; }

    HRESULT STDMETHODCALLTYPE CreateEnumeratorFromKey(IDWriteFactory*, void const*, UINT32, IDWriteFontFileEnumerator** out) override {
        idx_ = 0; curFile_.Reset();
        *out = static_cast<IDWriteFontFileEnumerator*>(this);
        AddRef();
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE CreateStreamFromKey(void const* key, UINT32 keySz, IDWriteFontFileStream** out) override {
        if (keySz != sizeof(uint32_t)) return E_INVALIDARG;
        uint32_t i = *reinterpret_cast<const uint32_t*>(key);
        if (i >= blobs_.size()) return E_INVALIDARG;
        *out = new MemFontFileStream(blobs_[i].ptr, blobs_[i].size);
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE MoveNext(BOOL* hasCurrent) override {
        curFile_.Reset();
        if (idx_ < blobs_.size()) {
            uint32_t key = (uint32_t)idx_++;
            factory_->CreateCustomFontFileReference(&key, sizeof(key), this, &curFile_);
            *hasCurrent = TRUE;
        } else {
            *hasCurrent = FALSE;
        }
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetCurrentFontFile(IDWriteFontFile** file) override {
        *file = curFile_.Get();
        if (*file) (*file)->AddRef();
        return *file ? S_OK : E_FAIL;
    }
};

// -----------------------------------------------------------------------------
// Interactive Hit Regions (pixel-exact hover/click rects in DIPs)
// -----------------------------------------------------------------------------
enum class HitActionKind {
    None,
    PrevWeek,
    NextWeek,
    TomorrowJump,
    AddNextHw,
    CalendarToggle,
    Colors,
    WeekStripDay,
    LessonCard,
    HomeworkCheck,
    AddDayNote,
    CalPrevMonth,
    CalNextMonth,
    CalDay,
    CalTomorrow
};

struct HitTarget {
    D2D1_RECT_F rect{};
    HitActionKind kind = HitActionKind::None;
    int colIdx = -1;
    int rowIdx = -1;
    Date date{};
};

struct ScrollTarget {
    D2D1_RECT_F rect{};
    bool isCalendar = false;
    int colIdx = -1;
};

struct UiLayoutCache {
    D2D1_RECT_F dragHeaderRect{};
    D2D1_RECT_F workspaceBounds{};
    bool calendarOpen = false;
    D2D1_RECT_F calendarBounds{};
    std::vector<HitTarget> hits;
    std::vector<ScrollTarget> scrolls;
};

struct ThemeD2dColors {
    D2D1_COLOR_F wallpaperBg{};
    D2D1_COLOR_F windowBg{};
    D2D1_COLOR_F cardBg{};
    D2D1_COLOR_F surfaceAltBg{};
    D2D1_COLOR_F border{};
    D2D1_COLOR_F subtleBorder{};
    D2D1_COLOR_F textPrimary{};
    D2D1_COLOR_F textSecondary{};
    D2D1_COLOR_F textHomework{};
    D2D1_COLOR_F textDone{};
    D2D1_COLOR_F accentBg{};
    D2D1_COLOR_F accentFg{};
    D2D1_COLOR_F hoverRowBg{};
    D2D1_COLOR_F currentRowBg{};

    static D2D1_COLOR_F to_d2d(uint32_t rgb, float a = 1.0f) {
        return D2D1::ColorF(((rgb >> 16) & 0xFF) / 255.0f, ((rgb >> 8) & 0xFF) / 255.0f, (rgb & 0xFF) / 255.0f, a);
    }
    static uint32_t blend_rgb(uint32_t a, uint32_t b, double t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int)(ar + (br - ar) * t), g = (int)(ag + (bg - ag) * t), bl = (int)(ab + (bb - ab) * t);
        return ((uint32_t)r << 16) | ((uint32_t)g << 8) | (uint32_t)bl;
    }

    static ThemeD2dColors from(const ThemeSettings& t) {
        uint32_t wp = parse_hex_rgb(t.WallpaperBg, 0x111215);
        uint32_t win = parse_hex_rgb(t.WindowBg, 0x1C1E22);
        uint32_t card = parse_hex_rgb(t.CardBg, 0x16181C);
        uint32_t surf = parse_hex_rgb(t.SurfaceAltBg, 0x25282E);
        uint32_t brd = parse_hex_rgb(t.BorderColor, 0x30333A);
        uint32_t tp = parse_hex_rgb(t.TextPrimary, 0xF5F5F7);
        uint32_t ts = parse_hex_rgb(t.TextSecondary, 0x8E929B);
        uint32_t ab = parse_hex_rgb(t.AccentBg, 0xF5F5F7);
        uint32_t af = parse_hex_rgb(t.AccentFg, 0x14161A);

        return {
            to_d2d(wp), to_d2d(win), to_d2d(card), to_d2d(surf),
            to_d2d(brd), to_d2d(blend_rgb(brd, card, 0.45)),
            to_d2d(tp), to_d2d(ts),
            to_d2d(blend_rgb(tp, ts, 0.22)), to_d2d(blend_rgb(ts, surf, 0.2)),
            to_d2d(ab), to_d2d(af),
            to_d2d(blend_rgb(surf, card, 0.35)), to_d2d(surf)
        };
    }
};

// -----------------------------------------------------------------------------
// Shared Direct2D Engine (used by both Widget window & Wallpaper window)
// -----------------------------------------------------------------------------
class D2dEngine {
    ComPtr<ID2D1Factory> d2dFactory_;
    ComPtr<IDWriteFactory> dwrite_;
    ComPtr<MemFontLoader> memLoader_;
    ComPtr<IDWriteFontCollection> manropeCollection_;
    std::wstring fontName_ = L"Segoe UI";

    ComPtr<IDWriteTextFormat> fmtTitle_;
    ComPtr<IDWriteTextFormat> fmtDayTitle_;
    ComPtr<IDWriteTextFormat> fmtSubject_;
    ComPtr<IDWriteTextFormat> fmtMeta_;
    ComPtr<IDWriteTextFormat> fmtHw_;
    ComPtr<IDWriteTextFormat> fmtBtn_;
    ComPtr<IDWriteTextFormat> fmtSmallBold_;
    ComPtr<IDWriteTextFormat> fmtCenter_;

public:
    IDWriteFactory* dwrite() const { return dwrite_.Get(); }
    IDWriteTextFormat* fmt_title() const { return fmtDayTitle_.Get(); }
    IDWriteTextFormat* fmt_body() const { return fmtSubject_.Get(); }
    IDWriteTextFormat* fmt_meta() const { return fmtMeta_.Get(); }
    IDWriteTextFormat* fmt_hw() const { return fmtHw_.Get(); }
    IDWriteTextFormat* fmt_btn() const { return fmtBtn_.Get(); }
    IDWriteTextFormat* fmt_small() const { return fmtSmallBold_.Get(); }

    void draw_ellipsis(ID2D1RenderTarget* rt, const std::wstring& txt, IDWriteTextFormat* fmt,
                       D2D1_RECT_F rc, ID2D1SolidColorBrush* br) {
        draw_ellipsis_text(rt, txt, fmt, rc, br);
    }
private:

    void make_format(ComPtr<IDWriteTextFormat>& out, float sz, DWRITE_FONT_WEIGHT w, DWRITE_TEXT_ALIGNMENT align = DWRITE_TEXT_ALIGNMENT_LEADING) {
        dwrite_->CreateTextFormat(fontName_.c_str(), manropeCollection_.Get(), w,
            DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, sz, L"ru-RU", &out);
        if (out) {
            out->SetTextAlignment(align);
            out->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_NEAR);
        }
    }

public:
    bool init() {
        if (FAILED(D2D1CreateFactory(D2D1_FACTORY_TYPE_SINGLE_THREADED, d2dFactory_.GetAddressOf()))) return false;
        if (FAILED(DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory), reinterpret_cast<IUnknown**>(dwrite_.GetAddressOf())))) return false;

        std::vector<EmbeddedFontBlob> blobs;
        for (int id = 101; id <= 104; ++id) {
            HRSRC hr = FindResourceW(nullptr, MAKEINTRESOURCEW(id), RT_RCDATA);
            if (!hr) continue;
            HGLOBAL hg = LoadResource(nullptr, hr);
            DWORD sz = SizeofResource(nullptr, hr);
            const void* ptr = LockResource(hg);
            if (ptr && sz > 0) {
                DWORD installed = 0;
                AddFontMemResourceEx(const_cast<void*>(ptr), sz, nullptr, &installed);
                blobs.push_back({ static_cast<const uint8_t*>(ptr), sz });
            }
        }
        if (!blobs.empty()) {
            memLoader_.Attach(new MemFontLoader(dwrite_.Get(), std::move(blobs)));
            dwrite_->RegisterFontCollectionLoader(memLoader_.Get());
            dwrite_->RegisterFontFileLoader(memLoader_.Get());
            static const uint32_t kKey = 1;
            if (SUCCEEDED(dwrite_->CreateCustomFontCollection(memLoader_.Get(), &kKey, sizeof(kKey), &manropeCollection_)) && manropeCollection_) {
                BOOL exists = FALSE; uint32_t idx = 0;
                if (SUCCEEDED(manropeCollection_->FindFamilyName(L"Manrope", &idx, &exists)) && exists) {
                    fontName_ = L"Manrope";
                }
            }
        }
        make_format(fmtTitle_, 18.0f, DWRITE_FONT_WEIGHT_BOLD);
        make_format(fmtDayTitle_, 14.0f, DWRITE_FONT_WEIGHT_SEMI_BOLD);
        make_format(fmtSubject_, 13.0f, DWRITE_FONT_WEIGHT_SEMI_BOLD);
        make_format(fmtMeta_, 11.2f, DWRITE_FONT_WEIGHT_NORMAL);
        make_format(fmtHw_, 11.8f, DWRITE_FONT_WEIGHT_NORMAL);
        make_format(fmtBtn_, 12.0f, DWRITE_FONT_WEIGHT_SEMI_BOLD, DWRITE_TEXT_ALIGNMENT_CENTER);
        make_format(fmtSmallBold_, 10.5f, DWRITE_FONT_WEIGHT_BOLD, DWRITE_TEXT_ALIGNMENT_CENTER);
        make_format(fmtCenter_, 12.0f, DWRITE_FONT_WEIGHT_MEDIUM, DWRITE_TEXT_ALIGNMENT_CENTER);
        return true;
    }

    ~D2dEngine() {
        if (dwrite_ && memLoader_) {
            dwrite_->UnregisterFontCollectionLoader(memLoader_.Get());
            dwrite_->UnregisterFontFileLoader(memLoader_.Get());
        }
    }

    ComPtr<ID2D1HwndRenderTarget> create_target(HWND hwnd, UINT wPx, UINT hPx) {
        ComPtr<ID2D1HwndRenderTarget> rt;
        auto props = D2D1::RenderTargetProperties(D2D1_RENDER_TARGET_TYPE_SOFTWARE,
            D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED));
        auto hwndProps = D2D1::HwndRenderTargetProperties(hwnd, D2D1::SizeU(std::max(1u, wPx), std::max(1u, hPx)));
        d2dFactory_->CreateHwndRenderTarget(props, hwndProps, &rt);
        if (rt) {
            float dpi = (float)GetDpiForWindow(hwnd);
            if (dpi > 0) rt->SetDpi(dpi, dpi);
        }
        return rt;
    }

    float measure_text_height(const std::wstring& txt, IDWriteTextFormat* fmt, float maxW) {
        if (txt.empty() || !fmt || maxW <= 4.0f) return 0.0f;
        ComPtr<IDWriteTextLayout> lay;
        if (FAILED(dwrite_->CreateTextLayout(txt.c_str(), (UINT32)txt.size(), fmt, maxW, 2000.0f, &lay))) return 18.0f;
        DWRITE_TEXT_METRICS m{};
        lay->GetMetrics(&m);
        return m.height;
    }

    float measure_text_width(const std::wstring& txt, IDWriteTextFormat* fmt) {
        if (txt.empty() || !fmt) return 0.0f;
        ComPtr<IDWriteTextLayout> lay;
        if (FAILED(dwrite_->CreateTextLayout(txt.c_str(), (UINT32)txt.size(), fmt, 2000.0f, 100.0f, &lay))) return 40.0f;
        DWRITE_TEXT_METRICS m{};
        lay->GetMetrics(&m);
        return m.widthIncludingTrailingWhitespace;
    }

    static float cubic_out(float t) {
        t = std::clamp(t, 0.0f, 1.0f);
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }

    struct RenderData {
        bool isWallpaper = false;
        bool hasSyncData = false;
        bool isDefaultTomorrow = true;
        std::wstring weekLabel;
        std::wstring syncHint;
        Date selectedDate{};
        Date calendarAnchorMonth{};
        bool calendarOpen = false;
        float calendarScrollY = 0.0f;
        float calendarMaxScrollY = 0.0f;
        float slideAnimProgress = 1.0f; // 0..1
        int slideDirection = 0;         // -1 left, +1 right
        float calAnimProgress = 0.0f;   // 0..1
        std::vector<WeekStripDay> weekStrip;
        std::vector<DayColumnView> columns;
        std::vector<float> colScrollY;
        std::vector<float> colMaxScrollY;
        HitActionKind hoverKind = HitActionKind::None;
        int hoverCol = -1;
        int hoverRow = -1;
        Date hoverDate{};
    };

private:
    static bool hit_match(const RenderData& d, HitActionKind k, int col = -1, int row = -1, Date dt = {}) {
        if (d.hoverKind != k) return false;
        if (k == HitActionKind::WeekStripDay || k == HitActionKind::CalDay) return d.hoverDate == dt;
        if (k == HitActionKind::LessonCard || k == HitActionKind::HomeworkCheck) return d.hoverCol == col && d.hoverRow == row;
        return true;
    }

    void draw_arrow(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, float cx, float cy, bool left) {
        float dx = left ? -3.0f : 3.0f;
        D2D1_POINT_2F p1{ cx - dx * 0.7f, cy - 4.5f };
        D2D1_POINT_2F p2{ cx + dx, cy };
        D2D1_POINT_2F p3{ cx - dx * 0.7f, cy + 4.5f };
        rt->DrawLine(p1, p2, br, 1.7f);
        rt->DrawLine(p2, p3, br, 1.7f);
    }

    void draw_strikethrough_text(ID2D1RenderTarget* rt, const std::wstring& txt, IDWriteTextFormat* fmt,
                                D2D1_RECT_F rc, ID2D1SolidColorBrush* br, bool strike) {
        if (txt.empty() || !fmt) return;
        ComPtr<IDWriteTextLayout> lay;
        if (SUCCEEDED(dwrite_->CreateTextLayout(txt.c_str(), (UINT32)txt.size(), fmt, rc.right - rc.left, rc.bottom - rc.top + 40.0f, &lay))) {
            if (strike) lay->SetStrikethrough(TRUE, DWRITE_TEXT_RANGE{ 0, (UINT32)txt.size() });
            rt->DrawTextLayout(D2D1::Point2F(rc.left, rc.top), lay.Get(), br, D2D1_DRAW_TEXT_OPTIONS_CLIP);
        }
    }

    void draw_ellipsis_text(ID2D1RenderTarget* rt, const std::wstring& txt, IDWriteTextFormat* fmt,
                            D2D1_RECT_F rc, ID2D1SolidColorBrush* br) {
        if (txt.empty() || !fmt) return;
        ComPtr<IDWriteTextLayout> lay;
        if (SUCCEEDED(dwrite_->CreateTextLayout(txt.c_str(), (UINT32)txt.size(), fmt, std::max(10.0f, rc.right - rc.left), std::max(10.0f, rc.bottom - rc.top), &lay))) {
            DWRITE_TRIMMING trim{ DWRITE_TRIMMING_GRANULARITY_CHARACTER, 0, 0 };
            ComPtr<IDWriteInlineObject> sign;
            dwrite_->CreateEllipsisTrimmingSign(fmt, &sign);
            lay->SetTrimming(&trim, sign.Get());
            lay->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
            rt->DrawTextLayout(D2D1::Point2F(rc.left, rc.top), lay.Get(), br, D2D1_DRAW_TEXT_OPTIONS_CLIP);
        }
    }

    void draw_pill_btn(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, D2D1_RECT_F rc, float r,
                       D2D1_COLOR_F bg, D2D1_COLOR_F borderCol, bool hovered, const std::wstring& label,
                       D2D1_COLOR_F fg, IDWriteTextFormat* fmt, bool hasArrow = false, bool leftArrow = true) {
        D2D1_COLOR_F fill = bg;
        if (hovered) {
            fill.r = std::min(1.0f, fill.r + 0.06f);
            fill.g = std::min(1.0f, fill.g + 0.06f);
            fill.b = std::min(1.0f, fill.b + 0.06f);
        }
        br->SetColor(fill);
        rt->FillRoundedRectangle(D2D1::RoundedRect(rc, r, r), br);
        if (borderCol.a > 0.01f) {
            br->SetColor(borderCol);
            rt->DrawRoundedRectangle(D2D1::RoundedRect(rc, r, r), br, 1.0f);
        }
        br->SetColor(fg);
        if (hasArrow) {
            draw_arrow(rt, br, (rc.left + rc.right) * 0.5f, (rc.top + rc.bottom) * 0.5f, leftArrow);
        } else if (!label.empty() && fmt) {
            D2D1_RECT_F tr = rc;
            float h = rc.bottom - rc.top;
            tr.top += std::max(0.0f, (h - 17.0f) * 0.5f);
            rt->DrawTextW(label.c_str(), (UINT32)label.size(), fmt, tr, br);
        }
    }

    void draw_columns_grid(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, const ThemeD2dColors& c,
                           RenderData& data, UiLayoutCache& ui, D2D1_RECT_F gridArea, float alpha, bool wallpaper) {
        if (!data.hasSyncData) {
            br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
            std::wstring msg = wallpaper
                ? L"Нажми правой кнопкой по значку в трее → «Код подключения...»"
                : L"Введи 4-значный код (ПКМ в трее → Код подключения...)";
            D2D1_RECT_F mr = gridArea;
            mr.top = (gridArea.top + gridArea.bottom) * 0.5f - 20.0f;
            rt->DrawTextW(msg.c_str(), (UINT32)msg.size(), fmtCenter_.Get(), mr, br);
            return;
        }

        int nCols = (int)data.columns.size();
        if (nCols <= 0) return;
        float gap = wallpaper ? 10.0f : 6.0f;
        float totalW = gridArea.right - gridArea.left;
        float colW = (totalW - gap * (nCols - 1)) / nCols;
        data.colScrollY.resize(nCols, 0.0f);
        data.colMaxScrollY.resize(nCols, 0.0f);

        for (int ci = 0; ci < nCols; ++ci) {
            const auto& col = data.columns[ci];
            float cx = gridArea.left + ci * (colW + gap);
            D2D1_RECT_F cardRc{ cx, gridArea.top, cx + colW, gridArea.bottom };
            float r = wallpaper ? 16.0f : 14.0f;

            br->SetColor(D2D1_COLOR_F{ c.cardBg.r, c.cardBg.g, c.cardBg.b, alpha });
            rt->FillRoundedRectangle(D2D1::RoundedRect(cardRc, r, r), br);

            // Subtle outline; NEVER highlight selected day in Wallpaper mode (user rule)
            D2D1_COLOR_F brd = (!wallpaper && col.date == data.selectedDate && nCols > 1) ? c.border : c.subtleBorder;
            br->SetColor(D2D1_COLOR_F{ brd.r, brd.g, brd.b, alpha });
            rt->DrawRoundedRectangle(D2D1::RoundedRect(cardRc, r, r), br, 1.0f);

            float pad = wallpaper ? 14.0f : 12.0f;
            float y = cardRc.top + pad;
            float innerL = cardRc.left + pad;
            float innerR = cardRc.right - pad;

            // Day header title + optional "Изм." badge
            br->SetColor(D2D1_COLOR_F{ c.textPrimary.r, c.textPrimary.g, c.textPrimary.b, alpha });
            draw_ellipsis_text(rt, col.dateTitle, fmtDayTitle_.Get(), { innerL, y, innerR - (col.isOverridden ? 44.0f : 0.0f), y + 22.0f }, br);
            if (col.isOverridden) {
                D2D1_RECT_F badge{ innerR - 40.0f, y + 1.0f, innerR, y + 19.0f };
                br->SetColor(D2D1_COLOR_F{ c.surfaceAltBg.r, c.surfaceAltBg.g, c.surfaceAltBg.b, alpha });
                rt->FillRoundedRectangle(D2D1::RoundedRect(badge, 5, 5), br);
                br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
                D2D1_RECT_F btr = badge; btr.top += 2.0f;
                rt->DrawTextW(L"Изм.", 4, fmtSmallBold_.Get(), btr, br);
            }
            y += 26.0f;

            if (col.isIncomplete) {
                float warnH = 38.0f;
                D2D1_RECT_F wr{ innerL, y, innerR, y + warnH };
                br->SetColor(D2D1_COLOR_F{ c.surfaceAltBg.r, c.surfaceAltBg.g, c.surfaceAltBg.b, alpha });
                rt->FillRoundedRectangle(D2D1::RoundedRect(wr, 8, 8), br);
                br->SetColor(D2D1_COLOR_F{ c.border.r, c.border.g, c.border.b, alpha });
                rt->DrawRoundedRectangle(D2D1::RoundedRect(wr, 8, 8), br, 1.0f);
                br->SetColor(D2D1_COLOR_F{ c.textHomework.r, c.textHomework.g, c.textHomework.b, alpha });
                rt->DrawTextW(L"Уведомление обрезалось — допиши на телефоне", 42, fmtMeta_.Get(),
                              { wr.left + 8, wr.top + 5, wr.right - 8, wr.bottom - 4 }, br);
                y += warnH + 8.0f;
            }

            D2D1_RECT_F scrollArea{ innerL - 4.0f, y, innerR + 4.0f, cardRc.bottom - 10.0f };
            ui.scrolls.push_back({ scrollArea, false, ci });

            // Compute content height (+ footer "+ Добавить заметку" button) & clamp scroll
            float textW = (scrollArea.right - scrollArea.left) - 48.0f;
            std::vector<float> rowHeights(col.lessons.size(), 0.0f);
            float totalContentH = 0.0f;
            for (int ri = 0; ri < (int)col.lessons.size(); ++ri) {
                const auto& row = col.lessons[ri];
                float h = 10.0f + 19.0f + 16.0f; // padding + subject + meta
                if (row.hasHomework) {
                    h += 5.0f + measure_text_height(row.homeworkText, fmtHw_.Get(), textW) + 2.0f;
                }
                rowHeights[ri] = h;
                totalContentH += h;
            }
            const float addNoteH = 30.0f;
            totalContentH += addNoteH + 8.0f;
            float viewH = std::max(10.0f, scrollArea.bottom - scrollArea.top);
            float maxScroll = std::max(0.0f, totalContentH - viewH);
            data.colMaxScrollY[ci] = maxScroll;
            data.colScrollY[ci] = std::clamp(data.colScrollY[ci], 0.0f, maxScroll);
            float sy = scrollArea.top - data.colScrollY[ci];

            rt->PushAxisAlignedClip(scrollArea, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
            for (int ri = 0; ri < (int)col.lessons.size(); ++ri) {
                const auto& row = col.lessons[ri];
                float rh = rowHeights[ri];
                D2D1_RECT_F rr{ scrollArea.left, sy, scrollArea.right, sy + rh };
                sy += rh;

                if (rr.bottom < scrollArea.top || rr.top > scrollArea.bottom) continue;

                D2D1_RECT_F hitRow{
                    rr.left,
                    std::max(rr.top, scrollArea.top),
                    rr.right,
                    std::min(rr.bottom, scrollArea.bottom)
                };
                bool rowHovered = hit_match(data, HitActionKind::LessonCard, ci, ri);
                bool cbHovered = hit_match(data, HitActionKind::HomeworkCheck, ci, ri);

                if (row.isCurrentLesson || rowHovered || cbHovered) {
                    D2D1_COLOR_F bg = row.isCurrentLesson ? c.currentRowBg : c.hoverRowBg;
                    br->SetColor(D2D1_COLOR_F{ bg.r, bg.g, bg.b, alpha });
                    rt->FillRoundedRectangle(D2D1::RoundedRect(rr, 7, 7), br);
                }

                // Bottom separator
                br->SetColor(D2D1_COLOR_F{ c.subtleBorder.r, c.subtleBorder.g, c.subtleBorder.b, alpha });
                rt->DrawLine({ rr.left + 4, rr.bottom }, { rr.right - 4, rr.bottom }, br, 1.0f);

                // Number
                br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
                rt->DrawTextW(row.numberLabel.c_str(), (UINT32)row.numberLabel.size(), fmtMeta_.Get(),
                              { rr.left + 4, rr.top + 7, rr.left + 26, rr.top + 25 }, br);

                float midL = rr.left + 26;
                float midR = rr.right - (row.hasHomework ? 28.0f : 6.0f);

                br->SetColor(D2D1_COLOR_F{ c.textPrimary.r, c.textPrimary.g, c.textPrimary.b, alpha });
                draw_ellipsis_text(rt, row.subjectName, fmtSubject_.Get(), { midL, rr.top + 5, midR, rr.top + 24 }, br);

                br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
                draw_ellipsis_text(rt, row.metaLine, fmtMeta_.Get(), { midL, rr.top + 24, midR, rr.top + 40 }, br);

                if (hitRow.bottom > hitRow.top) {
                    ui.hits.push_back({ hitRow, HitActionKind::LessonCard, ci, ri, col.date });
                }
                if (row.hasHomework) {
                    D2D1_COLOR_F hwCol = row.isDone ? c.textDone : c.textHomework;
                    br->SetColor(D2D1_COLOR_F{ hwCol.r, hwCol.g, hwCol.b, alpha });
                    draw_strikethrough_text(rt, row.homeworkText, fmtHw_.Get(),
                        { midL, rr.top + 43, midR, rr.bottom - 4 }, br, row.isDone);

                    float cbx = rr.right - 22.0f;
                    float cby = rr.top + 10.0f;
                    D2D1_ELLIPSE el{ D2D1::Point2F(cbx + 8, cby + 8), 7.5f, 7.5f };
                    if (row.isDone) {
                        br->SetColor(D2D1_COLOR_F{ c.accentBg.r, c.accentBg.g, c.accentBg.b, alpha });
                        rt->FillEllipse(el, br);
                        br->SetColor(D2D1_COLOR_F{ c.accentFg.r, c.accentFg.g, c.accentFg.b, alpha });
                        rt->DrawLine({ cbx + 4.5f, cby + 8.0f }, { cbx + 7.2f, cby + 10.8f }, br, 1.7f);
                        rt->DrawLine({ cbx + 7.2f, cby + 10.8f }, { cbx + 12.2f, cby + 5.5f }, br, 1.7f);
                    } else {
                        D2D1_COLOR_F ringCol = cbHovered ? c.textPrimary : c.textSecondary;
                        br->SetColor(D2D1_COLOR_F{ ringCol.r, ringCol.g, ringCol.b, alpha });
                        rt->DrawEllipse(el, br, 1.5f);
                    }
                    D2D1_RECT_F cbHit{
                        std::max(cbx - 4.0f, scrollArea.left), std::max(cby - 4.0f, scrollArea.top),
                        std::min(cbx + 20.0f, scrollArea.right), std::min(cby + 20.0f, scrollArea.bottom)
                    };
                    if (row.hasHomeworkId && cbHit.bottom > cbHit.top) {
                        ui.hits.push_back({ cbHit, HitActionKind::HomeworkCheck, ci, ri, col.date });
                    }
                }
            }

            // Subtle "+ Добавить заметку" button at the end of day column
            D2D1_RECT_F noteRc{ scrollArea.left + 2, sy + 6.0f, scrollArea.right - 2, sy + 6.0f + addNoteH };
            if (noteRc.bottom >= scrollArea.top && noteRc.top <= scrollArea.bottom) {
                bool noteHov = hit_match(data, HitActionKind::AddDayNote, ci);
                D2D1_COLOR_F nBg = noteHov ? c.hoverRowBg : c.surfaceAltBg;
                br->SetColor(D2D1_COLOR_F{ nBg.r, nBg.g, nBg.b, alpha * 0.85f });
                rt->FillRoundedRectangle(D2D1::RoundedRect(noteRc, 8, 8), br);
                br->SetColor(D2D1_COLOR_F{ c.subtleBorder.r, c.subtleBorder.g, c.subtleBorder.b, alpha });
                rt->DrawRoundedRectangle(D2D1::RoundedRect(noteRc, 8, 8), br, 1.0f);
                br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
                D2D1_RECT_F ntr = noteRc; ntr.top += 6.5f;
                rt->DrawTextW(L"+ Добавить заметку", 18, fmtBtn_.Get(), ntr, br);
                D2D1_RECT_F hitNote{
                    noteRc.left, std::max(noteRc.top, scrollArea.top),
                    noteRc.right, std::min(noteRc.bottom, scrollArea.bottom)
                };
                if (hitNote.bottom > hitNote.top) ui.hits.push_back({ hitNote, HitActionKind::AddDayNote, ci, -1, col.date });
            }
            rt->PopAxisAlignedClip();
        }
    }

    void draw_scrollable_calendar_popup(ID2D1RenderTarget* rt, ID2D1SolidColorBrush* br, const ThemeD2dColors& c,
                                        RenderData& data, UiLayoutCache& ui, D2D1_RECT_F anchorBtn) {
        if (!data.calendarOpen && data.calAnimProgress <= 0.01f) {
            ui.calendarOpen = false;
            return;
        }
        float ease = cubic_out(data.calAnimProgress);
        float alpha = ease;
        float popW = 352.0f, popH = 388.0f;
        float popR = anchorBtn.right + 140.0f;
        if (popR > ui.workspaceBounds.right - 16.0f) popR = ui.workspaceBounds.right - 16.0f;
        float popL = popR - popW;
        float popT = anchorBtn.bottom + 10.0f - (1.0f - ease) * 12.0f;
        D2D1_RECT_F popRc{ popL, popT, popR, popT + popH };

        ui.calendarOpen = data.calendarOpen;
        ui.calendarBounds = popRc;
        if (data.calendarOpen) ui.hits.push_back({ popRc, HitActionKind::None });

        // Soft backdrop shadow so floating calendar cleanly separates from schedule cards underneath
        for (int s = 3; s >= 1; --s) {
            D2D1_RECT_F sh{ popRc.left - s * 2.0f, popRc.top - s * 1.0f, popRc.right + s * 2.0f, popRc.bottom + s * 3.5f };
            br->SetColor(D2D1_COLOR_F{ 0.0f, 0.0f, 0.0f, alpha * 0.14f });
            rt->FillRoundedRectangle(D2D1::RoundedRect(sh, 18, 18), br);
        }

        br->SetColor(D2D1_COLOR_F{ c.cardBg.r, c.cardBg.g, c.cardBg.b, alpha });
        rt->FillRoundedRectangle(D2D1::RoundedRect(popRc, 16, 16), br);
        br->SetColor(D2D1_COLOR_F{ c.border.r, c.border.g, c.border.b, alpha });
        rt->DrawRoundedRectangle(D2D1::RoundedRect(popRc, 16, 16), br, 1.2f);

        float innerL = popRc.left + 16.0f;
        float innerR = popRc.right - 16.0f;
        float y = popRc.top + 14.0f;

        // Top nav: <   Завтра   >
        D2D1_RECT_F prevR{ innerL, y, innerL + 30.0f, y + 28.0f };
        D2D1_RECT_F nextR{ innerR - 30.0f, y, innerR, y + 28.0f };
        D2D1_RECT_F tomR{ prevR.right + 8.0f, y, nextR.left - 8.0f, y + 28.0f };

        draw_pill_btn(rt, br, prevR, 8, { c.surfaceAltBg.r, c.surfaceAltBg.g, c.surfaceAltBg.b, alpha },
            { c.border.r, c.border.g, c.border.b, alpha }, hit_match(data, HitActionKind::CalPrevMonth), L"", c.textPrimary, nullptr, true, true);
        draw_pill_btn(rt, br, tomR, 8, { c.surfaceAltBg.r, c.surfaceAltBg.g, c.surfaceAltBg.b, alpha },
            { c.border.r, c.border.g, c.border.b, alpha }, hit_match(data, HitActionKind::CalTomorrow), L"Завтра", c.textPrimary, fmtBtn_.Get());
        draw_pill_btn(rt, br, nextR, 8, { c.surfaceAltBg.r, c.surfaceAltBg.g, c.surfaceAltBg.b, alpha },
            { c.border.r, c.border.g, c.border.b, alpha }, hit_match(data, HitActionKind::CalNextMonth), L"", c.textPrimary, nullptr, true, false);

        ui.hits.push_back({ prevR, HitActionKind::CalPrevMonth, -1, -1, {} });
        ui.hits.push_back({ tomR, HitActionKind::CalTomorrow, -1, -1, {} });
        ui.hits.push_back({ nextR, HitActionKind::CalNextMonth, -1, -1, {} });
        y += 36.0f;

        // Weekday strip Пн..Вс
        float cellW = (innerR - innerL) / 7.0f;
        br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
        for (int i = 0; i < 7; ++i) {
            D2D1_RECT_F hdr{ innerL + i * cellW, y, innerL + (i + 1) * cellW, y + 18.0f };
            rt->DrawTextW(short_day_name(i + 1), 2, fmtSmallBold_.Get(), hdr, br);
        }
        y += 22.0f;

        // Scrollable months stack: 7 months (-2..+4 around anchorMonth)
        D2D1_RECT_F scrollArea{ innerL - 2.0f, y, innerR + 2.0f, popRc.bottom - 12.0f };
        ui.scrolls.push_back({ scrollArea, true, -1 });

        constexpr int kFirstOffset = -2;
        constexpr int kLastOffset = 4;
        float totalH = 0.0f;
        std::vector<float> monthHeights;
        for (int off = kFirstOffset; off <= kLastOffset; ++off) {
            Date fm = data.calendarAnchorMonth.add_months(off);
            int daysInM = Date::days_in_month(fm.year, fm.month);
            int lead = fm.weekday() - 1;
            int rows = (lead + daysInM + 6) / 7;
            float mh = 26.0f + rows * 34.0f + 10.0f;
            monthHeights.push_back(mh);
            totalH += mh;
        }
        float viewH = scrollArea.bottom - scrollArea.top;
        data.calendarMaxScrollY = std::max(0.0f, totalH - viewH);
        data.calendarScrollY = std::clamp(data.calendarScrollY, 0.0f, data.calendarMaxScrollY);

        Date tomorrow = Date::tomorrow_school_day();
        Date selMon = data.selectedDate.week_monday();
        Date selSat = selMon.add_days(5);

        rt->PushAxisAlignedClip(scrollArea, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
        float cy = scrollArea.top - data.calendarScrollY;
        for (int idx = 0; idx <= kLastOffset - kFirstOffset; ++idx) {
            int off = kFirstOffset + idx;
            float mh = monthHeights[idx];
            if (cy + mh < scrollArea.top || cy > scrollArea.bottom) { cy += mh; continue; }

            Date fm = data.calendarAnchorMonth.add_months(off);
            std::wstring mtitle = std::wstring(month_nominative(fm.month)) + L" " + std::to_wstring(fm.year);
            br->SetColor(D2D1_COLOR_F{ c.textPrimary.r, c.textPrimary.g, c.textPrimary.b, alpha });
            rt->DrawTextW(mtitle.c_str(), (UINT32)mtitle.size(), fmtDayTitle_.Get(), { innerL, cy, innerR, cy + 22.0f }, br);
            cy += 26.0f;

            int daysInM = Date::days_in_month(fm.year, fm.month);
            int lead = fm.weekday() - 1;
            int rows = (lead + daysInM + 6) / 7;
            for (int row = 0; row < rows; ++row) {
                for (int col = 0; col < 7; ++col) {
                    int dayNum = row * 7 + col - lead + 1;
                    if (dayNum < 1 || dayNum > daysInM) continue;
                    Date cellDate{ fm.year, fm.month, dayNum };
                    D2D1_RECT_F cellRc{
                        innerL + col * cellW + 2.0f, cy + row * 34.0f + 2.0f,
                        innerL + (col + 1) * cellW - 2.0f, cy + (row + 1) * 34.0f - 2.0f
                    };
                    if (cellRc.bottom < scrollArea.top || cellRc.top > scrollArea.bottom) continue;

                    bool inActiveWeek = (cellDate >= selMon && cellDate <= selSat);
                    bool isTom = (cellDate == tomorrow);
                    bool hovered = hit_match(data, HitActionKind::CalDay, -1, -1, cellDate);

                    D2D1_COLOR_F cellBg = inActiveWeek ? c.accentBg : (hovered ? c.hoverRowBg : D2D1_COLOR_F{ 0, 0, 0, 0 });
                    D2D1_COLOR_F cellFg = inActiveWeek ? c.accentFg : (cellDate.weekday() == 7 ? c.textSecondary : c.textPrimary);

                    if (cellBg.a > 0.01f) {
                        br->SetColor(D2D1_COLOR_F{ cellBg.r, cellBg.g, cellBg.b, alpha });
                        rt->FillRoundedRectangle(D2D1::RoundedRect(cellRc, 8, 8), br);
                    }
                    if (isTom && !inActiveWeek) {
                        br->SetColor(D2D1_COLOR_F{ c.textSecondary.r, c.textSecondary.g, c.textSecondary.b, alpha });
                        rt->DrawRoundedRectangle(D2D1::RoundedRect(cellRc, 8, 8), br, 1.2f);
                    }

                    br->SetColor(D2D1_COLOR_F{ cellFg.r, cellFg.g, cellFg.b, alpha });
                    std::wstring ds = std::to_wstring(dayNum);
                    D2D1_RECT_F dtr = cellRc; dtr.top += 7.0f;
                    rt->DrawTextW(ds.c_str(), (UINT32)ds.size(), fmtBtn_.Get(), dtr, br);

                    D2D1_RECT_F clipped{
                        cellRc.left, std::max(cellRc.top, scrollArea.top),
                        cellRc.right, std::min(cellRc.bottom, scrollArea.bottom)
                    };
                    if (clipped.bottom > clipped.top) {
                        ui.hits.push_back({ clipped, HitActionKind::CalDay, -1, -1, cellDate });
                    }
                }
            }
            cy += rows * 34.0f + 10.0f;
        }
        rt->PopAxisAlignedClip();
    }

public:
    void render_widget(ID2D1HwndRenderTarget* rt, float w, float h, const ThemeSettings& theme, RenderData& data, UiLayoutCache& ui) {
        ui.hits.clear();
        ui.scrolls.clear();
        ui.calendarOpen = false;
        ui.workspaceBounds = { 0, 0, w, h };

        ThemeD2dColors c = ThemeD2dColors::from(theme);
        ComPtr<ID2D1SolidColorBrush> br;
        rt->CreateSolidColorBrush(c.windowBg, &br);

        rt->BeginDraw();
        rt->Clear(c.windowBg);

        // 100% opaque surface with crisp rounded outline (no "dnevnik" text)
        D2D1_RECT_F outer{ 0.5f, 0.5f, w - 0.5f, h - 0.5f };
        br->SetColor(c.border);
        rt->DrawRoundedRectangle(D2D1::RoundedRect(outer, 18, 18), br.Get(), 1.0f);

        float pad = 14.0f;
        float y = 12.0f;
        bool fullSix = (data.columns.size() >= 6);

        // Top compact row: if 6 days open, put < > arrows right here because week strip hides!
        D2D1_RECT_F topBar{ pad, y, w - pad, y + 30.0f };
        ui.dragHeaderRect = topBar;

        float xL = pad;
        if (fullSix) {
            D2D1_RECT_F pBtn{ xL, y + 2, xL + 26, y + 26 };
            draw_pill_btn(rt, br.Get(), pBtn, 7, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::PrevWeek), L"", c.textPrimary, nullptr, true, true);
            ui.hits.push_back({ pBtn, HitActionKind::PrevWeek });
            xL += 32.0f;
        }

        // Right-aligned buttons: "+ ДЗ" and optional "Завтра"
        float xR = w - pad;
        D2D1_RECT_F addBtn{ xR - 54.0f, y + 2, xR, y + 26 };
        draw_pill_btn(rt, br.Get(), addBtn, 8, c.accentBg, { 0,0,0,0 }, hit_match(data, HitActionKind::AddNextHw), L"+ ДЗ", c.accentFg, fmtBtn_.Get());
        ui.hits.push_back({ addBtn, HitActionKind::AddNextHw });
        xR = addBtn.left - 6.0f;

        if (!data.isDefaultTomorrow) {
            D2D1_RECT_F tomBtn{ xR - 64.0f, y + 2, xR, y + 26 };
            draw_pill_btn(rt, br.Get(), tomBtn, 7, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::TomorrowJump), L"Завтра", c.textPrimary, fmtSmallBold_.Get());
            ui.hits.push_back({ tomBtn, HitActionKind::TomorrowJump });
            xR = tomBtn.left - 6.0f;
        }

        if (fullSix) {
            D2D1_RECT_F nBtn{ xR - 26.0f, y + 2, xR, y + 26 };
            draw_pill_btn(rt, br.Get(), nBtn, 7, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::NextWeek), L"", c.textPrimary, nullptr, true, false);
            ui.hits.push_back({ nBtn, HitActionKind::NextWeek });
            xR = nBtn.left - 8.0f;
        }

        br->SetColor(c.textSecondary);
        draw_ellipsis_text(rt, data.weekLabel, fmtSubject_.Get(), { xL, y + 5, xR - 4, y + 25 }, br.Get());
        y += 36.0f;

        // Top Week Strip ONLY when < 6 columns open, and with ZERO dots!
        if (!fullSix) {
            D2D1_RECT_F pBtn{ pad, y, pad + 24, y + 40 };
            D2D1_RECT_F nBtn{ w - pad - 24, y, w - pad, y + 40 };
            draw_pill_btn(rt, br.Get(), pBtn, 8, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::PrevWeek), L"", c.textPrimary, nullptr, true, true);
            draw_pill_btn(rt, br.Get(), nBtn, 8, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::NextWeek), L"", c.textPrimary, nullptr, true, false);
            ui.hits.push_back({ pBtn, HitActionKind::PrevWeek });
            ui.hits.push_back({ nBtn, HitActionKind::NextWeek });

            float stripL = pBtn.right + 5.0f;
            float stripR = nBtn.left - 5.0f;
            float pillGap = 3.0f;
            float pillW = (stripR - stripL - pillGap * 5.0f) / 6.0f;
            for (int i = 0; i < (int)data.weekStrip.size(); ++i) {
                const auto& d = data.weekStrip[i];
                float px = stripL + i * (pillW + pillGap);
                D2D1_RECT_F pr{ px, y, px + pillW, y + 40 };
                bool hov = hit_match(data, HitActionKind::WeekStripDay, -1, -1, d.date);
                D2D1_COLOR_F bg = d.isSelected ? c.accentBg : (hov ? c.hoverRowBg : c.cardBg);
                D2D1_COLOR_F brd = d.isSelected ? c.accentBg : (d.isToday ? c.textSecondary : c.subtleBorder);
                D2D1_COLOR_F fg = d.isSelected ? c.accentFg : c.textPrimary;
                D2D1_COLOR_F fgSub = d.isSelected ? c.accentFg : c.textSecondary;

                br->SetColor(bg);
                rt->FillRoundedRectangle(D2D1::RoundedRect(pr, 9, 9), br.Get());
                br->SetColor(brd);
                rt->DrawRoundedRectangle(D2D1::RoundedRect(pr, 9, 9), br.Get(), 1.0f);

                br->SetColor(fgSub);
                rt->DrawTextW(d.shortName.c_str(), (UINT32)d.shortName.size(), fmtSmallBold_.Get(), { pr.left, pr.top + 5, pr.right, pr.top + 19 }, br.Get());
                br->SetColor(fg);
                rt->DrawTextW(d.dayNum.c_str(), (UINT32)d.dayNum.size(), fmtBtn_.Get(), { pr.left, pr.top + 18, pr.right, pr.bottom - 3 }, br.Get());

                ui.hits.push_back({ pr, HitActionKind::WeekStripDay, -1, -1, d.date });
            }
            y += 48.0f;
        }

        // Animated day columns grid
        D2D1_RECT_F gridArea{ pad, y, w - pad, h - 12.0f };
        float ease = cubic_out(data.slideAnimProgress);
        float offsetX = data.slideDirection * 28.0f * (1.0f - ease);
        float alpha = (data.slideAnimProgress < 0.999f) ? (0.25f + 0.75f * ease) : 1.0f;

        rt->PushAxisAlignedClip(gridArea, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
        rt->SetTransform(D2D1::Matrix3x2F::Translation(offsetX, 0.0f));
        draw_columns_grid(rt, br.Get(), c, data, ui, gridArea, alpha, false);
        rt->SetTransform(D2D1::Matrix3x2F::Identity());
        rt->PopAxisAlignedClip();

        // Subtle bottom-right resize grip hint
        br->SetColor(c.border);
        rt->DrawLine({ w - 12, h - 4 }, { w - 4, h - 12 }, br.Get(), 1.3f);
        rt->DrawLine({ w - 8, h - 4 }, { w - 4, h - 8 }, br.Get(), 1.3f);

        rt->EndDraw();
    }

    void render_wallpaper(ID2D1HwndRenderTarget* rt, float screenW, float screenH, const ThemeSettings& theme, RenderData& data, UiLayoutCache& ui) {
        ui.hits.clear();
        ui.scrolls.clear();

        ThemeD2dColors c = ThemeD2dColors::from(theme);
        ComPtr<ID2D1SolidColorBrush> br;
        rt->CreateSolidColorBrush(c.wallpaperBg, &br);

        rt->BeginDraw();
        rt->Clear(c.wallpaperBg);

        // Center ~1700x800 workspace (adapts neatly if screen smaller)
        float cardW = std::min(1700.0f, screenW - 72.0f);
        float cardH = std::min(800.0f, screenH - 72.0f);
        float left = (screenW - cardW) * 0.5f;
        float top = (screenH - cardH) * 0.5f;
        D2D1_RECT_F panel{ left, top, left + cardW, top + cardH };
        ui.workspaceBounds = panel;

        br->SetColor(c.windowBg);
        rt->FillRoundedRectangle(D2D1::RoundedRect(panel, 24, 24), br.Get());
        br->SetColor(c.border);
        rt->DrawRoundedRectangle(D2D1::RoundedRect(panel, 24, 24), br.Get(), 1.0f);

        float padX = 24.0f, padY = 20.0f;
        float barY = panel.top + padY;

        // Top Bar:
        // Left:  <  [Week Range]  >   [Завтра]
        // Right: [Календарь]  [Цвета]  [+ ДЗ]    (NO day selector strip, NO Синхр. button!)
        float xL = panel.left + padX;
        D2D1_RECT_F pWk{ xL, barY + 2, xL + 34, barY + 36 };
        draw_pill_btn(rt, br.Get(), pWk, 10, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::PrevWeek), L"", c.textPrimary, nullptr, true, true);
        ui.hits.push_back({ pWk, HitActionKind::PrevWeek });
        xL = pWk.right + 12.0f;

        float labelW = std::max(180.0f, measure_text_width(data.weekLabel, fmtTitle_.Get()) + 8.0f);
        br->SetColor(c.textPrimary);
        rt->DrawTextW(data.weekLabel.c_str(), (UINT32)data.weekLabel.size(), fmtTitle_.Get(), { xL, barY + 5, xL + labelW, barY + 34 }, br.Get());
        xL += labelW + 10.0f;

        D2D1_RECT_F nWk{ xL, barY + 2, xL + 34, barY + 36 };
        draw_pill_btn(rt, br.Get(), nWk, 10, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::NextWeek), L"", c.textPrimary, nullptr, true, false);
        ui.hits.push_back({ nWk, HitActionKind::NextWeek });
        xL = nWk.right + 12.0f;

        if (!data.isDefaultTomorrow) {
            D2D1_RECT_F tomBtn{ xL, barY + 4, xL + 84, barY + 34 };
            draw_pill_btn(rt, br.Get(), tomBtn, 9, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::TomorrowJump), L"Завтра", c.textPrimary, fmtBtn_.Get());
            ui.hits.push_back({ tomBtn, HitActionKind::TomorrowJump });
        }

        // Right actions
        float xR = panel.right - padX;
        D2D1_RECT_F addBtn{ xR - 72.0f, barY + 2, xR, barY + 36 };
        draw_pill_btn(rt, br.Get(), addBtn, 10, c.accentBg, { 0,0,0,0 }, hit_match(data, HitActionKind::AddNextHw), L"+ ДЗ", c.accentFg, fmtBtn_.Get());
        ui.hits.push_back({ addBtn, HitActionKind::AddNextHw });
        xR = addBtn.left - 8.0f;

        D2D1_RECT_F colBtn{ xR - 78.0f, barY + 2, xR, barY + 36 };
        draw_pill_btn(rt, br.Get(), colBtn, 10, c.surfaceAltBg, c.border, hit_match(data, HitActionKind::Colors), L"Цвета", c.textPrimary, fmtBtn_.Get());
        ui.hits.push_back({ colBtn, HitActionKind::Colors });
        xR = colBtn.left - 8.0f;

        D2D1_RECT_F calBtn{ xR - 108.0f, barY + 2, xR, barY + 36 };
        draw_pill_btn(rt, br.Get(), calBtn, 10, data.calendarOpen ? c.accentBg : c.surfaceAltBg, c.border,
            hit_match(data, HitActionKind::CalendarToggle), L"Календарь",
            data.calendarOpen ? c.accentFg : c.textPrimary, fmtBtn_.Get());
        ui.hits.push_back({ calBtn, HitActionKind::CalendarToggle });

        // 6-day Mon-Sat Grid
        D2D1_RECT_F gridArea{ panel.left + padX, barY + 52.0f, panel.right - padX, panel.bottom - padY };
        float ease = cubic_out(data.slideAnimProgress);
        float offsetX = data.slideDirection * 36.0f * (1.0f - ease);
        float alpha = (data.slideAnimProgress < 0.999f) ? (0.25f + 0.75f * ease) : 1.0f;

        rt->PushAxisAlignedClip(gridArea, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
        rt->SetTransform(D2D1::Matrix3x2F::Translation(offsetX, 0.0f));
        draw_columns_grid(rt, br.Get(), c, data, ui, gridArea, alpha, true);
        rt->SetTransform(D2D1::Matrix3x2F::Identity());
        rt->PopAxisAlignedClip();

        // Compact floating scrollable Calendar popover (never squeezes day columns!)
        draw_scrollable_calendar_popup(rt, br.Get(), c, data, ui, calBtn);

        rt->EndDraw();
    }
};

} // namespace dnevnik
