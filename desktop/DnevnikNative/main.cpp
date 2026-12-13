#include "models_and_net.hpp"
#include "desktop_layer.hpp"
#include "dialogs.hpp"
#include "d2d_engine.hpp"
#include <commctrl.h>
#include <windowsx.h>

#pragma comment(linker, "/SUBSYSTEM:WINDOWS")

namespace dnevnik {

enum : UINT {
    CMD_MODE_WIDGET = 1001,
    CMD_MODE_WALLPAPER = 1002,
    CMD_TOGGLE_WIDGET = 1003,
    CMD_SYNC_NOW = 1004,
    CMD_COLORS = 1005,
    CMD_CONNECT = 1006,
    CMD_AUTOSTART = 1007,
    CMD_EXIT = 1008,
    CMD_CHECK_UPDATES = 1009
};

enum : UINT_PTR {
    TIMER_SYNC = 1,
    TIMER_DESKTOP_KEEP = 2,
    TIMER_ANIM = 3,
    TIMER_HOVER = 4
};

class AppController {
    HINSTANCE hInst_ = nullptr;
    HANDLE mutex_ = nullptr;
    D2dEngine d2d_;
    WidgetConfig config_;
    std::optional<SyncState> state_;
    Date selectedDate_ = Date::tomorrow_school_day();
    Date calAnchorMonth_{ selectedDate_.year, selectedDate_.month, 1 };
    std::wstring syncStatus_ = L"ожидание синхронизации";

    HWND widgetHwnd_ = nullptr;
    HWND wallpaperHwnd_ = nullptr;
    WallpaperAttachInfo wpAttach_{};
    ComPtr<ID2D1HwndRenderTarget> widgetRt_;
    ComPtr<ID2D1HwndRenderTarget> wallpaperRt_;

    UiLayoutCache widgetUi_;
    UiLayoutCache wallpaperUi_;
    FastWallpaperMouseHook mouseHook_;

    NOTIFYICONDATAW nid_{};
    bool userHidWidget_ = false;
    bool modalActive_ = false;
    bool startupUpdatePrompted_ = false;
    std::optional<PcAvailableUpdate> availableUpdate_;
    std::atomic<bool> syncBusy_{ false };
    std::atomic<bool> pushAlive_{ true };
    SOCKET pushSock_ = INVALID_SOCKET;
    std::thread pushThread_;
    std::thread longPollThread_;
    std::atomic<HINTERNET> longPollReq_{ nullptr };
    std::atomic<int64_t> knownPhoneVer_{ 0 };
    std::mutex cfgSyncMtx_;

    // Animation & interaction state
    int widgetCols_ = 1;
    std::vector<float> widgetScrollY_;
    std::vector<float> wpScrollY_;
    bool calOpen_ = false;
    float calScrollY_ = 0.0f;
    float slideAnim_ = 1.0f;
    int slideDir_ = 0;
    float calAnim_ = 0.0f;
    ULONGLONG slideStartMs_ = 0;
    ULONGLONG calStartMs_ = 0;

    HitActionKind hoverKind_ = HitActionKind::None;
    int hoverCol_ = -1;
    int hoverRow_ = -1;
    Date hoverDate_{};
    HWND lastMouseTrackHwnd_ = nullptr;

    static float dpi_scale(HWND hwnd) {
        UINT dpi = hwnd ? GetDpiForWindow(hwnd) : 96;
        return (dpi > 0 ? dpi : 96) / 96.0f;
    }

    D2dEngine::RenderData build_render_data(bool wallpaper) {
        D2dEngine::RenderData d;
        d.isWallpaper = wallpaper;
        d.hasSyncData = state_.has_value();
        d.syncHint = syncStatus_;
        d.selectedDate = selectedDate_;
        d.calendarAnchorMonth = calAnchorMonth_;
        d.calendarOpen = wallpaper && calOpen_;
        d.calendarScrollY = calScrollY_;
        d.slideAnimProgress = slideAnim_;
        d.slideDirection = slideDir_;
        d.calAnimProgress = calAnim_;
        d.hoverKind = hoverKind_;
        d.hoverCol = hoverCol_;
        d.hoverRow = hoverRow_;
        d.hoverDate = hoverDate_;

        Date tom = Date::tomorrow_school_day();
        if (wallpaper) {
            d.isDefaultTomorrow = (selectedDate_.week_monday() == tom.week_monday());
            d.weekLabel = ScheduleBuilder::format_week_range(selectedDate_, true);
            if (state_.has_value()) {
                Date mon = selectedDate_.week_monday();
                for (int i = 0; i < 6; ++i) d.columns.push_back(ScheduleBuilder::build_day_column(*state_, mon.add_days(i)));
            }
            wpScrollY_.resize(6, 0.0f);
            d.colScrollY = wpScrollY_;
        } else {
            d.isDefaultTomorrow = (selectedDate_ == tom);
            d.weekLabel = ScheduleBuilder::format_week_range(selectedDate_, false);
            d.weekStrip = ScheduleBuilder::build_week_strip(selectedDate_);
            if (state_.has_value()) {
                auto vis = ScheduleBuilder::compute_visible_dates(selectedDate_, widgetCols_);
                for (const Date& dt : vis) d.columns.push_back(ScheduleBuilder::build_day_column(*state_, dt));
            }
            widgetScrollY_.resize(std::max<size_t>(1, d.columns.size()), 0.0f);
            d.colScrollY = widgetScrollY_;
        }
        return d;
    }

    static HitTarget hit_test_reverse(const UiLayoutCache& ui, float dipX, float dipY) {
        D2D1_POINT_2F pt{ dipX, dipY };
        for (int i = (int)ui.hits.size() - 1; i >= 0; --i) {
            const auto& h = ui.hits[i];
            if (pt.x >= h.rect.left && pt.x <= h.rect.right && pt.y >= h.rect.top && pt.y <= h.rect.bottom) {
                return h;
            }
        }
        return {};
    }

