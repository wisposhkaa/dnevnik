using System.Globalization;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using MediaBrush = System.Windows.Media.SolidColorBrush;
using MediaColor = System.Windows.Media.Color;
using MediaColorConverter = System.Windows.Media.ColorConverter;

namespace DnevnikWidget;

public static class AppModes
{
    public const string Widget = "Widget";
    public const string Wallpaper = "Wallpaper";
}

public sealed class ThemeSettings
{
    public string WallpaperBg { get; set; } = "#111215";
    public string WindowBg { get; set; } = "#1C1E22";
    public string CardBg { get; set; } = "#16181C";
    public string SurfaceAltBg { get; set; } = "#25282E";
    public string BorderColor { get; set; } = "#30333A";
    public string TextPrimary { get; set; } = "#F5F5F7";
    public string TextSecondary { get; set; } = "#8E929B";
    public string AccentBg { get; set; } = "#F5F5F7";
    public string AccentFg { get; set; } = "#14161A";

    public ThemeSettings Clone() => new()
    {
        WallpaperBg = WallpaperBg,
        WindowBg = WindowBg,
        CardBg = CardBg,
        SurfaceAltBg = SurfaceAltBg,
        BorderColor = BorderColor,
        TextPrimary = TextPrimary,
        TextSecondary = TextSecondary,
        AccentBg = AccentBg,
        AccentFg = AccentFg
    };

    public static ThemeSettings MonochromePreset() => new();
}

public sealed class ThemePalette
{
    public required MediaBrush WallpaperBg { get; init; }
    public required MediaBrush WindowBg { get; init; }
    public required MediaBrush CardBg { get; init; }
    public required MediaBrush SurfaceAltBg { get; init; }
    public required MediaBrush BorderBrush { get; init; }
    public required MediaBrush SubtleBorderBrush { get; init; }
    public required MediaBrush TextPrimary { get; init; }
    public required MediaBrush TextSecondary { get; init; }
    public required MediaBrush TextHomework { get; init; }
    public required MediaBrush TextDone { get; init; }
    public required MediaBrush AccentBg { get; init; }
    public required MediaBrush AccentFg { get; init; }
    public required MediaBrush HoverRowBg { get; init; }
    public required MediaBrush CurrentRowBg { get; init; }

    public static ThemePalette From(ThemeSettings? settings)
    {
        var s = settings ?? new ThemeSettings();
        var borderCol = ParseOpaqueColor(s.BorderColor, MediaColor.FromRgb(48, 51, 58));
        var surfaceCol = ParseOpaqueColor(s.SurfaceAltBg, MediaColor.FromRgb(37, 40, 46));
        var textPrimaryCol = ParseOpaqueColor(s.TextPrimary, MediaColor.FromRgb(245, 245, 247));
        var textSecondaryCol = ParseOpaqueColor(s.TextSecondary, MediaColor.FromRgb(142, 146, 155));

        return new ThemePalette
        {
            WallpaperBg = Freeze(ParseOpaqueColor(s.WallpaperBg, MediaColor.FromRgb(17, 18, 21))),
            WindowBg = Freeze(ParseOpaqueColor(s.WindowBg, MediaColor.FromRgb(28, 30, 34))),
            CardBg = Freeze(ParseOpaqueColor(s.CardBg, MediaColor.FromRgb(22, 24, 28))),
            SurfaceAltBg = Freeze(surfaceCol),
            BorderBrush = Freeze(borderCol),
            SubtleBorderBrush = Freeze(Blend(borderCol, ParseOpaqueColor(s.CardBg, MediaColor.FromRgb(22, 24, 28)), 0.45)),
            TextPrimary = Freeze(textPrimaryCol),
            TextSecondary = Freeze(textSecondaryCol),
            TextHomework = Freeze(Blend(textPrimaryCol, textSecondaryCol, 0.22)),
            TextDone = Freeze(Blend(textSecondaryCol, surfaceCol, 0.2)),
            AccentBg = Freeze(ParseOpaqueColor(s.AccentBg, MediaColor.FromRgb(245, 245, 247))),
            AccentFg = Freeze(ParseOpaqueColor(s.AccentFg, MediaColor.FromRgb(20, 22, 26))),
            HoverRowBg = Freeze(Blend(surfaceCol, ParseOpaqueColor(s.CardBg, MediaColor.FromRgb(22, 24, 28)), 0.35)),
            CurrentRowBg = Freeze(surfaceCol)
        };
    }

