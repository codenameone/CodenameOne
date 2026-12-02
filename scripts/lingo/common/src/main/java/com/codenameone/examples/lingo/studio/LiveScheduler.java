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
package com.codenameone.examples.lingo.studio;

import com.codename1.appkit.Net;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.spinner.Picker;
import com.codenameone.examples.lingo.api.LiveDraftDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.learn.Kit;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.Date;

/// Scheduling a live class: when, how long, how many seats, at what price.
final class LiveScheduler {
    private LiveScheduler() {
    }

    static void show(final Form previous) {
        final Form form = Ui.form(Lang.tr("Schedule a class"), "ScheduleLive");
        Ui.back(form, previous);
        Container page = Ui.page();
        final TextField title = Ui.field(page, Lang.tr("Title"), "live-title",
                Lang.tr("Rolling your R, live"));
        final String[] chosen = {CourseEditor.LANGUAGES[0], "A2", "45", "0", "8"};
        page.add(new Label(Lang.tr("Starts"), "LnLabel"));
        final Picker when = new Picker();
        when.setType(com.codename1.ui.Display.PICKER_TYPE_DATE_AND_TIME);
        when.setDate(new Date(System.currentTimeMillis() + 86400000L));
        when.setUIID("LnField");
        when.setName("live-when");
        page.add(when);
        page.add(new Label(Lang.tr("Language"), "LnLabel"));
        String[] names = new String[CourseEditor.LANGUAGES.length];
        for (int iter = 0; iter < names.length; iter++) {
            names[iter] = Languages.name(CourseEditor.LANGUAGES[iter]);
        }
        page.add(Ui.choice("live-language", names, CourseEditor.LANGUAGES, chosen[0],
                v -> chosen[0] = v, 3));
        page.add(new Label(Lang.tr("Level"), "LnLabel"));
        page.add(Ui.choice("live-level", CourseEditor.LEVELS, CourseEditor.LEVELS, chosen[1],
                v -> chosen[1] = v));
        page.add(new Label(Lang.tr("Length"), "LnLabel"));
        page.add(Ui.choice("live-minutes", new String[] {"30 min", "45 min", "60 min"},
                new String[] {"30", "45", "60"}, chosen[2], v -> chosen[2] = v));
        page.add(new Label(Lang.tr("Seat price"), "LnLabel"));
        String[] prices = new String[CourseEditor.PRICES.length];
        for (int iter = 0; iter < prices.length; iter++) {
            prices[iter] = Kit.money(Integer.parseInt(CourseEditor.PRICES[iter]));
        }
        page.add(Ui.choice("live-price", prices, CourseEditor.PRICES, chosen[3],
                v -> chosen[3] = v));
        page.add(new Label(Lang.tr("Seats"), "LnLabel"));
        page.add(Ui.choice("live-seats", new String[] {"4", "8", "12"},
                new String[] {"4", "8", "12"}, chosen[4], v -> chosen[4] = v));
        page.add(Ui.primary(Lang.tr("Schedule"), "save-live", e -> {
            if (title.getText().trim().length() < 3) {
                Ui.say(Lang.tr("Give the class a title"));
                return;
            }
            Api.studio().schedule(new LiveDraftDto(title.getText().trim(), chosen[0], chosen[1],
                    when.getDate().getTime(), Integer.parseInt(chosen[2]),
                    Integer.parseInt(chosen[3]), Integer.parseInt(chosen[4])), Net.to(s -> {
                        Ui.say(Lang.tr("Scheduled. Learners can book seats now."));
                        StudioHome.back();
                    }, Ui::fail));
        }));
        form.add(BorderLayout.CENTER, page);
        form.show();
    }
}
