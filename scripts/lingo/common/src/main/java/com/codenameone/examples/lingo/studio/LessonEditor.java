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
import com.codename1.capture.Capture;
import com.codename1.capture.VideoCaptureConstraints;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.util.Base64;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDraftDto;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.api.UploadDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// One lesson: a video the creator records or picks, phrases to practise
/// aloud, or a scene for the AI tutor to role-play.
final class LessonEditor {
    /// What the server accepts in one upload.
    static final int MAX_BYTES = 8 * 1024 * 1024;

    private LessonEditor() {
    }

    static void show(final CourseDto course, final Form previous) {
        final Form form = Ui.form(Lang.tr("New lesson"), "NewLesson");
        Ui.back(form, previous);
        final Container page = Ui.page();
        final String[] kind = {"phrases"};
        final String[] video = {null};
        final TextField title = Ui.field(page, Lang.tr("Title"), "lesson-title",
                Lang.tr("At the fruit stall"));
        final TextField summary = Ui.field(page, Lang.tr("In one line"), "lesson-summary",
                Lang.tr("Ask for prices and quantities"));
        page.add(new Label(Lang.tr("Kind"), "LnLabel"));
        final Container detail = new Container(BoxLayout.y());
        final List<TextField[]> phrases = new ArrayList<TextField[]>();
        final TextField scenario = new TextField("", Lang.tr("You are a stallholder at a busy "
                + "market..."), 20, TextField.ANY);
        scenario.setUIID("LnField");
        scenario.setName("lesson-scenario");
        scenario.setSingleLineTextArea(false);
        scenario.setRows(3);
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            detail.removeAll();
            if ("phrases".equals(kind[0])) {
                detail.add(new Label(Lang.tr("Phrases to say aloud"), "LnLabel"));
                if (phrases.isEmpty()) {
                    phrases.add(phraseFields());
                }
                for (TextField[] p : phrases) {
                    Container pair = new Container(new GridLayout(1, 2));
                    pair.add(p[0]).add(p[1]);
                    detail.add(pair);
                }
                detail.add(Ui.link(Lang.tr("Add a phrase"), "add-phrase", e -> {
                    phrases.add(phraseFields());
                    render[0].run();
                }));
            } else if ("conversation".equals(kind[0])) {
                detail.add(new Label(Lang.tr("The scene the AI tutor plays"), "LnLabel"));
                detail.add(scenario);
                detail.add(Ui.text(Lang.tr("The tutor stays in the scene, speaks the course's "
                        + "language at its level, and corrects mistakes."), "LnFieldHint"));
            } else {
                detail.add(new Label(Lang.tr("Video"), "LnLabel"));
                Label state = new Label(video[0] == null ? Lang.tr("No video yet")
                        : Lang.tr("Video uploaded"), video[0] == null ? "LnStepMeta" : "LnTick");
                state.setName("video-state");
                detail.add(state);
                Container buttons = new Container(new GridLayout(1, 2));
                Button record = Ui.secondary(Lang.tr("Record"), "record", e ->
                        Capture.captureVideo(new VideoCaptureConstraints()
                                .preferredMaxLength(90).preferredMaxFileSize(MAX_BYTES),
                                ev -> upload(ev == null ? null : (String) ev.getSource(),
                                        url -> {
                                            video[0] = url;
                                            render[0].run();
                                        })));
                FontImage.setMaterialIcon(record, FontImage.MATERIAL_VIDEOCAM, 3.6f);
                Button pick = Ui.secondary(Lang.tr("Choose"), "pick", e ->
                        CN.openGallery(ev -> upload(ev == null ? null : (String) ev.getSource(),
                                url -> {
                                    video[0] = url;
                                    render[0].run();
                                }), CN.GALLERY_VIDEO));
                FontImage.setMaterialIcon(pick, FontImage.MATERIAL_VIDEO_LIBRARY, 3.6f);
                buttons.add(record).add(pick);
                detail.add(buttons);
                detail.add(Ui.text(Lang.tr("Up to 90 seconds and 8 MB. Learners can replay "
                        + "and seek."), "LnFieldHint"));
            }
            page.revalidate();
        };
        page.add(Ui.choice("lesson-kind", new String[] {Lang.tr("Phrases"), Lang.tr("Talk"),
            Lang.tr("Video")}, new String[] {"phrases", "conversation", "video"}, kind[0], v -> {
                kind[0] = v;
                render[0].run();
            }));
        page.add(detail);
        render[0].run();
        page.add(Ui.primary(Lang.tr("Save lesson"), "save-lesson", e -> {
            List<PhraseDto> list = new ArrayList<PhraseDto>();
            for (TextField[] p : phrases) {
                if (p[0].getText().trim().length() > 0) {
                    list.add(new PhraseDto(p[0].getText().trim(), p[1].getText().trim(), ""));
                }
            }
            int minutes = "conversation".equals(kind[0]) ? 6 : "video".equals(kind[0]) ? 4
                    : Math.max(2, list.size());
            Api.studio().addLesson(course.id(), new LessonDraftDto(title.getText().trim(),
                    kind[0], summary.getText().trim(), list, scenario.getText().trim(), video[0],
                    minutes), Net.to(saved -> CourseEditor.edit(course.id(),
                            StudioHome.home()), Ui::fail));
        }));
        form.add(BorderLayout.CENTER, page);
        form.show();
    }

    private static TextField[] phraseFields() {
        TextField text = new TextField("", Lang.tr("\u00bfCu\u00e1nto cuesta?"));
        text.setUIID("LnField");
        text.setName("phrase-text");
        TextField meaning = new TextField("", Lang.tr("How much is it?"));
        meaning.setUIID("LnField");
        meaning.setName("phrase-meaning");
        return new TextField[] {text, meaning};
    }

    interface Uploaded {
        void uploaded(String url);
    }

    /// Sends the file at `path` to the server, which stores it and answers
    /// the address learners play it from.
    static void upload(String path, Uploaded done) {
        if (path == null) {
            return;
        }
        byte[] data;
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(path)) {
            data = Util.readInputStream(in);
        } catch (java.io.IOException unreadable) {
            Log.e(unreadable);
            Ui.say(Lang.tr("The video could not be read"));
            return;
        }
        if (data.length > MAX_BYTES) {
            Ui.say(Lang.tr("The video is over 8 MB. Record a shorter one."));
            return;
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        String mime = name.endsWith(".mov") ? "video/quicktime" : "video/mp4";
        Ui.say(Lang.tr("Uploading..."));
        Api.studio().upload(new UploadDto(name, mime, Base64.encodeNoNewline(data)),
                Net.to(up -> done.uploaded(up.url()), Ui::fail));
    }
}
