#pragma once
#define _WIN32_WINNT 0x0A00
#define WINVER 0x0A00
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <ws2tcpip.h>
#include <iphlpapi.h>
#include <windows.h>
#include <winhttp.h>
#include <shlobj.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <ctime>
#include <fstream>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

namespace dnevnik {

inline constexpr const char* PC_APP_VERSION = "1.9.6";
inline constexpr const char* GITHUB_REPO = "wisposhkaa/dnevnik";

inline std::wstring to_wide(const std::string& s) {
    if (s.empty()) return {};
    int len = MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), nullptr, 0);
    std::wstring out(len, 0);
    MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), out.data(), len);
    return out;
}

inline std::string to_utf8(const std::wstring& s) {
    if (s.empty()) return {};
    int len = WideCharToMultiByte(CP_UTF8, 0, s.data(), (int)s.size(), nullptr, 0, nullptr, nullptr);
    std::string out(len, 0);
    WideCharToMultiByte(CP_UTF8, 0, s.data(), (int)s.size(), out.data(), len, nullptr, nullptr);
    return out;
}

inline std::string trim_str(const std::string& s) {
    size_t a = 0, b = s.size();
    while (a < b && (unsigned char)s[a] <= ' ') ++a;
    while (b > a && (unsigned char)s[b - 1] <= ' ') --b;
    return s.substr(a, b - a);
}

inline std::string lower_ascii_utf8(std::string s) {
    for (char& c : s) if (c >= 'A' && c <= 'Z') c += 32;
    return s;
}

// -----------------------------------------------------------------------------
// Minimal zero-dependency JSON parser & serializer
// -----------------------------------------------------------------------------
struct JsonValue {
    enum Type { Null, Bool, Number, String, Array, Object } type = Null;
    bool b = false;
    double n = 0;
    std::string s;
    std::vector<JsonValue> arr;
    std::map<std::string, JsonValue> obj;

    const JsonValue& get(const std::string& k) const {
        static const JsonValue kNull;
        if (type != Object) return kNull;
        auto it = obj.find(k);
        return it == obj.end() ? kNull : it->second;
    }
    std::string str(const std::string& def = "") const { return type == String ? s : def; }
    int64_t i64(int64_t def = 0) const { return type == Number ? (int64_t)std::llround(n) : def; }
    double dbl(double def = 0.0) const { return type == Number ? n : def; }
    bool boolean(bool def = false) const { return type == Bool ? b : def; }
};

class JsonParser {
    const std::string& in_;
    size_t pos_ = 0;

    void skip_ws() {
        while (pos_ < in_.size() && (unsigned char)in_[pos_] <= ' ') ++pos_;
    }

    static void append_utf8(std::string& out, uint32_t cp) {
        if (cp <= 0x7F) { out.push_back((char)cp); }
        else if (cp <= 0x7FF) {
            out.push_back((char)(0xC0 | (cp >> 6)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            out.push_back((char)(0xE0 | (cp >> 12)));
            out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        } else {
            out.push_back((char)(0xF0 | (cp >> 18)));
            out.push_back((char)(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        }
    }

    uint32_t read_hex4() {
        uint32_t v = 0;
        for (int i = 0; i < 4 && pos_ < in_.size(); ++i) {
            char c = in_[pos_++];
            v <<= 4;
            if (c >= '0' && c <= '9') v |= (c - '0');
            else if (c >= 'a' && c <= 'f') v |= (c - 'a' + 10);
            else if (c >= 'A' && c <= 'F') v |= (c - 'A' + 10);
        }
        return v;
    }

    std::string parse_string() {
        ++pos_; // skip '"'
        std::string out;
        while (pos_ < in_.size()) {
            char c = in_[pos_++];
            if (c == '"') break;
            if (c == '\\' && pos_ < in_.size()) {
                char e = in_[pos_++];
                switch (e) {
                    case '"': case '\\': case '/': out.push_back(e); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'u': {
                        uint32_t cp = read_hex4();
                        if (cp >= 0xD800 && cp <= 0xDBFF && pos_ + 1 < in_.size() && in_[pos_] == '\\' && in_[pos_ + 1] == 'u') {
                            pos_ += 2;
                            uint32_t lo = read_hex4();
                            cp = 0x10000 + (((cp - 0xD800) << 10) | (lo - 0xDC00));
                        }
                        append_utf8(out, cp);
                        break;
                    }
                    default: out.push_back(e); break;
                }
            } else {
                out.push_back(c);
            }
        }
        return out;
    }

public:
    explicit JsonParser(const std::string& s) : in_(s) {}

    JsonValue parse() {
        skip_ws();
        if (pos_ >= in_.size()) return {};
        char c = in_[pos_];
        if (c == '"') {
            JsonValue v; v.type = JsonValue::String; v.s = parse_string(); return v;
        }
        if (c == '{') {
            ++pos_;
            JsonValue v; v.type = JsonValue::Object;
            skip_ws();
            if (pos_ < in_.size() && in_[pos_] == '}') { ++pos_; return v; }
            while (pos_ < in_.size()) {
                skip_ws();
                if (pos_ >= in_.size() || in_[pos_] != '"') break;
                std::string k = parse_string();
                skip_ws();
                if (pos_ < in_.size() && in_[pos_] == ':') ++pos_;
                v.obj[std::move(k)] = parse();
                skip_ws();
                if (pos_ < in_.size() && in_[pos_] == ',') { ++pos_; continue; }
                if (pos_ < in_.size() && in_[pos_] == '}') { ++pos_; break; }
                break;
            }
            return v;
        }
        if (c == '[') {
            ++pos_;
            JsonValue v; v.type = JsonValue::Array;
            skip_ws();
            if (pos_ < in_.size() && in_[pos_] == ']') { ++pos_; return v; }
            while (pos_ < in_.size()) {
                v.arr.push_back(parse());
                skip_ws();
                if (pos_ < in_.size() && in_[pos_] == ',') { ++pos_; continue; }
                if (pos_ < in_.size() && in_[pos_] == ']') { ++pos_; break; }
                break;
            }
            return v;
        }
        if (in_.compare(pos_, 4, "true") == 0) { pos_ += 4; JsonValue v; v.type = JsonValue::Bool; v.b = true; return v; }
        if (in_.compare(pos_, 5, "false") == 0) { pos_ += 5; JsonValue v; v.type = JsonValue::Bool; v.b = false; return v; }
        if (in_.compare(pos_, 4, "null") == 0) { pos_ += 4; return {}; }
        char* endp = nullptr;
        double d = std::strtod(in_.c_str() + pos_, &endp);
        if (endp != in_.c_str() + pos_) {
            pos_ = (size_t)(endp - in_.c_str());
            JsonValue v; v.type = JsonValue::Number; v.n = d; return v;
        }
        return {};
    }
};

inline std::string json_quote(const std::string& s) {
    std::string out = "\"";
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back((char)c);
                }
        }
    }
    out.push_back('"');
    return out;
}

// -----------------------------------------------------------------------------
// Civil Date helpers (Howard Hinnant algorithm, zero locale headaches)
// -----------------------------------------------------------------------------
struct Date {
    int year = 2026;
    int month = 1;
    int day = 1;

    int64_t to_days() const {
        int y = year - (month <= 2);
        int era = (y >= 0 ? y : y - 399) / 400;
        int yoe = y - era * 400;
        int doy = (153 * (month + (month > 2 ? -3 : 9)) + 2) / 5 + day - 1;
        int doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return (int64_t)era * 146097 + doe - 719468;
    }

    static Date from_days(int64_t z) {
        z += 719468;
        int64_t era = (z >= 0 ? z : z - 146096) / 146097;
        int64_t doe = z - era * 146097;
        int64_t yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        int64_t y = yoe + era * 400;
        int64_t doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        int64_t mp = (5 * doy + 2) / 153;
        int d = (int)(doy - (153 * mp + 2) / 5 + 1);
        int m = (int)(mp + (mp < 10 ? 3 : -9));
        return Date{ (int)(y + (m <= 2)), m, d };
    }

