using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Shapes;
using MediaColor = System.Windows.Media.Color;
using MediaFontFamily = System.Windows.Media.FontFamily;

namespace DnevnikWidget;

internal static class DialogChromeHelper
{
    public static readonly MediaFontFamily ManropeFont = new(new Uri("pack://application:,,,/"), "./Fonts/#Manrope");

    public static (Border root, StackPanel body) CreateDarkCardWindow(Window w, string title, double width)
    {
        w.WindowStyle = WindowStyle.None;
        w.AllowsTransparency = true;
        w.Background = System.Windows.Media.Brushes.Transparent;
        w.ShowInTaskbar = false;
        w.Width = width;
        w.SizeToContent = SizeToContent.Height;
        w.WindowStartupLocation = WindowStartupLocation.CenterScreen;
        w.Topmost = true;
        w.ResizeMode = ResizeMode.NoResize;
        w.FontFamily = ManropeFont;
        w.Foreground = new SolidColorBrush(MediaColor.FromRgb(245, 245, 247));

        var root = new Border
        {
            Background = new SolidColorBrush(MediaColor.FromRgb(28, 30, 34)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(50, 54, 62)),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16),
            Padding = new Thickness(18)
        };

        var outerStack = new StackPanel();

        // Borderless draggable title bar (no white Windows title bar)
        var header = new Grid { Background = System.Windows.Media.Brushes.Transparent, Margin = new Thickness(0, 0, 0, 12), Cursor = System.Windows.Input.Cursors.SizeAll };
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        header.MouseLeftButtonDown += (_, e) => { if (e.ButtonState == MouseButtonState.Pressed) w.DragMove(); };

        var titleBlock = new TextBlock
        {
            Text = title,
            FontSize = 15,
            FontWeight = FontWeights.SemiBold,
            Foreground = new SolidColorBrush(MediaColor.FromRgb(245, 245, 247)),
            VerticalAlignment = VerticalAlignment.Center
        };
        header.Children.Add(titleBlock);

        var closeBtn = new System.Windows.Controls.Button
        {
            Background = new SolidColorBrush(MediaColor.FromRgb(38, 41, 48)),
            BorderThickness = new Thickness(0),
            Width = 26,
            Height = 26,
            Cursor = System.Windows.Input.Cursors.Hand
        };
        var tpl = new ControlTemplate(typeof(System.Windows.Controls.Button));
        var bd = new FrameworkElementFactory(typeof(Border));
        bd.SetValue(Border.BackgroundProperty, new TemplateBindingExtension(System.Windows.Controls.Control.BackgroundProperty));
        bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(7));
        var iconPath = new FrameworkElementFactory(typeof(Path));
        iconPath.SetValue(Path.DataProperty, Geometry.Parse("M 3,3 L 11,11 M 11,3 L 3,11"));
        iconPath.SetValue(Path.StrokeProperty, new SolidColorBrush(MediaColor.FromRgb(180, 185, 194)));
        iconPath.SetValue(Path.StrokeThicknessProperty, 1.6);
        iconPath.SetValue(Path.StrokeStartLineCapProperty, PenLineCap.Round);
        iconPath.SetValue(Path.StrokeEndLineCapProperty, PenLineCap.Round);
        iconPath.SetValue(FrameworkElement.HorizontalAlignmentProperty, System.Windows.HorizontalAlignment.Center);
        iconPath.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
        bd.AppendChild(iconPath);
        tpl.VisualTree = bd;
        closeBtn.Template = tpl;
        closeBtn.Click += (_, _) => { w.DialogResult = false; w.Close(); };
        Grid.SetColumn(closeBtn, 1);
        header.Children.Add(closeBtn);

        outerStack.Children.Add(header);

        var body = new StackPanel();
        outerStack.Children.Add(body);
        root.Child = outerStack;
        w.Content = root;
        return (root, body);
    }

    public static System.Windows.Controls.Button MakeActionButton(string text, bool primary)
    {
        var btn = new System.Windows.Controls.Button
        {
            Content = text,
            Cursor = System.Windows.Input.Cursors.Hand,
            Padding = new Thickness(14, 7, 14, 7),
            FontSize = 12.5,
            FontWeight = primary ? FontWeights.SemiBold : FontWeights.Normal,
            Background = new SolidColorBrush(primary ? MediaColor.FromRgb(245, 245, 247) : MediaColor.FromRgb(38, 41, 48)),
            Foreground = new SolidColorBrush(primary ? MediaColor.FromRgb(20, 22, 26) : MediaColor.FromRgb(229, 231, 235)),
            BorderThickness = new Thickness(0)
        };
        var tpl = new ControlTemplate(typeof(System.Windows.Controls.Button));
        var bd = new FrameworkElementFactory(typeof(Border));
        bd.SetValue(Border.BackgroundProperty, new TemplateBindingExtension(System.Windows.Controls.Control.BackgroundProperty));
        bd.SetValue(Border.CornerRadiusProperty, new CornerRadius(8));
        bd.SetValue(Border.PaddingProperty, new TemplateBindingExtension(System.Windows.Controls.Control.PaddingProperty));
        var cp = new FrameworkElementFactory(typeof(ContentPresenter));
        cp.SetValue(FrameworkElement.HorizontalAlignmentProperty, System.Windows.HorizontalAlignment.Center);
        cp.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
        bd.AppendChild(cp);
        tpl.VisualTree = bd;
        btn.Template = tpl;
        return btn;
    }
}

