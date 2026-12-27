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

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/// The advisor's command line, which the build goals fork.
///
/// `--project DIR --classes DIR [--libraries PATH] [--metadata DIR] [--accepted FILE] [--policy FILE]
/// [--capabilities FILE] [--manifest FILE] [--network [--url URL]...] [--format text|json|md]
/// [--out FILE] [--fail-on blocker|warning|note|never]`
///
/// Exits with 0, 1 when a finding is at or above `--fail-on`, 2 for arguments it does not take and
/// 3 when the review itself failed.
public final class AdvisorCLI {
    private AdvisorCLI() {
    }

    /// Runs the review and exits.
    public static void main(String[] args) {
        int status = run(System.out, System.err, args);
        System.out.flush();
        System.exit(status);
    }

    static int run(PrintStream out, PrintStream err, String... args) {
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
        } catch (IllegalArgumentException e) {
            err.println("App Advisor: " + e.getMessage());
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("App Advisor: the review failed: " + e);
            e.printStackTrace(err);
            return 3;
        }
    }
}
