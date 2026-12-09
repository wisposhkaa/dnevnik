using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace DnevnikWidget;

public sealed class WidgetConfig
{
    public string? LastKnownIp { get; set; }
    public int Port { get; set; } = 8765;
    public string Pin { get; set; } = "";
    public double Left { get; set; } = -1;
    public double Top { get; set; } = 40;
    public double Width { get; set; } = 340;
    public double Height { get; set; } = 480;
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
    public bool IsIncomplete { get; set; }
    public bool IsEmpty { get; set; }
    public List<LessonRowView> Lessons { get; set; } = [];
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