    public static MediaColor ParseOpaqueColor(string? hex, MediaColor fallback)
    {
        try
        {
            if (!string.IsNullOrWhiteSpace(hex))
            {
                var normalized = hex.Trim();
                if (!normalized.StartsWith('#')) normalized = "#" + normalized;
                if (MediaColorConverter.ConvertFromString(normalized) is MediaColor c)
                {
                    return MediaColor.FromRgb(c.R, c.G, c.B);
                }
            }
        }
        catch { }
        return MediaColor.FromRgb(fallback.R, fallback.G, fallback.B);
    }

    private static MediaColor Blend(MediaColor a, MediaColor b, double t) => MediaColor.FromRgb(
        (byte)(a.R + (b.R - a.R) * t),
        (byte)(a.G + (b.G - a.G) * t),
        (byte)(a.B + (b.B - a.B) * t)
    );

    private static MediaBrush Freeze(MediaColor c)
    {
        var brush = new MediaBrush(c);
        brush.Freeze();
        return brush;
    }
}

public sealed class WidgetConfig
{
    public string? LastKnownIp { get; set; }
    public int Port { get; set; } = 8765;
    public string Pin { get; set; } = "";
    public string Mode { get; set; } = AppModes.Widget;
    public double Left { get; set; } = -1;
    public double Top { get; set; } = 40;
    public double Width { get; set; } = 340;
    public double Height { get; set; } = 480;
    public ThemeSettings Theme { get; set; } = new();
}

public sealed class SyncStateResponse
{
    [JsonPropertyName("today")] public string Today { get; set; } = "";
    [JsonPropertyName("device")] public string Device { get; set; } = "";
    [JsonPropertyName("version")] public string Version { get; set; } = "";
    [JsonPropertyName("subjects")] public List<string> Subjects { get; set; } = [];
    [JsonPropertyName("baseSchedule")] public List<BaseSlotDto> BaseSchedule { get; set; } = [];
    [JsonPropertyName("overrides")] public List<OverrideSlotDto> Overrides { get; set; } = [];
    [JsonPropertyName("overrideMeta")] public List<OverrideMetaDto> OverrideMeta { get; set; } = [];
    [JsonPropertyName("homework")] public List<HomeworkDto> Homework { get; set; } = [];
}

public sealed class BaseSlotDto
{
    [JsonPropertyName("id")] public long Id { get; set; }
    [JsonPropertyName("dayOfWeek")] public int DayOfWeek { get; set; }
    [JsonPropertyName("lessonNumber")] public int LessonNumber { get; set; }
    [JsonPropertyName("startTime")] public string StartTime { get; set; } = "";
    [JsonPropertyName("endTime")] public string EndTime { get; set; } = "";
    [JsonPropertyName("subjectName")] public string SubjectName { get; set; } = "";
    [JsonPropertyName("room")] public string Room { get; set; } = "—";
}

public sealed class OverrideSlotDto
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("lessonNumber")] public int LessonNumber { get; set; }
    [JsonPropertyName("startTime")] public string StartTime { get; set; } = "";
    [JsonPropertyName("endTime")] public string EndTime { get; set; } = "";
    [JsonPropertyName("subjectName")] public string SubjectName { get; set; } = "";
    [JsonPropertyName("room")] public string Room { get; set; } = "—";
}

public sealed class OverrideMetaDto
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("isIncomplete")] public bool IsIncomplete { get; set; }
}

