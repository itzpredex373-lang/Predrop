using Microsoft.Win32;
using System.Windows;

namespace Predrop.Desktop;

public partial class MainWindow : Window
{
    public MainWindow()
    {
        InitializeComponent();
    }

    private void Refresh_Click(object sender, RoutedEventArgs e)
    {
        StatusText.Text = "Discovery engine is coming in the next build.";
    }

    private void Pair_Click(object sender, RoutedEventArgs e)
    {
        MessageBox.Show("QR and manual IP pairing will be added with the transfer engine.",
            "Predrop", MessageBoxButton.OK, MessageBoxImage.Information);
    }

    private void ChooseFiles_Click(object sender, RoutedEventArgs e)
    {
        var picker = new OpenFileDialog
        {
            Title = "Choose files to send",
            Multiselect = true,
            CheckFileExists = true
        };

        if (picker.ShowDialog(this) == true)
        {
            MessageBox.Show($"{picker.FileNames.Length} file(s) selected. Sending will be enabled after device pairing is implemented.",
                "Predrop", MessageBoxButton.OK, MessageBoxImage.Information);
        }
    }
}