    void push_wallpaper_hook_regions() {
        if (!wallpaperHwnd_) return;
        float sc = dpi_scale(wallpaperHwnd_);
        auto to_scr = [&](D2D1_RECT_F r) -> RECT {
            POINT tl{ (LONG)std::floor(r.left * sc), (LONG)std::floor(r.top * sc) };
            POINT br{ (LONG)std::ceil(r.right * sc), (LONG)std::ceil(r.bottom * sc) };
            ClientToScreen(wallpaperHwnd_, &tl);
            ClientToScreen(wallpaperHwnd_, &br);
            return RECT{ tl.x, tl.y, br.x, br.y };
        };
        std::vector<RECT> inter;
        for (const auto& h : wallpaperUi_.hits) {
            if (h.kind != HitActionKind::None) inter.push_back(to_scr(h.rect));
        }
        std::vector<RECT> scr;
        for (const auto& s : wallpaperUi_.scrolls) scr.push_back(to_scr(s.rect));
        mouseHook_.update_hit_regions(to_scr(wallpaperUi_.workspaceBounds), wallpaperUi_.calendarOpen,
                                      to_scr(wallpaperUi_.calendarBounds), std::move(inter), std::move(scr));
    }

    void paint_widget() {
        if (!widgetHwnd_ || !IsWindowVisible(widgetHwnd_)) return;
        RECT rc{}; GetClientRect(widgetHwnd_, &rc);
        UINT wPx = std::max<UINT>(1, rc.right - rc.left);
        UINT hPx = std::max<UINT>(1, rc.bottom - rc.top);
        if (!widgetRt_) widgetRt_ = d2d_.create_target(widgetHwnd_, wPx, hPx);
        if (!widgetRt_) return;

        float sc = dpi_scale(widgetHwnd_);
        float wDip = wPx / sc, hDip = hPx / sc;
        widgetCols_ = std::clamp((int)((wDip - 40.0f) / 245.0f), 1, 6);

        auto data = build_render_data(false);
        d2d_.render_widget(widgetRt_.Get(), wDip, hDip, config_.Theme, data, widgetUi_);
        widgetScrollY_ = data.colScrollY;
    }

    void paint_wallpaper() {
        if (!wallpaperHwnd_ || !IsWindowVisible(wallpaperHwnd_)) return;
        RECT rc{}; GetClientRect(wallpaperHwnd_, &rc);
        UINT wPx = std::max<UINT>(1, rc.right - rc.left);
        UINT hPx = std::max<UINT>(1, rc.bottom - rc.top);
        if (!wallpaperRt_) wallpaperRt_ = d2d_.create_target(wallpaperHwnd_, wPx, hPx);
        if (!wallpaperRt_) return;

        float sc = dpi_scale(wallpaperHwnd_);
        auto data = build_render_data(true);
        d2d_.render_wallpaper(wallpaperRt_.Get(), wPx / sc, hPx / sc, config_.Theme, data, wallpaperUi_);
        wpScrollY_ = data.colScrollY;
        calScrollY_ = data.calendarScrollY;
        push_wallpaper_hook_regions();
    }

    void redraw_active() {
        if (config_.Mode == "Wallpaper" && wallpaperHwnd_) InvalidateRect(wallpaperHwnd_, nullptr, FALSE);
        else if (widgetHwnd_) InvalidateRect(widgetHwnd_, nullptr, FALSE);
    }

    void start_slide_anim(int dir) {
        if (dir == 0) return;
        slideDir_ = dir;
        slideAnim_ = 0.0f;
        slideStartMs_ = GetTickCount64();
        HWND target = (config_.Mode == "Wallpaper" && wallpaperHwnd_) ? wallpaperHwnd_ : widgetHwnd_;
        if (target) SetTimer(target, TIMER_ANIM, 16, nullptr);
    }

    void start_cal_anim(bool open) {
        calOpen_ = open;
        if (open) {
            calAnchorMonth_ = Date{ selectedDate_.year, selectedDate_.month, 1 };
            // Align scroll flush with calAnchorMonth_ (skipping offsets -2 and -1)
            float sum = 0.0f;
            for (int off = -2; off <= -1; ++off) {
                Date fm = calAnchorMonth_.add_months(off);
                int rows = ((fm.weekday() - 1) + Date::days_in_month(fm.year, fm.month) + 6) / 7;
                sum += 26.0f + rows * 34.0f + 10.0f;
            }
            calScrollY_ = sum;
        }
        calStartMs_ = GetTickCount64();
        calAnim_ = open ? 0.05f : 0.95f;
        if (wallpaperHwnd_) SetTimer(wallpaperHwnd_, TIMER_ANIM, 16, nullptr);
    }

    void tick_animations(HWND hwnd) {
        ULONGLONG now = GetTickCount64();
        bool keepGoing = false;
        if (slideAnim_ < 1.0f) {
            float p = (float)(now - slideStartMs_) / 220.0f;
            slideAnim_ = std::min(1.0f, p);
            if (slideAnim_ < 1.0f) keepGoing = true;
        }
        if (calOpen_ && calAnim_ < 1.0f) {
            calAnim_ = std::min(1.0f, (float)(now - calStartMs_) / 180.0f);
            if (calAnim_ < 1.0f) keepGoing = true;
        } else if (!calOpen_ && calAnim_ > 0.0f) {
            calAnim_ = std::max(0.0f, 1.0f - (float)(now - calStartMs_) / 150.0f);
            if (calAnim_ > 0.0f) keepGoing = true;
        }
        if (!keepGoing) KillTimer(hwnd, TIMER_ANIM);
        InvalidateRect(hwnd, nullptr, FALSE);
    }

    struct AsyncSyncResult {
        bool hasState = false;
        SyncState state;
        bool updateIp = false;
        std::string newIp;
        int newPort = 8765;
        std::wstring status;
    };

    void run_long_poll_loop() {
        while (pushAlive_.load()) {
            std::string ip, pin;
            int port = 8765;
            {
                std::lock_guard<std::mutex> lk(cfgSyncMtx_);
                ip = config_.LastKnownIp;
                pin = config_.Pin;
                port = config_.Port;
            }
            if (ip.empty() || pin.empty()) {
                Sleep(1000);
                continue;
            }
            auto res = NetClient::wait_for_change(ip, port, pin, knownPhoneVer_.load(), longPollReq_);
            if (!pushAlive_.load()) break;
            if (res.status == 200) {
                if (res.changed || res.version > knownPhoneVer_.load()) {
                    knownPhoneVer_.store(res.version);
                    PostMessageW(widgetHwnd_, WM_APP_PHONE_PUSH, 0, 0);
                }
            } else {
                Sleep(2000);
            }
        }
    }