public sealed class HomeworkDto
{
    [JsonPropertyName("id")] public long Id { get; set; }
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("scheduleSlotId")] public long? ScheduleSlotId { get; set; }
    [JsonPropertyName("subjectName")] public string SubjectName { get; set; } = "";
    [JsonPropertyName("text")] public string Text { get; set; } = "";
    [JsonPropertyName("isDone")] public bool IsDone { get; set; }
    [JsonPropertyName("photos")] public List<string> Photos { get; set; } = [];
}

public sealed class LessonRowView
{
    public string NumberLabel { get; set; } = "";
    public string SubjectName { get; set; } = "";
    public string MetaLine { get; set; } = "";
    public string HomeworkText { get; set; } = "";
    public bool HasHomework { get; set; }
    public bool IsDone { get; set; }
    public bool IsCurrentLesson { get; set; }
    public long? HomeworkId { get; set; }
    public long? ScheduleSlotId { get; set; }
    public string DateStr { get; set; } = "";
}

public sealed class DayColumnView
{
    public string DateTitle { get; set; } = "";
    public string DateStr { get; set; } = "";
    public bool IsToday { get; set; }
    public bool IsSelected { get; set; }
    public bool IsIncomplete { get; set; }
    public bool IsOverridden { get; set; }
    public bool IsEmpty { get; set; }
    public List<LessonRowView> Lessons { get; set; } = [];
}

public sealed class WeekStripDayView
{
    public DateOnly Date { get; init; }
    public string ShortDayName { get; init; } = "";
    public string DayNumber { get; init; } = "";
    public bool IsSelected { get; init; }
    public bool IsToday { get; init; }
    public bool IsIncomplete { get; init; }
    public bool HasPendingHomework { get; init; }
    public bool HasAnyHomework { get; init; }
}

public static class ScheduleViewBuilder
{
    private static readonly string[] ShortDayNames = ["Пн", "Вт", "Ср", "Чт", "Пт", "Сб"];

    public static DateOnly EnsureSchoolDay(DateOnly d) =>
        d.DayOfWeek == DayOfWeek.Sunday ? d.AddDays(1) : d;

    public static DateOnly GetWeekMonday(DateOnly date)
    {
        var d = EnsureSchoolDay(date);
        int delta = ((int)d.DayOfWeek + 6) % 7;
        return d.AddDays(-delta);
    }

    public static DateOnly StepSchoolDay(DateOnly date, int delta)
    {
        var step = delta >= 0 ? 1 : -1;
        var count = Math.Abs(delta);
        var cur = EnsureSchoolDay(date);
        for (int i = 0; i < count; i++)
        {
            cur = cur.AddDays(step);
            while (cur.DayOfWeek == DayOfWeek.Sunday) cur = cur.AddDays(step);
        }
        return cur;
    }

    /// <summary>
    /// Full week (6 columns) always displays Mon-Sat so Thursday sits 4th.
    /// Narrower counts center the selected school day (e.g. 3 cols around Thu => Wed, Thu, Fri).
    /// </summary>
    public static List<DateOnly> ComputeVisibleDates(DateOnly selected, int columnCount)
    {
        var safeSelected = EnsureSchoolDay(selected);
        int clamped = Math.Clamp(columnCount, 1, 6);
        if (clamped >= 6)
        {
            var monday = GetWeekMonday(safeSelected);
            return Enumerable.Range(0, 6).Select(i => monday.AddDays(i)).ToList();
        }
        if (clamped == 1) return [safeSelected];

        int leftOffset = (clamped - 1) / 2;
        var start = StepSchoolDay(safeSelected, -leftOffset);
        var list = new List<DateOnly>(clamped);
        var cur = start;
        for (int i = 0; i < clamped; i++)
        {
            while (cur.DayOfWeek == DayOfWeek.Sunday) cur = cur.AddDays(1);
            list.Add(cur);
            cur = cur.AddDays(1);
        }
        return list;
    }

