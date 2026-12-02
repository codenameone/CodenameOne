/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.learn;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.AccountChangeDto;
import com.codenameone.examples.lingo.api.UserDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// The admin's list of accounts, and the roles of each. Registering makes a
/// learner; this is where a teacher is made a creator. The server checks
/// every change again: a non-admin who calls `/api/admin` is refused,
/// whatever the app shows.
public final class AccountsForm {
    private AccountsForm() {
    }

    public static void show(final Form previous) {
        Form form = Ui.form(Lang.tr("Accounts"), "Accounts");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.setName("accounts");
        page.add(new Skeleton(4, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        load(form, page, previous);
    }

    private static void load(final Form form, final Container page, final Form previous) {
        Api.admin().accounts(Net.to(users -> {
            page.removeAll();
            Container list = new Container(BoxLayout.y());
            list.setUIID("LnBlock");
            for (final UserDto u : users) {
                Container row = Ui.row(u.creator() ? FontImage.MATERIAL_VIDEO_CAMERA_FRONT
                        : FontImage.MATERIAL_PERSON, u.displayName(),
                        u.username() + Ui.DOT + roles(u), u.suspended()
                                ? Ui.badge(Lang.tr("Suspended"), "LnDraftTag") : null);
                list.add(Ui.tap(row, "account-" + u.username(),
                        e -> account(form, u, () -> show(previous))));
            }
            page.add(list);
            page.revalidate();
        }, Ui.failed(page, () -> load(form, page, previous))));
    }

    private static void account(Form list, final UserDto u, final Runnable reload) {
        Form form = Ui.form(u.displayName(), "Account");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, list);
        Container page = Ui.page();
        page.add(Ui.person(u.displayName(), u.username(), null));
        final boolean[] r = {u.learner(), u.creator(), u.admin(), u.suspended()};
        UserDto me = Session.user();
        boolean self = me != null && me.username().equals(u.username());
        Ui.section(page, "Roles");
        Container roles = new Container(BoxLayout.y());
        roles.setUIID("LnBlock");
        roles.add(Ui.row(FontImage.MATERIAL_SCHOOL, Lang.tr("Learner"),
                Lang.tr("Takes courses and practises with the tutor"),
                Ui.toggle("role-learner", r[0], on -> r[0] = on)));
        roles.add(Ui.row(FontImage.MATERIAL_VIDEO_CAMERA_FRONT, Lang.tr("Creator"),
                Lang.tr("Publishes courses and holds live classes"),
                Ui.toggle("role-creator", r[1], on -> r[1] = on)));
        if (!self) {
            // Your own admin role and your own account stay as they are;
            // the server refuses both changes anyway.
            roles.add(Ui.row(FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, Lang.tr("Admin"),
                    Lang.tr("Grants roles to other accounts"),
                    Ui.toggle("role-admin", r[2], on -> r[2] = on)));
            roles.add(Ui.row(FontImage.MATERIAL_BLOCK, Lang.tr("Suspended"),
                    Lang.tr("Cannot sign in"),
                    Ui.toggle("role-suspended", r[3], on -> r[3] = on)));
        }
        page.add(roles);
        Button save = Ui.primary("Save", "saveAccount", e -> Api.admin().changeAccount(
                new AccountChangeDto(u.username(), r[0], r[1], r[2], r[3]), Net.to(saved -> {
                    Ui.say(Lang.tr("{0} saved", saved.displayName()));
                    reload.run();
                }, Ui::fail)));
        page.add(save);
        form.add(BorderLayout.CENTER, page);
        form.show();
    }

    private static String roles(UserDto u) {
        StringBuilder out = new StringBuilder();
        if (u.learner()) {
            out.append(Lang.tr("Learner"));
        }
        if (u.creator()) {
            out.append(out.length() == 0 ? "" : ", ").append(Lang.tr("Creator"));
        }
        if (u.admin()) {
            out.append(out.length() == 0 ? "" : ", ").append(Lang.tr("Admin"));
        }
        return out.toString();
    }
}
