using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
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
    private string _syncStatus = "ожидание синхронизации";
    private WallpaperWindow? _wallpaperWindow;

    private Forms.NotifyIcon? _trayIcon;
    private Forms.ToolStripMenuItem? _widgetModeMenuItem;
    private Forms.ToolStripMenuItem? _wallpaperModeMenuItem;
    private Forms.ToolStripMenuItem? _toggleWidgetMenuItem;
    private Forms.ToolStripMenuItem? _autoStartMenuItem;

    private bool _userHidWidget;
    private bool _syncInProgress;
    private bool _hasActiveModal;
    private int _visibleCols = 1;

    public MainWindow()
    {
        InitializeComponent();
        _config = LocalStorage.LoadConfig();
        _config.Theme ??= ThemeSettings.MonochromePreset();
        _state = LocalStorage.LoadCachedState();

        _selectedDate = ScheduleViewBuilder.EnsureSchoolDay(DateOnly.FromDateTime(DateTime.Today));

        Width = _config.Width >= 300 ? _config.Width : 340;
        Height = _config.Height >= 260 ? _config.Height : 480;

        if (_config.Mode == AppModes.Wallpaper)
        {
            ShowActivated = false;
            Visibility = Visibility.Hidden;
        }

        Loaded += MainWindow_Loaded;
        SourceInitialized += MainWindow_SourceInitialized;
        LocationChanged += (_, _) => SaveWindowGeometry();
        SizeChanged += MainWindow_SizeChanged;
        Closing += MainWindow_Closing;

        SetupTrayIcon();
        ApplyTheme(_config.Theme);
        RecomputeGridCapacity();
        RenderVisibleDays(animateDirection: 0);

        _syncTimer.Interval = TimeSpan.FromSeconds(15);
        _syncTimer.Tick += async (_, _) => await SyncAsync();
        _syncTimer.Start();

        _desktopKeepTimer.Interval = TimeSpan.FromMilliseconds(400);
        _desktopKeepTimer.Tick += (_, _) =>
        {
            bool suppressWidget = _userHidWidget || _config.Mode == AppModes.Wallpaper;
            DesktopInterop.RestoreOnlyIfHidden(this, suppressWidget);
        };
        _desktopKeepTimer.Start();
    }

    private void MainWindow_SourceInitialized(object? sender, EventArgs e)
    {
        DesktopInterop.AttachToDesktopLayer(this, () => !_userHidWidget && _config.Mode == AppModes.Widget);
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
        ApplyMode(_config.Mode, saveConfig: false);
        RecomputeGridCapacity();
        RenderVisibleDays(animateDirection: 0);
        await SyncAsync();
        if (string.IsNullOrWhiteSpace(_config.Pin))
        {
            OpenConnectionDialog();
        }
    }

    private void MainWindow_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        SaveWindowGeometry();
        if (RecomputeGridCapacity())
        {
            RenderVisibleDays(animateDirection: 0);
        }
    }

    private void MainWindow_Closing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        _syncTimer.Stop();
        _desktopKeepTimer.Stop();
        _wallpaperWindow?.Close();
        _trayIcon?.Dispose();
    }

    private void SaveWindowGeometry()
    {
        if (!IsLoaded || _config.Mode == AppModes.Wallpaper) return;
        _config.Left = Left;
        _config.Top = Top;
        _config.Width = Width;
        _config.Height = Height;
        LocalStorage.SaveConfig(_config);
    }

    private bool RecomputeGridCapacity()
    {
        double w = ActualWidth > 0 ? ActualWidth : Width;
        int newCols = Math.Clamp((int)((w - 40) / 245), 1, 6);
        if (newCols == _visibleCols) return false;
        _visibleCols = newCols;
        return true;
    }

    private void ApplyUniformGridShape()
    {
        var grid = FindVisualChild<UniformGrid>(DaysContainer);
        if (grid != null)
        {
            grid.Columns = _visibleCols;
            grid.Rows = 1;
        }
    }

    private static T? FindVisualChild<T>(DependencyObject parent) where T : DependencyObject
    {
        int count = VisualTreeHelper.GetChildrenCount(parent);
        for (int i = 0; i < count; i++)
        {
            var child = VisualTreeHelper.GetChild(parent, i);
            if (child is T typed) return typed;
            var nested = FindVisualChild<T>(child);
            if (nested != null) return nested;
        }
        return null;
    }

    private void SetupTrayIcon()
    {
        var menu = new Forms.ContextMenuStrip
        {
            Renderer = new DarkTrayRenderer(),
            Font = new System.Drawing.Font("Segoe UI", 9.5f),
            ShowImageMargin = true
        };

        var modeItem = new Forms.ToolStripMenuItem("Режим рабочего стола");
        _widgetModeMenuItem = new Forms.ToolStripMenuItem("Обычный виджет")
        {
            Checked = _config.Mode != AppModes.Wallpaper
        };
        _widgetModeMenuItem.Click += (_, _) => Dispatcher.Invoke(() => ApplyMode(AppModes.Widget, saveConfig: true));

        _wallpaperModeMenuItem = new Forms.ToolStripMenuItem("Интерактивный фон")
        {
            Checked = _config.Mode == AppModes.Wallpaper
        };
        _wallpaperModeMenuItem.Click += (_, _) => Dispatcher.Invoke(() => ApplyMode(AppModes.Wallpaper, saveConfig: true));

        modeItem.DropDown = new Forms.ToolStripDropDownMenu
        {
            Renderer = new DarkTrayRenderer(),
            Font = new System.Drawing.Font("Segoe UI", 9.5f)
        };
        modeItem.DropDownItems.Add(_widgetModeMenuItem);
        modeItem.DropDownItems.Add(_wallpaperModeMenuItem);
        menu.Items.Add(modeItem);

        _toggleWidgetMenuItem = new Forms.ToolStripMenuItem("Показать / скрыть виджет", null, (_, _) => ToggleVisibility());
        menu.Items.Add(_toggleWidgetMenuItem);

        menu.Items.Add("Синхронизировать сейчас", null, async (_, _) => await SyncAsync());
        menu.Items.Add("Настройка цветов...", null, (_, _) => Dispatcher.Invoke(OpenColorSettingsDialog));
        menu.Items.Add("Код подключения...", null, (_, _) => Dispatcher.Invoke(OpenConnectionDialog));

        _autoStartMenuItem = new Forms.ToolStripMenuItem("Автозапуск с Windows")
        {
            Checked = DesktopInterop.IsAutoStartEnabled(),
            CheckOnClick = true
        };
        _autoStartMenuItem.CheckedChanged += (_, _) => DesktopInterop.SetAutoStart(_autoStartMenuItem.Checked);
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
        _trayIcon.DoubleClick += (_, _) =>
        {
            if (_config.Mode == AppModes.Widget) ToggleVisibility();
            else Dispatcher.Invoke(() => OpenColorSettingsDialog());
        };
    }

    private void ApplyMode(string mode, bool saveConfig)
    {
        _config.Mode = mode == AppModes.Wallpaper ? AppModes.Wallpaper : AppModes.Widget;
        if (saveConfig) LocalStorage.SaveConfig(_config);

        if (_widgetModeMenuItem != null) _widgetModeMenuItem.Checked = _config.Mode == AppModes.Widget;
        if (_wallpaperModeMenuItem != null) _wallpaperModeMenuItem.Checked = _config.Mode == AppModes.Wallpaper;
        if (_toggleWidgetMenuItem != null) _toggleWidgetMenuItem.Enabled = _config.Mode == AppModes.Widget;

        if (_config.Mode == AppModes.Wallpaper)
        {
            Hide();
            EnsureWallpaperWindow().Show();
            _wallpaperWindow!.ApplyTheme(ThemePalette.From(_config.Theme));
            _wallpaperWindow.UpdateView(_state, _selectedDate, _syncStatus);
        }
        else
        {
            if (_wallpaperWindow != null)
            {
                _wallpaperWindow.Close();
                _wallpaperWindow = null;
            }
            if (!_userHidWidget)
            {
                Show();
                DesktopInterop.RestoreOnlyIfHidden(this, false);
            }
        }
    }

    private WallpaperWindow EnsureWallpaperWindow()
    {
        if (_wallpaperWindow != null) return _wallpaperWindow;
        _wallpaperWindow = new WallpaperWindow(
            onSelectDate: SelectDate,
            onStepWeek: StepWeek,
            onJumpToday: JumpToToday,
            onAddNextHw: () => OpenAddNextHomeworkDialog(),
            onOpenColors: OpenColorSettingsDialog,
            onSyncNow: async () => await SyncAsync(),
            onOpenLesson: OpenHomeworkForRow,
            onToggleDone: ToggleDoneForRow,
            hasActiveModal: () => _hasActiveModal
        );
        return _wallpaperWindow;
    }

    private void ApplyTheme(ThemeSettings theme)
    {
        var palette = ThemePalette.From(theme);
        WallpaperWindow.ApplyPaletteToResources(Resources, palette);
        _wallpaperWindow?.ApplyTheme(palette);
    }

    private void ToggleVisibility()
    {
        Dispatcher.Invoke(() =>
        {
            if (_config.Mode == AppModes.Wallpaper) return;
            if (IsVisible && !_userHidWidget)
            {
                _userHidWidget = true;
                Hide();
            }
            else
            {
                _userHidWidget = false;
                Show();
                DesktopInterop.RestoreOnlyIfHidden(this, false);
            }
        });
    }

    private async Task<bool> EnsurePhoneDiscoveredAsync()
    {
        if (string.IsNullOrWhiteSpace(_config.Pin))
        {
            UpdateSyncStatus("нужен код");
            return false;
        }
        if (!string.IsNullOrWhiteSpace(_config.LastKnownIp)) return true;

        var found = await _syncClient.DiscoverPhoneAsync();
        if (found != null)
        {
            _config.LastKnownIp = found.Value.ip;
            _config.Port = found.Value.port;
            LocalStorage.SaveConfig(_config);
            return true;
        }
        return false;
    }

    private async Task SyncAsync()
    {
        if (_syncInProgress) return;
        _syncInProgress = true;
        try
        {
            if (!await EnsurePhoneDiscoveredAsync())
            {
                UpdateSyncStatus(string.IsNullOrWhiteSpace(_config.Pin) ? "нужен код" : "телефон не найден");
                return;
            }

            var from = _selectedDate.AddDays(-7);
            var to = _selectedDate.AddDays(21);
            try
            {
                var state = await _syncClient.FetchStateAsync(_config.LastKnownIp!, _config.Port, _config.Pin, from, to);
                if (state != null)
                {
                    _state = state;
                    LocalStorage.SaveCachedState(state);
                    UpdateSyncStatus("синхронизировано");
                    RenderVisibleDays(animateDirection: 0);
                }
            }
            catch (UnauthorizedAccessException)
            {
                UpdateSyncStatus("неверный код");
            }
            catch
            {
                _config.LastKnownIp = null;
                var found = await _syncClient.DiscoverPhoneAsync();
                if (found != null)
                {
                    _config.LastKnownIp = found.Value.ip;
                    _config.Port = found.Value.port;
                    LocalStorage.SaveConfig(_config);
                    var state = await _syncClient.FetchStateAsync(_config.LastKnownIp, _config.Port, _config.Pin, from, to);
                    if (state != null)
                    {
                        _state = state;
                        LocalStorage.SaveCachedState(state);
                        UpdateSyncStatus("синхронизировано");
                        RenderVisibleDays(animateDirection: 0);
                        return;
                    }
                }
                UpdateSyncStatus("офлайн");
            }
        }
        finally
        {
            _syncInProgress = false;
        }
    }

    private void UpdateSyncStatus(string status)
    {
        _syncStatus = status;
        if (_trayIcon != null)
        {
            _trayIcon.Text = $"dnevnik • {status}";
        }
        _wallpaperWindow?.UpdateView(_state, _selectedDate, _syncStatus);
    }

    private void SelectDate(DateOnly newDate)
    {
        var target = ScheduleViewBuilder.EnsureSchoolDay(newDate);
        int dir = target == _selectedDate ? 0 : (target > _selectedDate ? 1 : -1);
        _selectedDate = target;
        RenderVisibleDays(animateDirection: dir);
    }

    private void StepWeek(int weeks)
    {
        var next = ScheduleViewBuilder.EnsureSchoolDay(_selectedDate.AddDays(weeks * 7));
        _selectedDate = next;
        RenderVisibleDays(animateDirection: weeks >= 0 ? 1 : -1);
    }

    private void JumpToToday()
    {
        SelectDate(DateOnly.FromDateTime(DateTime.Today));
    }

    private void RenderVisibleDays(int animateDirection)
    {
        var monday = ScheduleViewBuilder.GetWeekMonday(_selectedDate);
        var saturday = monday.AddDays(5);
        var ru = CultureInfo.GetCultureInfo("ru-RU");
        WeekRangeLabel.Text = monday.Month == saturday.Month
            ? $"{monday.Day} – {saturday.Day} {saturday.ToString("MMM yyyy", ru)}"
            : $"{monday.ToString("d MMM", ru)} – {saturday.ToString("d MMM", ru)}";

        var today = ScheduleViewBuilder.EnsureSchoolDay(DateOnly.FromDateTime(DateTime.Today));
        TodayJumpButton.Visibility = _selectedDate != today ? Visibility.Visible : Visibility.Collapsed;

        WeekStripItems.ItemsSource = ScheduleViewBuilder.BuildWeekStrip(_state, _selectedDate);

        if (_state == null)
        {
            DaysContainer.ItemsSource = Array.Empty<DayColumnView>();
            EmptyStateText.Visibility = Visibility.Visible;
        }
        else
        {
            EmptyStateText.Visibility = Visibility.Collapsed;
            var visibleDates = ScheduleViewBuilder.ComputeVisibleDates(_selectedDate, _visibleCols);
            DaysContainer.ItemsSource = visibleDates
                .Select(d => ScheduleViewBuilder.BuildDayColumn(_state, d, _selectedDate))
                .ToList();
            Dispatcher.BeginInvoke(ApplyUniformGridShape, DispatcherPriority.Loaded);
        }

        if (animateDirection != 0 && IsVisible)
        {
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
            DaysSlideTransform.BeginAnimation(
                TranslateTransform.XProperty,
                new DoubleAnimation(animateDirection * 24, 0, TimeSpan.FromMilliseconds(210)) { EasingFunction = ease }
            );
            DaysContainer.BeginAnimation(
                OpacityProperty,
                new DoubleAnimation(0.35, 1.0, TimeSpan.FromMilliseconds(200)) { EasingFunction = ease }
            );
        }

        _wallpaperWindow?.UpdateView(_state, _selectedDate, _syncStatus);
    }

    private void DragHeader_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ButtonState == MouseButtonState.Pressed) DragMove();
    }

    private void PrevWeek_Click(object sender, RoutedEventArgs e) => StepWeek(-1);
    private void NextWeek_Click(object sender, RoutedEventArgs e) => StepWeek(1);
    private void TodayJumpButton_Click(object sender, RoutedEventArgs e) => JumpToToday();

    private void DayHeaderText_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        e.Handled = true;
        JumpToToday();
    }

    private void WeekStripDay_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is WeekStripDayView day)
        {
            SelectDate(day.Date);
        }
    }

    private void HomeworkCheckBox_Click(object sender, RoutedEventArgs e)
    {
        e.Handled = true;
        if (sender is System.Windows.Controls.CheckBox cb && cb.DataContext is LessonRowView row && row.HomeworkId != null)
        {
            ToggleDoneForRow(row, cb.IsChecked == true);
        }
    }

    private async void ToggleDoneForRow(LessonRowView row, bool newDone)
    {
        if (row.HomeworkId == null || !await EnsurePhoneDiscoveredAsync()) return;
        try
        {
            await _syncClient.ToggleDoneAsync(_config.LastKnownIp!, _config.Port, _config.Pin, row.HomeworkId.Value, newDone);
            await SyncAsync();
        }
        catch { }
    }

    private void LessonCard_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is LessonRowView row)
        {
            OpenHomeworkForRow(row);
        }
    }

    private async void OpenHomeworkForRow(LessonRowView row)
    {
        if (string.IsNullOrWhiteSpace(_config.Pin))
        {
            OpenConnectionDialog();
            return;
        }
        _hasActiveModal = true;
        try
        {
            var dlg = new HomeworkDialog(row.SubjectName, row.HomeworkText, row.IsDone, isNextMode: false, _state?.Subjects ?? []);
            if (dlg.ShowDialog() == true && await EnsurePhoneDiscoveredAsync())
            {
                try
                {
                    await _syncClient.SaveHomeworkAsync(
                        _config.LastKnownIp!, _config.Port, _config.Pin,
                        row.HomeworkId, row.DateStr, row.SubjectName, dlg.HomeworkTextResult, dlg.IsDoneResult, row.ScheduleSlotId
                    );
                    await SyncAsync();
                }
                catch { }
            }
        }
        finally
        {
            _hasActiveModal = false;
            DesktopInterop.RestoreOnlyIfHidden(this, _userHidWidget || _config.Mode == AppModes.Wallpaper);
        }
    }

    private void AddNextHwButton_Click(object sender, RoutedEventArgs e) => OpenAddNextHomeworkDialog();

    private async void OpenAddNextHomeworkDialog()
    {
        if (string.IsNullOrWhiteSpace(_config.Pin))
        {
            OpenConnectionDialog();
            return;
        }
        _hasActiveModal = true;
        try
        {
            var dlg = new HomeworkDialog("", "", false, isNextMode: true, _state?.Subjects ?? []);
            if (dlg.ShowDialog() == true && !string.IsNullOrWhiteSpace(dlg.SubjectResult) && await EnsurePhoneDiscoveredAsync())
            {
                try
                {
                    await _syncClient.SaveNextLessonHomeworkAsync(
                        _config.LastKnownIp!, _config.Port, _config.Pin,
                        dlg.SubjectResult, dlg.HomeworkTextResult
                    );
                    await SyncAsync();
                }
                catch { }
            }
        }
        finally
        {
            _hasActiveModal = false;
            DesktopInterop.RestoreOnlyIfHidden(this, _userHidWidget || _config.Mode == AppModes.Wallpaper);
        }
    }

    private async void OpenConnectionDialog()
    {
        _hasActiveModal = true;
        try
        {
            var dlg = new ConnectionDialog(_syncClient, _config.Pin);
            if (dlg.ShowDialog() == true)
            {
                _config.Pin = dlg.PinResult;
                if (!string.IsNullOrWhiteSpace(dlg.DiscoveredIpResult))
                {
                    _config.LastKnownIp = dlg.DiscoveredIpResult;
                    _config.Port = dlg.DiscoveredPortResult;
                }
                else
                {
                    _config.LastKnownIp = null;
                }
                LocalStorage.SaveConfig(_config);
                await SyncAsync();
            }
        }
        finally
        {
            _hasActiveModal = false;
            DesktopInterop.RestoreOnlyIfHidden(this, _userHidWidget || _config.Mode == AppModes.Wallpaper);
        }
    }

    private void OpenColorSettingsDialog()
    {
        _hasActiveModal = true;
        try
        {
            var dlg = new ColorSettingsDialog(_config.Theme, preview => ApplyTheme(preview));
            if (dlg.ShowDialog() == true)
            {
                _config.Theme = dlg.ResultTheme;
                LocalStorage.SaveConfig(_config);
                ApplyTheme(_config.Theme);
            }
            else
            {
                ApplyTheme(_config.Theme);
            }
        }
        finally
        {
            _hasActiveModal = false;
            DesktopInterop.RestoreOnlyIfHidden(this, _userHidWidget || _config.Mode == AppModes.Wallpaper);
        }
    }
}