using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;
using Forms = System.Windows.Forms;

namespace DnevnikWidget;

public partial class MainWindow : Window
{
    private readonly SyncClient _syncClient = new();
    private readonly DispatcherTimer _syncTimer = new();
    private readonly DispatcherTimer _desktopKeepTimer = new();
    private readonly WidgetConfig _config;
    private SyncStateResponse? _state;
    private DateOnly _selectedDate;
    private Forms.NotifyIcon? _trayIcon;
    private Forms.ToolStripMenuItem? _autoStartMenuItem;

    public MainWindow()
    {
        InitializeComponent();
        _config = LocalStorage.LoadConfig();
        _state = LocalStorage.LoadCachedState();

        var today = DateOnly.FromDateTime(DateTime.Today);
        if (today.DayOfWeek == DayOfWeek.Sunday) today = today.AddDays(1);
        _selectedDate = today;

        Loaded += MainWindow_Loaded;
        SourceInitialized += MainWindow_SourceInitialized;
        LocationChanged += (_, _) => SaveWindowPosition();
        Closing += MainWindow_Closing;

        SetupTrayIcon();
        RenderSelectedDay();

        _syncTimer.Interval = TimeSpan.FromSeconds(20);
        _syncTimer.Tick += async (_, _) => await SyncAsync();
        _syncTimer.Start();

        _desktopKeepTimer.Interval = TimeSpan.FromSeconds(2);
        _desktopKeepTimer.Tick += (_, _) =>
        {
            if (IsVisible) DesktopInterop.SendToBottom(this);
        };
        _desktopKeepTimer.Start();
    }

    private void MainWindow_SourceInitialized(object? sender, EventArgs e)
    {
        DesktopInterop.AttachToDesktopLayer(this);
        if (_config.Left >= 0)
        {
            Left = _config.Left;
            Top = _config.Top;
        }
        else
        {
            var area = SystemParameters.WorkArea;
            Left = area.Right - Width - 24;
            Top = 32;
        }
    }

    private async void MainWindow_Loaded(object sender, RoutedEventArgs e)
    {
        await SyncAsync();
        if (string.IsNullOrWhiteSpace(_config.PhoneIp) || string.IsNullOrWhiteSpace(_config.Pin))
        {
            OpenConnectionDialog();
        }
    }