    // 1 = Mon .. 7 = Sun
    int weekday() const {
        int64_t d = to_days();
        int w = (int)((d + 3) % 7);
        if (w < 0) w += 7;
        return w + 1;
    }

    Date add_days(int n) const { return from_days(to_days() + n); }
    Date add_months(int dm) const {
        int total = (year * 12 + (month - 1)) + dm;
        int ny = total >= 0 ? total / 12 : (total - 11) / 12;
        int nm = total - ny * 12 + 1;
        return Date{ ny, nm, 1 };
    }

    static int days_in_month(int y, int m) {
        static const int kDays[] = {31,28,31,30,31,30,31,31,30,31,30,31};
        if (m == 2 && ((y % 4 == 0 && y % 100 != 0) || (y % 400 == 0))) return 29;
        return kDays[std::clamp(m - 1, 0, 11)];
    }

    std::string iso() const {
        char buf[16];
        std::snprintf(buf, sizeof(buf), "%04d-%02d-%02d", year, month, day);
        return buf;
    }

    static Date parse_iso(const std::string& s) {
        Date d = today();
        if (s.size() >= 10) {
            std::sscanf(s.c_str(), "%d-%d-%d", &d.year, &d.month, &d.day);
        }
        return d;
    }

    static Date today() {
        SYSTEMTIME st{};
        GetLocalTime(&st);
        return { st.wYear, st.wMonth, st.wDay };
    }

    static Date ensure_school_day(Date d) {
        return d.weekday() == 7 ? d.add_days(1) : d;
    }

    // Default startup date is ALWAYS Завтра (tomorrow, skipping Sunday -> Monday)
    static Date tomorrow_school_day() {
        return ensure_school_day(today().add_days(1));
    }

    Date week_monday() const {
        Date d = ensure_school_day(*this);
        return d.add_days(-(d.weekday() - 1));
    }

    Date step_school_days(int delta) const {
        int dir = delta >= 0 ? 1 : -1;
        int count = std::abs(delta);
        Date cur = ensure_school_day(*this);
        for (int i = 0; i < count; ++i) {
            cur = cur.add_days(dir);
            while (cur.weekday() == 7) cur = cur.add_days(dir);
        }
        return cur;
    }

    bool operator==(const Date& o) const { return year == o.year && month == o.month && day == o.day; }
    bool operator!=(const Date& o) const { return !(*this == o); }
    bool operator<(const Date& o) const { return to_days() < o.to_days(); }
    bool operator>(const Date& o) const { return to_days() > o.to_days(); }
    bool operator<=(const Date& o) const { return to_days() <= o.to_days(); }
    bool operator>=(const Date& o) const { return to_days() >= o.to_days(); }
};

inline const wchar_t* short_day_name(int dow) {
    static const wchar_t* names[] = {L"Пн", L"Вт", L"Ср", L"Чт", L"Пт", L"Сб", L"Вс"};
    return names[std::clamp(dow - 1, 0, 6)];
}

inline const wchar_t* full_day_name(int dow) {
    static const wchar_t* names[] = {L"Понедельник", L"Вторник", L"Среда", L"Четверг", L"Пятница", L"Суббота", L"Воскресенье"};
    return names[std::clamp(dow - 1, 0, 6)];
}

inline const wchar_t* month_genitive_short(int m) {
    static const wchar_t* names[] = {L"янв", L"фев", L"мар", L"апр", L"май", L"июн", L"июл", L"авг", L"сен", L"окт", L"ноя", L"дек"};
    return names[std::clamp(m - 1, 0, 11)];
}

inline const wchar_t* month_genitive_full(int m) {
    static const wchar_t* names[] = {L"января", L"февраля", L"марта", L"апреля", L"мая", L"июня", L"июля", L"августа", L"сентября", L"октября", L"ноября", L"декабря"};
    return names[std::clamp(m - 1, 0, 11)];
}

inline const wchar_t* month_nominative(int m) {
    static const wchar_t* names[] = {L"Январь", L"Февраль", L"Март", L"Апрель", L"Май", L"Июнь", L"Июль", L"Август", L"Сентябрь", L"Октябрь", L"Ноябрь", L"Декабрь"};
    return names[std::clamp(m - 1, 0, 11)];
}

// -----------------------------------------------------------------------------
// Models & Config
// -----------------------------------------------------------------------------
struct ThemeSettings {
    std::string WallpaperBg = "#111215";
    std::string WindowBg = "#1C1E22";
    std::string CardBg = "#16181C";
    std::string SurfaceAltBg = "#25282E";
    std::string BorderColor = "#30333A";
    std::string TextPrimary = "#F5F5F7";
    std::string TextSecondary = "#8E929B";
    std::string AccentBg = "#F5F5F7";
    std::string AccentFg = "#14161A";
};

inline uint32_t parse_hex_rgb(const std::string& hex, uint32_t fallback) {
    std::string t = trim_str(hex);
    if (!t.empty() && t[0] == '#') t.erase(0, 1);
    if (t.size() == 8) t = t.substr(2);
    if (t.size() != 6) return fallback;
    char* end = nullptr;
    uint32_t v = (uint32_t)std::strtoul(t.c_str(), &end, 16);
    return (end && *end == 0) ? v : fallback;
}

inline std::string rgb_to_hex(uint32_t rgb) {
    char buf[16];
    std::snprintf(buf, sizeof(buf), "#%06X", rgb & 0xFFFFFF);
    return buf;
}

struct WidgetConfig {
    std::string LastKnownIp;
    int Port = 8765;
    std::string Pin;
    std::string Mode = "Widget"; // "Widget" | "Wallpaper"
    double Left = -1;
    double Top = 40;
    double Width = 340;
    double Height = 480;
    ThemeSettings Theme;
};

struct BaseSlotDto {
    int64_t id = 0;
    int dayOfWeek = 1;
    int lessonNumber = 1;
    std::string startTime;
    std::string endTime;
    std::string subjectName;
    std::string room;
};

struct OverrideSlotDto {
    std::string date;
    int lessonNumber = 1;
    std::string startTime;
    std::string endTime;
    std::string subjectName;
    std::string room;
};

struct OverrideMetaDto {
    std::string date;
    bool isIncomplete = false;
};

struct HomeworkDto {
    int64_t id = 0;
    std::string date;
    bool hasSlotId = false;
    int64_t scheduleSlotId = 0;
    std::string subjectName;
    std::string text;
    bool isDone = false;
    int photoCount = 0;
};

struct SyncState {
    int64_t syncVersion = 0;
    std::string today;
    std::string device;
    std::vector<std::string> subjects;
    std::vector<BaseSlotDto> baseSchedule;
    std::vector<OverrideSlotDto> overrides;
    std::vector<OverrideMetaDto> overrideMeta;
    std::vector<HomeworkDto> homework;
};

struct LessonRowView {
    std::wstring numberLabel;
    std::wstring subjectName;
    std::string subjectUtf8;
    std::wstring metaLine;
    std::wstring homeworkText;
    std::string rawHwTextUtf8;
    bool hasHomework = false;
    bool isDone = false;
    bool isCurrentLesson = false;
    bool hasHomeworkId = false;
    int64_t homeworkId = 0;
    bool hasSlotId = false;
    int64_t scheduleSlotId = 0;
    std::string dateStr;
};

struct DayColumnView {
    Date date;
    std::wstring dateTitle;
    bool isToday = false;
    bool isOverridden = false;
    bool isIncomplete = false;
    std::vector<LessonRowView> lessons;
};

struct WeekStripDay {
    Date date;
    std::wstring shortName;
    std::wstring dayNum;
    bool isSelected = false;
    bool isToday = false;
};

inline std::optional<SyncState> parse_sync_state(const std::string& json_str) {
    if (json_str.empty()) return std::nullopt;
    JsonValue root = JsonParser(json_str).parse();
    if (root.type != JsonValue::Object) return std::nullopt;
    SyncState st;
    st.syncVersion = root.get("syncVersion").i64(0);
    st.today = root.get("today").str();
    st.device = root.get("device").str();
    for (const auto& s : root.get("subjects").arr) {
        if (s.type == JsonValue::String) st.subjects.push_back(s.s);
    }
    for (const auto& item : root.get("baseSchedule").arr) {
        BaseSlotDto b;
        b.id = item.get("id").i64();
        b.dayOfWeek = (int)item.get("dayOfWeek").i64(1);
        b.lessonNumber = (int)item.get("lessonNumber").i64(1);
        b.startTime = item.get("startTime").str();
        b.endTime = item.get("endTime").str();
        b.subjectName = item.get("subjectName").str();
        b.room = item.get("room").str("—");
        st.baseSchedule.push_back(std::move(b));
    }
    for (const auto& item : root.get("overrides").arr) {
        OverrideSlotDto o;
        o.date = item.get("date").str();
        o.lessonNumber = (int)item.get("lessonNumber").i64(1);
        o.startTime = item.get("startTime").str();
        o.endTime = item.get("endTime").str();
        o.subjectName = item.get("subjectName").str();
        o.room = item.get("room").str("—");
        st.overrides.push_back(std::move(o));
    }
    for (const auto& item : root.get("overrideMeta").arr) {
        OverrideMetaDto m;
        m.date = item.get("date").str();
        m.isIncomplete = item.get("isIncomplete").boolean();
        st.overrideMeta.push_back(std::move(m));
    }
    for (const auto& item : root.get("homework").arr) {
        HomeworkDto h;
        h.id = item.get("id").i64();
        h.date = item.get("date").str();
        const auto& slotV = item.get("scheduleSlotId");
        if (slotV.type == JsonValue::Number) {
            h.hasSlotId = true;
            h.scheduleSlotId = slotV.i64();
        }
        h.subjectName = item.get("subjectName").str();
        h.text = item.get("text").str();
        h.isDone = item.get("isDone").boolean();
        h.photoCount = (int)item.get("photos").arr.size();
        st.homework.push_back(std::move(h));
    }
    return st;
}

// -----------------------------------------------------------------------------
// Local storage (%APPDATA%\DnevnikWidget)
// -----------------------------------------------------------------------------
class LocalStorage {
    static std::wstring app_dir() {
        PWSTR path = nullptr;
        std::wstring res;
        if (SUCCEEDED(SHGetKnownFolderPath(FOLDERID_RoamingAppData, 0, nullptr, &path))) {
            res = std::wstring(path) + L"\\DnevnikWidget";
            CoTaskMemFree(path);
        }
        return res;
    }