    public static List<WeekStripDayView> BuildWeekStrip(SyncStateResponse? state, DateOnly selectedDate)
    {
        var safeSelected = EnsureSchoolDay(selectedDate);
        var monday = GetWeekMonday(safeSelected);
        var today = DateOnly.FromDateTime(DateTime.Today);
        var result = new List<WeekStripDayView>(6);

        for (int i = 0; i < 6; i++)
        {
            var d = monday.AddDays(i);
            var ds = d.ToString("yyyy-MM-dd");
            bool incomplete = state?.OverrideMeta.Any(m => m.Date == ds && m.IsIncomplete) == true;
            var dayHws = state?.Homework.Where(h => h.Date == ds && (!string.IsNullOrWhiteSpace(h.Text) || h.Photos.Count > 0)).ToList() ?? [];
            result.Add(new WeekStripDayView
            {
                Date = d,
                ShortDayName = ShortDayNames[i],
                DayNumber = d.Day.ToString(CultureInfo.InvariantCulture),
                IsSelected = d == safeSelected,
                IsToday = d == today,
                IsIncomplete = incomplete,
                HasAnyHomework = dayHws.Count > 0,
                HasPendingHomework = dayHws.Any(h => !h.IsDone)
            });
        }
        return result;
    }

    public static DayColumnView BuildDayColumn(SyncStateResponse state, DateOnly date, DateOnly selectedDate)
    {
        var ru = CultureInfo.GetCultureInfo("ru-RU");
        var dayText = date.ToString("dddd, d MMM", ru);
        var title = char.ToUpper(dayText[0], ru) + dayText[1..];

        var today = DateOnly.FromDateTime(DateTime.Today);
        var nowTime = TimeOnly.FromDateTime(DateTime.Now);
        var dateStr = date.ToString("yyyy-MM-dd");
        var dow = date.DayOfWeek == DayOfWeek.Sunday ? 1 : (int)date.DayOfWeek;

        var dayMeta = state.OverrideMeta.FirstOrDefault(m => m.Date == dateStr);
        var dayOverrides = state.Overrides.Where(o => o.Date == dateStr).OrderBy(o => o.LessonNumber).ToList();
        var isOverridden = dayMeta != null || dayOverrides.Count > 0;

        var remainingHw = state.Homework.Where(h => h.Date == dateStr).ToList();
        var rows = new List<LessonRowView>();

        if (isOverridden)
        {
            foreach (var ov in dayOverrides)
            {
                var hw = PopMatchingHw(remainingHw, null, ov.SubjectName);
                rows.Add(BuildRow($"{ov.LessonNumber}.", ov.SubjectName, ov.StartTime, ov.EndTime, ov.Room, hw, null, dateStr, date == today, nowTime));
            }
        }
        else
        {
            var baseSlots = state.BaseSchedule.Where(s => s.DayOfWeek == dow).OrderBy(s => s.LessonNumber).ToList();
            foreach (var s in baseSlots)
            {
                var hw = PopMatchingHw(remainingHw, s.Id, s.SubjectName);
                rows.Add(BuildRow($"{s.LessonNumber}.", s.SubjectName, s.StartTime, s.EndTime, s.Room, hw, s.Id, dateStr, date == today, nowTime));
            }
        }

        foreach (var extra in remainingHw.Where(h => !string.IsNullOrWhiteSpace(h.Text) || h.Photos.Count > 0))
        {
            rows.Add(new LessonRowView
            {
                NumberLabel = "+",
                SubjectName = extra.SubjectName,
                MetaLine = "Дополнительно",
                HomeworkText = FormatHwText(extra),
                HasHomework = true,
                IsDone = extra.IsDone,
                HomeworkId = extra.Id,
                ScheduleSlotId = null,
                DateStr = dateStr
            });
        }

        return new DayColumnView
        {
            DateTitle = title,
            DateStr = dateStr,
            IsToday = date == today,
            IsSelected = date == EnsureSchoolDay(selectedDate),
            IsIncomplete = dayMeta?.IsIncomplete == true,
            IsOverridden = isOverridden,
            IsEmpty = rows.Count == 0,
            Lessons = rows
        };
    }