    private void MainWindow_Closing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        _syncTimer.Stop();
        _desktopKeepTimer.Stop();
        _trayIcon?.Dispose();
    }

    private void SaveWindowPosition()
    {
        if (!IsLoaded) return;
        _config.Left = Left;
        _config.Top = Top;
        LocalStorage.SaveConfig(_config);
    }

    private void SetupTrayIcon()
    {
        var menu = new Forms.ContextMenuStrip();
        menu.Items.Add("Показать / скрыть виджет", null, (_, _) => ToggleVisibility());
        menu.Items.Add("Синхронизировать сейчас", null, async (_, _) => await SyncAsync());
        menu.Items.Add("Подключение (IP / PIN)...", null, (_, _) => Dispatcher.Invoke(OpenConnectionDialog));

        _autoStartMenuItem = new Forms.ToolStripMenuItem("Автозапуск с Windows")
        {
            Checked = DesktopInterop.IsAutoStartEnabled(),
            CheckOnClick = true
        };
        _autoStartMenuItem.CheckedChanged += (_, _) =>
        {
            DesktopInterop.SetAutoStart(_autoStartMenuItem.Checked);
        };
        menu.Items.Add(_autoStartMenuItem);
        menu.Items.Add(new Forms.ToolStripSeparator());
        menu.Items.Add("Выход", null, (_, _) =>
        {
            _trayIcon?.Dispose();
            System.Windows.Application.Current.Shutdown();
        });

        _trayIcon = new Forms.NotifyIcon
        {
            Icon = DesktopInterop.CreateMinimalTrayIcon(),
            Text = "dnevnik • Расписание 9а",
            Visible = true,
            ContextMenuStrip = menu
        };
        _trayIcon.DoubleClick += (_, _) => ToggleVisibility();
    }

    private void ToggleVisibility()
    {
        Dispatcher.Invoke(() =>
        {
            if (IsVisible)
            {
                Hide();
            }
            else
            {
                Show();
                DesktopInterop.SendToBottom(this);
            }
        });
    }

    private async Task SyncAsync()
    {
        try
        {
            if (string.IsNullOrWhiteSpace(_config.PhoneIp))
            {
                var found = await _syncClient.DiscoverPhoneAsync();
                if (found != null)
                {
                    _config.PhoneIp = found.Value.ip;
                    _config.Port = found.Value.port;
                    LocalStorage.SaveConfig(_config);
                }
            }

            if (string.IsNullOrWhiteSpace(_config.PhoneIp) || string.IsNullOrWhiteSpace(_config.Pin))
            {
                SetStatus(false, "нужен PIN");
                return;
            }

            var from = _selectedDate.AddDays(-7);
            var to = _selectedDate.AddDays(21);
            var state = await _syncClient.FetchStateAsync(_config.PhoneIp, _config.Port, _config.Pin, from, to);
            if (state != null)
            {
                _state = state;
                LocalStorage.SaveCachedState(state);
                SetStatus(true, "Wi-Fi");
                RenderSelectedDay();
            }
        }
        catch (UnauthorizedAccessException)
        {
            SetStatus(false, "неверный PIN");
        }
        catch
        {
            // Retry UDP discovery next cycle in case phone IP changed
            var found = await _syncClient.DiscoverPhoneAsync();
            if (found != null && found.Value.ip != _config.PhoneIp)
            {
                _config.PhoneIp = found.Value.ip;
                _config.Port = found.Value.port;
                LocalStorage.SaveConfig(_config);
                await SyncAsync();
                return;
            }
            SetStatus(false, "офлайн");
        }
    }

    private void SetStatus(bool online, string label)
    {
        StatusDot.Fill = new SolidColorBrush(online
            ? System.Windows.Media.Color.FromRgb(34, 197, 94)
            : System.Windows.Media.Color.FromRgb(107, 114, 128));
        StatusLabel.Text = $" • {label}";
    }

    private void RenderSelectedDay()
    {
        var ru = CultureInfo.GetCultureInfo("ru-RU");
        var dayText = _selectedDate.ToString("dddd, d MMM", ru);
        DayHeaderText.Text = char.ToUpper(dayText[0], ru) + dayText[1..];

        if (_state == null)
        {
            LessonsList.ItemsSource = Array.Empty<LessonRowView>();
            EmptyStateText.Visibility = Visibility.Visible;
            IncompleteBanner.Visibility = Visibility.Collapsed;
            return;
        }

        var dateStr = _selectedDate.ToString("yyyy-MM-dd");
        var dow = _selectedDate.DayOfWeek == DayOfWeek.Sunday ? 1 : (int)_selectedDate.DayOfWeek;
        var dayMeta = _state.OverrideMeta.FirstOrDefault(m => m.Date == dateStr);
        var dayOverrides = _state.Overrides.Where(o => o.Date == dateStr).OrderBy(o => o.LessonNumber).ToList();
        var isOverridden = dayMeta != null || dayOverrides.Count > 0;
        IncompleteBanner.Visibility = dayMeta?.IsIncomplete == true ? Visibility.Visible : Visibility.Collapsed;

        var remainingHw = _state.Homework.Where(h => h.Date == dateStr).ToList();
        var rows = new List<LessonRowView>();

        if (isOverridden)
        {
            foreach (var ov in dayOverrides)
            {
                var hw = PopMatchingHw(remainingHw, null, ov.SubjectName);
                rows.Add(BuildRow($"{ov.LessonNumber}.", ov.SubjectName, ov.StartTime, ov.EndTime, ov.Room, hw, null, dateStr));
            }
        }
        else
        {
            var baseSlots = _state.BaseSchedule.Where(s => s.DayOfWeek == dow).OrderBy(s => s.LessonNumber).ToList();
            foreach (var s in baseSlots)
            {
                var hw = PopMatchingHw(remainingHw, s.Id, s.SubjectName);
                rows.Add(BuildRow($"{s.LessonNumber}.", s.SubjectName, s.StartTime, s.EndTime, s.Room, hw, s.Id, dateStr));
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

        LessonsList.ItemsSource = rows;
        EmptyStateText.Visibility = rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private static LessonRowView BuildRow(
        string numLabel,
        string subject,
        string start,
        string end,
        string room,
        HomeworkDto? hw,
        long? slotId,
        string dateStr)
    {
        var roomText = string.IsNullOrWhiteSpace(room) || room == "—" ? "каб. —" :
            (char.IsDigit(room.Trim()[0]) ? $"каб. {room}" : room);
        var hasHw = hw != null && (!string.IsNullOrWhiteSpace(hw.Text) || hw.Photos.Count > 0);
        return new LessonRowView
        {
            NumberLabel = numLabel,
            SubjectName = subject,
            MetaLine = $"{start} – {end} • {roomText}",
            HomeworkText = hw != null ? FormatHwText(hw) : "",
            HasHomework = hasHw,
            IsDone = hw?.IsDone == true,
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

    private void DragHeader_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ButtonState == MouseButtonState.Pressed)
            DragMove();
    }

    private void PrevDay_Click(object sender, RoutedEventArgs e)
    {
        _selectedDate = _selectedDate.AddDays(-1);
        if (_selectedDate.DayOfWeek == DayOfWeek.Sunday) _selectedDate = _selectedDate.AddDays(-1);
        RenderSelectedDay();
    }

    private void NextDay_Click(object sender, RoutedEventArgs e)
    {
        _selectedDate = _selectedDate.AddDays(1);
        if (_selectedDate.DayOfWeek == DayOfWeek.Sunday) _selectedDate = _selectedDate.AddDays(1);
        RenderSelectedDay();
    }

    private void DayHeaderText_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        var today = DateOnly.FromDateTime(DateTime.Today);
        if (today.DayOfWeek == DayOfWeek.Sunday) today = today.AddDays(1);
        _selectedDate = today;
        RenderSelectedDay();
    }

    private async void SyncButton_Click(object sender, RoutedEventArgs e)
    {
        await SyncAsync();
    }

    private async void HomeworkCheckBox_Click(object sender, RoutedEventArgs e)
    {
        e.Handled = true;
        if (sender is System.Windows.Controls.CheckBox cb && cb.DataContext is LessonRowView row && row.HomeworkId != null)
        {
            if (string.IsNullOrWhiteSpace(_config.PhoneIp) || string.IsNullOrWhiteSpace(_config.Pin)) return;
            try
            {
                var newDone = cb.IsChecked == true;
                await _syncClient.ToggleDoneAsync(_config.PhoneIp, _config.Port, _config.Pin, row.HomeworkId.Value, newDone);
                await SyncAsync();
            }
            catch { }
        }
    }

    private async void LessonCard_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is LessonRowView row)
        {
            if (string.IsNullOrWhiteSpace(_config.PhoneIp) || string.IsNullOrWhiteSpace(_config.Pin))
            {
                OpenConnectionDialog();
                return;
            }
            var dlg = new HomeworkDialog(row.SubjectName, row.HomeworkText, row.IsDone, isNextMode: false, _state?.Subjects ?? []);
            if (dlg.ShowDialog() == true)
            {
                try
                {
                    await _syncClient.SaveHomeworkAsync(
                        _config.PhoneIp, _config.Port, _config.Pin,
                        row.HomeworkId, row.DateStr, row.SubjectName, dlg.HomeworkTextResult, dlg.IsDoneResult, row.ScheduleSlotId
                    );
                    await SyncAsync();
                }
                catch { }
            }
            DesktopInterop.SendToBottom(this);
        }
    }

    private async void AddNextHwButton_Click(object sender, RoutedEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(_config.PhoneIp) || string.IsNullOrWhiteSpace(_config.Pin))
        {
            OpenConnectionDialog();
            return;
        }
        var dlg = new HomeworkDialog("", "", false, isNextMode: true, _state?.Subjects ?? []);
        if (dlg.ShowDialog() == true && !string.IsNullOrWhiteSpace(dlg.SubjectResult))
        {
            try
            {
                await _syncClient.SaveNextLessonHomeworkAsync(
                    _config.PhoneIp, _config.Port, _config.Pin,
                    dlg.SubjectResult, dlg.HomeworkTextResult
                );
                await SyncAsync();
            }
            catch { }
        }
        DesktopInterop.SendToBottom(this);
    }

    private async void OpenConnectionDialog()
    {
        var dlg = new ConnectionDialog(_syncClient, _config.PhoneIp ?? "", _config.Pin);
        if (dlg.ShowDialog() == true)
        {
            _config.PhoneIp = dlg.IpResult;
            _config.Pin = dlg.PinResult;
            LocalStorage.SaveConfig(_config);
            await SyncAsync();
        }
        DesktopInterop.SendToBottom(this);
    }
}