    static std::string read_file(const std::wstring& p) {
        std::ifstream f(p.c_str(), std::ios::binary);
        if (!f) return {};
        std::ostringstream ss;
        ss << f.rdbuf();
        return ss.str();
    }

    static void write_file(const std::wstring& p, const std::string& data) {
        CreateDirectoryW(app_dir().c_str(), nullptr);
        std::ofstream f(p.c_str(), std::ios::binary | std::ios::trunc);
        if (f) f.write(data.data(), (std::streamsize)data.size());
    }

public:
    static WidgetConfig load_config() {
        WidgetConfig cfg;
        std::string txt = read_file(app_dir() + L"\\config.json");
        if (txt.empty()) return cfg;
        JsonValue root = JsonParser(txt).parse();
        if (root.type != JsonValue::Object) return cfg;
        cfg.LastKnownIp = root.get("LastKnownIp").str();
        cfg.Port = (int)root.get("Port").i64(8765);
        cfg.Pin = root.get("Pin").str();
        cfg.Mode = root.get("Mode").str("Widget");
        cfg.Left = root.get("Left").dbl(-1);
        cfg.Top = root.get("Top").dbl(40);
        cfg.Width = std::max(300.0, root.get("Width").dbl(340));
        cfg.Height = std::max(260.0, root.get("Height").dbl(480));
        const auto& th = root.get("Theme");
        if (th.type == JsonValue::Object) {
            cfg.Theme.WallpaperBg = th.get("WallpaperBg").str(cfg.Theme.WallpaperBg);
            cfg.Theme.WindowBg = th.get("WindowBg").str(cfg.Theme.WindowBg);
            cfg.Theme.CardBg = th.get("CardBg").str(cfg.Theme.CardBg);
            cfg.Theme.SurfaceAltBg = th.get("SurfaceAltBg").str(cfg.Theme.SurfaceAltBg);
            cfg.Theme.BorderColor = th.get("BorderColor").str(cfg.Theme.BorderColor);
            cfg.Theme.TextPrimary = th.get("TextPrimary").str(cfg.Theme.TextPrimary);
            cfg.Theme.TextSecondary = th.get("TextSecondary").str(cfg.Theme.TextSecondary);
            cfg.Theme.AccentBg = th.get("AccentBg").str(cfg.Theme.AccentBg);
            cfg.Theme.AccentFg = th.get("AccentFg").str(cfg.Theme.AccentFg);
        }
        return cfg;
    }

    static void save_config(const WidgetConfig& cfg) {
        std::ostringstream os;
        os << "{\n"
           << "  \"LastKnownIp\": " << (cfg.LastKnownIp.empty() ? "null" : json_quote(cfg.LastKnownIp)) << ",\n"
           << "  \"Port\": " << cfg.Port << ",\n"
           << "  \"Pin\": " << json_quote(cfg.Pin) << ",\n"
           << "  \"Mode\": " << json_quote(cfg.Mode) << ",\n"
           << "  \"Left\": " << cfg.Left << ",\n"
           << "  \"Top\": " << cfg.Top << ",\n"
           << "  \"Width\": " << cfg.Width << ",\n"
           << "  \"Height\": " << cfg.Height << ",\n"
           << "  \"Theme\": {\n"
           << "    \"WallpaperBg\": " << json_quote(cfg.Theme.WallpaperBg) << ",\n"
           << "    \"WindowBg\": " << json_quote(cfg.Theme.WindowBg) << ",\n"
           << "    \"CardBg\": " << json_quote(cfg.Theme.CardBg) << ",\n"
           << "    \"SurfaceAltBg\": " << json_quote(cfg.Theme.SurfaceAltBg) << ",\n"
           << "    \"BorderColor\": " << json_quote(cfg.Theme.BorderColor) << ",\n"
           << "    \"TextPrimary\": " << json_quote(cfg.Theme.TextPrimary) << ",\n"
           << "    \"TextSecondary\": " << json_quote(cfg.Theme.TextSecondary) << ",\n"
           << "    \"AccentBg\": " << json_quote(cfg.Theme.AccentBg) << ",\n"
           << "    \"AccentFg\": " << json_quote(cfg.Theme.AccentFg) << "\n"
           << "  }\n}";
        write_file(app_dir() + L"\\config.json", os.str());
    }

    static std::optional<SyncState> load_cached_state() {
        return parse_sync_state(read_file(app_dir() + L"\\cache.json"));
    }

    static void save_cached_raw(const std::string& raw_json) {
        write_file(app_dir() + L"\\cache.json", raw_json);
    }
};

// -----------------------------------------------------------------------------
// Schedule Builder (Zero dots, Mon-Sat rules, Tomorrow default)
// -----------------------------------------------------------------------------
class ScheduleBuilder {
    static int parse_minutes(const std::string& t) {
        int h = 0, m = 0;
        std::string clean = t;
        for (char& c : clean) if (c == '.') c = ':';
        if (std::sscanf(clean.c_str(), "%d:%d", &h, &m) == 2) return h * 60 + m;
        return -1;
    }

    static std::wstring format_room(const std::string& room) {
        std::string r = trim_str(room);
        if (r.empty() || r == "—") return L"каб. —";
        if (r[0] >= '0' && r[0] <= '9') return L"каб. " + to_wide(r);
        return to_wide(r);
    }

    static std::wstring format_hw(const HomeworkDto& h) {
        std::string t = trim_str(h.text);
        if (!t.empty() && h.photoCount > 0) return to_wide(t) + L"  [Фото: " + std::to_wstring(h.photoCount) + L"]";
        if (h.photoCount > 0) return L"[Фото: " + std::to_wstring(h.photoCount) + L"]";
        return to_wide(t);
    }

