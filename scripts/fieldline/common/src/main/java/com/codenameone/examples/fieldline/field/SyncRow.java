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
package com.codenameone.examples.fieldline.field;

import com.codename1.io.Log;
import com.codename1.orm.sync.EntitySync;
import com.codename1.orm.sync.EntitySyncListener;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.fieldline.ui.Lang;
import com.codenameone.examples.fieldline.ui.Ui;

import java.io.IOException;
import java.util.List;

/// The line on the day that says what the server does not know yet, and opens
/// [SyncForm]. There is none while everything is in step with a server that
/// answers. What is on its way is not waiting: only after some seconds, or a
/// failure.
final class SyncRow extends Container implements EntitySyncListener {
    private static final int PATIENCE = 5000;

    /// Since when something is waiting to be sent, or 0, and in which sync. Not of
    /// one row: the day makes a new one whenever it is drawn again.
    private static long since;
    private static EntitySync waiting;

    private final Form form;
    private boolean waking;
    private EntitySync heard;
    private String shown = "";

    SyncRow(Form form) {
        super(BoxLayout.y());
        this.form = form;
        setName("syncRow");
        draw();
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        heard = FieldWork.sync();
        if (heard != null) {
            heard.addListener(this);
            // Much may have been settled on the screen this one was under. Not
            // from in here, where the components are being set up.
            CN.callSerially(() -> {
                if (heard != null) {
                    statusChanged(heard);
                }
            });
        }
    }

    @Override
    protected void deinitialize() {
        if (heard != null) {
            heard.removeListener(this);
            heard = null;
        }
        super.deinitialize();
    }

    @Override
    public void rowsChanged(List<Class<?>> entities) {
    }

    @Override
    public void statusChanged(EntitySync sync) {
        if (draw()) {
            Ui.relayout(form, null);
        }
    }

    private boolean isLate(int pending, EntitySync sync) {
        if (pending == 0) {
            since = 0;
            return false;
        }
        long now = System.currentTimeMillis();
        if (since == 0 || since > now || waiting != sync) {
            since = now;
            waiting = sync;
        }
        long left = since + PATIENCE - now;
        if (left > 0 && !waking) {
            waking = true;
            CN.setTimeout((int) left, () -> {
                waking = false;
                if (heard != null) {
                    statusChanged(heard);
                }
            });
        }
        return left <= 0;
    }

    /// Returns whether it reads differently now.
    private boolean draw() {
        String title = "";
        String detail = "";
        EntitySync sync = FieldWork.sync();
        if (sync != null && FieldWork.isLocal()) {
            int attention = 0;
            try {
                attention = sync.getRefused().size() + sync.files().getRefused().size()
                        + sync.getConflicts().size();
            } catch (IOException failed) {
                Log.e(failed);
            }
            int pending = FieldWork.pending();
            if (attention > 0 || FieldWork.isOffline()) {
                since = 0;
            }
            if (attention > 0) {
                title = Lang.count(attention, "1 change needs your attention",
                        "{0} changes need your attention");
                detail = Lang.tr("Tap to see what happened");
            } else if (FieldWork.isOffline()) {
                title = Lang.tr("Working offline");
                detail = pending == 0 ? Lang.tr("Everything you did is sent")
                        : Lang.count(pending, "1 change will be sent when you are back online",
                                "{0} changes will be sent when you are back online");
            } else if (isLate(pending, sync) || sync.getError() != null) {
                // An answer that is no answer: the day may be out of date.
                title = pending == 0 ? Lang.tr("The last sync failed")
                        : Lang.count(pending, "1 change to send", "{0} changes to send");
                detail = Lang.tr("Tap to see what happened");
            }
        }
        if (shown.equals(title + detail)) {
            return false;
        }
        shown = title + detail;
        removeAll();
        if (title.length() > 0) {
            Container row = Ui.row(FontImage.MATERIAL_SYNC_PROBLEM, title, detail, null);
            row.setUIID("FlSyncRow");
            add(Ui.tap(row, "openSync", e -> SyncForm.show(form)));
        }
        return true;
    }
}
