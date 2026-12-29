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

import com.codename1.components.SpanLabel;
import com.codename1.io.Log;
import com.codename1.orm.sync.EditConflict;
import com.codename1.orm.sync.EditedRow;
import com.codename1.orm.sync.EntitySync;
import com.codename1.orm.sync.EntitySyncListener;
import com.codename1.orm.sync.RefusedEdit;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.TimeEntry;
import com.codenameone.examples.fieldline.domain.Work;
import com.codenameone.examples.fieldline.ui.Lang;
import com.codenameone.examples.fieldline.ui.Ui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// What the phone and the server still have to settle.
///
/// Work done offline can meet a plan that changed meanwhile. What the server
/// refused stays on the phone with the reason, to send again or to take back;
/// where both sides wrote the same thing, one of them stands -- the office's,
/// but for the end of a shift -- and the other is kept here until the technician
/// has looked at it.
public final class SyncForm implements EntitySyncListener {
    private interface Step {
        void run() throws IOException;
    }

    private final Form form = Ui.form("Sync", "Sync");
    private final Container page = Ui.page();
    /// What is filled in anew with each step of a sync. Not the page itself, which
    /// would go back to its top under somebody who is reading.
    private final Container rows = new Container(BoxLayout.y());
    private final EntitySync sync;

    private SyncForm(final Form previous, EntitySync sync) {
        this.sync = sync;
        Ui.back(form, previous);
        listenWhileShown(form, sync, this, this::fill);
        page.add(rows);
        form.add(BorderLayout.CENTER, page);
    }

    public static void show(Form previous) {
        EntitySync sync = FieldWork.sync();
        if (sync == null) {
            Ui.say("There is nothing to sync here");
            return;
        }
        SyncForm screen = new SyncForm(previous, sync);
        screen.fill();
        screen.form.show();
    }

    /// However the form is left, be it by a notification: a form that is not on
    /// the screen stops listening when it next hears something.
    private static void listenWhileShown(Form form, EntitySync sync, EntitySyncListener listener, Runnable fill) {
        form.addShowListener(e -> {
            sync.removeListener(listener);
            sync.addListener(listener);
            fill.run();
            Ui.refresh(form);
        });
    }

    @Override
    public void rowsChanged(List<Class<?>> entities) {
    }

    @Override
    public void statusChanged(EntitySync source) {
        if (CN.getCurrentForm() != form) {
            sync.removeListener(this);
            return;
        }
        redraw();
    }

    private void redraw() {
        fill();
        Ui.refresh(form);
        CN.callSerially(() -> {
            // With less on the page than before its end may be above what is shown.
            int end = Math.max(0, page.getScrollDimension().getHeight() - page.getHeight());
            if (page.getScrollY() > end) {
                page.scrollRectToVisible(0, end, 1, 1, rows);
            }
        });
    }

    private void fill() {
        rows.removeAll();
        int pending = FieldWork.pending();
        String state = FieldWork.isOffline() ? "Working offline"
                : sync.isSyncing() ? "Syncing..." : sync.getError() != null ? "The last sync failed"
                : "Connected";
        rows.add(Ui.row(FontImage.MATERIAL_SYNC, state, FieldWork.isAllSent() ? Lang.tr("Everything you did is sent")
                : unsent(pending), null));
        rows.add(Ui.primary("Sync now", "syncNow", e -> sync.syncNow()));
        try {
            List<RefusedEdit> refused = sync.getRefused();
            List<String> pictures = sync.files().getRefused();
            if (!refused.isEmpty() || !pictures.isEmpty()) {
                Ui.section(rows, "Not accepted");
            }
            for (int iter = 0; iter < pictures.size(); iter++) {
                rows.add(picture(pictures.get(iter), iter));
            }
            for (int iter = 0; iter < refused.size(); iter++) {
                rows.add(refused(refused.get(iter), iter));
            }
            List<EditConflict> conflicts = sync.getConflicts();
            if (!conflicts.isEmpty()) {
                Ui.section(rows, "Changed by the office too");
            }
            for (int iter = 0; iter < conflicts.size(); iter++) {
                rows.add(conflict(conflicts.get(iter), iter));
            }
        } catch (IOException failed) {
            Log.e(failed);
            rows.add(Ui.text("This phone's copy could not be read.", "WlError"));
        }
    }

