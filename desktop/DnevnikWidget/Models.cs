using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace DnevnikWidget;

public sealed class WidgetConfig
{
    public string? PhoneIp { get; set; }
    public int Port { get; set; } = 8765;
    public string Pin { get; set; } = "";
    public double Left { get; set; } = -1;
    public double Top { get; set; } = 40;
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
    public long? HomeworkId { get; set; }
    public long? ScheduleSlotId { get; set; }
    public string DateStr { get; set; } = "";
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
    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromSeconds(4) };

    public async Task<(string ip, int port, string device)?> DiscoverPhoneAsync()
    {
        try
        {
            using var udp = new UdpClient();
            udp.EnableBroadcast = true;
            var payload = Encoding.UTF8.GetBytes("DNEVNIK_DISCOVER");
            await udp.SendAsync(payload, payload.Length, new IPEndPoint(IPAddress.Broadcast, 8766));

            var receiveTask = udp.ReceiveAsync();
            var completed = await Task.WhenAny(receiveTask, Task.Delay(1200));
            if (completed != receiveTask) return null;

            var result = receiveTask.Result;
            var text = Encoding.UTF8.GetString(result.Buffer).Trim();
            var parts = text.Split('|');
            if (parts.Length >= 2 && parts[0] == "DNEVNIK_HERE" && int.TryParse(parts[1], out var port))
            {
                var device = parts.Length >= 3 ? parts[2] : "Android";
                return (result.RemoteEndPoint.Address.ToString(), port, device);
            }
        }
        catch { }
        return null;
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
            throw new UnauthorizedAccessException("Неверный PIN");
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
            throw new UnauthorizedAccessException("Неверный PIN");
        resp.EnsureSuccessStatusCode();
    }
}
