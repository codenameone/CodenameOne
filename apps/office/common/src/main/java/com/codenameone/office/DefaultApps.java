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
package com.codenameone.office;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.commands.Ask;

import java.util.ArrayList;
import java.util.List;

/// Offers to make Codename One Office the default app for the office formats: once on a
/// desktop's first launch, and whenever the person opens Default App in the Office menu.
///
/// The offer is ONE in-app checklist -- Documents, Spreadsheets and Presentations checked,
/// Markdown unchecked -- and only the checked groups' types this app does not already open
/// are sent to the system, which on macOS changes them without a dialog of its own (see
/// `setDefaultHandlerFor` in `IOSNative.m`). Plain text, HTML, CSV, RTF and the image formats
/// are never offered: the plist ranks them Alternate, so the app is listed in Open With and
/// nothing more. `DefaultAppsTest` fails when the groups and the plist drift apart.
public final class DefaultApps {
    /// Set once the launch offer was answered with Make Default or Don't Ask Again.
    static final String NEVER_KEY = "office.defaultApp.dontAsk";
    static final String TITLE = "Default App";

    /// What the operating system and the person can do; the real one is `CN` and a dialog,
    /// tests install a fake.
    public interface Platform {
        /// Whether this is a desktop, where the launch offer is made.
        ///
        /// #### Returns
        ///
        /// true on a desktop
        boolean desktop();

        /// Whether default-handler requests are possible here.
        ///
        /// #### Returns
        ///
        /// true when supported
        boolean supported();

        /// Whether this app opens a type by default.
        ///
        /// #### Parameters
        ///
        /// - `uti`: the type
        ///
        /// #### Returns
        ///
        /// true when it does
        boolean isDefault(String uti);

        /// Asks to become the default for the types.
        ///
        /// #### Parameters
        ///
        /// - `utis`: the types
        ///
        /// #### Returns
        ///
        /// true when the request was made
        boolean makeDefault(String[] utis);

        /// Shows the checklist.
        ///
        /// #### Parameters
        ///
        /// - `text`: the explanation above it
        /// - `groups`: the groups listed
        /// - `checked`: in, the preselection; out, what the person left checked
        /// - `actions`: the buttons; Cancel is added after them
        ///
        /// #### Returns
        ///
        /// the index of the action pressed, -1 for Cancel
        int choose(String text, Group[] groups, boolean[] checked, String[] actions);
    }

    /// One checkbox of the offer: a kind of file and the types it stands for.
    public static final class Group {
        private final String label;
        private final String extensions;
        private final String[] utis;
        private final boolean preselected;

        Group(String label, String extensions, boolean preselected, String... utis) {
            this.label = label;
            this.extensions = extensions;
            this.preselected = preselected;
            this.utis = utis;
        }

        /// The group's name.
        ///
        /// #### Returns
        ///
        /// the label
        public String getLabel() {
            return label;
        }

        /// The extensions, comma separated, as shown to the person.
        ///
        /// #### Returns
        ///
        /// the extensions
        public String getExtensions() {
            return extensions;
        }

        /// The uniform type identifiers this checkbox requests.
        ///
        /// #### Returns
        ///
        /// a fresh array
        public String[] getUtis() {
            String[] out = new String[utis.length];
            System.arraycopy(utis, 0, out, 0, utis.length);
            return out;
        }

        /// Whether the checkbox starts checked.
        ///
        /// #### Returns
        ///
        /// true for the office formats
        public boolean isPreselected() {
            return preselected;
        }
    }

    private static final Group[] GROUPS = {
        new Group("Documents", "docx, doc, odt", true,
                "org.openxmlformats.wordprocessingml.document",
                "org.openxmlformats.wordprocessingml.document.macroenabled",
                "org.openxmlformats.wordprocessingml.template",
                "com.microsoft.word.doc", "org.oasis-open.opendocument.text"),
        new Group("Spreadsheets", "xlsx, xls, ods", true,
                "org.openxmlformats.spreadsheetml.sheet",
                "org.openxmlformats.spreadsheetml.sheet.macroenabled",
                "com.microsoft.excel.xls", "org.oasis-open.opendocument.spreadsheet"),
        new Group("Presentations", "pptx, ppt, odp", true,
                "org.openxmlformats.presentationml.presentation",
                "org.openxmlformats.presentationml.presentation.macroenabled",
                "com.microsoft.powerpoint.ppt", "org.oasis-open.opendocument.presentation"),
        new Group("Markdown", "md", false, "net.daringfireball.markdown"),
    };

    private static Platform platform;

    private DefaultApps() {
    }

    /// The groups offered, in the order they are listed.
    ///
    /// #### Returns
    ///
    /// a fresh array
    public static Group[] groups() {
        Group[] out = new Group[GROUPS.length];
        System.arraycopy(GROUPS, 0, out, 0, GROUPS.length);
        return out;
    }

    /// Replaces the operating system, for tests.
    ///
    /// #### Parameters
    ///
    /// - `p`: the fake, or null for the real one
    public static void setPlatform(Platform p) {
        platform = p;
    }

    private static Platform platform() {
        if (platform != null) {
            return platform;
        }
        return new Platform() {
            @Override
            public boolean desktop() {
                return CN.isDesktop();
            }

            @Override
            public boolean supported() {
                return CN.isDefaultHandlerSupported();
            }

            @Override
            public boolean isDefault(String uti) {
                return CN.isDefaultHandler(uti);
            }

            @Override
            public boolean makeDefault(String[] utis) {
                return CN.setDefaultHandler(utis);
            }

            @Override
            public int choose(String text, Group[] groups, boolean[] checked, String[] actions) {
                return showChecklist(text, groups, checked, actions);
            }
        };
    }