    static std::optional<HomeworkDto> pop_hw(std::vector<HomeworkDto>& rem, bool hasSlot, int64_t slotId, const std::string& subj) {
        if (hasSlot) {
            for (size_t i = 0; i < rem.size(); ++i) {
                if (rem[i].hasSlotId && rem[i].scheduleSlotId == slotId) {
                    HomeworkDto out = rem[i];
                    rem.erase(rem.begin() + i);
                    return out;
                }
            }
        }
        std::wstring target = to_wide(trim_str(subj));
        for (size_t i = 0; i < rem.size(); ++i) {
            std::wstring cur = to_wide(trim_str(rem[i].subjectName));
            if (_wcsicmp(cur.c_str(), target.c_str()) == 0) {
                HomeworkDto out = rem[i];
                rem.erase(rem.begin() + i);
                return out;
            }
        }
        return std::nullopt;
    }

    static LessonRowView make_row(const std::wstring& num, const std::string& subj, const std::string& start, const std::string& end,
                                  const std::string& room, const std::optional<HomeworkDto>& hw, bool hasSlot, int64_t slotId,
                                  const std::string& dateStr, bool isToday, int nowMins) {
        LessonRowView row;
        row.numberLabel = num;
        row.subjectName = to_wide(subj);
        row.subjectUtf8 = subj;
        row.metaLine = to_wide(start) + L" – " + to_wide(end) + L" • " + format_room(room);
        row.dateStr = dateStr;
        row.hasSlotId = hasSlot;
        row.scheduleSlotId = slotId;
        if (hw.has_value()) {
            row.hasHomeworkId = true;
            row.homeworkId = hw->id;
            row.isDone = hw->isDone;
            row.rawHwTextUtf8 = hw->text;
            row.homeworkText = format_hw(*hw);
            row.hasHomework = !trim_str(hw->text).empty() || hw->photoCount > 0;
        }
        if (isToday) {
            int sm = parse_minutes(start), em = parse_minutes(end);
            if (sm >= 0 && em >= 0 && nowMins >= sm && nowMins < em) row.isCurrentLesson = true;
        }
        return row;
    }

public:
    static std::vector<Date> compute_visible_dates(Date selected, int count) {
        Date safe = Date::ensure_school_day(selected);
        int clamped = std::clamp(count, 1, 6);
        if (clamped >= 6) {
            Date mon = safe.week_monday();
            std::vector<Date> res;
            for (int i = 0; i < 6; ++i) res.push_back(mon.add_days(i));
            return res;
        }
        if (clamped == 1) return { safe };
        int leftOffset = (clamped - 1) / 2;
        Date cur = safe.step_school_days(-leftOffset);
        std::vector<Date> res;
        for (int i = 0; i < clamped; ++i) {
            while (cur.weekday() == 7) cur = cur.add_days(1);
            res.push_back(cur);
            cur = cur.add_days(1);
        }
        return res;
    }

    static std::vector<WeekStripDay> build_week_strip(Date selected) {
        Date safe = Date::ensure_school_day(selected);
        Date mon = safe.week_monday();
        Date today = Date::today();
        std::vector<WeekStripDay> res;
        for (int i = 0; i < 6; ++i) {
            Date d = mon.add_days(i);
            res.push_back(WeekStripDay{
                d,
                short_day_name(i + 1),
                std::to_wstring(d.day),
                d == safe,
                d == today
            });
        }
        return res;
    }

    static DayColumnView build_day_column(const SyncState& state, Date date) {
        DayColumnView col;
        col.date = date;
        Date today = Date::today();
        col.isToday = (date == today);

        SYSTEMTIME st{};
        GetLocalTime(&st);
        int nowMins = st.wHour * 60 + st.wMinute;

        col.dateTitle = std::wstring(full_day_name(date.weekday())) + L", " + std::to_wstring(date.day) + L" " + month_genitive_short(date.month);

        std::string ds = date.iso();
        int dow = date.weekday() == 7 ? 1 : date.weekday();

        for (const auto& m : state.overrideMeta) {
            if (m.date == ds) {
                col.isOverridden = true;
                col.isIncomplete = m.isIncomplete;
            }
        }
        std::vector<OverrideSlotDto> dayOv;
        for (const auto& o : state.overrides) {
            if (o.date == ds) dayOv.push_back(o);
        }
        std::sort(dayOv.begin(), dayOv.end(), [](const auto& a, const auto& b) { return a.lessonNumber < b.lessonNumber; });
        if (!dayOv.empty()) col.isOverridden = true;

        std::vector<HomeworkDto> remHw;
        for (const auto& h : state.homework) {
            if (h.date == ds) remHw.push_back(h);
        }

        if (col.isOverridden) {
            for (const auto& ov : dayOv) {
                auto hw = pop_hw(remHw, false, 0, ov.subjectName);
                col.lessons.push_back(make_row(std::to_wstring(ov.lessonNumber) + L".", ov.subjectName, ov.startTime, ov.endTime, ov.room, hw, false, 0, ds, col.isToday, nowMins));
            }
        } else {
            std::vector<BaseSlotDto> slots;
            for (const auto& s : state.baseSchedule) {
                if (s.dayOfWeek == dow) slots.push_back(s);
            }
            std::sort(slots.begin(), slots.end(), [](const auto& a, const auto& b) { return a.lessonNumber < b.lessonNumber; });
            for (const auto& s : slots) {
                auto hw = pop_hw(remHw, true, s.id, s.subjectName);
                col.lessons.push_back(make_row(std::to_wstring(s.lessonNumber) + L".", s.subjectName, s.startTime, s.endTime, s.room, hw, true, s.id, ds, col.isToday, nowMins));
            }
        }

        for (const auto& extra : remHw) {
            if (trim_str(extra.text).empty() && extra.photoCount == 0) continue;
            LessonRowView r;
            r.numberLabel = L"+";
            r.subjectName = to_wide(extra.subjectName);
            r.subjectUtf8 = extra.subjectName;
            r.metaLine = L"Дополнительно";
            r.rawHwTextUtf8 = extra.text;
            r.homeworkText = format_hw(extra);
            r.hasHomework = true;
            r.isDone = extra.isDone;
            r.hasHomeworkId = true;
            r.homeworkId = extra.id;
            r.dateStr = ds;
            col.lessons.push_back(std::move(r));
        }
        return col;
    }

    static std::wstring format_week_range(Date any_in_week, bool full_month) {
        Date mon = any_in_week.week_monday();
        Date sat = mon.add_days(5);
        if (mon.month == sat.month) {
            return std::to_wstring(mon.day) + L" – " + std::to_wstring(sat.day) + L" " +
                   (full_month ? month_genitive_full(sat.month) : month_genitive_short(sat.month)) + L" " + std::to_wstring(sat.year);
        }
        return std::to_wstring(mon.day) + L" " + month_genitive_short(mon.month) + L" – " +
               std::to_wstring(sat.day) + L" " + month_genitive_short(sat.month) + L" " + std::to_wstring(sat.year);
    }
};

// -----------------------------------------------------------------------------
// Zero-IP WinHTTP + UDP Physical-NIC Sync Client
// -----------------------------------------------------------------------------
class NetClient {
    struct LanInfo {
        uint32_t localIp = 0; // host byte order
        uint32_t mask = 0;
        uint32_t broadcast = 0;
    };

    static bool is_excluded_adapter(const std::wstring& name, const std::wstring& desc) {
        std::string joined = lower_ascii_utf8(to_utf8(name + L" " + desc));
        static const char* kBad[] = {"vpn","wireguard","wintun","tap","tun","openvpn","tailscale","zerotier","virtual","vmware","vbox","hyper-v","loopback","radmin","hamachi"};
        for (const char* b : kBad) if (joined.find(b) != std::string::npos) return true;
        return false;
    }

