using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows;
using System.Windows.Forms;
using System.Windows.Interop;
using Microsoft.Win32;

namespace DnevnikWidget;

public static class DesktopInterop
{
    private const int GWL_EXSTYLE = -20;
    private const int GWLP_HWNDPARENT = -8;
    private const int WS_EX_TOOLWINDOW = 0x00000080;
    private const int WS_EX_NOACTIVATE = 0x08000000;
    private const int WM_WINDOWPOSCHANGING = 0x0046;
    private const int WM_SYSCOMMAND = 0x0112;
    private const int WM_SHOWWINDOW = 0x0018;
    private const int SC_MINIMIZE = 0xF020;
    private const uint SWP_NOZORDER = 0x0004;
    private const uint SWP_NOSIZE = 0x0001;
    private const uint SWP_NOMOVE = 0x0002;
    private const uint SWP_NOACTIVATE = 0x0010;
    private const uint SWP_SHOWWINDOW = 0x0040;
    private static readonly IntPtr HWND_BOTTOM = new(1);

    private const string RunKeyPath = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Run";
    private const string AppRunName = "DnevnikDesktopWidget";

    [StructLayout(LayoutKind.Sequential)]
    private struct WINDOWPOS
    {
        public IntPtr hwnd;
        public IntPtr hwndInsertAfter;
        public int x;
        public int y;
        public int cx;
        public int cy;
        public uint flags;
    }

    private delegate bool EnumWindowsProc(IntPtr hwnd, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern int GetWindowLong(IntPtr hWnd, int nIndex);

    [DllImport("user32.dll")]
    private static extern int SetWindowLong(IntPtr hWnd, int nIndex, int dwNewLong);

    [DllImport("user32.dll", EntryPoint = "SetWindowLongPtr")]
    private static extern IntPtr SetWindowLongPtr64(IntPtr hWnd, int nIndex, IntPtr dwNewLong);

    [DllImport("user32.dll")]
    private static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern IntPtr FindWindow(string lpClassName, string? lpWindowName);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern IntPtr FindWindowEx(IntPtr hwndParent, IntPtr hwndChildAfter, string lpszClass, string? lpszWindow);

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern IntPtr SendMessageTimeout(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam, uint fuFlags, uint uTimeout, out IntPtr lpdwResult);

    [DllImport("user32.dll")]
    private static extern bool IsWindowVisible(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern bool IsIconic(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern IntPtr SetParent(IntPtr hWndChild, IntPtr hWndNewParent);

    [DllImport("user32.dll")]
    private static extern IntPtr WindowFromPoint(POINT Point);

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern int GetClassName(IntPtr hWnd, StringBuilder lpClassName, int nMaxCount);

    [StructLayout(LayoutKind.Sequential)]
    public struct POINT
    {
        public int X;
        public int Y;
    }

    private static IntPtr FindDesktopShellHost()
    {
        var progman = FindWindow("Progman", null);
        if (progman != IntPtr.Zero)
        {
            SendMessageTimeout(progman, 0x052C, new IntPtr(0xD), new IntPtr(1), 0, 1000, out _);
            var defView = FindWindowEx(progman, IntPtr.Zero, "SHELLDLL_DefView", null);
            if (defView != IntPtr.Zero)
            {
                return progman;
            }
        }

        IntPtr foundWorker = IntPtr.Zero;
        EnumWindows((hwnd, _) =>
        {
            var defView = FindWindowEx(hwnd, IntPtr.Zero, "SHELLDLL_DefView", null);
            if (defView != IntPtr.Zero)
            {
                foundWorker = hwnd;
                return false;
            }
            return true;
        }, IntPtr.Zero);

        return foundWorker != IntPtr.Zero ? foundWorker : progman;
    }

    public static void AttachToDesktopLayer(Window window, Func<bool> shouldStayVisible)
    {
        var hwnd = new WindowInteropHelper(window).Handle;
        if (hwnd == IntPtr.Zero) return;

        // WS_EX_TOOLWINDOW hides from Alt+Tab & Taskbar; WS_EX_NOACTIVATE prevents Alt+Tab focus-steal flicker
        var exStyle = GetWindowLong(hwnd, GWL_EXSTYLE);
        SetWindowLong(hwnd, GWL_EXSTYLE, exStyle | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE);

        var desktopHost = FindDesktopShellHost();
        if (desktopHost != IntPtr.Zero && IntPtr.Size == 8)
        {
            SetWindowLongPtr64(hwnd, GWLP_HWNDPARENT, desktopHost);
        }

        SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);

        var source = HwndSource.FromHwnd(hwnd);
        source?.AddHook((IntPtr h, int msg, IntPtr wParam, IntPtr lParam, ref bool handled) =>
        {
            if (msg == WM_SYSCOMMAND && ((wParam.ToInt32() & 0xFFF0) == SC_MINIMIZE))
            {
                handled = true;
                return IntPtr.Zero;
            }
            if (msg == WM_SHOWWINDOW && wParam == IntPtr.Zero && shouldStayVisible())
            {
                handled = true;
                return IntPtr.Zero;
            }
            if (msg == WM_WINDOWPOSCHANGING && lParam != IntPtr.Zero)
            {
                var pos = Marshal.PtrToStructure<WINDOWPOS>(lParam);
                if ((pos.flags & SWP_NOZORDER) == 0 && pos.hwndInsertAfter != HWND_BOTTOM)
                {
                    pos.hwndInsertAfter = HWND_BOTTOM;
                    Marshal.StructureToPtr(pos, lParam, false);
                }
            }
            return IntPtr.Zero;
        });
    }

    /// <summary>
    /// Only touches Win32 Z-order/visibility if Windows actually hid or minimized the window (prevents Alt+Tab flicker).
    /// </summary>
    public static void RestoreOnlyIfHidden(Window window, bool userHidWidget)
    {
        if (userHidWidget) return;
        var hwnd = new WindowInteropHelper(window).Handle;
        if (hwnd == IntPtr.Zero) return;

        if (window.WindowState == WindowState.Minimized || IsIconic(hwnd))
        {
            window.WindowState = WindowState.Normal;
            SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
            return;
        }

        if (!IsWindowVisible(hwnd))
        {
            SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW);
        }
    }

    public static bool IsAutoStartEnabled()
    {
        using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, false);
        return key?.GetValue(AppRunName) != null;
    }

