using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using MediaColor = System.Windows.Media.Color;

namespace DnevnikWidget;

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
        Title = isNextMode ? "ДЗ на следующий урок" : subject;
        Width = 350;
        SizeToContent = SizeToContent.Height;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Topmost = true;
        Background = new SolidColorBrush(MediaColor.FromRgb(11, 13, 17));
        Foreground = new SolidColorBrush(MediaColor.FromRgb(243, 244, 246));
        ResizeMode = ResizeMode.NoResize;

        var stack = new StackPanel { Margin = new Thickness(18) };

        if (isNextMode)
        {
            stack.Children.Add(new TextBlock
            {
                Text = "Предмет (запишется на ближайший урок):",
                Foreground = new SolidColorBrush(MediaColor.FromRgb(156, 163, 175)),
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
        else
        {
            stack.Children.Add(new TextBlock
            {
                Text = subject,
                FontSize = 15,
                FontWeight = FontWeights.SemiBold,
                Margin = new Thickness(0, 0, 0, 10)
            });
        }

        stack.Children.Add(new TextBlock
        {
            Text = "Домашнее задание:",
            Foreground = new SolidColorBrush(MediaColor.FromRgb(156, 163, 175)),
            FontSize = 12,
            Margin = new Thickness(0, 0, 0, 6)
        });

        _textBox = new System.Windows.Controls.TextBox
        {
            Text = text,
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            Height = 96,
            Background = new SolidColorBrush(MediaColor.FromRgb(18, 22, 30)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(243, 244, 246)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(38, 44, 54)),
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
                Foreground = new SolidColorBrush(MediaColor.FromRgb(209, 213, 219)),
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
        var cancelBtn = new System.Windows.Controls.Button
        {
            Content = "Отмена",
            Padding = new Thickness(14, 7, 14, 7),
            Margin = new Thickness(0, 0, 8, 0),
            Background = new SolidColorBrush(MediaColor.FromRgb(26, 30, 40)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(209, 213, 219)),
            BorderThickness = new Thickness(0)
        };
        cancelBtn.Click += (_, _) => { DialogResult = false; Close(); };

        var saveBtn = new System.Windows.Controls.Button
        {
            Content = "Сохранить",
            Padding = new Thickness(16, 7, 16, 7),
            Background = new SolidColorBrush(MediaColor.FromRgb(45, 212, 191)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(4, 47, 46)),
            FontWeight = FontWeights.SemiBold,
            BorderThickness = new Thickness(0)
        };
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
        Content = stack;
    }
}

public sealed class ConnectionDialog : Window
{
    public string PinResult { get; private set; } = "";
    public string? DiscoveredIpResult { get; private set; }
    public int DiscoveredPortResult { get; private set; } = 8765;

    public ConnectionDialog(SyncClient syncClient, string currentPin)
    {
        Title = "Подключение по Wi-Fi";
        Width = 340;
        SizeToContent = SizeToContent.Height;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Topmost = true;
        Background = new SolidColorBrush(MediaColor.FromRgb(11, 13, 17));
        Foreground = new SolidColorBrush(MediaColor.FromRgb(243, 244, 246));
        ResizeMode = ResizeMode.NoResize;

        var stack = new StackPanel { Margin = new Thickness(18) };

        stack.Children.Add(new TextBlock
        {
            Text = "Включи на телефоне: Настройки → Синхронизация с ПК по Wi-Fi.\nЕсли активен VPN, включи в нём Bypass LAN.",
            Foreground = new SolidColorBrush(MediaColor.FromRgb(156, 163, 175)),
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
            Background = new SolidColorBrush(MediaColor.FromRgb(18, 22, 30)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(243, 244, 246)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(38, 44, 54)),
            Padding = new Thickness(10),
            FontSize = 16,
            FontWeight = FontWeights.Bold,
            Margin = new Thickness(0, 6, 0, 10)
        };
        stack.Children.Add(pinBox);

        var statusTxt = new TextBlock
        {
            Foreground = new SolidColorBrush(MediaColor.FromRgb(45, 212, 191)),
            FontSize = 11.5,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 10)
        };
        stack.Children.Add(statusTxt);

        var okBtn = new System.Windows.Controls.Button
        {
            Content = "Найти телефон и подключить",
            Padding = new Thickness(14, 8, 14, 8),
            Background = new SolidColorBrush(MediaColor.FromRgb(45, 212, 191)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(4, 47, 46)),
            FontWeight = FontWeights.SemiBold,
            BorderThickness = new Thickness(0),
            HorizontalAlignment = System.Windows.HorizontalAlignment.Right
        };
        okBtn.Click += async (_, _) =>
        {
            var pin = pinBox.Text.Trim();
            if (string.IsNullOrEmpty(pin))
            {
                statusTxt.Foreground = new SolidColorBrush(MediaColor.FromRgb(248, 113, 113));
                statusTxt.Text = "Введи код из настроек телефона";
                return;
            }

            okBtn.IsEnabled = false;
            statusTxt.Foreground = new SolidColorBrush(MediaColor.FromRgb(45, 212, 191));
            statusTxt.Text = "Поиск телефона в Wi-Fi (в обход VPN)...";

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
                    statusTxt.Foreground = new SolidColorBrush(MediaColor.FromRgb(248, 113, 113));
                    statusTxt.Text = $"Телефон найден ({found.Value.device}), но код неверный.";
                    okBtn.IsEnabled = true;
                    return;
                }
                catch
                {
                    // Fallback: save PIN anyway so background sync retries
                }
            }

            // Even if phone isn't reachable at this moment, allow saving PIN so auto-sync connects once in same Wi-Fi
            PinResult = pin;
            DialogResult = true;
            Close();
        };

        stack.Children.Add(okBtn);
        Content = stack;
    }
}