    // whether every type of the group already opens here
    private static boolean isMine(Platform p, Group g) {
        for (String u : g.utis) {
            if (!p.isDefault(u)) {
                return false;
            }
        }
        return true;
    }

    /// Whether the launch offer should be shown: a desktop that supports it, the person never
    /// settled it, and a preselected group still opens elsewhere.
    ///
    /// #### Returns
    ///
    /// true to offer
    public static boolean shouldOfferOnLaunch() {
        Platform p = platform();
        if (!p.desktop() || !p.supported() || Preferences.get(NEVER_KEY, false)) {
            return false;
        }
        for (Group g : GROUPS) {
            if (g.preselected && !isMine(p, g)) {
                return true;
            }
        }
        return false;
    }

    /// Makes the launch offer once `form` has finished showing. The first version asked from a
    /// `callSerially` issued right after `show()`, which runs while the form's entrance
    /// transition can still be in flight, and a dialog started then competes with the form for
    /// being current -- natively the offer never appeared The show listener fires after the
    /// transition, so the dialog opens over a settled form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the first form of the launch
    public static void offerWhenShown(final Form form) {
        if (form == null || !shouldOfferOnLaunch()) {
            return;
        }
        if (CN.getCurrentForm() == form && !com.codename1.ui.Display.getInstance().isInTransition()) { //NOPMD CompareObjectsWithEquals - the very form shown, by identity
            // already settled: its show listeners have fired and will not fire again
            CN.callSerially(DefaultApps::offerOnLaunch);
            return;
        }
        final ActionListener[] once = new ActionListener[1];
        once[0] = e -> {
            form.removeShowListener(once[0]);
            CN.callSerially(DefaultApps::offerOnLaunch);
        };
        form.addShowListener(once[0]);
    }

    /// Shows the launch offer when `shouldOfferOnLaunch()` says so. Make Default and Don't Ask
    /// Again settle it for good; Cancel asks again on the next launch.
    public static void offerOnLaunch() {
        if (!shouldOfferOnLaunch()) {
            return;
        }
        ask("Open these files with Codename One Office? You can change this later in Default App, "
                + "in the Office menu.", new String[] {"Make Default", "Don't Ask Again"}, true);
    }

    /// The Default App menu entry: the same checklist, available however the launch offer was
    /// answered.
    public static void showSettings() {
        Platform p = platform();
        if (!p.supported()) {
            Ask.tell(TITLE, "This system does not let an app make itself the default. "
                    + "Choose Codename One Office in the system's Open With settings instead.");
            return;
        }
        boolean all = true;
        for (Group g : GROUPS) {
            all &= isMine(p, g);
        }
        if (all) {
            Ask.tell(TITLE, "Codename One Office already opens all of these.");
            return;
        }
        ask("Open these files with Codename One Office:", new String[] {"Make Default"}, false);
    }

    private static void ask(String text, String[] actions, boolean launch) {
        Platform p = platform();
        boolean[] checked = new boolean[GROUPS.length];
        for (int i = 0; i < GROUPS.length; i++) {
            checked[i] = GROUPS[i].preselected && !isMine(p, GROUPS[i]);
        }
        int answer = p.choose(text, groups(), checked, actions);
        if (answer == 0) {
            if (launch) {
                Preferences.set(NEVER_KEY, true);
            }
            List<String> utis = new ArrayList<String>();
            for (int i = 0; i < GROUPS.length; i++) {
                if (!checked[i]) {
                    continue;
                }
                for (String u : GROUPS[i].utis) {
                    // a type already ours is never sent: each one sent may cost a system prompt
                    if (!p.isDefault(u)) {
                        utis.add(u);
                    }
                }
            }
            if (!utis.isEmpty()) {
                p.makeDefault(utis.toArray(new String[utis.size()]));
            }
        } else if (answer == 1 && launch) {
            Preferences.set(NEVER_KEY, true);
        }
    }

    private static int showChecklist(String text, Group[] groups, boolean[] checked, String[] actions) {
        Container body = new Container(BoxLayout.y());
        TextArea t = new TextArea(text);
        t.setUIID("DialogBody");
        t.setEditable(false);
        t.setFocusable(false);
        t.setGrowByContent(true);
        body.add(t);
        CheckBox[] boxes = new CheckBox[groups.length];
        for (int i = 0; i < groups.length; i++) {
            boxes[i] = new CheckBox(groups[i].label + " (" + groups[i].extensions + ")");
            boxes[i].setSelected(checked[i]);
            boxes[i].setName("defaultApp-" + groups[i].label);
            body.add(boxes[i]);
        }
        Command[] cmds = new Command[actions.length + 1];
        for (int i = 0; i < actions.length; i++) {
            cmds[i] = new Command(actions[i]);
        }
        cmds[actions.length] = new Command("Cancel");
        Command c = Dialog.show(TITLE, body, cmds);
        for (int i = 0; i < groups.length; i++) {
            checked[i] = boxes[i].isSelected();
        }
        for (int i = 0; i < actions.length; i++) {
            if (c == cmds[i]) { //NOPMD CompareObjectsWithEquals - the command the dialog returned
                return i;
            }
        }
        return -1;
    }
}
