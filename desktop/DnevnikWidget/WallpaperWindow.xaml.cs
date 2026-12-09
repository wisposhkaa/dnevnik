using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace DnevnikWidget;

public sealed class CalendarDayCell
{
    public DateOnly Date { get; init; }
    public string Label { get; init; } = "";
    public bool IsCurrentMonth { get; init; }
    public bool IsToday { get; init; }
    public bool IsSelected { get; init; }
}

public partial class WallpaperWindow : Window
{
    private readonly Action<DateOnly> _onSelectDate;
    private readonly Action<int> _onStepWeek;
    private readonly Action _onJumpToday;
    private readonly Action _onAddNextHw;
    private readonly Action _onOpenColors;
    private readonly Action _onSyncNow;
    private readonly Action<LessonRowView> _onOpenLesson;
    private readonly Action<LessonRowView, bool> _onToggleDone;
    private readonly Func<bool> _hasActiveModal;

    private DesktopWallpaperMouseHook? _mouseHook;
    private DateOnly _selectedDate = ScheduleViewBuilder.EnsureSchoolDay(DateOnly.FromDateTime(DateTime.Today));
    private DateOnly _calendarMonth = new(DateTime.Today.Year, DateTime.Today.Month, 1);
    private bool _calendarOpen;
    private bool _hitRefreshQueued;
    private DateOnly? _lastAnimatedDate;

    public WallpaperWindow(
        Action<DateOnly> onSelectDate,
        Action<int> onStepWeek,
        Action onJumpToday,
        Action onAddNextHw,
        Action onOpenColors,
        Action onSyncNow,
        Action<LessonRowView> onOpenLesson,
        Action<LessonRowView, bool> onToggleDone,
        Func<bool> hasActiveModal)
    {
        _onSelectDate = onSelectDate;
        _onStepWeek = onStepWeek;
        _onJumpToday = onJumpToday;
        _onAddNextHw = onAddNextHw;
        _onOpenColors = onOpenColors;
        _onSyncNow = onSyncNow;
        _onOpenLesson = onOpenLesson;
        _onToggleDone = onToggleDone;
        _hasActiveModal = hasActiveModal;

        InitializeComponent();

        Left = 0;
        Top = 0;
        Width = SystemParameters.PrimaryScreenWidth;
        Height = SystemParameters.PrimaryScreenHeight;

        SourceInitialized += WallpaperWindow_SourceInitialized;
        LayoutUpdated += (_, _) => QueueRefreshHitRegions();
        Closing += (_, _) =>
        {
            _mouseHook?.Dispose();
            _mouseHook = null;
        };
    }

    private void WallpaperWindow_SourceInitialized(object? sender, EventArgs e)
    {
        var hwnd = new WindowInteropHelper(this).Handle;
        DesktopInterop.AttachAsWallpaper(this);

        _mouseHook = new DesktopWallpaperMouseHook
        {
            WallpaperHwnd = hwnd,
            ShouldHandle = () => IsVisible && !_hasActiveModal(),
            OnClick = (x, y) => Dispatcher.BeginInvoke(() => HandleHookClick(x, y)),
            OnWheel = (x, y, delta) => Dispatcher.BeginInvoke(() => HandleHookWheel(x, y, delta))
        };
        QueueRefreshHitRegions();
    }

    public void ApplyTheme(ThemePalette palette)
    {
        ApplyPaletteToResources(Resources, palette);
    }

    internal static void ApplyPaletteToResources(ResourceDictionary res, ThemePalette p)
    {
        res["ThemeWallpaperBg"] = p.WallpaperBg;
        res["ThemeWindowBg"] = p.WindowBg;
        res["ThemeCardBg"] = p.CardBg;
        res["ThemeSurfaceAltBg"] = p.SurfaceAltBg;
        res["ThemeBorder"] = p.BorderBrush;
        res["ThemeSubtleBorder"] = p.SubtleBorderBrush;
        res["ThemeTextPrimary"] = p.TextPrimary;
        res["ThemeTextSecondary"] = p.TextSecondary;
        res["ThemeTextHomework"] = p.TextHomework;
        res["ThemeTextDone"] = p.TextDone;
        res["ThemeAccentBg"] = p.AccentBg;
        res["ThemeAccentFg"] = p.AccentFg;
        res["ThemeHoverRowBg"] = p.HoverRowBg;
        res["ThemeCurrentRowBg"] = p.CurrentRowBg;
    }