    static std::vector<LanInfo> get_physical_lans() {
        std::vector<LanInfo> out;
        ULONG sz = 16384;
        std::vector<uint8_t> buf(sz);
        auto* addrs = reinterpret_cast<PIP_ADAPTER_ADDRESSES>(buf.data());
        if (GetAdaptersAddresses(AF_INET, GAA_FLAG_INCLUDE_PREFIX, nullptr, addrs, &sz) == ERROR_BUFFER_OVERFLOW) {
            buf.resize(sz);
            addrs = reinterpret_cast<PIP_ADAPTER_ADDRESSES>(buf.data());
        }
        if (GetAdaptersAddresses(AF_INET, GAA_FLAG_INCLUDE_PREFIX, nullptr, addrs, &sz) != NO_ERROR) return out;
        for (auto* a = addrs; a; a = a->Next) {
            if (a->OperStatus != IfOperStatusUp) continue;
            if (a->IfType == IF_TYPE_SOFTWARE_LOOPBACK || a->IfType == IF_TYPE_TUNNEL) continue;
            if (is_excluded_adapter(a->FriendlyName ? a->FriendlyName : L"", a->Description ? a->Description : L"")) continue;
            for (auto* ua = a->FirstUnicastAddress; ua; ua = ua->Next) {
                if (ua->Address.lpSockaddr->sa_family != AF_INET) continue;
                auto* sin = reinterpret_cast<sockaddr_in*>(ua->Address.lpSockaddr);
                uint32_t ip = ntohl(sin->sin_addr.s_addr);
                uint32_t prefix = ua->OnLinkPrefixLength;
                uint32_t mask = prefix == 0 ? 0 : (0xFFFFFFFFu << (32 - std::min(32u, prefix)));
                out.push_back(LanInfo{ ip, mask, ip | (~mask) });
            }
        }
        return out;
    }

    struct HttpRes { int status = 0; std::string body; };

    static HttpRes winhttp_req(const std::string& ip, int port, const wchar_t* method, const std::wstring& path,
                               const std::string& pin, const std::string& body, int timeout_ms) {
        HttpRes r;
        HINTERNET ses = WinHttpOpen(L"dnevnik-pc/1.6", WINHTTP_ACCESS_TYPE_NO_PROXY, nullptr, nullptr, 0);
        if (!ses) return r;
        WinHttpSetTimeouts(ses, timeout_ms, timeout_ms, timeout_ms, timeout_ms);
        HINTERNET con = WinHttpConnect(ses, to_wide(ip).c_str(), (INTERNET_PORT)port, 0);
        if (!con) { WinHttpCloseHandle(ses); return r; }
        HINTERNET req = WinHttpOpenRequest(con, method, path.c_str(), nullptr, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, 0);
        if (!req) { WinHttpCloseHandle(con); WinHttpCloseHandle(ses); return r; }
        std::wstring hdr = L"X-Sync-Pin: " + to_wide(pin) + L"\r\nContent-Type: application/json\r\n";
        BOOL ok = WinHttpSendRequest(req, hdr.c_str(), (DWORD)hdr.size(),
            body.empty() ? WINHTTP_NO_REQUEST_DATA : (LPVOID)body.data(), (DWORD)body.size(), (DWORD)body.size(), 0);
        if (ok && WinHttpReceiveResponse(req, nullptr)) {
            DWORD status = 0, stSz = sizeof(status);
            WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &status, &stSz, nullptr);
            r.status = (int)status;
            DWORD avail = 0;
            while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
                std::string chunk(avail, 0);
                DWORD read = 0;
                if (WinHttpReadData(req, chunk.data(), avail, &read) && read > 0) {
                    r.body.append(chunk.data(), read);
                } else break;
            }
        }
        WinHttpCloseHandle(req);
        WinHttpCloseHandle(con);
        WinHttpCloseHandle(ses);
        return r;
    }