    private static LessonRowView BuildRow(
        string numLabel,
        string subject,
        string start,
        string end,
        string room,
        HomeworkDto? hw,
        long? slotId,
        string dateStr,
        bool isToday,
        TimeOnly nowTime)
    {
        var roomText = string.IsNullOrWhiteSpace(room) || room == "—" ? "каб. —" :
            (char.IsDigit(room.Trim()[0]) ? $"каб. {room}" : room);
        var hasHw = hw != null && (!string.IsNullOrWhiteSpace(hw.Text) || hw.Photos.Count > 0);
        var isCurrent = false;
        if (isToday && TimeOnly.TryParse(start, out var sTime) && TimeOnly.TryParse(end, out var eTime))
        {
            isCurrent = nowTime >= sTime && nowTime < eTime;
        }
        return new LessonRowView
        {
            NumberLabel = numLabel,
            SubjectName = subject,
            MetaLine = $"{start} – {end} • {roomText}",
            HomeworkText = hw != null ? FormatHwText(hw) : "",
            HasHomework = hasHw,
            IsDone = hw?.IsDone == true,
            IsCurrentLesson = isCurrent,
            HomeworkId = hw?.Id,
            ScheduleSlotId = slotId,
            DateStr = dateStr
        };
    }

    private static string FormatHwText(HomeworkDto hw)
    {
        if (!string.IsNullOrWhiteSpace(hw.Text) && hw.Photos.Count > 0)
            return $"{hw.Text}  [Фото: {hw.Photos.Count}]";
        if (hw.Photos.Count > 0)
            return $"[Фото: {hw.Photos.Count}]";
        return hw.Text;
    }

    private static HomeworkDto? PopMatchingHw(List<HomeworkDto> remaining, long? slotId, string subject)
    {
        if (slotId != null)
        {
            var idx = remaining.FindIndex(h => h.ScheduleSlotId == slotId);
            if (idx >= 0)
            {
                var found = remaining[idx];
                remaining.RemoveAt(idx);
                return found;
            }
        }
        var subjIdx = remaining.FindIndex(h => string.Equals(h.SubjectName.Trim(), subject.Trim(), StringComparison.OrdinalIgnoreCase));
        if (subjIdx >= 0)
        {
            var found = remaining[subjIdx];
            remaining.RemoveAt(subjIdx);
            return found;
        }
        return null;
    }
}

public static class LocalStorage
{
    private static readonly string AppDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "DnevnikWidget"
    );
    private static readonly string ConfigPath = Path.Combine(AppDir, "config.json");
    private static readonly string CachePath = Path.Combine(AppDir, "cache.json");

    public static WidgetConfig LoadConfig()
    {
        try
        {
            if (File.Exists(ConfigPath))
            {
                var json = File.ReadAllText(ConfigPath);
                return JsonSerializer.Deserialize<WidgetConfig>(json) ?? new WidgetConfig();
            }
        }
        catch { }
        return new WidgetConfig();
    }

    public static void SaveConfig(WidgetConfig cfg)
    {
        Directory.CreateDirectory(AppDir);
        File.WriteAllText(ConfigPath, JsonSerializer.Serialize(cfg, new JsonSerializerOptions { WriteIndented = true }));
    }

    public static SyncStateResponse? LoadCachedState()
    {
        try
        {
            if (File.Exists(CachePath))
            {
                return JsonSerializer.Deserialize<SyncStateResponse>(File.ReadAllText(CachePath));
            }
        }
        catch { }
        return null;
    }

    public static void SaveCachedState(SyncStateResponse state)
    {
        Directory.CreateDirectory(AppDir);
        File.WriteAllText(CachePath, JsonSerializer.Serialize(state));
    }
}