    void trigger_sync() {
        if (syncBusy_.exchange(true)) return;
        std::string ip = config_.LastKnownIp;
        std::string pin = config_.Pin;
        int port = config_.Port;
        Date sel = selectedDate_;
        HWND notifyHwnd = widgetHwnd_;

        std::thread([this, ip, pin, port, sel, notifyHwnd]() mutable {
            auto* out = new AsyncSyncResult();
            if (pin.empty()) {
                out->status = L"нужен код";
                PostMessageW(notifyHwnd, WM_APP_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
                syncBusy_.store(false);
                return;
            }
            if (ip.empty()) {
                auto found = NetClient::discover_phone();
                if (found.has_value()) {
                    ip = found->ip;
                    port = found->port;
                    out->updateIp = true;
                    out->newIp = ip;
                    out->newPort = port;
                } else {
                    out->status = L"телефон не найден";
                    PostMessageW(notifyHwnd, WM_APP_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
                    syncBusy_.store(false);
                    return;
                }
            }
            Date from = sel.add_days(-7);
            Date to = sel.add_days(21);
            std::string raw;
            int st = NetClient::fetch_state(ip, port, pin, from, to, raw);
            if (st == 401) {
                out->status = L"неверный код";
                PostMessageW(notifyHwnd, WM_APP_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
                syncBusy_.store(false);
                return;
            }
            if (st != 200) {
                auto found = NetClient::discover_phone();
                if (found.has_value()) {
                    ip = found->ip;
                    port = found->port;
                    out->updateIp = true;
                    out->newIp = ip;
                    out->newPort = port;
                    st = NetClient::fetch_state(ip, port, pin, from, to, raw);
                }
            }
            if (st == 200) {
                if (auto parsed = parse_sync_state(raw)) {
                    LocalStorage::save_cached_raw(raw);
                    out->hasState = true;
                    out->state = std::move(*parsed);
                    out->status = L"синхронизировано";
                    PostMessageW(notifyHwnd, WM_APP_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
                    SetProcessWorkingSetSizeEx(GetCurrentProcess(), (SIZE_T)-1, (SIZE_T)-1, 0);
                    syncBusy_.store(false);
                    return;
                }
            }
            out->status = L"офлайн";
            PostMessageW(notifyHwnd, WM_APP_SYNC_DONE, 0, reinterpret_cast<LPARAM>(out));
            syncBusy_.store(false);
        }).detach();
    }

    void update_tray_tooltip() {
        std::wstring tip = L"dnevnik • " + syncStatus_;
        wcsncpy_s(nid_.szTip, tip.c_str(), _TRUNCATE);
        Shell_NotifyIconW(NIM_MODIFY, &nid_);
    }

    void select_date(Date newDate) {
        Date safe = Date::ensure_school_day(newDate);
        int dir = (safe == selectedDate_) ? 0 : (safe > selectedDate_ ? 1 : -1);
        selectedDate_ = safe;
        if (config_.Mode == "Wallpaper") wpScrollY_.assign(6, 0.0f);
        else widgetScrollY_.assign(6, 0.0f);
        start_slide_anim(dir);
        redraw_active();
    }

    void step_week(int weeks) {
        selectedDate_ = Date::ensure_school_day(selectedDate_.add_days(weeks * 7));
        if (config_.Mode == "Wallpaper") wpScrollY_.assign(6, 0.0f);
        else widgetScrollY_.assign(6, 0.0f);
        start_slide_anim(weeks >= 0 ? 1 : -1);
        redraw_active();
    }

    RECT dip_rect_to_screen(D2D1_RECT_F r, bool wallpaper) const {
        HWND hwnd = wallpaper ? wallpaperHwnd_ : widgetHwnd_;
        float sc = dpi_scale(hwnd);
        POINT tl{ (LONG)std::floor(r.left * sc), (LONG)std::floor(r.top * sc) };
        POINT br{ (LONG)std::ceil(r.right * sc), (LONG)std::ceil(r.bottom * sc) };
        if (hwnd) {
            ClientToScreen(hwnd, &tl);
            ClientToScreen(hwnd, &br);
        }
        return RECT{ tl.x, tl.y, br.x, br.y };
    }

    void execute_hit_action(const HitTarget& hit, bool wallpaper) {
        switch (hit.kind) {
            case HitActionKind::PrevWeek:
                step_week(-1);
                break;
            case HitActionKind::NextWeek:
                step_week(1);
                break;
            case HitActionKind::TomorrowJump:
                select_date(Date::tomorrow_school_day());
                break;
            case HitActionKind::WeekStripDay:
                select_date(hit.date);
                break;
            case HitActionKind::CalendarToggle:
                start_cal_anim(!calOpen_);
                redraw_active();
                break;
            case HitActionKind::CalPrevMonth:
                calAnchorMonth_ = calAnchorMonth_.add_months(-1);
                redraw_active();
                break;
            case HitActionKind::CalNextMonth:
                calAnchorMonth_ = calAnchorMonth_.add_months(1);
                redraw_active();
                break;
            case HitActionKind::CalTomorrow:
                // Keep calendar open after picking a day (user rule)
                select_date(Date::tomorrow_school_day());
                break;
            case HitActionKind::CalDay:
                // Keep calendar open after picking a day (user rule)
                select_date(hit.date);
                break;
            case HitActionKind::Colors:
                open_color_dialog(dip_rect_to_screen(hit.rect, wallpaper));
                break;
            case HitActionKind::AddNextHw:
                open_add_next_hw_dialog(dip_rect_to_screen(hit.rect, wallpaper));
                break;
            case HitActionKind::AddDayNote:
                open_add_day_note_dialog(hit.date, dip_rect_to_screen(hit.rect, wallpaper));
                break;
            case HitActionKind::HomeworkCheck: {
                const auto& cols = wallpaper ? build_render_data(true).columns : build_render_data(false).columns;
                if (hit.colIdx >= 0 && hit.colIdx < (int)cols.size() && hit.rowIdx >= 0 && hit.rowIdx < (int)cols[hit.colIdx].lessons.size()) {
                    const auto& row = cols[hit.colIdx].lessons[hit.rowIdx];
                    if (row.hasHomeworkId) {
                        bool newDone = !row.isDone;
                        int64_t hwId = row.homeworkId;
                        std::string ip = config_.LastKnownIp, pin = config_.Pin;
                        int port = config_.Port;
                        std::thread([this, ip, port, pin, hwId, newDone]() {
                            if (!ip.empty() && !pin.empty()) NetClient::toggle_done(ip, port, pin, hwId, newDone);
                            PostMessageW(widgetHwnd_, WM_APP_MUTATION_OK, 0, 0);
                        }).detach();
                    }
                }
                break;
            }
            case HitActionKind::LessonCard: {
                const auto& cols = wallpaper ? build_render_data(true).columns : build_render_data(false).columns;
                if (hit.colIdx >= 0 && hit.colIdx < (int)cols.size() && hit.rowIdx >= 0 && hit.rowIdx < (int)cols[hit.colIdx].lessons.size()) {
                    open_lesson_dialog(cols[hit.colIdx].lessons[hit.rowIdx], dip_rect_to_screen(hit.rect, wallpaper));
                }
                break;
            }
            default:
                if (wallpaper && calOpen_) {
                    start_cal_anim(false);
                    redraw_active();
                }
                break;
        }
    }

    void handle_wheel(bool wallpaper, float dipX, float dipY, int delta) {
        const auto& ui = wallpaper ? wallpaperUi_ : widgetUi_;
        D2D1_POINT_2F pt{ dipX, dipY };
        for (int i = (int)ui.scrolls.size() - 1; i >= 0; --i) {
            const auto& sc = ui.scrolls[i];
            if (pt.x >= sc.rect.left && pt.x <= sc.rect.right && pt.y >= sc.rect.top && pt.y <= sc.rect.bottom) {
                float step = -(delta / 120.0f) * 38.0f;
                if (sc.isCalendar) {
                    calScrollY_ += step;
                } else if (sc.colIdx >= 0) {
                    auto& vec = wallpaper ? wpScrollY_ : widgetScrollY_;
                    if (sc.colIdx < (int)vec.size()) vec[sc.colIdx] += step;
                }
                redraw_active();
                return;
            }
        }
    }

    void open_connection_dialog() {
        modalActive_ = true; mouseHook_.set_modal(true);
        ConnectionDialog dlg(d2d_, config_.Pin);
        if (dlg.run_modal()) {
            {
                std::lock_guard<std::mutex> lk(cfgSyncMtx_);
                config_.Pin = dlg.pinResult;
                if (!dlg.discoveredIp.empty()) {
                    config_.LastKnownIp = dlg.discoveredIp;
                    config_.Port = dlg.discoveredPort;
                } else {
                    config_.LastKnownIp.clear();
                }
            }
            LocalStorage::save_config(config_);
            if (HINTERNET h = longPollReq_.exchange(nullptr)) WinHttpCloseHandle(h);
            trigger_sync();
        }
        modalActive_ = false; mouseHook_.set_modal(false);
        restore_widget_if_hidden(widgetHwnd_, userHidWidget_ || config_.Mode == "Wallpaper");
    }

    void open_color_dialog(std::optional<RECT> anchor = std::nullopt) {
        modalActive_ = true; mouseHook_.set_modal(true);
        ThemeSettings saved = config_.Theme;
        ColorSettingsDialog dlg(d2d_, config_.Theme, [this](const ThemeSettings& preview) {
            config_.Theme = preview;
            redraw_active();
        });
        if (dlg.run_modal(anchor ? &*anchor : nullptr)) {
            config_.Theme = dlg.resultTheme;
            LocalStorage::save_config(config_);
        } else {
            config_.Theme = saved;
        }
        redraw_active();
        modalActive_ = false; mouseHook_.set_modal(false);
    }

    void open_add_next_hw_dialog(std::optional<RECT> anchor = std::nullopt) {
        if (config_.Pin.empty()) { open_connection_dialog(); return; }
        modalActive_ = true; mouseHook_.set_modal(true);
        HomeworkDialog dlg(d2d_, "", "", false, HomeworkDialog::HwMode::NextLesson,
                           state_ ? state_->subjects : std::vector<std::string>{});
        if (dlg.run_modal(anchor ? &*anchor : nullptr) && !dlg.subjectResult.empty()) {
            std::string ip = config_.LastKnownIp, pin = config_.Pin;
            int port = config_.Port;
            std::string subj = dlg.subjectResult, txt = dlg.homeworkResult;
            std::thread([this, ip, port, pin, subj, txt]() {
                if (!ip.empty()) NetClient::save_next_homework(ip, port, pin, subj, txt);
                PostMessageW(widgetHwnd_, WM_APP_MUTATION_OK, 0, 0);
            }).detach();
        }
        modalActive_ = false; mouseHook_.set_modal(false);
    }

    void open_add_day_note_dialog(Date date, std::optional<RECT> anchor = std::nullopt) {
        if (config_.Pin.empty()) { open_connection_dialog(); return; }
        modalActive_ = true; mouseHook_.set_modal(true);
        std::wstring title = L"Заметка • " + std::to_wstring(date.day) + L" " + month_genitive_short(date.month);
        HomeworkDialog dlg(d2d_, "", "", false, HomeworkDialog::HwMode::CustomNote,
                           state_ ? state_->subjects : std::vector<std::string>{}, title);
        if (dlg.run_modal(anchor ? &*anchor : nullptr) && !dlg.subjectResult.empty()) {
            std::string ip = config_.LastKnownIp, pin = config_.Pin;
            int port = config_.Port;
            std::string ds = date.iso(), subj = dlg.subjectResult, txt = dlg.homeworkResult;
            bool done = dlg.isDoneResult;
            if (state_.has_value()) {
                state_->homework.push_back({ 0, ds, false, 0, subj, txt, done, 0 });
                redraw_active();
            }
            std::thread([this, ip, port, pin, ds, subj, txt, done]() {
                if (!ip.empty()) NetClient::save_homework(ip, port, pin, false, 0, ds, subj, txt, done, false, 0);
                PostMessageW(widgetHwnd_, WM_APP_MUTATION_OK, 0, 0);
            }).detach();
        }
        modalActive_ = false; mouseHook_.set_modal(false);
    }

    void open_lesson_dialog(const LessonRowView& row, std::optional<RECT> anchor = std::nullopt) {
        if (config_.Pin.empty()) { open_connection_dialog(); return; }
        modalActive_ = true; mouseHook_.set_modal(true);
        HomeworkDialog dlg(d2d_, row.subjectUtf8, row.rawHwTextUtf8, row.isDone,
                           HomeworkDialog::HwMode::EditSlot, {});
        if (dlg.run_modal(anchor ? &*anchor : nullptr)) {
            std::string ip = config_.LastKnownIp, pin = config_.Pin;
            int port = config_.Port;
            bool hasId = row.hasHomeworkId, hasSlot = row.hasSlotId, done = dlg.isDoneResult;
            int64_t id = row.homeworkId, slotId = row.scheduleSlotId;
            std::string ds = row.dateStr, subj = row.subjectUtf8, txt = dlg.homeworkResult;
            // Optimistic offline cache update if phone disconnected right now
            if (state_.has_value()) {
                bool updated = false;
                for (auto& h : state_->homework) {
                    if ((hasId && h.id == id) || (h.date == ds && h.subjectName == subj)) {
                        h.text = txt;
                        h.isDone = done;
                        updated = true;
                        break;
                    }
                }
                if (!updated && !txt.empty()) {
                    state_->homework.push_back({ 0, ds, hasSlot, slotId, subj, txt, done, 0 });
                }
                redraw_active();
            }
            std::thread([this, ip, port, pin, hasId, id, ds, subj, txt, done, hasSlot, slotId]() {
                if (!ip.empty()) NetClient::save_homework(ip, port, pin, hasId, id, ds, subj, txt, done, hasSlot, slotId);
                PostMessageW(widgetHwnd_, WM_APP_MUTATION_OK, 0, 0);
            }).detach();
        }
        modalActive_ = false; mouseHook_.set_modal(false);
    }

    void apply_mode(const std::string& mode, bool save) {
        config_.Mode = (mode == "Wallpaper") ? "Wallpaper" : "Widget";
        if (save) LocalStorage::save_config(config_);

        if (config_.Mode == "Wallpaper") {
            ShowWindow(widgetHwnd_, SW_HIDE);
            if (!wallpaperHwnd_) {
                int wPx = GetSystemMetrics(SM_CXSCREEN), hPx = GetSystemMetrics(SM_CYSCREEN);
                wallpaperHwnd_ = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE, L"DnevnikWallpaperWnd",
                    L"Расписание — Обои", WS_POPUP | WS_CLIPCHILDREN, 0, 0, wPx, hPx,
                    nullptr, nullptr, hInst_, this);
                wpAttach_ = attach_as_wallpaper(wallpaperHwnd_);
                ShowWindow(wallpaperHwnd_, SW_SHOWNOACTIVATE);
                paint_wallpaper();
                mouseHook_.install(wallpaperHwnd_);
                SetTimer(wallpaperHwnd_, TIMER_HOVER, 50, nullptr);
            }
        } else {
            mouseHook_.uninstall();
            if (wallpaperHwnd_) {
                KillTimer(wallpaperHwnd_, TIMER_HOVER);
                KillTimer(wallpaperHwnd_, TIMER_ANIM);
                wallpaperRt_.Reset();
                detach_and_destroy_wallpaper(wallpaperHwnd_, wpAttach_);
                wpAttach_ = {};
            }
            calOpen_ = false;
            if (!userHidWidget_) {
                ShowWindow(widgetHwnd_, SW_SHOWNOACTIVATE);
                SetWindowPos(widgetHwnd_, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
                paint_widget();
            }
        }
    }

    void open_update_dialog(std::optional<PcAvailableUpdate> preloaded) {
        if (modalActive_) return;
        modalActive_ = true; mouseHook_.set_modal(true);
        UpdateDialog dlg(d2d_, std::move(preloaded));
        if (dlg.run_modal() && !dlg.downloadedExePath.empty()) {
            std::wstring newExe = dlg.downloadedExePath;
            cleanup_on_exit();
            if (mutex_) { CloseHandle(mutex_); mutex_ = nullptr; }
            std::string err;
            if (PcUpdater::replace_self_and_relaunch(newExe, err)) {
                modalActive_ = false;
                if (widgetHwnd_) DestroyWindow(widgetHwnd_);
                return;
            }
            mutex_ = CreateMutexW(nullptr, TRUE, L"Local\\DnevnikDesktopNativeMutex");
            if (widgetHwnd_) {
                nid_.hWnd = widgetHwnd_;
                Shell_NotifyIconW(NIM_ADD, &nid_);
            }
            apply_mode(config_.Mode, false);
            MessageBoxW(nullptr, to_wide(err).c_str(), L"Ошибка обновления", MB_OK | MB_ICONERROR);
        }
        modalActive_ = false; mouseHook_.set_modal(false);
        restore_widget_if_hidden(widgetHwnd_, userHidWidget_ || config_.Mode == "Wallpaper");
    }

    void show_tray_menu() {
        POINT pt{}; GetCursorPos(&pt);
        std::wstring updLabel = availableUpdate_.has_value()
            ? (L"Доступно обновление v" + to_wide(availableUpdate_->versionName) + L"...")
            : L"Проверить обновления...";
        std::vector<DarkMenuItem> items = {
            { CMD_MODE_WIDGET, L"Режим: Обычный виджет", config_.Mode != "Wallpaper", false, false },
            { CMD_MODE_WALLPAPER, L"Режим: Интерактивный фон", config_.Mode == "Wallpaper", false, false },
            { 0, L"", false, false, true },
            { CMD_TOGGLE_WIDGET, L"Показать / скрыть виджет", false, config_.Mode == "Wallpaper", false },
            { CMD_SYNC_NOW, L"Синхронизировать сейчас", false, false, false },
            { CMD_COLORS, L"Настройка цветов...", false, false, false },
            { CMD_CONNECT, L"Код подключения...", false, false, false },
            { CMD_CHECK_UPDATES, updLabel, false, false, false },
            { CMD_AUTOSTART, L"Автозапуск с Windows", is_autostart_enabled(), false, false },
            { 0, L"", false, false, true },
            { CMD_EXIT, L"Выход", false, false, false }
        };
        UINT cmd = DarkTrayMenu::show(widgetHwnd_, pt, items);
        switch (cmd) {
            case CMD_MODE_WIDGET: apply_mode("Widget", true); break;
            case CMD_MODE_WALLPAPER: apply_mode("Wallpaper", true); break;
            case CMD_TOGGLE_WIDGET:
                if (config_.Mode != "Wallpaper") {
                    userHidWidget_ = !userHidWidget_;
                    ShowWindow(widgetHwnd_, userHidWidget_ ? SW_HIDE : SW_SHOWNOACTIVATE);
                    if (!userHidWidget_) SetWindowPos(widgetHwnd_, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
                }
                break;
            case CMD_SYNC_NOW: trigger_sync(); break;
            case CMD_COLORS: open_color_dialog(); break;
            case CMD_CONNECT: open_connection_dialog(); break;
            case CMD_CHECK_UPDATES: open_update_dialog(availableUpdate_); break;
            case CMD_AUTOSTART: set_autostart(!is_autostart_enabled()); break;
            case CMD_EXIT:
                if (widgetHwnd_) DestroyWindow(widgetHwnd_);
                else PostQuitMessage(0);
                break;
        }
    }

    LRESULT widget_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
        switch (msg) {
            case WM_NCCALCSIZE:
                if (wp == TRUE) return 0;
                break;
            case WM_NCACTIVATE:
                return TRUE;
            case WM_GETMINMAXINFO: {
                float sc = dpi_scale(hwnd);
                auto* mmi = reinterpret_cast<MINMAXINFO*>(lp);
                mmi->ptMinTrackSize.x = (LONG)(300 * sc);
                mmi->ptMinTrackSize.y = (LONG)(260 * sc);
                return 0;
            }
            case WM_NCHITTEST: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                ScreenToClient(hwnd, &pt);
                RECT rc{}; GetClientRect(hwnd, &rc);
                const int b = 7;
                bool l = pt.x < b, r = pt.x >= rc.right - b, t = pt.y < b, bm = pt.y >= rc.bottom - b;
                if (t && l) return HTTOPLEFT; if (t && r) return HTTOPRIGHT;
                if (bm && l) return HTBOTTOMLEFT; if (bm && r) return HTBOTTOMRIGHT;
                if (l) return HTLEFT; if (r) return HTRIGHT; if (t) return HTTOP; if (bm) return HTBOTTOM;
                float sc = dpi_scale(hwnd);
                float dx = pt.x / sc, dy = pt.y / sc;
                if (dy <= widgetUi_.dragHeaderRect.bottom && hit_test_reverse(widgetUi_, dx, dy).kind == HitActionKind::None) {
                    return HTCAPTION;
                }
                return HTCLIENT;
            }
            case WM_SIZE: {
                UINT w = LOWORD(lp), h = HIWORD(lp);
                if (widgetRt_) widgetRt_->Resize(D2D1::SizeU(std::max(1u, w), std::max(1u, h)));
                float sc = dpi_scale(hwnd);
                HRGN rgn = CreateRoundRectRgn(0, 0, (int)w + 1, (int)h + 1, (int)(36 * sc), (int)(36 * sc));
                SetWindowRgn(hwnd, rgn, TRUE);
                InvalidateRect(hwnd, nullptr, FALSE);
                return 0;
            }
            case WM_WINDOWPOSCHANGED: {
                auto* pos = reinterpret_cast<WINDOWPOS*>(lp);
                if (IsWindowVisible(hwnd) && !(pos->flags & SWP_HIDEWINDOW)) {
                    float sc = dpi_scale(hwnd);
                    RECT rc{}; GetWindowRect(hwnd, &rc);
                    config_.Left = rc.left / sc;
                    config_.Top = rc.top / sc;
                    config_.Width = std::max(300.0, (rc.right - rc.left) / (double)sc);
                    config_.Height = std::max(260.0, (rc.bottom - rc.top) / (double)sc);
                    LocalStorage::save_config(config_);
                }
                break;
            }
            case WM_SYSCOMMAND:
                if ((wp & 0xFFF0) == SC_MINIMIZE) return 0;
                break;
            case WM_WINDOWPOSCHANGING: {
                auto* pos = reinterpret_cast<WINDOWPOS*>(lp);
                if ((pos->flags & SWP_NOZORDER) == 0 && pos->hwndInsertAfter != HWND_BOTTOM) {
                    pos->hwndInsertAfter = HWND_BOTTOM;
                }
                return 0;
            }
            case WM_ERASEBKGND:
                return 1;
            case WM_PAINT: {
                PAINTSTRUCT ps{}; BeginPaint(hwnd, &ps);
                paint_widget();
                EndPaint(hwnd, &ps);
                return 0;
            }
            case WM_MOUSEMOVE: {
                float sc = dpi_scale(hwnd);
                auto hit = hit_test_reverse(widgetUi_, GET_X_LPARAM(lp) / sc, GET_Y_LPARAM(lp) / sc);
                if (hit.kind != hoverKind_ || hit.colIdx != hoverCol_ || hit.rowIdx != hoverRow_ || hit.date != hoverDate_) {
                    hoverKind_ = hit.kind; hoverCol_ = hit.colIdx; hoverRow_ = hit.rowIdx; hoverDate_ = hit.date;
                    InvalidateRect(hwnd, nullptr, FALSE);
                }
                TRACKMOUSEEVENT tme{ sizeof(tme), TME_LEAVE, hwnd, 0 };
                TrackMouseEvent(&tme);
                return 0;
            }
            case WM_MOUSELEAVE:
                if (hoverKind_ != HitActionKind::None) {
                    hoverKind_ = HitActionKind::None;
                    InvalidateRect(hwnd, nullptr, FALSE);
                }
                return 0;
            case WM_LBUTTONUP: {
                float sc = dpi_scale(hwnd);
                auto hit = hit_test_reverse(widgetUi_, GET_X_LPARAM(lp) / sc, GET_Y_LPARAM(lp) / sc);
                execute_hit_action(hit, false);
                return 0;
            }
            case WM_MOUSEWHEEL: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                ScreenToClient(hwnd, &pt);
                float sc = dpi_scale(hwnd);
                handle_wheel(false, pt.x / sc, pt.y / sc, GET_WHEEL_DELTA_WPARAM(wp));
                return 0;
            }
            case WM_TIMER:
                if (wp == TIMER_ANIM) tick_animations(hwnd);
                else if (wp == TIMER_SYNC) trigger_sync();
                else if (wp == TIMER_DESKTOP_KEEP) restore_widget_if_hidden(hwnd, userHidWidget_ || config_.Mode == "Wallpaper");
                return 0;
            case WM_MEASUREITEM:
                if (DarkTrayMenu::handle_measure(lp)) return TRUE;
                break;
            case WM_DRAWITEM:
                if (DarkTrayMenu::handle_draw(lp)) return TRUE;
                break;
            case WM_APP_TRAY:
                if (LOWORD(lp) == WM_RBUTTONUP || LOWORD(lp) == WM_CONTEXTMENU) show_tray_menu();
                else if (LOWORD(lp) == WM_LBUTTONDBLCLK) {
                    if (config_.Mode != "Wallpaper") {
                        userHidWidget_ = !userHidWidget_;
                        ShowWindow(hwnd, userHidWidget_ ? SW_HIDE : SW_SHOWNOACTIVATE);
                    } else open_color_dialog();
                }
                return 0;
            case WM_APP_SYNC_DONE:
                if (lp) {
                    auto* res = reinterpret_cast<AsyncSyncResult*>(lp);
                    syncStatus_ = std::move(res->status);
                    if (res->updateIp) {
                        {
                            std::lock_guard<std::mutex> lk(cfgSyncMtx_);
                            config_.LastKnownIp = std::move(res->newIp);
                            config_.Port = res->newPort;
                        }
                        LocalStorage::save_config(config_);
                    }
                    if (res->hasState) {
                        knownPhoneVer_.store(res->state.syncVersion);
                        state_ = std::move(res->state);
                    }
                    delete res;
                }
                update_tray_tooltip();
                redraw_active();
                return 0;
            case WM_APP_MUTATION_OK:
            case WM_APP_PHONE_PUSH:
                trigger_sync();
                return 0;
            case WM_APP_UPDATE_FOUND:
                if (lp) {
                    auto* upd = reinterpret_cast<PcAvailableUpdate*>(lp);
                    availableUpdate_ = *upd;
                    delete upd;
                    if (!modalActive_ && !startupUpdatePrompted_) {
                        startupUpdatePrompted_ = true;
                        open_update_dialog(availableUpdate_);
                    }
                }
                return 0;
            case WM_CLOSE:
                DestroyWindow(hwnd);
                return 0;
            case WM_QUERYENDSESSION:
                return TRUE;
            case WM_ENDSESSION:
                if (wp) cleanup_on_exit();
                return 0;
            case WM_DESTROY:
                cleanup_on_exit();
                PostQuitMessage(0);
                return 0;
        }
        return DefWindowProcW(hwnd, msg, wp, lp);
    }

    void cleanup_on_exit() {
        pushAlive_.store(false);
        if (pushSock_ != INVALID_SOCKET) { closesocket(pushSock_); pushSock_ = INVALID_SOCKET; }
        if (HINTERNET h = longPollReq_.exchange(nullptr)) WinHttpCloseHandle(h);
        mouseHook_.uninstall();
        if (wallpaperHwnd_) {
            KillTimer(wallpaperHwnd_, TIMER_HOVER);
            KillTimer(wallpaperHwnd_, TIMER_ANIM);
            wallpaperRt_.Reset();
            detach_and_destroy_wallpaper(wallpaperHwnd_, wpAttach_);
            wpAttach_ = {};
        }
        if (nid_.hWnd) {
            Shell_NotifyIconW(NIM_DELETE, &nid_);
            nid_.hWnd = nullptr;
        }
    }

    LRESULT wallpaper_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
        switch (msg) {
            case WM_CLOSE:
                if (widgetHwnd_) DestroyWindow(widgetHwnd_);
                return 0;
            case WM_ERASEBKGND: return 1;
            case WM_PAINT: {
                PAINTSTRUCT ps{}; BeginPaint(hwnd, &ps);
                paint_wallpaper();
                EndPaint(hwnd, &ps);
                return 0;
            }
            case WM_TIMER:
                if (wp == TIMER_ANIM) tick_animations(hwnd);
                else if (wp == TIMER_HOVER && !modalActive_) {
                    POINT pt{};
                    if (GetCursorPos(&pt)) {
                        float sc = dpi_scale(hwnd);
                        POINT c = pt; ScreenToClient(hwnd, &c);
                        float dx = c.x / sc, dy = c.y / sc;
                        bool overDesk = is_point_over_desktop_shell(pt, hwnd);
                        HitTarget hit = overDesk ? hit_test_reverse(wallpaperUi_, dx, dy) : HitTarget{};
                        if (hit.kind != hoverKind_ || hit.colIdx != hoverCol_ || hit.rowIdx != hoverRow_ || hit.date != hoverDate_) {
                            hoverKind_ = hit.kind; hoverCol_ = hit.colIdx; hoverRow_ = hit.rowIdx; hoverDate_ = hit.date;
                            InvalidateRect(hwnd, nullptr, FALSE);
                        }
                    }
                }
                return 0;
            case WM_APP_HOOK_CLICK:
            case WM_LBUTTONUP: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                if (msg == WM_APP_HOOK_CLICK) ScreenToClient(hwnd, &pt);
                float sc = dpi_scale(hwnd);
                float dx = pt.x / sc, dy = pt.y / sc;
                auto hit = hit_test_reverse(wallpaperUi_, dx, dy);
                if (calOpen_ && hit.kind != HitActionKind::CalendarToggle) {
                    const auto& cb = wallpaperUi_.calendarBounds;
                    bool inCal = (dx >= cb.left && dx <= cb.right && dy >= cb.top && dy <= cb.bottom);
                    if (!inCal) {
                        start_cal_anim(false);
                        redraw_active();
                    }
                }
                execute_hit_action(hit, true);
                return 0;
            }
            case WM_APP_HOOK_WHEEL:
            case WM_MOUSEWHEEL: {
                POINT pt{ GET_X_LPARAM(lp), GET_Y_LPARAM(lp) };
                ScreenToClient(hwnd, &pt);
                float sc = dpi_scale(hwnd);
                int delta = (msg == WM_APP_HOOK_WHEEL) ? (int)wp : GET_WHEEL_DELTA_WPARAM(wp);
                handle_wheel(true, pt.x / sc, pt.y / sc, delta);
                return 0;
            }
        }
        return DefWindowProcW(hwnd, msg, wp, lp);
    }