public:
    struct Discovered { std::string ip; int port = 8765; std::string device; };

    static std::optional<Discovered> discover_phone() {
        auto lans = get_physical_lans();
        SOCKET sock = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
        if (sock != INVALID_SOCKET) {
            BOOL yes = TRUE;
            setsockopt(sock, SOL_SOCKET, SO_BROADCAST, (const char*)&yes, sizeof(yes));
            DWORD tv = 650;
            setsockopt(sock, SOL_SOCKET, SO_RCVTIMEO, (const char*)&tv, sizeof(tv));
            const char* msg = "DNEVNIK_DISCOVER";
            auto send_bcast = [&](uint32_t addrHost) {
                sockaddr_in dst{};
                dst.sin_family = AF_INET;
                dst.sin_port = htons(8766); // Matches Android WifiSyncServer.DISCOVERY_PORT
                dst.sin_addr.s_addr = htonl(addrHost);
                sendto(sock, msg, (int)std::strlen(msg), 0, (sockaddr*)&dst, sizeof(dst));
            };
            send_bcast(0xFFFFFFFFu);
            for (const auto& l : lans) send_bcast(l.broadcast);

            char buf[1024]{};
            sockaddr_in from{};
            int fromLen = sizeof(from);
            int n = recvfrom(sock, buf, sizeof(buf) - 1, 0, (sockaddr*)&from, &fromLen);
            if (n > 0) {
                buf[n] = 0;
                std::string reply(buf);
                // Format from Android: "DNEVNIK_HERE|<port>|<device>|<lanIp>"
                if (reply.rfind("DNEVNIK_HERE|", 0) == 0) {
                    std::vector<std::string> parts;
                    std::stringstream ss(reply);
                    std::string seg;
                    while (std::getline(ss, seg, '|')) parts.push_back(seg);
                    int port = parts.size() >= 2 ? std::max(1, std::atoi(parts[1].c_str())) : 8765;
                    std::string dev = parts.size() >= 3 ? parts[2] : "Android";
                    char ipbuf[32]{};
                    inet_ntop(AF_INET, &from.sin_addr, ipbuf, sizeof(ipbuf));
                    std::string chosenIp = (parts.size() >= 4 && !parts[3].empty()) ? parts[3] : std::string(ipbuf);
                    closesocket(sock);
                    return Discovered{ chosenIp, port, dev };
                }
            }
            closesocket(sock);
        }

        // Parallel /24 fallback if UDP broadcast filtered by router
        std::vector<std::string> candidates;
        for (const auto& l : lans) {
            uint32_t base = l.localIp & 0xFFFFFF00u;
            uint32_t selfLast = l.localIp & 0xFFu;
            for (uint32_t host = 1; host <= 254; ++host) {
                if (host == selfLast) continue;
                struct in_addr a{};
                a.S_un.S_addr = htonl(base | host);
                char ipbuf[32]{};
                inet_ntop(AF_INET, &a, ipbuf, sizeof(ipbuf));
                candidates.emplace_back(ipbuf);
            }
        }
        if (candidates.empty()) return std::nullopt;

        std::atomic<size_t> nextIdx{0};
        std::atomic<bool> foundFlag{false};
        std::mutex mtx;
        std::optional<Discovered> result;

        int threads = std::min<int>(20, (int)candidates.size());
        std::vector<std::thread> pool;
        for (int t = 0; t < threads; ++t) {
            pool.emplace_back([&]() {
                while (!foundFlag.load(std::memory_order_relaxed)) {
                    size_t i = nextIdx.fetch_add(1);
                    if (i >= candidates.size()) break;
                    auto res = winhttp_req(candidates[i], 8765, L"GET", L"/api/ping", "", "", 320);
                    if (res.status == 200) {
                        JsonValue j = JsonParser(res.body).parse();
                        if (j.get("app").str() == "dnevnik") {
                            std::lock_guard<std::mutex> lk(mtx);
                            if (!result.has_value()) {
                                result = Discovered{ candidates[i], 8765, j.get("device").str("Android") };
                                foundFlag.store(true);
                            }
                            break;
                        }
                    }
                }
            });
        }
        for (auto& th : pool) th.join();
        return result;
    }

    static int fetch_state(const std::string& ip, int port, const std::string& pin, Date from, Date to, std::string& out_raw_json) {
        std::wstring path = L"/api/state?from=" + to_wide(from.iso()) + L"&to=" + to_wide(to.iso());
        auto res = winhttp_req(ip, port, L"GET", path, pin, "", 3500);
        if (res.status == 200) out_raw_json = std::move(res.body);
        return res.status;
    }

    static int toggle_done(const std::string& ip, int port, const std::string& pin, int64_t id, bool isDone) {
        std::ostringstream os;
        os << "{\"id\":" << id << ",\"isDone\":" << (isDone ? "true" : "false") << "}";
        return winhttp_req(ip, port, L"POST", L"/api/homework/toggle", pin, os.str(), 3500).status;
    }

    static int save_homework(const std::string& ip, int port, const std::string& pin, bool hasId, int64_t id,
                             const std::string& date, const std::string& subject, const std::string& text, bool isDone,
                             bool hasSlotId, int64_t slotId) {
        std::ostringstream os;
        os << "{\"id\":" << (hasId ? std::to_string(id) : "null")
           << ",\"date\":" << json_quote(date)
           << ",\"subjectName\":" << json_quote(subject)
           << ",\"text\":" << json_quote(text)
           << ",\"isDone\":" << (isDone ? "true" : "false")
           << ",\"scheduleSlotId\":" << (hasSlotId ? std::to_string(slotId) : "null") << "}";
        return winhttp_req(ip, port, L"POST", L"/api/homework/save", pin, os.str(), 3500).status;
    }

    static int save_next_homework(const std::string& ip, int port, const std::string& pin,
                                  const std::string& subject, const std::string& text) {
        std::ostringstream os;
        os << "{\"subjectName\":" << json_quote(subject) << ",\"text\":" << json_quote(text) << "}";
        return winhttp_req(ip, port, L"POST", L"/api/homework/next", pin, os.str(), 3500).status;
    }

    struct WaitRes { int status = 0; int64_t version = 0; bool changed = false; };

    // Outbound HTTP long-poll: works cleanly through Windows Firewall with <10ms phone->PC latency
    static WaitRes wait_for_change(const std::string& ip, int port, const std::string& pin, int64_t since,
                                   std::atomic<HINTERNET>& activeReqHandle) {
        WaitRes out;
        HINTERNET ses = WinHttpOpen(L"dnevnik-pc/1.7.1", WINHTTP_ACCESS_TYPE_NO_PROXY, nullptr, nullptr, 0);
        if (!ses) return out;
        WinHttpSetTimeouts(ses, 2500, 2500, 2500, 25000);
        HINTERNET con = WinHttpConnect(ses, to_wide(ip).c_str(), (INTERNET_PORT)port, 0);
        if (!con) { WinHttpCloseHandle(ses); return out; }
        std::wstring path = L"/api/wait?since=" + std::to_wstring(since);
        HINTERNET req = WinHttpOpenRequest(con, L"GET", path.c_str(), nullptr, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, 0);
        if (!req) { WinHttpCloseHandle(con); WinHttpCloseHandle(ses); return out; }
        activeReqHandle.store(req);

        std::wstring hdr = L"X-Sync-Pin: " + to_wide(pin) + L"\r\n";
        if (WinHttpSendRequest(req, hdr.c_str(), (DWORD)hdr.size(), WINHTTP_NO_REQUEST_DATA, 0, 0, 0) &&
            WinHttpReceiveResponse(req, nullptr)) {
            DWORD status = 0, stSz = sizeof(status);
            WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &status, &stSz, nullptr);
            out.status = (int)status;
            std::string body;
            DWORD avail = 0;
            while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
                std::string chunk(avail, 0);
                DWORD read = 0;
                if (WinHttpReadData(req, chunk.data(), avail, &read) && read > 0) body.append(chunk.data(), read);
                else break;
            }
            if (out.status == 200 && !body.empty()) {
                JsonValue j = JsonParser(body).parse();
                out.version = j.get("version").i64(since);
                out.changed = j.get("changed").boolean(false);
            }
        }
        if (activeReqHandle.exchange(nullptr) == req) {
            WinHttpCloseHandle(req);
        }
        WinHttpCloseHandle(con);
        WinHttpCloseHandle(ses);
        return out;
    }

    // Listens on UDP 8767 for instant phone-to-PC change push ("DNEVNIK_UPDATED")
    static void run_push_listener(std::atomic<bool>& alive, HWND notifyHwnd, UINT msgId, SOCKET& sockOut) {
        SOCKET s = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
        if (s == INVALID_SOCKET) return;
        sockOut = s;
        BOOL reuse = TRUE;
        setsockopt(s, SOL_SOCKET, SO_REUSEADDR, (const char*)&reuse, sizeof(reuse));
        sockaddr_in bindAddr{};
        bindAddr.sin_family = AF_INET;
        bindAddr.sin_port = htons(8767);
        bindAddr.sin_addr.s_addr = INADDR_ANY;
        if (bind(s, (sockaddr*)&bindAddr, sizeof(bindAddr)) == 0) {
            char buf[128]{};
            while (alive.load()) {
                int n = recv(s, buf, sizeof(buf) - 1, 0);
                if (n <= 0) break;
                buf[n] = 0;
                if (std::strstr(buf, "DNEVNIK_UPDATED")) {
                    PostMessageW(notifyHwnd, msgId, 0, 0);
                }
            }
        }
        closesocket(s);
        sockOut = INVALID_SOCKET;
    }
};

// -----------------------------------------------------------------------------
// GitHub Releases Auto-Updater for PC (supports pc-v* pre-releases & v* releases)
// -----------------------------------------------------------------------------
struct PcAvailableUpdate {
    std::string tagName;
    std::string versionName;
    std::string releaseNotes;
    std::string exeDownloadUrl;
    std::string htmlUrl;
};

struct PcUpdateCheckResult {
    std::optional<PcAvailableUpdate> update;
    std::string errorMessage;
};

class PcUpdater {
    static bool iequals_ascii(const std::string& a, const std::string& b) {
        if (a.size() != b.size()) return false;
        for (size_t i = 0; i < a.size(); ++i) {
            char ca = a[i], cb = b[i];
            if (ca >= 'A' && ca <= 'Z') ca += 32;
            if (cb >= 'A' && cb <= 'Z') cb += 32;
            if (ca != cb) return false;
        }
        return true;
    }

    static bool starts_with_ci(const std::string& s, const char* prefix) {
        size_t n = std::strlen(prefix);
        if (s.size() < n) return false;
        return iequals_ascii(s.substr(0, n), prefix);
    }

public:
    static std::string normalize_version_tag(const std::string& raw) {
        std::string v = trim_str(raw);
        if (starts_with_ci(v, "pc-") || starts_with_ci(v, "pc_")) v = v.substr(3);
        if (!v.empty() && (v[0] == 'v' || v[0] == 'V')) v = v.substr(1);
        return v;
    }

    static std::vector<int> parse_version_parts(const std::string& raw) {
        std::string v = normalize_version_tag(raw);
        size_t dash = v.find('-');
        if (dash != std::string::npos) v = v.substr(0, dash);
        std::vector<int> parts;
        std::stringstream ss(v);
        std::string seg;
        while (std::getline(ss, seg, '.')) {
            int val = 0;
            for (char c : seg) {
                if (c >= '0' && c <= '9') val = val * 10 + (c - '0');
            }
            parts.push_back(val);
        }
        return parts;
    }

    static bool is_remote_newer(const std::string& remote, const std::string& local) {
        auto r = parse_version_parts(remote);
        auto l = parse_version_parts(local);
        size_t n = std::max(r.size(), l.size());
        for (size_t i = 0; i < n; ++i) {
            int rv = (i < r.size()) ? r[i] : 0;
            int lv = (i < l.size()) ? l[i] : 0;
            if (rv > lv) return true;
            if (rv < lv) return false;
        }
        return false;
    }

