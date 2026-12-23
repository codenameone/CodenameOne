/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

// Avalonia arm of the desktop benchmark: same records, filter and detail pane as the other apps.
using System;
using System.Collections.Generic;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Layout;
using Avalonia.Themes.Fluent;
using Avalonia.Threading;

static class Program
{
    public static void mark(string n) =>
        Console.WriteLine("BENCH " + n + "_epoch_ms=" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());

    [STAThread]
    public static void Main(string[] args) =>
        AppBuilder.Configure<BenchApp>().UsePlatformDetect().StartWithClassicDesktopLifetime(args);
}

class BenchApp : Application
{
    public override void Initialize() => Styles.Add(new FluentTheme());

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime d) d.MainWindow = new Win();
        base.OnFrameworkInitializationCompleted();
    }
}

class Win : Window
{
    readonly List<string[]> all = new(), shown = new();
    readonly TextBox q = new() { Watermark = "Filter", Margin = new Thickness(8) };
    readonly ListBox list = new();
    readonly TextBlock[] d = { new(), new(), new(), new(), new() };

    public Win()
    {
        Title = "Records"; Width = 900; Height = 600;
        using (var s = typeof(Win).Assembly.GetManifestResourceStream("records.json"))
        using (var doc = JsonDocument.Parse(s))
            foreach (var e in doc.RootElement.EnumerateArray())
                all.Add(new[] { e.GetProperty("name").GetString(), e.GetProperty("email").GetString(),
                    e.GetProperty("company").GetString(), e.GetProperty("city").GetString(), e.GetProperty("notes").GetString() });
        var right = new StackPanel { Margin = new Thickness(16), Spacing = 8 };
        foreach (var t in d) right.Children.Add(t);
        var left = new DockPanel { Width = 360 };
        DockPanel.SetDock(q, Dock.Top);
        left.Children.Add(q);
        left.Children.Add(list);
        var root = new DockPanel();
        DockPanel.SetDock(left, Dock.Left);
        root.Children.Add(left);
        root.Children.Add(right);
        Content = root;
        q.TextChanged += (_, _) => Refill();
        list.SelectionChanged += (_, _) =>
        {
            int i = list.SelectedIndex;
            if (i >= 0 && i < shown.Count) for (int k = 0; k < 5; k++) d[k].Text = shown[i][k];
        };
        Refill();
        Opened += (_, _) => RequestAnimationFrame(_ => RequestAnimationFrame(_ => Program.mark("first_frame")));
        if (Environment.GetEnvironmentVariable("BENCH") != null)
        {
            var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(6) };
            t.Tick += (_, _) =>
            {
                t.Stop();
                string[] qs = { "a", "an", "ann", "o", "or", "", "ch", "e", "el", "k" };
                // One filter per frame: each result is laid out and rendered before the next.
                int i = 0;
                void Step(TimeSpan _)
                {
                    q.Text = i < 50 ? qs[i % 10] : "";
                    if (i++ < 50) RequestAnimationFrame(Step);
                    else RequestAnimationFrame(_ => RequestAnimationFrame(_ => Program.mark("filtered")));
                }
                Step(TimeSpan.Zero);
            };
            t.Start();
        }
    }

    void Refill()
    {
        string s = (q.Text ?? "").ToLowerInvariant();
        shown.Clear();
        var names = new List<string>();
        foreach (var r in all)
            if (s.Length == 0 || r[0].ToLowerInvariant().Contains(s)) { shown.Add(r); names.Add(r[0]); }
        list.ItemsSource = names;
    }
}