    public void UpdateView(SyncStateResponse? state, DateOnly selectedDate, string syncStatus)
    {
        var prevDate = _lastAnimatedDate;
        _selectedDate = ScheduleViewBuilder.EnsureSchoolDay(selectedDate);
        _lastAnimatedDate = _selectedDate;

        StatusText.Text = syncStatus;

        var monday = ScheduleViewBuilder.GetWeekMonday(_selectedDate);
        var saturday = monday.AddDays(5);
        var ru = CultureInfo.GetCultureInfo("ru-RU");
        WeekTitleText.Text = monday.Month == saturday.Month
            ? $"{monday.Day} – {saturday.Day} {saturday.ToString("MMMM yyyy", ru)}"
            : $"{monday.ToString("d MMM", ru)} – {saturday.ToString("d MMM yyyy", ru)}";

        var currentMonday = ScheduleViewBuilder.GetWeekMonday(DateOnly.FromDateTime(DateTime.Today));
        TodayButton.Visibility = monday != currentMonday ? Visibility.Visible : Visibility.Collapsed;

        WeekStripItems.ItemsSource = ScheduleViewBuilder.BuildWeekStrip(state, _selectedDate);

        if (state == null)
        {
            WeekColumnsContainer.ItemsSource = Array.Empty<DayColumnView>();
            EmptyStateText.Visibility = Visibility.Visible;
        }
        else
        {
            EmptyStateText.Visibility = Visibility.Collapsed;
            var weekDates = Enumerable.Range(0, 6).Select(i => monday.AddDays(i)).ToList();
            WeekColumnsContainer.ItemsSource = weekDates
                .Select(d => ScheduleViewBuilder.BuildDayColumn(state, d, _selectedDate))
                .ToList();
        }

        if (prevDate != null && ScheduleViewBuilder.GetWeekMonday(prevDate.Value) != monday)
        {
            int dir = monday > ScheduleViewBuilder.GetWeekMonday(prevDate.Value) ? 1 : -1;
            AnimateWeekTransition(dir);
        }

        if (_calendarOpen)
        {
            RenderMonthCalendar();
        }

        QueueRefreshHitRegions();
    }

    private void AnimateWeekTransition(int dir)
    {
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        WeekSlideTransform.BeginAnimation(
            TranslateTransform.XProperty,
            new DoubleAnimation(dir * 34, 0, TimeSpan.FromMilliseconds(240)) { EasingFunction = ease }
        );
        WeekColumnsContainer.BeginAnimation(
            OpacityProperty,
            new DoubleAnimation(0.25, 1.0, TimeSpan.FromMilliseconds(220)) { EasingFunction = ease }
        );
    }

    private void RenderMonthCalendar()
    {
        var ru = CultureInfo.GetCultureInfo("ru-RU");
        var monthTitle = _calendarMonth.ToString("MMMM yyyy", ru);
        CalendarMonthLabel.Text = char.ToUpper(monthTitle[0], ru) + monthTitle[1..];

        var firstOfMonth = new DateOnly(_calendarMonth.Year, _calendarMonth.Month, 1);
        int delta = ((int)firstOfMonth.DayOfWeek + 6) % 7;
        var gridStart = firstOfMonth.AddDays(-delta);
        var today = DateOnly.FromDateTime(DateTime.Today);

        var cells = new List<CalendarDayCell>(42);
        for (int i = 0; i < 42; i++)
        {
            var d = gridStart.AddDays(i);
            cells.Add(new CalendarDayCell
            {
                Date = d,
                Label = d.Day.ToString(CultureInfo.InvariantCulture),
                IsCurrentMonth = d.Month == _calendarMonth.Month,
                IsToday = d == today,
                IsSelected = d == _selectedDate
            });
        }
        MonthCalendarGrid.ItemsSource = cells;
    }

