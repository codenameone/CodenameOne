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

import com.codename1.components.InfiniteProgress;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.Prefs;
import com.codenameone.examples.lingo.ai.Tutors;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// Where the AI tutor runs, and the choice to download one.
///
/// The phone's own model is used whenever it has one. A phone without
/// one can download a small open model -- 470 MB, once -- and run it on
/// the device; the download asks first, and waits for Wi-Fi unless the
/// learner says otherwise. The cloud tutor is a separate, explicit opt-in.
public final class TutorForm {
    private TutorForm() {
    }

    public static void show(final Form previous) {
        final Form form = Ui.form(Lang.tr("AI tutor"), "Tutor");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setUIID("LnCanvas");
        page.setName("tutor");
        String kind = Tutors.engine().kind();
        Container now = new Container(new BorderLayout());
        now.setUIID("LnHeroCard");
        Container words = new Container(BoxLayout.y());
        words.add(new Label(Lang.tr("YOUR TUTOR"), "LnHeroKicker"));
        words.add(new Label(Lang.tr(Tutors.describe(kind)), "LnDashTitle"));
        words.add(Ui.text(Lang.tr(explain(kind)), "LnDashText"));
        now.add(BorderLayout.CENTER, words);
        page.add(now);
        Container list = new Container(BoxLayout.y());
        list.setUIID("LnBlock");
        if (Tutors.downloading()) {
            list.add(Ui.row(FontImage.MATERIAL_DOWNLOADING, Lang.tr("Downloading the offline "
                    + "tutor"), Lang.tr("You can keep practising. It is ready in a few minutes."),
                    new InfiniteProgress()));
        } else if (Tutors.canDownload()) {
            Container row = Ui.row(FontImage.MATERIAL_DOWNLOAD_FOR_OFFLINE,
                    Lang.tr("Download the offline tutor"),
                    Lang.tr("Qwen2.5 0.5B, 470 MB. Runs privately on this phone."), null);
            Ui.tap(row, "download-model", e -> download(previous));
            list.add(row);
        } else if (Tutors.LOCAL.equals(kind)) {
            Container row = Ui.row(FontImage.MATERIAL_DELETE, Lang.tr("Remove the offline tutor"),
                    Lang.tr("Frees 470 MB. You can download it again."), null);
            Ui.tap(row, "remove-model", e -> {
                Tutors.forgetModel();
                show(previous);
            });
            list.add(row);
        }
        list.add(Ui.row(FontImage.MATERIAL_WIFI, Lang.tr("Download on Wi-Fi only"), null,
                Ui.toggle("wifi-only", Prefs.wifiOnlyModel(), Prefs::setWifiOnlyModel)));
        list.add(Ui.row(FontImage.MATERIAL_CLOUD, Lang.tr("Use the cloud tutor"),
                Lang.tr("When this phone has no model. What you say is sent to Lingo's AI "
                        + "provider."), Ui.toggle("cloud-tutor", Prefs.cloudTutor(), on -> {
                            Prefs.setCloudTutor(on);
                            show(previous);
                        })));
        page.add(list);
        page.add(Ui.text(Lang.tr("Speech recognition and the voice always run on the phone."),
                "LnScreenText"));
        form.add(BorderLayout.CENTER, page);
        form.show();
    }

    private static String explain(String kind) {
        if (Tutors.SYSTEM.equals(kind)) {
            return "Your phone's built-in AI answers. Nothing you say leaves the device.";
        }
        if (Tutors.LOCAL.equals(kind)) {
            return "The model you downloaded answers, on this phone. Works offline.";
        }
        if (Tutors.CLOUD.equals(kind)) {
            return "A cloud model answers through Lingo's server.";
        }
        return "A scripted partner keeps conversations going. Download the offline tutor or "
                + "turn on the cloud tutor for free conversation.";
    }

    private static void download(final Form previous) {
        if (Prefs.wifiOnlyModel() && !Tutors.onWifiOrUnknown()) {
            Ui.say(Lang.tr("Connect to Wi-Fi to download, or turn off Wi-Fi only."));
            return;
        }
        if (!Dialog.show(Lang.tr("Download 470 MB?"), Lang.tr("The tutor model is downloaded "
                + "once and stays on this phone."), Lang.tr("Download"), Lang.tr("Not now"))) {
            return;
        }
        Tutors.download(ok -> Ui.say(ok.booleanValue() ? Lang.tr("The offline tutor is ready")
                : Lang.tr("The download failed. Try again later.")));
        show(previous);
    }
}
