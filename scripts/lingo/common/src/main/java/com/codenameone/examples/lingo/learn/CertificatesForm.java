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
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.pdf.ui.PdfViewer;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.Base64;
import com.codenameone.examples.lingo.api.CertificateDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.io.OutputStream;

/// Certificates of completion. Each is a PDF the server built and signed
/// with its key; the app shows it with the built-in PDF viewer, shares the
/// file, and asks the server to check the signature -- which anyone can do,
/// signed in or not, at the address printed on the certificate.
public final class CertificatesForm {
    private CertificatesForm() {
    }

    public static void show(final Form previous) {
        final Form form = Ui.form(Lang.tr("Certificates"), "Certificates");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.setName("certificates");
        page.add(new Skeleton(3, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        Api.learn().certificates(Net.to(list -> {
            page.removeAll();
            if (list.isEmpty()) {
                page.add(Ui.empty(FontImage.MATERIAL_WORKSPACE_PREMIUM,
                        Lang.tr("No certificates yet"),
                        Lang.tr("Finish every lesson of a course to earn a signed certificate.")));
            }
            for (final CertificateDto c : list) {
                Container card = new Container(new BorderLayout());
                card.setUIID("LnCert");
                Container words = new Container(BoxLayout.y());
                words.add(new Label(Lang.tr("CERTIFICATE OF COMPLETION"), "LnCertKicker"));
                words.add(Ui.text(c.courseTitle(), "LnCertTitle"));
                words.add(new Label(Languages.name(c.language()) + Ui.DOT + Ui.day(c.issuedAt())
                        + Ui.DOT + Ui.duration(c.minutes()), "LnCertMeta"));
                card.add(BorderLayout.CENTER, words);
                card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(
                        Kit.glyph(FontImage.MATERIAL_WORKSPACE_PREMIUM, "LnCertSeal", 8)));
                Ui.tap(card, "certificate-" + c.id(), e -> open(c.id(), c.courseTitle(), form));
                page.add(card);
            }
            page.revalidate();
        }, Ui.failed(page, null)));
    }

    /// Shows one certificate, with its signature checked.
    public static void open(final String id, final String title, final Form previous) {
        final Form form = Ui.form(title, "Certificate");
        Ui.back(form, previous);
        form.add(BorderLayout.CENTER, new Skeleton(1, "LnSkeleton"));
        final Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        form.add(BorderLayout.SOUTH, foot);
        form.show();
        Api.learn().certificatePdf(id, Net.to(pdf -> {
            final byte[] bytes = Base64.decode(pdf.pdf().getBytes());
            form.getContentPane().removeAll();
            try {
                PdfViewer viewer = new PdfViewer(bytes);
                viewer.setUIID("LnPdf");
                viewer.setName("pdf");
                form.add(BorderLayout.CENTER, viewer);
            } catch (java.io.IOException unreadable) {
                form.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_ERROR,
                        Lang.tr("This certificate could not be shown"), null));
            }
            form.add(BorderLayout.SOUTH, foot);
            final Label status = Kit.pill(FontImage.MATERIAL_HOURGLASS_TOP,
                    Lang.tr("Checking the signature..."), "LnEngine");
            status.setName("verified");
            foot.add(BorderLayout.west(status));
            Api.learn().verify(id, Net.to(v -> {
                if (v.valid() && v.wholeDocument()) {
                    status.setUIID("LnVerified");
                    status.setText(Lang.tr("Genuine, signed by {0}", v.signer()));
                    FontImage.setMaterialIcon(status, FontImage.MATERIAL_VERIFIED, 3);
                } else {
                    status.setText(Lang.tr("The signature does not match"));
                    FontImage.setMaterialIcon(status, FontImage.MATERIAL_GPP_BAD, 3);
                }
                foot.revalidate();
            }, (code, message) -> status.setText(message)));
            Button share = Ui.primary(Lang.tr("Share certificate"), "share", e -> share(bytes, id));
            FontImage.setMaterialIcon(share, FontImage.MATERIAL_IOS_SHARE, 3.6f);
            foot.add(share);
            form.revalidate();
        }, Ui::fail));
    }

    private static void share(byte[] pdf, String id) {
        String path = FileSystemStorage.getInstance().getAppHomePath() + "lingo-certificate-"
                + id + ".pdf";
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(pdf);
        } catch (java.io.IOException failed) {
            Log.e(failed);
            Ui.say(Lang.tr("The certificate could not be saved"));
            return;
        }
        if (!CN.isNativeShareSupported()) {
            CN.execute(path);
        } else {
            com.codenameone.examples.lingo.Telemetry.certificateShared();
            CN.share(Lang.tr("My Lingo certificate"), path, "application/pdf");
        }
    }
}
