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
package com.codenameone.developerguide.snippets;

import com.codename1.io.FileAccessGrants;
import com.codename1.io.Log;
import com.codename1.io.filechooser.FileDialogResult;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.SuccessCallback;

/// Snippets for the document application section of the Desktop Integration chapter.
public class DesktopDocumentSnippets {

    public void quit() {
        // tag::desktop-exit-request[]
        final Form form = Display.getInstance().getCurrent();
        Display.getInstance().addExitRequestListener(new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
                if (form.isDocumentModified()
                        && !Dialog.show("Unsaved changes", "Quit without saving?", "Quit", "Cancel")) {
                    evt.consume(); // the application keeps running
                }
            }
        });
        // end::desktop-exit-request[]
    }

    public void quitCommand() {
        // tag::desktop-exit-command[]
        Command quit = new Command("Quit") {
            public void actionPerformed(ActionEvent evt) {
                if (Display.getInstance().requestExit()) {
                    Display.getInstance().exitApplication();
                }
            }
        };
        // end::desktop-exit-command[]
        Log.p(quit.getCommandName());
    }

    public void open() {
        // tag::desktop-file-grants[]
        final Form form = Display.getInstance().getCurrent();
        FileAccessGrants.restore(); // once, at startup, before reading the recent files

        Display.getInstance().showOpenDialog(new OpenFileRequest(),
                new SuccessCallback<FileDialogResult>() {
                    public void onSucess(FileDialogResult result) {
                        if (result != null && !result.isCancelled()) {
                            FileAccessGrants.retain(result.getPath());
                            form.setDocumentFile(result.getPath());
                        }
                    }
                });
        // end::desktop-file-grants[]
    }

    public void shortcut() {
        // tag::desktop-form-shortcut[]
        final Dialog settings = new Dialog("Settings");
        Command close = new Command("Close") {
            public void actionPerformed(ActionEvent evt) {
                settings.dispose();
            }
        };
        close.setDesktopShortcut('W');
        settings.addKeyboardShortcut(close);
        // end::desktop-form-shortcut[]
    }

    public Font font() {
        // tag::desktop-installed-font[]
        int size = Display.getInstance().convertToPixels(4);
        Font body = Font.createInstalledFont("Georgia", Font.STYLE_PLAIN, size);
        if (body == null) {
            body = Font.createTrueTypeFont("native:MainRegular", 4);
        }
        // end::desktop-installed-font[]
        return body;
    }
}
