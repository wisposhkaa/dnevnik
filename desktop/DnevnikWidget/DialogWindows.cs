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
        Width = 340;
        SizeToContent = SizeToContent.Height;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Topmost = true;
        Background = new SolidColorBrush(MediaColor.FromRgb(15, 17, 23));
        Foreground = new SolidColorBrush(MediaColor.FromRgb(244, 245, 247));
        ResizeMode = ResizeMode.NoResize;

        var stack = new StackPanel { Margin = new Thickness(16) };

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
                Margin = new Thickness(0, 0, 0, 10)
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
            Margin = new Thickness(0, 0, 0, 4)
        });

        _textBox = new System.Windows.Controls.TextBox
        {
            Text = text,
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            Height = 90,
            Background = new SolidColorBrush(MediaColor.FromRgb(24, 27, 36)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(244, 245, 247)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(45, 51, 66)),
            Padding = new Thickness(8),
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
                Margin = new Thickness(0, 10, 0, 0)
            };
            stack.Children.Add(_doneCheck);
        }

        var btnRow = new StackPanel
        {
            Orientation = System.Windows.Controls.Orientation.Horizontal,
            HorizontalAlignment = System.Windows.HorizontalAlignment.Right,
            Margin = new Thickness(0, 14, 0, 0)
        };
        var cancelBtn = new System.Windows.Controls.Button
        {
            Content = "Отмена",
            Padding = new Thickness(12, 6, 12, 6),
            Margin = new Thickness(0, 0, 8, 0)
        };
        cancelBtn.Click += (_, _) => { DialogResult = false; Close(); };

        var saveBtn = new System.Windows.Controls.Button
        {
            Content = "Сохранить",
            Padding = new Thickness(14, 6, 14, 6),
            Background = new SolidColorBrush(MediaColor.FromRgb(79, 139, 255)),
            Foreground = System.Windows.Media.Brushes.White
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
    public string IpResult { get; private set; } = "";
    public string PinResult { get; private set; } = "";

    public ConnectionDialog(SyncClient syncClient, string currentIp, string currentPin)
    {
        Title = "Подключение к телефону";
        Width = 330;
        SizeToContent = SizeToContent.Height;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Topmost = true;
        Background = new SolidColorBrush(MediaColor.FromRgb(15, 17, 23));
        Foreground = new SolidColorBrush(MediaColor.FromRgb(244, 245, 247));
        ResizeMode = ResizeMode.NoResize;

        var stack = new StackPanel { Margin = new Thickness(16) };

        stack.Children.Add(new TextBlock
        {
            Text = "Включи на телефоне: Настройки → Синхронизация с ПК по Wi-Fi",
            Foreground = new SolidColorBrush(MediaColor.FromRgb(156, 163, 175)),
            FontSize = 11.5,
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 10)
        });

        var ipBox = new System.Windows.Controls.TextBox
        {
            Text = currentIp,
            Background = new SolidColorBrush(MediaColor.FromRgb(24, 27, 36)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(244, 245, 247)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(45, 51, 66)),
            Padding = new Thickness(8),
            Margin = new Thickness(0, 4, 0, 8)
        };
        var findBtn = new System.Windows.Controls.Button
        {
            Content = "Найти телефон в Wi-Fi",
            Margin = new Thickness(0, 0, 0, 10),
            Padding = new Thickness(10, 5, 10, 5)
        };
        var statusTxt = new TextBlock
        {
            Foreground = new SolidColorBrush(MediaColor.FromRgb(79, 139, 255)),
            FontSize = 11,
            Margin = new Thickness(0, 0, 0, 6)
        };
        findBtn.Click += async (_, _) =>
        {
            findBtn.IsEnabled = false;
            statusTxt.Text = "Поиск в локальной сети...";
            var found = await syncClient.DiscoverPhoneAsync();
            if (found != null)
            {
                ipBox.Text = found.Value.ip;
                statusTxt.Text = $"Найден: {found.Value.device} ({found.Value.ip})";
            }
            else
            {
                statusTxt.Text = "Не найден — введи IP вручную из настроек телефона";
            }
            findBtn.IsEnabled = true;
        };

        var pinBox = new System.Windows.Controls.TextBox
        {
            Text = currentPin,
            Background = new SolidColorBrush(MediaColor.FromRgb(24, 27, 36)),
            Foreground = new SolidColorBrush(MediaColor.FromRgb(244, 245, 247)),
            BorderBrush = new SolidColorBrush(MediaColor.FromRgb(45, 51, 66)),
            Padding = new Thickness(8),
            Margin = new Thickness(0, 4, 0, 12)
        };

        stack.Children.Add(new TextBlock { Text = "IP телефона:", FontSize = 12 });
        stack.Children.Add(ipBox);
        stack.Children.Add(findBtn);
        stack.Children.Add(statusTxt);
        stack.Children.Add(new TextBlock { Text = "PIN-код (из телефона):", FontSize = 12 });
        stack.Children.Add(pinBox);

        var okBtn = new System.Windows.Controls.Button
        {
            Content = "Подключить",
            Padding = new Thickness(14, 6, 14, 6),
            Background = new SolidColorBrush(MediaColor.FromRgb(79, 139, 255)),
            Foreground = System.Windows.Media.Brushes.White,
            HorizontalAlignment = System.Windows.HorizontalAlignment.Right
        };
        okBtn.Click += (_, _) =>
        {
            IpResult = ipBox.Text.Trim();
            PinResult = pinBox.Text.Trim();
            DialogResult = true;
            Close();
        };
        stack.Children.Add(okBtn);
        Content = stack;
    }
}