public sealed class SyncClient
{
    private static readonly string[] ExcludedAdapterMarkers =
    [
        "vpn", "wireguard", "wintun", "tap", "tun", "openvpn", "tailscale",
        "zerotier", "virtual", "vmware", "vbox", "hyper-v", "loopback", "radmin", "hamachi"
    ];

    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(4) };
    private readonly HttpClient _scanHttp = new() { Timeout = TimeSpan.FromMilliseconds(400) };

    private sealed record LanEndpoint(IPAddress LocalIp, IPAddress Mask, IPAddress SubnetBroadcast);

    private static List<LanEndpoint> GetPhysicalLanEndpoints()
    {
        var list = new List<LanEndpoint>();
        foreach (var nic in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (nic.OperationalStatus != OperationalStatus.Up) continue;
            if (nic.NetworkInterfaceType is not (NetworkInterfaceType.Wireless80211 or NetworkInterfaceType.Ethernet))
                continue;

            var desc = $"{nic.Name} {nic.Description}".ToLowerInvariant();
            if (ExcludedAdapterMarkers.Any(m => desc.Contains(m))) continue;

            var props = nic.GetIPProperties();
            foreach (var uni in props.UnicastAddresses)
            {
                if (uni.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                if (IPAddress.IsLoopback(uni.Address)) continue;
                var bytes = uni.Address.GetAddressBytes();
                if (bytes[0] == 169 && bytes[1] == 254) continue;

                var maskBytes = uni.IPv4Mask?.GetAddressBytes() ?? [255, 255, 255, 0];
                var bcastBytes = new byte[4];
                for (int i = 0; i < 4; i++)
                {
                    bcastBytes[i] = (byte)(bytes[i] | ~maskBytes[i]);
                }

                var item = new LanEndpoint(uni.Address, uni.IPv4Mask ?? IPAddress.Parse("255.255.255.0"), new IPAddress(bcastBytes));
                if (nic.NetworkInterfaceType == NetworkInterfaceType.Wireless80211)
                    list.Insert(0, item);
                else
                    list.Add(item);
            }
        }
        return list;
    }

    public async Task<(string ip, int port, string device)?> DiscoverPhoneAsync()
    {
        var lanNics = GetPhysicalLanEndpoints();
        if (lanNics.Count == 0) return null;

        // 1. Direct UDP broadcast bound explicitly to each physical Wi-Fi/LAN NIC (bypasses VPN routing table)
        foreach (var nic in lanNics)
        {
            var found = await TryUdpDiscoveryOnNicAsync(nic);
            if (found != null) return found;
        }

        // 2. Fallback: fast /24 subnet HTTP /api/ping scan if router blocks UDP broadcast
        foreach (var nic in lanNics)
        {
            var found = await TrySubnetPingScanAsync(nic.LocalIp);
            if (found != null) return found;
        }

        return null;
    }

    private static async Task<(string ip, int port, string device)?> TryUdpDiscoveryOnNicAsync(LanEndpoint nic)
    {
        try
        {
            using var udp = new UdpClient(new IPEndPoint(nic.LocalIp, 0));
            udp.EnableBroadcast = true;
            var payload = Encoding.UTF8.GetBytes("DNEVNIK_DISCOVER");
            await udp.SendAsync(payload, payload.Length, new IPEndPoint(nic.SubnetBroadcast, 8766));
            await udp.SendAsync(payload, payload.Length, new IPEndPoint(IPAddress.Broadcast, 8766));

            var receiveTask = udp.ReceiveAsync();
            var completed = await Task.WhenAny(receiveTask, Task.Delay(750));
            if (completed != receiveTask) return null;

            var result = receiveTask.Result;
            var text = Encoding.UTF8.GetString(result.Buffer).Trim();
            var parts = text.Split('|');
            if (parts.Length >= 2 && parts[0] == "DNEVNIK_HERE" && int.TryParse(parts[1], out var port))
            {
                var device = parts.Length >= 3 ? parts[2] : "Android";
                var reportedIp = parts.Length >= 4 && IPAddress.TryParse(parts[3], out _)
                    ? parts[3]
                    : result.RemoteEndPoint.Address.ToString();
                return (reportedIp, port, device);
            }
        }
        catch { }
        return null;
    }

    private async Task<(string ip, int port, string device)?> TrySubnetPingScanAsync(IPAddress localIp)
    {
        var bytes = localIp.GetAddressBytes();
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(3));
        using var gate = new SemaphoreSlim(48);

        var tasks = new List<Task<(string ip, int port, string device)?>>();
        for (int host = 1; host <= 254; host++)
        {
            if (host == bytes[3]) continue;
            var targetIp = $"{bytes[0]}.{bytes[1]}.{bytes[2]}.{host}";
            tasks.Add(Task.Run(async () =>
            {
                await gate.WaitAsync(cts.Token);
                try
                {
                    using var resp = await _scanHttp.GetAsync($"http://{targetIp}:8765/api/ping", cts.Token);
                    if (!resp.IsSuccessStatusCode) return null;
                    var json = await resp.Content.ReadAsStringAsync(cts.Token);
                    using var doc = JsonDocument.Parse(json);
                    if (doc.RootElement.TryGetProperty("app", out var appProp) && appProp.GetString() == "dnevnik")
                    {
                        var device = doc.RootElement.TryGetProperty("device", out var dProp) ? dProp.GetString() ?? "Android" : "Android";
                        cts.Cancel();
                        return ((string, int, string)?)(targetIp, 8765, device);
                    }
                }
                catch { }
                finally
                {
                    gate.Release();
                }
                return null;
            }));
        }

        try
        {
            var results = await Task.WhenAll(tasks);
            return results.FirstOrDefault(r => r != null);
        }
        catch
        {
            return null;
        }
    }

    public async Task<SyncStateResponse?> FetchStateAsync(string ip, int port, string pin, DateOnly from, DateOnly to)
    {
        using var req = new HttpRequestMessage(
            HttpMethod.Get,
            $"http://{ip}:{port}/api/state?from={from:yyyy-MM-dd}&to={to:yyyy-MM-dd}"
        );
        req.Headers.Add("X-Sync-Pin", pin);
        using var resp = await _http.SendAsync(req);
        if (resp.StatusCode == HttpStatusCode.Unauthorized)
            throw new UnauthorizedAccessException("Неверный код");
        resp.EnsureSuccessStatusCode();
        var json = await resp.Content.ReadAsStringAsync();
        return JsonSerializer.Deserialize<SyncStateResponse>(json);
    }

    public async Task ToggleDoneAsync(string ip, int port, string pin, long id, bool isDone)
    {
        await PostJsonAsync(ip, port, pin, "/api/homework/toggle", new { id, isDone });
    }

    public async Task SaveHomeworkAsync(string ip, int port, string pin, long? id, string date, string subjectName, string text, bool isDone, long? scheduleSlotId)
    {
        await PostJsonAsync(ip, port, pin, "/api/homework/save", new
        {
            id,
            date,
            subjectName,
            text,
            isDone,
            scheduleSlotId
        });
    }

    public async Task SaveNextLessonHomeworkAsync(string ip, int port, string pin, string subjectName, string text)
    {
        await PostJsonAsync(ip, port, pin, "/api/homework/next", new { subjectName, text });
    }

    private async Task PostJsonAsync(string ip, int port, string pin, string path, object body)
    {
        using var req = new HttpRequestMessage(HttpMethod.Post, $"http://{ip}:{port}{path}");
        req.Headers.Add("X-Sync-Pin", pin);
        req.Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json");
        using var resp = await _http.SendAsync(req);
        if (resp.StatusCode == HttpStatusCode.Unauthorized)
            throw new UnauthorizedAccessException("Неверный код");
        resp.EnsureSuccessStatusCode();
    }
}