public sealed class HomeworkDialog : Window
{
    private readonly System.Windows.Controls.ComboBox? _subjectCombo;
    private readonly System.Windows.Controls.TextBox _textBox;
    private readonly System.Windows.Controls.CheckBox? _doneCheck;

    public string SubjectResult { get; private set; } = "";
    public string HomeworkTextResult { get; private set; } = "";
    public bool IsDoneResult { get; private set; }

    public HomeworkDialog(string subject, string text, bool isDone, bool isNextMode, List<string> subjects)
    {
        var (_, stack) = DialogChromeHelper.CreateDarkCardWindow(
            this,
            isNextMode ? "ДЗ на следующий урок" : subject,
            350
        );

        if (isNextMode)
        {
            stack.Children.Add(new TextBlock
            {
                Text = "Предмет (запишется на ближайший урок):",
                Foreground = new SolidColorBrush(MediaColor.FromRgb(142, 146, 155)),
                FontSize = 12,
                Margin = new Thickness(0, 0, 0, 6)
            });

            _subjectCombo = new System.Windows.Controls.ComboBox
            {
                IsEditable = true,
                ItemsSource = subjects,
                FontSize = 13,
                Margin = new Thickness(0, 0, 0, 12)
            };
            stack.Children.Add(_subjectCombo);
        }

        stack.Children.Add(new TextBlock
        {
            Text = "Домашнее задание:",
            Foreground = new SolidColorBrush(MediaColor.FromRgb(142, 146, 155)),
            FontSize = 12,
            Margin = new Thickness(0, 0, 0, 6)
        });

        _textBox = new System.Windows.Controls.TextBox
        {
            Text = text,
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            Height = 96,
            Background = new SolidColorBrush(MediaColor.FromRgb(22, 24, 28)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(245, 245, 247)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(48, 52, 60)),
            Padding = new Thickness(10),
            FontSize = 13
        };
        stack.Children.Add(_textBox);

        if (!isNextMode)
        {
            _doneCheck = new System.Windows.Controls.CheckBox
            {
                Content = "Выполнено",
                IsChecked = isDone,
                Foreground = new SolidColorBrush(MediaColor.FromRgb(229, 231, 235)),
                Margin = new Thickness(0, 12, 0, 0)
            };
            stack.Children.Add(_doneCheck);
        }

        var btnRow = new StackPanel
        {
            Orientation = System.Windows.Controls.Orientation.Horizontal,
            HorizontalAlignment = System.Windows.HorizontalAlignment.Right,
            Margin = new Thickness(0, 16, 0, 0)
        };
        var cancelBtn = DialogChromeHelper.MakeActionButton("Отмена", primary: false);
        cancelBtn.Margin = new Thickness(0, 0, 8, 0);
        cancelBtn.Click += (_, _) => { DialogResult = false; Close(); };

        var saveBtn = DialogChromeHelper.MakeActionButton("Сохранить", primary: true);
        saveBtn.Click += (_, _) =>
        {
            SubjectResult = _subjectCombo?.Text?.Trim() ?? subject;
            HomeworkTextResult = _textBox.Text.Trim();
            IsDoneResult = _doneCheck?.IsChecked == true;
            DialogResult = true;
            Close();
        };

        btnRow.Children.Add(cancelBtn);
        btnRow.Children.Add(saveBtn);
        stack.Children.Add(btnRow);
    }
}

