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
package com.codenameone.examples.plaza.feed;

import com.codename1.appkit.Net;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NewGroupDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.List;

/// The network's groups, boards or spaces -- whatever it calls them: join,
/// leave, start one, and open one's feed.
public final class GroupsForm {
    private final Form form;
    private final Container list = Ui.list("groups");

    private GroupsForm(Form previous) {
        form = Ui.form(Network.groupName(), "Groups");
        Ui.back(form, previous);
        Container top = new Container(BoxLayout.y());
        top.setUIID("WlPage");
        top.add(Ui.secondary("New", "new-group", e -> create()));
        form.add(BorderLayout.NORTH, top);
        form.add(BorderLayout.CENTER, list);
        Ui.pull(list, this::load);
    }

    public static void show(Form previous) {
        GroupsForm screen = new GroupsForm(previous);
        screen.form.show();
        screen.load();
    }

    private void load() {
        Api.social().groups(Net.to(found -> fill(found), Ui.failed(list, this::load)));
    }

    private void fill(List<GroupDto> found) {
        list.removeAll();
        for (final GroupDto group : found) {
            String detail = Lang.tr("{0} members", String.valueOf(group.members()))
                    + (group.description() == null || group.description().length() == 0 ? ""
                    : Ui.DOT + group.description());
            Button toggle = group.joined()
                    ? Ui.secondary("Leave", "leave-" + group.id(), e -> change(group, false))
                    : Ui.primary("Join", "join-" + group.id(), e -> change(group, true));
            Container row = Ui.row(FontImage.MATERIAL_GROUPS, group.name(), detail, toggle);
            list.add(Ui.tap(row, "group-" + group.id(), e -> FeedScreen.show(form, group.name(), "Group",
                    FeedScreen.group(group.id()))));
        }
        if (found.isEmpty()) {
            list.add(Ui.empty(FontImage.MATERIAL_GROUPS, "Nothing here yet", null));
        }
        list.revalidate();
    }

    private void change(GroupDto group, boolean join) {
        Net.Ok<GroupDto> done = changed -> load();
        if (join) {
            Api.social().join(group.id(), Net.to(done, Ui::fail));
        } else {
            Api.social().leave(group.id(), Net.to(done, Ui::fail));
        }
    }

    private void create() {
        final Form make = Ui.form("New", "NewGroup");
        Ui.back(make, form);
        Container page = Ui.page();
        final TextField name = Ui.field(page, "Name", "group-name", "");
        final TextField about = Ui.field(page, "Description", "group-about", "");
        page.add(Ui.primary("Create", "create-group", e -> {
            if (name.getText().trim().length() == 0) {
                Ui.say("Give it a name");
                return;
            }
            Api.social().createGroup(new NewGroupDto(name.getText().trim(), about.getText().trim()),
                    Net.to(made -> {
                        form.showBack();
                        load();
                    }, Ui::fail));
        }));
        make.add(BorderLayout.CENTER, page);
        make.show();
    }
}