    static LRESULT CALLBACK static_widget_proc(HWND h, UINT m, WPARAM w, LPARAM l) {
        if (m == WM_NCCREATE) {
            SetWindowLongPtrW(h, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(reinterpret_cast<CREATESTRUCTW*>(l)->lpCreateParams));
        }
        auto* self = reinterpret_cast<AppController*>(GetWindowLongPtrW(h, GWLP_USERDATA));
        return self ? self->widget_proc(h, m, w, l) : DefWindowProcW(h, m, w, l);
    }

    static LRESULT CALLBACK static_wp_proc(HWND h, UINT m, WPARAM w, LPARAM l) {
        if (m == WM_NCCREATE) {
            SetWindowLongPtrW(h, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(reinterpret_cast<CREATESTRUCTW*>(l)->lpCreateParams));
        }
        auto* self = reinterpret_cast<AppController*>(GetWindowLongPtrW(h, GWLP_USERDATA));
        return self ? self->wallpaper_proc(h, m, w, l) : DefWindowProcW(h, m, w, l);
    }

public:
    int run(HINSTANCE hInst) {
        hInst_ = hInst;
        PcUpdater::cleanup_old_exe();
        bool waitRestart = (std::wcsstr(GetCommandLineW(), L"--updated") != nullptr);
        for (int attempt = 0; attempt < (waitRestart ? 50 : 1); ++attempt) {
            mutex_ = CreateMutexW(nullptr, TRUE, L"Local\\DnevnikDesktopNativeMutex");
            if (GetLastError() != ERROR_ALREADY_EXISTS) break;
            if (mutex_) { CloseHandle(mutex_); mutex_ = nullptr; }
            if (!waitRestart) return 0;
            Sleep(100);
        }
        if (!mutex_) return 0;

        CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
        WSADATA wsa{}; WSAStartup(MAKEWORD(2, 2), &wsa);
        INITCOMMONCONTROLSEX icc{ sizeof(icc), ICC_STANDARD_CLASSES };
        InitCommonControlsEx(&icc);

        if (!d2d_.init()) return 1;
        config_ = LocalStorage::load_config();
        state_ = LocalStorage::load_cached_state();

        WNDCLASSEXW wcW{ sizeof(wcW) };
        wcW.lpfnWndProc = static_widget_proc;
        wcW.hInstance = hInst_;
        wcW.lpszClassName = L"DnevnikWidgetWnd";
        wcW.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        RegisterClassExW(&wcW);

        WNDCLASSEXW wcP{ sizeof(wcP) };
        wcP.lpfnWndProc = static_wp_proc;
        wcP.hInstance = hInst_;
        wcP.lpszClassName = L"DnevnikWallpaperWnd";
        wcP.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        RegisterClassExW(&wcP);

        UINT sysDpi = GetDpiForSystem();
        float sc = (sysDpi > 0 ? sysDpi : 96) / 96.0f;
        int wPx = (int)(config_.Width * sc), hPx = (int)(config_.Height * sc);
        int xPx = config_.Left >= 0 ? (int)(config_.Left * sc) : (GetSystemMetrics(SM_CXSCREEN) - wPx - (int)(24 * sc));
        int yPx = config_.Left >= 0 ? (int)(config_.Top * sc) : (int)(32 * sc);

        widgetHwnd_ = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE, L"DnevnikWidgetWnd",
            L"Расписание", WS_POPUP | WS_CLIPCHILDREN, xPx, yPx, wPx, hPx,
            nullptr, nullptr, hInst_, this);
        attach_widget_to_desktop_layer(widgetHwnd_);