    static bool parse_https_url(const std::string& url, std::wstring& outHost, std::wstring& outPath, INTERNET_PORT& outPort, bool& outTls) {
        std::string u = trim_str(url);
        outTls = true;
        outPort = INTERNET_DEFAULT_HTTPS_PORT;
        size_t off = 0;
        if (starts_with_ci(u, "https://")) {
            off = 8;
        } else if (starts_with_ci(u, "http://")) {
            off = 7;
            outTls = false;
            outPort = INTERNET_DEFAULT_HTTP_PORT;
        } else {
            return false;
        }
        size_t slash = u.find('/', off);
        std::string hostPort = (slash == std::string::npos) ? u.substr(off) : u.substr(off, slash - off);
        std::string path = (slash == std::string::npos) ? "/" : u.substr(slash);
        size_t colon = hostPort.find(':');
        if (colon != std::string::npos) {
            int p = std::atoi(hostPort.substr(colon + 1).c_str());
            if (p > 0) outPort = (INTERNET_PORT)p;
            hostPort = hostPort.substr(0, colon);
        }
        if (hostPort.empty()) return false;
        outHost = to_wide(hostPort);
        outPath = to_wide(path);
        return true;
    }

    struct HttpRes { int status = 0; std::string body; };

    static HttpRes winhttp_request(const std::string& url, const wchar_t* method, const wchar_t* acceptHdr, int timeoutMs = 10000) {
        HttpRes out;
        std::wstring host, path;
        INTERNET_PORT port = INTERNET_DEFAULT_HTTPS_PORT;
        bool tls = true;
        if (!parse_https_url(url, host, path, port, tls)) return out;

        std::wstring ua = L"dnevnik-pc/" + to_wide(PC_APP_VERSION);
        HINTERNET ses = WinHttpOpen(ua.c_str(), WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, nullptr, nullptr, 0);
        if (!ses) return out;
        WinHttpSetTimeouts(ses, timeoutMs, timeoutMs, timeoutMs, timeoutMs);
        HINTERNET con = WinHttpConnect(ses, host.c_str(), port, 0);
        if (!con) { WinHttpCloseHandle(ses); return out; }

        DWORD flags = tls ? WINHTTP_FLAG_SECURE : 0;
        HINTERNET req = WinHttpOpenRequest(con, method, path.c_str(), nullptr, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
        if (!req) { WinHttpCloseHandle(con); WinHttpCloseHandle(ses); return out; }

        DWORD redirPolicy = WINHTTP_OPTION_REDIRECT_POLICY_DISALLOW_HTTPS_TO_HTTP;
        WinHttpSetOption(req, WINHTTP_OPTION_REDIRECT_POLICY, &redirPolicy, sizeof(redirPolicy));

        std::wstring hdr = L"Accept: " + std::wstring(acceptHdr ? acceptHdr : L"*/*") + L"\r\n";
        if (WinHttpSendRequest(req, hdr.c_str(), (DWORD)hdr.size(), WINHTTP_NO_REQUEST_DATA, 0, 0, 0) &&
            WinHttpReceiveResponse(req, nullptr)) {
            DWORD status = 0, stSz = sizeof(status);
            WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &status, &stSz, nullptr);
            out.status = (int)status;
            if (std::wcscmp(method, L"HEAD") != 0) {
                DWORD avail = 0;
                while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
                    std::string chunk(avail, 0);
                    DWORD read = 0;
                    if (WinHttpReadData(req, chunk.data(), avail, &read) && read > 0) {
                        out.body.append(chunk.data(), read);
                        if (out.body.size() > 2 * 1024 * 1024) break;
                    } else break;
                }
            }
        }
        WinHttpCloseHandle(req);
        WinHttpCloseHandle(con);
        WinHttpCloseHandle(ses);
        return out;
    }

    static PcUpdateCheckResult parse_releases_json(const std::string& body, const std::string& localVersion) {
        JsonValue arr = JsonParser(body).parse();
        if (arr.type != JsonValue::Array) return { std::nullopt, "Некорректный ответ GitHub API" };

        std::optional<PcAvailableUpdate> best;
        for (const auto& rel : arr.arr) {
            if (rel.type != JsonValue::Object) continue;
            if (rel.get("draft").boolean(false)) continue;
            std::string tag = trim_str(rel.get("tag_name").str());
            if (tag.empty()) continue;
            bool pre = rel.get("prerelease").boolean(false);
            bool isPcTag = starts_with_ci(tag, "pc-") || starts_with_ci(tag, "pc_");
            if (pre && !isPcTag) continue;

            std::string ver = normalize_version_tag(tag);
            if (!is_remote_newer(ver, localVersion)) continue;

            std::string exeUrl;
            const auto& assets = rel.get("assets");
            if (assets.type == JsonValue::Array) {
                for (const auto& asset : assets.arr) {
                    std::string name = asset.get("name").str();
                    if (iequals_ascii(name, "dnevnik-pc.exe")) {
                        exeUrl = asset.get("browser_download_url").str();
                        break;
                    }
                }
            }
            if (exeUrl.empty()) continue;

            if (!best.has_value() || is_remote_newer(ver, best->versionName)) {
                std::string notes = rel.get("body").str();
                if (notes.size() > 700) {
                    notes.resize(700);
                    while (!notes.empty() && ((unsigned char)notes.back() & 0xC0) == 0x80) notes.pop_back();
                    if (!notes.empty() && ((unsigned char)notes.back() & 0x80) != 0) notes.pop_back();
                    notes += "...";
                }
                PcAvailableUpdate upd;
                upd.tagName = tag;
                upd.versionName = ver;
                upd.releaseNotes = std::move(notes);
                upd.exeDownloadUrl = std::move(exeUrl);
                upd.htmlUrl = rel.get("html_url").str("https://github.com/" + std::string(GITHUB_REPO) + "/releases/tag/" + tag);
                best = std::move(upd);
            }
        }
        return { best, "" };
    }

    static std::vector<std::string> extract_release_tags_from_html(const std::string& html, const std::string& repo) {
        std::string needle = "/" + repo + "/releases/tag/";
        std::vector<std::string> tags;
        size_t pos = 0;
        while ((pos = html.find(needle, pos)) != std::string::npos) {
            pos += needle.size();
            size_t end = pos;
            while (end < html.size()) {
                char c = html[end];
                if (c == '"' || c == '\'' || c == '?' || c == '#' || c == '<' || c == ' ' || c == '\r' || c == '\n') break;
                ++end;
            }
            std::string tag = html.substr(pos, end - pos);
            if (!tag.empty() && std::find(tags.begin(), tags.end(), tag) == tags.end()) {
                tags.push_back(std::move(tag));
            }
        }
        return tags;
    }

    static PcUpdateCheckResult check_for_update() {
        std::string apiUrl = "https://api.github.com/repos/" + std::string(GITHUB_REPO) + "/releases?per_page=15";
        HttpRes api = winhttp_request(apiUrl, L"GET", L"application/vnd.github+json", 8000);
        if (api.status == 200 && !api.body.empty()) {
            return parse_releases_json(api.body, PC_APP_VERSION);
        }

        // Web fallback bypasses api.github.com unauthenticated rate limits and sees pc-v* pre-releases too
        std::string webUrl = "https://github.com/" + std::string(GITHUB_REPO) + "/releases";
        HttpRes web = winhttp_request(webUrl, L"GET", L"text/html", 8000);
        if (web.status == 200 && !web.body.empty()) {
            auto tags = extract_release_tags_from_html(web.body, GITHUB_REPO);
            std::vector<std::string> newer;
            for (const auto& t : tags) {
                if (is_remote_newer(normalize_version_tag(t), PC_APP_VERSION)) newer.push_back(t);
            }
            std::sort(newer.begin(), newer.end(), [](const std::string& a, const std::string& b) {
                return is_remote_newer(normalize_version_tag(a), normalize_version_tag(b));
            });
            for (size_t i = 0; i < newer.size() && i < 4; ++i) {
                const std::string& tag = newer[i];
                std::string dl = "https://github.com/" + std::string(GITHUB_REPO) + "/releases/download/" + tag + "/dnevnik-pc.exe";
                HttpRes head = winhttp_request(dl, L"HEAD", L"*/*", 8000);
                if (head.status == 200) {
                    PcAvailableUpdate upd;
                    upd.tagName = tag;
                    upd.versionName = normalize_version_tag(tag);
                    upd.exeDownloadUrl = dl;
                    upd.htmlUrl = "https://github.com/" + std::string(GITHUB_REPO) + "/releases/tag/" + tag;
                    return { upd, "" };
                }
            }
            return { std::nullopt, "" };
        }

        std::string err = api.status > 0 ? ("GitHub HTTP " + std::to_string(api.status)) : "Нет связи с GitHub";
        return { std::nullopt, err };
    }

    static bool is_valid_pe_exe(const std::wstring& path) {
        HANDLE h = CreateFileW(path.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (h == INVALID_HANDLE_VALUE) return false;
        LARGE_INTEGER sz{};
        bool ok = false;
        if (GetFileSizeEx(h, &sz) && sz.QuadPart >= 200000) {
            BYTE hdr[64]{};
            DWORD rd = 0;
            if (ReadFile(h, hdr, sizeof(hdr), &rd, nullptr) && rd == sizeof(hdr) && hdr[0] == 'M' && hdr[1] == 'Z') {
                uint32_t peOff = 0;
                std::memcpy(&peOff, hdr + 0x3C, 4);
                if (peOff >= 64 && (LONGLONG)peOff + 4 <= sz.QuadPart) {
                    LARGE_INTEGER move{}; move.QuadPart = peOff;
                    BYTE pe[4]{};
                    if (SetFilePointerEx(h, move, nullptr, FILE_BEGIN) && ReadFile(h, pe, 4, &rd, nullptr) && rd == 4) {
                        ok = (pe[0] == 'P' && pe[1] == 'E' && pe[2] == 0 && pe[3] == 0);
                    }
                }
            }
        }
        CloseHandle(h);
        return ok;
    }

    static std::wstring self_exe_path() {
        wchar_t buf[MAX_PATH]{};
        DWORD len = GetModuleFileNameW(nullptr, buf, MAX_PATH);
        return (len > 0 && len < MAX_PATH) ? std::wstring(buf, len) : std::wstring{};
    }

    static void cleanup_old_exe() {
        std::wstring cur = self_exe_path();
        if (!cur.empty()) DeleteFileW((cur + L".old").c_str());
    }

    template <typename ProgressFn>
    static bool download_exe(const std::string& url, const std::wstring& outPath, ProgressFn onProgress, std::string& outErr) {
        std::wstring host, path;
        INTERNET_PORT port = INTERNET_DEFAULT_HTTPS_PORT;
        bool tls = true;
        if (!parse_https_url(url, host, path, port, tls)) { outErr = "Некорректная ссылка"; return false; }

        HANDLE f = CreateFileW(outPath.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (f == INVALID_HANDLE_VALUE) {
            outErr = "Нет прав на запись в папку программы";
            return false;
        }

        std::wstring ua = L"dnevnik-pc/" + to_wide(PC_APP_VERSION);
        HINTERNET ses = WinHttpOpen(ua.c_str(), WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, nullptr, nullptr, 0);
        if (!ses) { CloseHandle(f); DeleteFileW(outPath.c_str()); outErr = "Ошибка WinHTTP"; return false; }
        WinHttpSetTimeouts(ses, 15000, 15000, 15000, 45000);
        HINTERNET con = WinHttpConnect(ses, host.c_str(), port, 0);
        if (!con) { WinHttpCloseHandle(ses); CloseHandle(f); DeleteFileW(outPath.c_str()); outErr = "Нет подключения"; return false; }

        DWORD flags = tls ? WINHTTP_FLAG_SECURE : 0;
        HINTERNET req = WinHttpOpenRequest(con, L"GET", path.c_str(), nullptr, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
        if (!req) { WinHttpCloseHandle(con); WinHttpCloseHandle(ses); CloseHandle(f); DeleteFileW(outPath.c_str()); outErr = "Ошибка запроса"; return false; }

        DWORD redirPolicy = WINHTTP_OPTION_REDIRECT_POLICY_DISALLOW_HTTPS_TO_HTTP;
        WinHttpSetOption(req, WINHTTP_OPTION_REDIRECT_POLICY, &redirPolicy, sizeof(redirPolicy));

        bool success = false;
        const wchar_t* hdr = L"Accept: application/octet-stream, */*\r\n";
        if (WinHttpSendRequest(req, hdr, (DWORD)std::wcslen(hdr), WINHTTP_NO_REQUEST_DATA, 0, 0, 0) &&
            WinHttpReceiveResponse(req, nullptr)) {
            DWORD status = 0, stSz = sizeof(status);
            WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &status, &stSz, nullptr);
            if (status >= 200 && status < 300) {
                wchar_t lenBuf[32]{};
                DWORD lenSz = sizeof(lenBuf);
                int64_t total = 0;
                if (WinHttpQueryHeaders(req, WINHTTP_QUERY_CONTENT_LENGTH, nullptr, lenBuf, &lenSz, nullptr)) {
                    total = _wtoi64(lenBuf);
                }
                int64_t copied = 0;
                int lastPct = -1;
                DWORD avail = 0;
                std::vector<char> buf(32768);
                bool writeOk = true;
                while (WinHttpQueryDataAvailable(req, &avail) && avail > 0) {
                    DWORD toRead = std::min<DWORD>(avail, (DWORD)buf.size());
                    DWORD rd = 0;
                    if (!WinHttpReadData(req, buf.data(), toRead, &rd) || rd == 0) break;
                    DWORD wr = 0;
                    if (!WriteFile(f, buf.data(), rd, &wr, nullptr) || wr != rd) { writeOk = false; break; }
                    copied += rd;
                    if (total > 0) {
                        int pct = (int)std::clamp<int64_t>((copied * 100) / total, 0, 100);
                        if (pct != lastPct) { lastPct = pct; onProgress(pct / 100.0f); }
                    }
                }
                success = writeOk && copied > 0;
                if (!writeOk) outErr = "Ошибка записи файла";
            } else {
                outErr = "HTTP " + std::to_string(status);
            }
        } else {
            outErr = "Не удалось скачать файл";
        }

        WinHttpCloseHandle(req);
        WinHttpCloseHandle(con);
        WinHttpCloseHandle(ses);
        CloseHandle(f);

        if (success && !is_valid_pe_exe(outPath)) {
            success = false;
            outErr = "Скачанный файл повреждён";
        }
        if (!success) DeleteFileW(outPath.c_str());
        return success;
    }

    static bool replace_self_and_relaunch(const std::wstring& newExePath, std::string& outErr) {
        std::wstring cur = self_exe_path();
        if (cur.empty()) { outErr = "Не найден путь приложения"; return false; }
        std::wstring old = cur + L".old";
        DeleteFileW(old.c_str());
        if (!MoveFileExW(cur.c_str(), old.c_str(), MOVEFILE_REPLACE_EXISTING)) {
            outErr = "Не удалось заменить запущенный файл";
            return false;
        }
        if (!MoveFileExW(newExePath.c_str(), cur.c_str(), MOVEFILE_REPLACE_EXISTING)) {
            MoveFileExW(old.c_str(), cur.c_str(), MOVEFILE_REPLACE_EXISTING);
            outErr = "Не удалось переместить обновление";
            return false;
        }
        std::wstring cmd = L"\"" + cur + L"\" --updated";
        STARTUPINFOW si{ sizeof(si) };
        PROCESS_INFORMATION pi{};
        if (!CreateProcessW(cur.c_str(), cmd.data(), nullptr, nullptr, FALSE, 0, nullptr, nullptr, &si, &pi)) {
            MoveFileExW(cur.c_str(), newExePath.c_str(), MOVEFILE_REPLACE_EXISTING);
            MoveFileExW(old.c_str(), cur.c_str(), MOVEFILE_REPLACE_EXISTING);
            outErr = "Не удалось перезапустить приложение";
            return false;
        }
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
        return true;
    }
};

} // namespace dnevnik
