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
package com.codename1.tools.advisor;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// The advisor's command line, which the build goals fork.
///
/// `--project DIR --classes DIR [--libraries PATH] [--sources PATH] [--metadata DIR] [--accepted FILE] [--policy FILE]
/// [--capabilities FILE] [--manifest FILE] [--network [--url URL]...] [--format text|json|md]
/// [--out FILE] [--fail-on blocker|warning|note|never] [--set KEY=VALUE]...`
///
/// `--classes`, `--libraries` and `--sources` take several, separated as in a class path. `--set` is a setting
/// that wins over the one in `codenameone_settings.properties`. With `-` as the only argument, the
/// arguments are read from standard input as [#arguments] takes them: a class path can be longer
/// than a command line, and a setting can be a password, which other users could read there.
///
/// Exits with 0, 1 when a finding is at or above `--fail-on`, 2 for arguments it does not take and
/// 3 when the review itself failed.
public final class AdvisorCLI {
    private static final String HELP = "Options of the App Advisor:\n"
            + "  --project DIR       the project, the current directory by default\n"
            + "  --classes PATH      its compiled classes\n"
            + "  --libraries PATH    the libraries it is built with\n"
            + "  --sources PATH      source directories outside src/main\n"
            + "  --metadata DIR      the store listing\n"
            + "  --accepted FILE     the findings that were dismissed\n"
            + "  --policy FILE       the privacy policy\n"
            + "  --capabilities FILE the capabilities of the project\n"
            + "  --manifest FILE     a merged Android manifest\n"
            + "  --set KEY=VALUE     a setting that wins over the settings file\n"
            + "  --network           also fetch the addresses the listing names\n"
            + "  --url URL           another address to fetch, with --network\n"
            + "  --format FORMAT     text, json or md\n"
            + "  --out FILE          write the report there\n"
            + "  --fail-on OUTCOME   blocker, warning, note or never";

    private AdvisorCLI() {
    }

    /// Runs the review and exits.
    ///
    /// It prints UTF-8, which the build tools read, whatever the language of the system is.
    public static void main(String[] args) throws UnsupportedEncodingException {
        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        PrintStream err = new PrintStream(System.err, true, "UTF-8");
        int status;
        if (args.length == 1 && "-".equals(args[0])) {
            List<String> lines = new ArrayList<String>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                for (String line = in.readLine(); line != null; line = in.readLine()) {
                    lines.add(line);
                }
            } catch (IOException e) {
                err.println("App Advisor: " + e.getMessage());
                System.exit(3);
            }
            status = run(out, err, arguments(lines).toArray(new String[0]));
        } else {
            status = run(out, err, args);
        }
        out.flush();
        System.exit(status);
    }

    /// The arguments in a binding: one on each line that starts with `arg=`, with `\\n`, `\\r` and `\\\\`
    /// for a line feed, a carriage return and a backslash.
    public static List<String> arguments(List<String> lines) {
        List<String> out = new ArrayList<String>();
        for (String line : lines) {
            if (!line.startsWith("arg=")) {
                continue;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 4; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '\\' && i + 1 < line.length()) {
                    char next = line.charAt(++i);
                    c = next == 'n' ? '\n' : next == 'r' ? '\r' : next;
                }
                sb.append(c);
            }
            out.add(sb.toString());
        }
        return out;
    }

    static int run(PrintStream out, PrintStream err, String... args) {
        if (Arrays.asList(args).contains("--help")) {
            out.println(HELP);
            return 0;
        }
        Options o;
        try {
            o = Options.parse(args);
        } catch (IllegalArgumentException e) {
            err.println("App Advisor: " + e.getMessage());
            return 2;
        }
        try {
            Report report = Advisor.review(o.project(), o.network(), o.urls(), Options.quiet());
            String text = "json".equals(o.format()) ? report.toJson() : "md".equals(o.format()) ? report.toMarkdown()
                    : report.toText();
            if (o.out() == null) {
                out.print(text);
            } else {
                File dir = o.out().getAbsoluteFile().getParentFile();
                Files.createDirectories(dir.toPath());
                Files.write(o.out().toPath(), text.getBytes(StandardCharsets.UTF_8));
                out.print(report.toText());
            }
            return report.fails(o.failOn()) ? 1 : 0;
        } catch (UsageException e) {
            err.println("App Advisor: " + e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("App Advisor: the review failed: " + e);
            e.printStackTrace(err);
            return 3;
        }
    }
}