public sealed class ConnectionDialog : Window
{
    public string PinResult { get; private set; } = "";
    public string? DiscoveredIpResult { get; private set; }
    public int DiscoveredPortResult { get; private set; } = 8765;

    public ConnectionDialog(SyncClient syncClient, string currentPin)
    {
        var (_, stack) = DialogChromeHelper.CreateDarkCardWindow(
            this,
            "Подключение к телефону",
            340
        );

        stack.Children.Add(new TextBlock
        {
            Text = "Включи на телефоне: Настройки → Синхронизация с ПК по Wi-Fi.\nЕсли активен VPN, включи в нём Bypass LAN.",
            Foreground = new SolidColorBrush(MediaColor.FromRgb(142, 146, 155)),
            FontSize = 12,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 12)
        });

        stack.Children.Add(new TextBlock
        {
            Text = "4-значный код с телефона:",
            FontSize = 12.5,
            FontWeight = FontWeights.Medium
        });

        var pinBox = new System.Windows.Controls.TextBox
        {
            Text = currentPin,
            MaxLength = 8,
            Background = new SolidColorBrush(MediaColor.FromRgb(22, 24, 28)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(245, 245, 247)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(48, 52, 60)),
            Padding = new Thickness(10),
            FontSize = 16,
            FontWeight = FontWeights.Bold,
            Margin = new Thickness(0, 6, 0, 10)
        };
        stack.Children.Add(pinBox);

        var statusTxt = new TextBlock
        {
            Foreground = new SolidColorBrush(MediaColor.FromRgb(209, 213, 219)),
            FontSize = 11.5,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 10)
        };
        stack.Children.Add(statusTxt);

        var okBtn = DialogChromeHelper.MakeActionButton("Подключить", primary: true);
        okBtn.HorizontalAlignment = System.Windows.HorizontalAlignment.Right;
        okBtn.Click += async (_, _) =>
        {
            var pin = pinBox.Text.Trim();
            if (string.IsNullOrEmpty(pin))
            {
                statusTxt.Text = "Введи код из настроек телефона";
                return;
            }

            okBtn.IsEnabled = false;
            statusTxt.Text = "Поиск телефона в Wi-Fi...";

            var found = await syncClient.DiscoverPhoneAsync();
            if (found != null)
            {
                try
                {
                    var today = DateOnly.FromDateTime(DateTime.Today);
                    await syncClient.FetchStateAsync(found.Value.ip, found.Value.port, pin, today, today.AddDays(1));
                    PinResult = pin;
                    DiscoveredIpResult = found.Value.ip;
                    DiscoveredPortResult = found.Value.port;
                    DialogResult = true;
                    Close();
                    return;
                }
                catch (UnauthorizedAccessException)
                {
                    statusTxt.Text = $"Телефон найден ({found.Value.device}), но код неверный.";
                    okBtn.IsEnabled = true;
                    return;
                }
                catch { }
            }

            PinResult = pin;
            DialogResult = true;
            Close();
        };

        stack.Children.Add(okBtn);
    }
}