        nid_.cbSize = sizeof(nid_);
        nid_.hWnd = widgetHwnd_;
        nid_.uID = 1;
        nid_.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
        nid_.uCallbackMessage = WM_APP_TRAY;
        nid_.hIcon = create_minimal_tray_icon();
        wcsncpy_s(nid_.szTip, L"dnevnik • Расписание 9а", _TRUNCATE);
        Shell_NotifyIconW(NIM_ADD, &nid_);

        apply_mode(config_.Mode, false);

        SetTimer(widgetHwnd_, TIMER_SYNC, 15000, nullptr);
        SetTimer(widgetHwnd_, TIMER_DESKTOP_KEEP, 400, nullptr);
        pushThread_ = std::thread([this]() { NetClient::run_push_listener(pushAlive_, widgetHwnd_, WM_APP_PHONE_PUSH, pushSock_); });
        longPollThread_ = std::thread([this]() { run_long_poll_loop(); });
        trigger_sync();

        {
            HWND notifyHwnd = widgetHwnd_;
            std::thread([notifyHwnd]() {
                for (int i = 0; i < 15; ++i) {
                    if (!IsWindow(notifyHwnd)) return;
                    Sleep(100);
                }
                auto res = PcUpdater::check_for_update();
                if (res.update.has_value() && IsWindow(notifyHwnd)) {
                    auto* upd = new PcAvailableUpdate(std::move(*res.update));
                    if (!PostMessageW(notifyHwnd, WM_APP_UPDATE_FOUND, 0, reinterpret_cast<LPARAM>(upd))) {
                        delete upd;
                    }
                }
            }).detach();
        }

        if (config_.Pin.empty()) open_connection_dialog();

        MSG msg{};
        while (GetMessageW(&msg, nullptr, 0, 0)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }

        cleanup_on_exit();
        if (pushThread_.joinable()) pushThread_.join();
        if (longPollThread_.joinable()) longPollThread_.join();

        if (nid_.hIcon) DestroyIcon(nid_.hIcon);
        WSACleanup();
        CoUninitialize();
        if (mutex_) CloseHandle(mutex_);
        return (int)msg.wParam;
    }
};

} // namespace dnevnik

int WINAPI wWinMain(HINSTANCE hInst, HINSTANCE, PWSTR, int) {
    return dnevnik::AppController{}.run(hInst);
}