    /// What the server does not have, in words.
    private static String unsent(int pending) {
        int refused = FieldWork.refused();
        return pending > 0 ? Lang.count(pending, "1 change to send", "{0} changes to send")
                : refused > 0 ? Lang.count(refused, "1 change needs your attention", "{0} changes need your attention")
                : FieldWork.conflicts() > 0 ? Lang.tr("Changed by the office too")
                : Lang.tr("This phone's copy could not be read.");
    }

    /// Why a picture was refused. Something in front of the server gives no reason
    /// but a status.
    private static String refusal(String reason) {
        String plain = "The server answered ";
        return reason != null && reason.startsWith(plain) ? Lang.tr("Something went wrong ({0}). Try again.",
                reason.substring(plain.length())) : Lang.words(reason);
    }

    private Container picture(final String reference, int index) throws IOException {
        Container card = Ui.card();
        card.setName("refusedPicture-" + index);
        String job = FieldWork.jobOfPicture(reference);
        card.add(Ui.text(FieldWork.isSignature(reference) ? describe(Signature.class, job, null)
                : describe(JobPhoto.class, null, job), "FlCardText"));
        card.add(Ui.text(refusal(sync.files().getRefusal(reference)), "WlError"));
        card.add(Ui.primary("Send again", "retryPicture-" + index,
                e -> act(() -> sync.files().retry(reference))));
        card.add(Ui.link("Leave it as it is", "keepPicture-" + index,
                e -> act(() -> sync.files().discard(reference))));
        return card;
    }

    private Container refused(final RefusedEdit edit, int index) throws IOException {
        Container card = Ui.card();
        card.setName("refused-" + index);
        List<String> what = new ArrayList<String>();
        for (EditedRow row : edit.getRows()) {
            String line = describe(row.getEntity(), row.getIdentifier(),
                    row.getEntity() == JobPhoto.class && row.isInsert() ? row.getNewValue("jobId") : null);
            if (!what.contains(line)) {
                what.add(line);
                card.add(Ui.text(line, "FlCardText"));
            }
        }
        card.add(Ui.label(Ui.when(edit.getTime().getTime()), "FlCardDetail"));
        card.add(Ui.text(Lang.words(edit.getReason()), "WlError"));
        card.add(Ui.primary("Send again", "retry-" + index, e -> act(() -> sync.retry(edit))));
        card.add(Ui.link("Take it back", "discard-" + index, e -> act(() -> sync.discard(edit))));
        return card;
    }

    private Container conflict(final EditConflict conflict, int index) throws IOException {
        Container card = Ui.card();
        card.setName("conflict-" + index);
        String field = conflict.getField();
        card.add(Ui.text(describe(conflict.getEntity(), conflict.getIdentifier(), null) + (field == null ? "" : Ui.DOT + Lang.tr(name(field))),
                "FlCardText"));
        card.add(Ui.label(Ui.when(conflict.getTime().getTime()), "FlCardDetail"));
        if (field == null) {
            card.add(Ui.text("The office removed this while you were changing it.", "WlText"));
        } else {
            side(card, "Yours", value(field, conflict.getDeviceValue()));
            // The server does not say what is in a job that is somebody else's.
            Object office = conflict.getServerValue();
            if (office != null) {
                side(card, "The office's", value(field, office));
            }
            if (conflict.isDeviceKept()) {
                card.add(Ui.text("Yours was kept.", "WlText"));
            }
        }
        // A value has nowhere to go once the row has left this phone, with a job
        // that is somebody else's by now.
        if (!conflict.isDeviceKept() && (field == null
                || FieldWork.isHere(conflict.getEntity(), String.valueOf(conflict.getIdentifier())))) {
            card.add(Ui.secondary("Use mine", "keepMine-" + index, e -> act(() -> sync.keepDevice(conflict))));
        }
        card.add(Ui.link("Leave it as it is", "dismiss-" + index, e -> act(() -> sync.dismiss(conflict))));
        return card;
    }

    /// What one of them wrote, all of it: notes can be long.
    private static void side(Container card, String who, String value) {
        card.add(Ui.label(who, "FlCardCaption"));
        SpanLabel text = Ui.text("", "FlCardText");
        text.setShouldLocalize(false);
        text.setText(value);
        card.add(text);
    }

    private void act(Step step) {
        try {
            step.run();
        } catch (IOException failed) {
            Log.e(failed);
            Ui.say("This phone could not store that.");
        }
        // What is on the day may have changed with it.
        com.codenameone.examples.fieldline.live.LiveChannel.workChanged();
        redraw();
        sync.syncNow();
    }

