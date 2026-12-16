// setup.exe of OptiCore. It carries the program (the same zip as on GitHub) inside itself, unpacks it into a
// temporary folder and starts the wizard of that copy: "OptiCore.exe --setup". The wizard (Java, in the style
// of OptiCore) copies the program to the folder the user chooses. When the wizard closes, the temporary folder
// goes. Built by packaging\build-exe.ps1 -Installer with the C# compiler that comes with Windows.
using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Text;
using System.Threading;
using System.Windows.Forms;

static class SetupStub
{
    [STAThread]
    static int Main(string[] args)
    {
        bool quiet = Array.IndexOf(args, "--quiet") >= 0;
        string temp = Path.Combine(Path.GetTempPath(), "OptiCore-setup-" + Guid.NewGuid().ToString("N").Substring(0, 8));
        Form splash = quiet ? null : Splash();
        int code = 1;
        try
        {
            Exception failed = null;
            var unpack = new Thread(() =>
            {
                try { Unpack(temp); } catch (Exception e) { failed = e; }
            });
            unpack.Start();
            if (splash != null) splash.Show();
            while (unpack.IsAlive) { Application.DoEvents(); Thread.Sleep(30); }
            if (failed != null) throw failed;

            var start = new ProcessStartInfo(Path.Combine(temp, "OptiCore", "OptiCore.exe"), "--setup " + Join(args))
            {
                UseShellExecute = false,
                WorkingDirectory = Path.Combine(temp, "OptiCore"),
            };
            using (Process p = Process.Start(start))
            {
                // the splash stays until the window of the wizard is there
                while (splash != null && !p.HasExited)
                {
                    p.Refresh();
                    if (p.MainWindowHandle != IntPtr.Zero) break;
                    Application.DoEvents();
                    Thread.Sleep(50);
                }
                if (splash != null) splash.Close();
                p.WaitForExit();
                code = p.ExitCode;
            }
        }
        catch (Exception e)
        {
            if (splash != null) splash.Close();
            if (!quiet) MessageBox.Show(Text("Не удалось подготовить установку", "Setup could not start", "Орнотууну даярдоо мүмкүн болгон жок") + ":\n" + e.Message, "OptiCore", MessageBoxButtons.OK, MessageBoxIcon.Error);
            else Report(e.ToString());
            code = 1;
        }
        finally
        {
            Clean(temp);
        }
        return code;
    }

    /** Quiet runs have no window: what went wrong goes to %TEMP%\OptiCore-setup-error.txt. */
    static void Report(string what)
    {
        try { File.AppendAllText(Path.Combine(Path.GetTempPath(), "OptiCore-setup-error.txt"), DateTime.Now + " setup.exe: " + what + Environment.NewLine); }
        catch (Exception) { }
    }

    static void Unpack(string to)
    {
        Directory.CreateDirectory(to);
        using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("payload.zip"))
        using (var zip = new ZipArchive(s, ZipArchiveMode.Read))
        {
            string root = Path.GetFullPath(to) + Path.DirectorySeparatorChar;
            foreach (ZipArchiveEntry e in zip.Entries)
            {
                string target = Path.GetFullPath(Path.Combine(to, e.FullName.Replace('/', Path.DirectorySeparatorChar)));
                if (!target.StartsWith(root, StringComparison.OrdinalIgnoreCase)) continue; // nothing outside the folder
                if (e.FullName.EndsWith("/") || e.FullName.EndsWith("\\")) { Directory.CreateDirectory(target); continue; }
                Directory.CreateDirectory(Path.GetDirectoryName(target));
                e.ExtractToFile(target, true);
            }
        }
    }

    /** The wizard may still be closing for a moment. */
    static void Clean(string dir)
    {
        for (int i = 0; i < 20 && Directory.Exists(dir); i++)
        {
            try { Directory.Delete(dir, true); }
            catch (Exception) { Thread.Sleep(500); }
        }
    }

    static string Join(string[] args)
    {
        var b = new StringBuilder();
        foreach (string a in args)
        {
            if (b.Length > 0) b.Append(' ');
            b.Append('"').Append(a.Replace("\"", "\\\"")).Append('"');
        }
        return b.ToString();
    }

    static string Text(string ru, string en, string ky)
    {
        string l = System.Globalization.CultureInfo.CurrentUICulture.TwoLetterISOLanguageName;
        return l == "ru" ? ru : l == "ky" ? ky : en;
    }

    /** The logo with the name, on a small dark window, while the program is unpacked: a few seconds. */
    internal static Form Splash()
    {
        Color bg = Color.FromArgb(17, 17, 17);
        Image logo = null;
        using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("logo.png"))
        {
            if (s != null) logo = Image.FromStream(s);
        }
        // the picture is 1275 x 264: 40 % keeps the pixels square and fits any screen
        int w = logo == null ? 0 : logo.Width * 2 / 5, h = logo == null ? 0 : logo.Height * 2 / 5;
        var f = new Form
        {
            FormBorderStyle = FormBorderStyle.None,
            StartPosition = FormStartPosition.CenterScreen,
            Size = new Size(Math.Max(w + 96, 360), Math.Max(h + 80, 140)),
            BackColor = bg,
            ShowInTaskbar = true,
            Text = "OptiCore",
        };
        try { f.Icon = Icon.ExtractAssociatedIcon(Assembly.GetExecutingAssembly().Location); } catch (Exception) { }
        f.Paint += (o, e) =>
        {
            e.Graphics.DrawRectangle(new Pen(Color.FromArgb(58, 58, 58)), 0, 0, f.Width - 1, f.Height - 1);
            if (logo == null) return;
            e.Graphics.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
            e.Graphics.DrawImage(logo, (f.Width - w) / 2, (f.Height - h) / 2, w, h);
        };
        return f;
    }
}