    private void ToggleCalendar(bool? forceOpen = null)
    {
        _calendarOpen = forceOpen ?? !_calendarOpen;
        if (_calendarOpen)
        {
            _calendarMonth = new DateOnly(_selectedDate.Year, _selectedDate.Month, 1);
            RenderMonthCalendar();
            MonthCalendarPanel.Visibility = Visibility.Visible;
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
            MonthCalendarPanel.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(180)) { EasingFunction = ease });
            CalendarDropTransform.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(-12, 0, TimeSpan.FromMilliseconds(200)) { EasingFunction = ease });
        }
        else
        {
            MonthCalendarPanel.Visibility = Visibility.Collapsed;
        }
        QueueRefreshHitRegions();
    }

    private void QueueRefreshHitRegions()
    {
        if (_mouseHook == null || _hitRefreshQueued || !IsVisible) return;
        _hitRefreshQueued = true;
        Dispatcher.BeginInvoke(() =>
        {
            _hitRefreshQueued = false;
            RefreshHitRegionsNow();
        }, System.Windows.Threading.DispatcherPriority.Loaded);
    }

    private void RefreshHitRegionsNow()
    {
        if (_mouseHook == null || !IsVisible || PresentationSource.FromVisual(this) == null) return;

        var interactive = new List<Rect>();
        var scrollable = new List<Rect>();

        CollectHitRects(WorkspaceRoot, interactive, scrollable);
        _mouseHook.UpdateRegions([.. interactive], [.. scrollable]);
    }

    private static void CollectHitRects(DependencyObject root, List<Rect> interactive, List<Rect> scrollable)
    {
        int count = VisualTreeHelper.GetChildrenCount(root);
        for (int i = 0; i < count; i++)
        {
            var child = VisualTreeHelper.GetChild(root, i);
            if (child is UIElement ui && (!ui.IsVisible || ui.RenderSize.Width <= 0 || ui.RenderSize.Height <= 0))
            {
                continue;
            }

            if (child is FrameworkElement fe)
            {
                if (fe is ScrollViewer)
                {
                    if (TryGetScreenRect(fe, out var r)) scrollable.Add(r);
                }
                else if (fe is System.Windows.Controls.Button ||
                         fe is System.Windows.Controls.CheckBox ||
                         (fe.Tag as string) == "Interactive")
                {
                    if (TryGetScreenRect(fe, out var r)) interactive.Add(r);
                }
            }
            CollectHitRects(child, interactive, scrollable);
        }
    }

    private static bool TryGetScreenRect(FrameworkElement fe, out Rect rect)
    {
        rect = Rect.Empty;
        try
        {
            if (PresentationSource.FromVisual(fe) == null) return false;
            var tl = fe.PointToScreen(new System.Windows.Point(0, 0));
            var br = fe.PointToScreen(new System.Windows.Point(fe.ActualWidth, fe.ActualHeight));
            rect = new Rect(tl, br);
            return rect.Width > 0 && rect.Height > 0;
        }
        catch
        {
            return false;
        }
    }

    private void HandleHookClick(int screenX, int screenY)
    {
        if (!IsVisible || PresentationSource.FromVisual(this) == null) return;
        var localPt = PointFromScreen(new System.Windows.Point(screenX, screenY));
        var hit = VisualTreeHelper.HitTest(this, localPt);
        DependencyObject? cur = hit?.VisualHit;

        while (cur != null)
        {
            if (cur is System.Windows.Controls.CheckBox cb && cb.DataContext is LessonRowView cbRow && cbRow.HomeworkId != null)
            {
                _onToggleDone(cbRow, !(cb.IsChecked == true));
                return;
            }
            if (cur is System.Windows.Controls.Button btn)
            {
                btn.RaiseEvent(new RoutedEventArgs(System.Windows.Controls.Primitives.ButtonBase.ClickEvent));
                return;
            }
            if (cur is FrameworkElement fe && (fe.Tag as string) == "Interactive")
            {
                if (fe.DataContext is WeekStripDayView stripDay)
                {
                    _onSelectDate(stripDay.Date);
                    return;
                }
                if (fe.DataContext is CalendarDayCell cell)
                {
                    _onSelectDate(cell.Date);
                    ToggleCalendar(false);
                    return;
                }
                if (fe.DataContext is LessonRowView row)
                {
                    _onOpenLesson(row);
                    return;
                }
            }
            cur = VisualTreeHelper.GetParent(cur);
        }
    }

    private void HandleHookWheel(int screenX, int screenY, int delta)
    {
        if (!IsVisible || PresentationSource.FromVisual(this) == null) return;
        var localPt = PointFromScreen(new System.Windows.Point(screenX, screenY));
        var hit = VisualTreeHelper.HitTest(this, localPt);
        DependencyObject? cur = hit?.VisualHit;

        while (cur != null)
        {
            if (cur is ScrollViewer sv)
            {
                sv.ScrollToVerticalOffset(Math.Max(0, sv.VerticalOffset - delta * 0.45));
                QueueRefreshHitRegions();
                return;
            }
            cur = VisualTreeHelper.GetParent(cur);
        }
    }

    private void PrevWeek_Click(object sender, RoutedEventArgs e) => _onStepWeek(-1);
    private void NextWeek_Click(object sender, RoutedEventArgs e) => _onStepWeek(1);
    private void TodayButton_Click(object sender, RoutedEventArgs e) => _onJumpToday();
    private void AddNextHw_Click(object sender, RoutedEventArgs e) => _onAddNextHw();
    private void ColorsButton_Click(object sender, RoutedEventArgs e) => _onOpenColors();
    private void SyncNow_Click(object sender, RoutedEventArgs e) => _onSyncNow();
    private void CalendarToggle_Click(object sender, RoutedEventArgs e) => ToggleCalendar();

    private void PrevMonth_Click(object sender, RoutedEventArgs e)
    {
        _calendarMonth = _calendarMonth.AddMonths(-1);
        RenderMonthCalendar();
        QueueRefreshHitRegions();
    }

    private void NextMonth_Click(object sender, RoutedEventArgs e)
    {
        _calendarMonth = _calendarMonth.AddMonths(1);
        RenderMonthCalendar();
        QueueRefreshHitRegions();
    }

    private void WeekStripDay_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is WeekStripDayView day)
            _onSelectDate(day.Date);
    }

    private void CalendarDay_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is CalendarDayCell cell)
        {
            _onSelectDate(cell.Date);
            ToggleCalendar(false);
        }
    }

    private void LessonCard_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (sender is FrameworkElement fe && fe.DataContext is LessonRowView row)
            _onOpenLesson(row);
    }

    private void HomeworkCheckBox_Click(object sender, RoutedEventArgs e)
    {
        e.Handled = true;
        if (sender is System.Windows.Controls.CheckBox cb && cb.DataContext is LessonRowView row && row.HomeworkId != null)
            _onToggleDone(row, cb.IsChecked == true);
    }
}