    /// What was edited, and the job it belongs to while that is on this phone.
    private static String describe(Class<?> entity, Object id, Object jobId) {
        String job = entity == Job.class || entity == Signature.class ? String.valueOf(id)
                : entity == JobCheck.class ? Work.jobOfCheck(String.valueOf(id))
                : jobId == null ? null : String.valueOf(jobId);
        String title = job == null ? null : FieldWork.titleOf(job);
        String question = entity == JobCheck.class ? FieldWork.questionOf(String.valueOf(id)) : null;
        String what = kind(entity);
        return (title == null ? what : what + Ui.DOT + title) + (question == null ? "" : Ui.DOT + question);
    }

    private static String kind(Class<?> entity) {
        return Lang.tr(entity == Job.class ? "Job" : entity == JobCheck.class ? "Checklist"
                : entity == JobPhoto.class ? "Photo" : entity == Signature.class ? "Customer signature"
                : entity == TimeEntry.class ? "Clocked time" : "Company settings");
    }

    private static String name(String field) {
        return "status".equals(field) ? "Status" : "notes".equals(field) ? "Notes"
                : "result".equals(field) ? "Result" : "note".equals(field) ? "Note"
                : "endAt".equals(field) || "actualEnd".equals(field) ? "End" : "Start";
    }

    private static String value(String field, Object value) {
        if (value instanceof Number) {
            long number = ((Number) value).longValue();
            return number == 0 ? "-" : Ui.when(number);
        }
        String text = value == null ? "" : String.valueOf(value);
        return text.length() == 0 ? "-" : "status".equals(field) ? Lang.tr(Ui.status(text))
                : "result".equals(field) ? Lang.tr(JobForm.name(text)) : text;
    }

    /// Asked before signing out of a phone that has work the server does not:
    /// nothing is lost, but it waits until the same account signs in here. It
    /// goes on being sent meanwhile, and once it is, `leave` runs by itself.
    public static void beforeLeaving(final Form previous, final Runnable leave) {
        final Form form = Ui.form("Work not sent", "Unsent");
        final Container page = Ui.page();
        final EntitySync sync = FieldWork.sync();
        final Leaving listener = new Leaving(form, page, previous, sync, leave);
        Ui.back(form, listener::stay);
        listener.fill();
        form.add(BorderLayout.CENTER, page);
        if (sync != null) {
            listenWhileShown(form, sync, listener, listener::look);
        }
        form.show();
    }

    private static final class Leaving implements EntitySyncListener {
        private final Form form;
        private final Container page;
        private final Form previous;
        private final EntitySync sync;
        private final Runnable leave;
        private boolean left;

        Leaving(Form form, Container page, Form previous, EntitySync sync, Runnable leave) {
            this.form = form;
            this.page = page;
            this.previous = previous;
            this.sync = sync;
            this.leave = leave;
        }

        private void fill() {
            int pending = FieldWork.pending();
            page.removeAll();
            page.add(Ui.banner(FontImage.MATERIAL_SYNC_PROBLEM,
                    unsent(pending), pending > 0 ? "It stays on this phone and is sent when you sign in here again."
                    : "It stays on this phone until you sign in here again.", "WlBannerIcon"));
            if (sync != null && sync.isSyncing()) {
                page.add(Ui.label("Sending...", "WlMuted"));
            }
            if (sync != null && !sync.isSyncing() && FieldWork.refused() + FieldWork.conflicts() > 0) {
                // What was built on a refused change waits for it.
                page.add(Ui.link("Tap to see what happened", "openSync", e -> SyncForm.show(form)));
            }
            page.add(Ui.primary("Stay signed in", "stay", e -> stay()));
            page.add(Ui.danger("Sign out anyway", "leaveUnsent", e -> go()));
        }

        /// Whether this is the first answer: leaving takes a moment, with this form
        /// still there and the last change perhaps just sent.
        private boolean end() {
            if (left) {
                return false;
            }
            left = true;
            if (sync != null) {
                sync.removeListener(this);
            }
            return true;
        }

        private void stay() {
            if (end()) {
                previous.showBack();
            }
        }

        private void go() {
            if (end()) {
                leave.run();
            }
        }

        /// It may all be sent before this form is on the screen.
        private void look() {
            if (left) {
                return;
            }
            if (FieldWork.isSettled()) {
                go();
            } else {
                fill();
            }
        }

        @Override
        public void rowsChanged(List<Class<?>> entities) {
        }

        @Override
        public void statusChanged(EntitySync source) {
            if (left || CN.getCurrentForm() != form) {
                sync.removeListener(this);
                return;
            }
            look();
            if (!left) {
                Ui.refresh(form);
            }
        }
    }
}