    public static void SetAutoStart(bool enabled)
    {
        using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, true);
        if (key == null) return;
        if (enabled)
        {
            var exePath = Environment.ProcessPath;
            if (!string.IsNullOrEmpty(exePath))
                key.SetValue(AppRunName, $"\"{exePath}\"");
        }
        else
        {
            key.DeleteValue(AppRunName, false);
        }
    }

    public static Icon CreateMinimalTrayIcon()
    {
        using var bmp = new Bitmap(32, 32);
        using var g = Graphics.FromImage(bmp);
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(Color.Transparent);

        using var bgBrush = new SolidBrush(Color.FromArgb(255, 22, 23, 27));
        using var path = new GraphicsPath();
        int r = 7;
        path.AddArc(1, 1, r * 2, r * 2, 180, 90);
        path.AddArc(31 - r * 2, 1, r * 2, r * 2, 270, 90);
        path.AddArc(31 - r * 2, 31 - r * 2, r * 2, r * 2, 0, 90);
        path.AddArc(1, 31 - r * 2, r * 2, r * 2, 90, 90);
        path.CloseFigure();
        g.FillPath(bgBrush, path);

        using var pen = new Pen(Color.FromArgb(255, 244, 245, 247), 2.8f)
        {
            StartCap = LineCap.Round,
            EndCap = LineCap.Round
        };
        g.DrawLine(pen, 20, 9, 20, 23);
        g.DrawEllipse(pen, 10, 14, 10, 9);

        return Icon.FromHandle(bmp.GetHicon());
    }

    public sealed record WallpaperAttachment(bool BehindIcons, IntPtr ParentHost);

    public static WallpaperAttachment AttachAsWallpaper(Window window)
    {
        var hwnd = new WindowInteropHelper(window).Handle;
        if (hwnd == IntPtr.Zero) return new WallpaperAttachment(false, IntPtr.Zero);

        var exStyle = GetWindowLong(hwnd, GWL_EXSTYLE);
        SetWindowLong(hwnd, GWL_EXSTYLE, exStyle | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE);

        int widthPx = (int)Math.Round(SystemParameters.PrimaryScreenWidth);
        int heightPx = (int)Math.Round(SystemParameters.PrimaryScreenHeight);

        var progman = FindWindow("Progman", null);
        if (progman != IntPtr.Zero)
        {
            SendMessageTimeout(progman, 0x052C, new IntPtr(0xD), new IntPtr(1), 0, 1000, out _);

            // Windows 10 / W11 <= 23H2: SHELLDLL_DefView inside top-level WorkerW, next sibling WorkerW is behind icons
            IntPtr defViewWorker = IntPtr.Zero;
            IntPtr behindIconsWorker = IntPtr.Zero;
            EnumWindows((w, _) =>
            {
                if (FindWindowEx(w, IntPtr.Zero, "SHELLDLL_DefView", null) != IntPtr.Zero)
                {
                    defViewWorker = w;
                    behindIconsWorker = FindWindowEx(IntPtr.Zero, w, "WorkerW", null);
                    return false;
                }
                return true;
            }, IntPtr.Zero);

            if (behindIconsWorker != IntPtr.Zero)
            {
                SetParent(hwnd, behindIconsWorker);
                SetWindowPos(hwnd, IntPtr.Zero, 0, 0, widthPx, heightPx, SWP_NOACTIVATE | SWP_SHOWWINDOW);
                return new WallpaperAttachment(true, behindIconsWorker);
            }

            // Windows 11 24H2+: SHELLDLL_DefView + WorkerW live directly inside Progman
            var progmanDefView = FindWindowEx(progman, IntPtr.Zero, "SHELLDLL_DefView", null);
            if (progmanDefView != IntPtr.Zero)
            {
                var childWorker = FindWindowEx(progman, progmanDefView, "WorkerW", null);
                if (childWorker != IntPtr.Zero)
                {
                    SetParent(hwnd, childWorker);
                    SetWindowPos(hwnd, IntPtr.Zero, 0, 0, widthPx, heightPx, SWP_NOACTIVATE | SWP_SHOWWINDOW);
                    return new WallpaperAttachment(true, childWorker);
                }

                // Place directly inside Progman right after SHELLDLL_DefView in Z-order
                SetParent(hwnd, progman);
                SetWindowPos(hwnd, progmanDefView, 0, 0, widthPx, heightPx, SWP_NOACTIVATE | SWP_SHOWWINDOW);
                return new WallpaperAttachment(true, progman);
            }
        }

        // Fallback: pinned at HWND_BOTTOM on desktop layer
        AttachToDesktopLayer(window, () => window.IsVisible);
        SetWindowPos(hwnd, HWND_BOTTOM, 0, 0, widthPx, heightPx, SWP_NOACTIVATE | SWP_SHOWWINDOW);
        return new WallpaperAttachment(false, IntPtr.Zero);
    }

    public static bool IsPointOverDesktopShell(int screenX, int screenY, IntPtr ownWallpaperHwnd)
    {
        var hwnd = WindowFromPoint(new POINT { X = screenX, Y = screenY });
        if (hwnd == IntPtr.Zero) return false;
        if (hwnd == ownWallpaperHwnd) return false;
        var sb = new StringBuilder(64);
        GetClassName(hwnd, sb, sb.Capacity);
        var cls = sb.ToString();
        return cls is "SysListView32" or "SHELLDLL_DefView" or "WorkerW" or "Progman";
    }
}

public sealed class DesktopWallpaperMouseHook : IDisposable
{
    private const int WH_MOUSE_LL = 14;
    private const int WM_MOUSEMOVE = 0x0200;
    private const int WM_LBUTTONDOWN = 0x0201;
    private const int WM_LBUTTONUP = 0x0202;
    private const int WM_MOUSEWHEEL = 0x020A;

    private delegate IntPtr HookProc(int nCode, IntPtr wParam, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern IntPtr SetWindowsHookEx(int idHook, HookProc lpfn, IntPtr hMod, uint dwThreadId);

    [DllImport("user32.dll")]
    private static extern bool UnhookWindowsHookEx(IntPtr hhk);

    [DllImport("user32.dll")]
    private static extern IntPtr CallNextHookEx(IntPtr hhk, int nCode, IntPtr wParam, IntPtr lParam);

    [DllImport("kernel32.dll", CharSet = CharSet.Auto)]
    private static extern IntPtr GetModuleHandle(string? lpModuleName);

    [StructLayout(LayoutKind.Sequential)]
    private struct MSLLHOOKSTRUCT
    {
        public DesktopInterop.POINT pt;
        public uint mouseData;
        public uint flags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    private readonly HookProc _proc;
    private IntPtr _hookId;
    private volatile Rect[] _interactiveRegions = [];
    private volatile Rect[] _scrollRegions = [];
    private bool _pressedInsideInteractive;

    public IntPtr WallpaperHwnd { get; set; }
    public Func<bool> ShouldHandle { get; set; } = () => true;
    public Action<int, int>? OnClick { get; set; }
    public Action<int, int, int>? OnWheel { get; set; }
    public Action<int, int>? OnHoverMove { get; set; }

    public DesktopWallpaperMouseHook()
    {
        _proc = HookCallback;
        using var curProcess = Process.GetCurrentProcess();
        using var curModule = curProcess.MainModule;
        _hookId = SetWindowsHookEx(WH_MOUSE_LL, _proc, GetModuleHandle(curModule?.ModuleName), 0);
    }

    public void UpdateRegions(Rect[] interactiveRegions, Rect[] scrollRegions)
    {
        _interactiveRegions = interactiveRegions;
        _scrollRegions = scrollRegions;
    }

    private IntPtr HookCallback(int nCode, IntPtr wParam, IntPtr lParam)
    {
        if (nCode >= 0 && ShouldHandle())
        {
            var info = Marshal.PtrToStructure<MSLLHOOKSTRUCT>(lParam);
            int msg = wParam.ToInt32();
            int x = info.pt.X;
            int y = info.pt.Y;

            if (msg == WM_MOUSEMOVE)
            {
                if (DesktopInterop.IsPointOverDesktopShell(x, y, WallpaperHwnd))
                {
                    OnHoverMove?.Invoke(x, y);
                }
            }
            else if (msg == WM_LBUTTONDOWN)
            {
                if (DesktopInterop.IsPointOverDesktopShell(x, y, WallpaperHwnd) && HitAny(_interactiveRegions, x, y))
                {
                    _pressedInsideInteractive = true;
                    return new IntPtr(1);
                }
                _pressedInsideInteractive = false;
            }
            else if (msg == WM_LBUTTONUP)
            {
                if (_pressedInsideInteractive)
                {
                    _pressedInsideInteractive = false;
                    OnClick?.Invoke(x, y);
                    return new IntPtr(1);
                }
            }
            else if (msg == WM_MOUSEWHEEL)
            {
                if (DesktopInterop.IsPointOverDesktopShell(x, y, WallpaperHwnd) && HitAny(_scrollRegions, x, y))
                {
                    short delta = (short)((info.mouseData >> 16) & 0xFFFF);
                    OnWheel?.Invoke(x, y, delta);
                    return new IntPtr(1);
                }
            }
        }
        return CallNextHookEx(_hookId, nCode, wParam, lParam);
    }

    private static bool HitAny(Rect[] rects, int x, int y)
    {
        for (int i = 0; i < rects.Length; i++)
        {
            if (rects[i].Contains(x, y)) return true;
        }
        return false;
    }

    public void Dispose()
    {
        if (_hookId != IntPtr.Zero)
        {
            UnhookWindowsHookEx(_hookId);
            _hookId = IntPtr.Zero;
        }
    }
}

public sealed class DarkMenuColorTable : ProfessionalColorTable
{
    public override Color MenuBorder => Color.FromArgb(52, 56, 65);
    public override Color MenuItemBorder => Color.FromArgb(62, 66, 76);
    public override Color MenuItemSelected => Color.FromArgb(44, 48, 56);
    public override Color MenuItemSelectedGradientBegin => Color.FromArgb(44, 48, 56);
    public override Color MenuItemSelectedGradientEnd => Color.FromArgb(44, 48, 56);
    public override Color MenuItemPressedGradientBegin => Color.FromArgb(36, 39, 46);
    public override Color MenuItemPressedGradientEnd => Color.FromArgb(36, 39, 46);
    public override Color MenuStripGradientBegin => Color.FromArgb(24, 26, 30);
    public override Color MenuStripGradientEnd => Color.FromArgb(24, 26, 30);
    public override Color ToolStripDropDownBackground => Color.FromArgb(24, 26, 30);
    public override Color ImageMarginGradientBegin => Color.FromArgb(24, 26, 30);
    public override Color ImageMarginGradientMiddle => Color.FromArgb(24, 26, 30);
    public override Color ImageMarginGradientEnd => Color.FromArgb(24, 26, 30);
    public override Color SeparatorDark => Color.FromArgb(46, 50, 58);
    public override Color SeparatorLight => Color.FromArgb(46, 50, 58);
    public override Color CheckBackground => Color.FromArgb(245, 245, 247);
    public override Color CheckSelectedBackground => Color.FromArgb(245, 245, 247);
}

public sealed class DarkTrayRenderer : ToolStripProfessionalRenderer
{
    public DarkTrayRenderer() : base(new DarkMenuColorTable())
    {
        RoundedEdges = true;
    }

    protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e)
    {
        e.TextColor = e.Item.Enabled ? Color.FromArgb(242, 244, 248) : Color.FromArgb(130, 134, 144);
        base.OnRenderItemText(e);
    }

    protected override void OnRenderItemCheck(ToolStripItemImageRenderEventArgs e)
    {
        var r = new Rectangle(e.ImageRectangle.Left + 2, e.ImageRectangle.Top + 2, 14, 14);
        e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
        using var fill = new SolidBrush(Color.FromArgb(245, 245, 247));
        e.Graphics.FillEllipse(fill, r);
        using var pen = new Pen(Color.FromArgb(20, 22, 26), 1.8f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
        e.Graphics.DrawLines(pen, [new PointF(r.Left + 3.5f, r.Top + 7f), new PointF(r.Left + 6f, r.Top + 10f), new PointF(r.Left + 10.5f, r.Top + 4.5f)]);
    }

    protected override void OnRenderArrow(ToolStripArrowRenderEventArgs e)
    {
        e.ArrowColor = Color.FromArgb(210, 214, 222);
        base.OnRenderArrow(e);
    }
}
