package com.codenameone.examples.fieldline.field;

import com.codename1.appkit.Net;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.util.Base64;
import com.codenameone.examples.fieldline.Prefs;
import com.codenameone.examples.fieldline.Telemetry;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.DiagnosisDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.PhotoDto;
import com.codenameone.examples.fieldline.api.PhotoUploadDto;
import com.codenameone.examples.fieldline.api.ReportDto;
import com.codenameone.examples.fieldline.api.SignatureDto;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.Work;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Api;
import com.codenameone.examples.fieldline.ui.Lang;
import com.codenameone.examples.fieldline.ui.Nav;
import com.codenameone.examples.fieldline.ui.Photos;
import com.codenameone.examples.fieldline.ui.Ui;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// One job, from the drive there to the customer's signature.
///
/// Top to bottom it is the order the work is done in: where and who, what was
/// reported, the checklist, photos -- each looked at by the assistant, which
/// answers with what it sees and what to do -- a drafted report, and the
/// sign-off. The bar at the bottom always holds the one next step, and says
/// what is still missing when that step is finishing the job.
public final class JobForm {
    private static final String[] RESULTS = {"PASS", "FAIL", "NA"};
    private static final String[] RESULT_NAMES = {"Pass", "Fail", "N/A"};
    private static final int DIAGNOSIS_MILLIS = 90000;

    private final Form previous;
    private final Form form;
    private final Container page = Ui.page();
    private final Container bar = new Container(new BorderLayout());
    private JobDto job;
    private List<CheckDto> checks = new ArrayList<CheckDto>();
    /// How long the assistant waits for what was just written to reach the server.
    static final int SENDING = 5000;

    private final Container photoGrid = new Container(new GridLayout(1, 3));
    /// How many there are, when the grid does not show them all.
    private final Label photoCount = Ui.label("", "FlCardDetail");
    private final Container findings = new Container(BoxLayout.y());
    private final Container report = new Container(BoxLayout.y());
    private final Container signature = new Container(BoxLayout.y());
    private TextArea notes;
    /// Whether the page is to be drawn again once nothing on the form moves.
    private boolean drawDue;
    /// The small pictures of the photos, by identifier.
    private final Map<String, Image> thumbs = new HashMap<String, Image>();
    /// Until when a diagnosis of a photo taken here is waited for. It can come
    /// when the job was closed and opened again.
    private static final Map<String, Long> EXPECTED = new HashMap<String, Long>();
    private boolean waking;
    /// Counts what was stored, to tell an answer from before it.
    private int writes;
    /// Counts the questions for the job, and says which one was last answered.
    private int reads;
    private int answered;
    /// How long the button for the next step waits after the one before it.
    private static final int REST = 1000;
    /// Whether the next step was asked for and not answered yet, or only just.
    private boolean advancing;
    /// Whether the sign-off waits for the record to be stored.
    private boolean signing;
    /// How many lines were open when the buttons were drawn.
    private int openShown;
    /// Whether a photo was added that the grid was not read again for.
    private boolean photoDue;
    /// Counts the questions for the photos: only the last is answered.
    private int photoReads;
    /// The pictures being stored, each with its card.
    private final Map<Component, Component> uploads = new LinkedHashMap<Component, Component>();
    /// What a pane tells the screen it is on when the job changes; null on a
    /// screen of its own, which goes back to `previous` instead.
    private Runnable changed;
    /// Whether the cards go in two columns, where a pane is wide enough.
    private boolean twoColumns;
    private final Container root = new Container(new BorderLayout());

    /// The job as a pane of a screen that is already up: the tablet's day,
    /// beside the route.
    ///
    /// @param on the screen it is on, which the signature and the assistant
    ///     come back to
    /// @param changed run after the job's status changes, for the route
    /// @param twoColumns whether there is room for the cards side by side
    public static Container pane(Form on, String jobId, Runnable changed, boolean twoColumns) {
        final JobForm pane = new JobForm(on, jobId, changed, twoColumns);
        FieldWork.job(jobId, pane::first, Ui::fail);
        return pane.root;
    }

    private JobForm(Form on, String jobId, Runnable changed, boolean twoColumns) {
        this.jobId = jobId;
        previous = null;
        form = on;
        this.changed = changed;
        this.twoColumns = twoColumns;
        bar.setUIID("FlActionBar");
        root.setName("jobPane");
        root.add(BorderLayout.CENTER, page);
        root.add(BorderLayout.SOUTH, bar);
        page.add(Ui.label("Loading...", "WlMuted"));
        live(root);
    }

    private JobForm(Form previous, String jobId) {
        this.jobId = jobId;
        this.previous = previous;
        form = Ui.form("Job", "Job");
        Ui.back(form, () -> {
            saveChecklist(null);
            close();
        });
        form.addShowListener(e -> {
            // Listening again is harmless when it never stopped: a second
            // listen for the same owner replaces the first.
            live(form);
            if (stale) {
                stale = false;
                check(form);
            }
        });
        bar.setUIID("FlActionBar");
        bar.setSafeArea(true);
        form.add(BorderLayout.CENTER, page);
        form.add(BorderLayout.SOUTH, bar);
        page.add(Ui.label("Loading...", "WlMuted"));
        live(form);
    }

    /// Keeps the open job current: a dispatcher moving it, the planner
    /// re-timing it or a colleague closing it is pushed over the live
    /// channel, and the job is fetched again. It is redrawn only when something
    /// it shows changed, and [#update(JobDto)] keeps what a technician halfway
    /// through the checklist has typed. Stops listening once the job is no longer
    /// on screen.
    private void live(final Component owner) {
        LiveChannel.listen(owner, new LiveChannel.Adapter() {
            @Override
            public void jobChanged(String id, String status) {
                if (jobId.equals(id)) {
                    check(owner);
                }
            }

            @Override
            public void workChanged() {
                check(owner);
            }

            @Override
            public void scheduleChanged(String runId, String summary) {
                check(owner);
            }
        });
    }

    /// When this device last changed a job itself. The server pushes that
    /// change back like any other, often before the request's own response
    /// arrives, and the technician should not be told about their own tap.
    private static long localChangeAt;

    /// Whether the signature on the screen has its picture, which can come later.
    private boolean inked;
    /// A live frame arrived while another form covered this one.
    private boolean stale;
    private final String jobId;

    /// Leaves the standalone job form for good.
    private void close() {
        LiveChannel.unlisten(form);
        previous.showBack();
    }

    /// Records that this device is about to change a job.
    static void touched() {
        localChangeAt = System.currentTimeMillis();
    }

    private void check(final Component owner) {
        if (owner == form) {
            // Not current: covered by sign-off, the assistant or the camera,
            // or left for good (sign-out, a notification). Which one cannot
            // be told here, so stop listening either way and remember the
            // frame: the show listener listens again and re-reads the job if
            // the form comes back, and nothing is left registered if not.
            if (CN.getCurrentForm() != form) {
                LiveChannel.unlisten(owner);
                stale = true;
                return;
            }
        } else if (owner.getComponentForm() == null || !Nav.isHome(form)) {
            // The route shows another job, or the whole day was built again.
            LiveChannel.unlisten(owner);
            return;
        }
        if (job == null) {
            // It could not be read when the screen was opened.
            FieldWork.job(jobId, this::first, this::unread);
            return;
        }
        read(now -> {
            if (moved(job, now)) {
                update(now);
                if (System.currentTimeMillis() - localChangeAt > 8000L) {
                    Ui.say(Lang.tr("This job was updated"));
                }
            } else if (photoDue || FieldWork.isLocal(job.id())) {
                // The photo was here already; now its picture may be, or what
                // the assistant saw in it. Without a copy on this phone that is
                // when the answer to the upload comes after news of it.
                loadPhotos((status, message) -> { });
                if (job.signed() && !inked) {
                    showSignature();
                }
            }
        }, this::unread);
    }

    /// News of the job could not be read. The next asks again, unless the job is
    /// somebody else's by now, or gone.
    private void unread(int status, String message) {
        if (status != 403 && status != 404) {
            return;
        }
        if (changed == null) {
            if (CN.getCurrentForm() == form) {
                close();
                Ui.fail(status, message);
            }
            return;
        }
        LiveChannel.unlisten(root);
        drawDue = false;
        page.removeAll();
        bar.removeAll();
        page.add(Ui.text(Lang.words(message), "WlMuted"));
        form.revalidate();
    }

    /// Reads the job, again when something was stored meanwhile: the answer may be
    /// from before that, and would take it off the screen. One that was overtaken by
    /// the answer to a later question is older than what is shown, which stands.
    private void read(Net.Ok<JobDto> ok, Net.Failed failed) {
        final int before = writes;
        final int mine = ++reads;
        FieldWork.job(job.id(), now -> {
            if (before != writes) {
                read(ok, failed);
            } else if (mine < answered) {
                ok.got(job);
            } else {
                answered = mine;
                ok.got(now);
            }
        }, failed);
    }

    /// Whether the job changed in a way the screen shows: who, when, status, or
    /// what was recorded.
    static boolean moved(JobDto a, JobDto b) {
        if (replanned(a, b) || a.photos() != b.photos() || !eq(a.notes(), b.notes())
                || a.checklist().size() != b.checklist().size()) {
            return true;
        }
        for (int i = 0; i < a.checklist().size(); i++) {
            if (!same(a.checklist().get(i), b.checklist().get(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean replanned(JobDto a, JobDto b) {
        return !eq(a.status(), b.status()) || !eq(a.techId(), b.techId())
                || a.plannedStart() != b.plannedStart() || a.plannedEnd() != b.plannedEnd()
                || a.signed() != b.signed();
    }

    private static boolean same(CheckDto a, CheckDto b) {
        return a.index() == b.index() && eq(a.label(), b.label()) && eq(a.result(), b.result())
                && eq(Work.note(a.note()), Work.note(b.note()));
    }

    /// Shows the job as it is now, keeping what the user typed since it was
    /// last read: saving sends the whole record, and must not send old answers.
    private void update(JobDto now) {
        // Compared as they are stored, trimmed and cut.
        String typed = notes == null || eq(Work.notes(notes.getText()), Work.notes(job.notes())) ? null
                : notes.getText();
        takeCheckNotes();
        boolean closed = isClosed(now);
        boolean lost = closed && typed != null && !eq(Work.notes(typed), Work.notes(now.notes()));
        List<CheckDto> answered = new ArrayList<CheckDto>(now.checklist());
        for (int i = 0; i < checks.size() && i < job.checklist().size() && i < answered.size(); i++) {
            if (!same(checks.get(i), job.checklist().get(i))) {
                if (!closed) {
                    answered.set(i, checks.get(i));
                } else if (!same(checks.get(i), answered.get(i))) {
                    lost = true;
                }
            }
        }
        if (closed) {
            // What is shown now is the record, and nothing is added to it.
            fill(now);
            if (lost) {
                Ui.say("This job is signed off; its record is closed");
            }
            return;
        }
        fill(now, answered, typed == null ? now.notes() : typed);
    }

    private static boolean isClosed(JobDto job) {
        return job.signed() || "COMPLETED".equals(job.status());
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    public static void show(Form previous, String jobId) {
        final JobForm screen = new JobForm(previous, jobId);
        screen.form.show();
        FieldWork.job(jobId, screen::first, Ui::fail);
    }

    /// The job is here, unless an earlier question for it was answered before.
    private void first(JobDto loaded) {
        if (job == null) {
            fill(loaded);
        }
    }

    private void fill(JobDto loaded) {
        fill(loaded, new ArrayList<CheckDto>(loaded.checklist()), loaded.notes());
    }

    private void fill(JobDto loaded, List<CheckDto> answered, String written) {
        job = loaded;
        checks = answered;
        Form on = page.getComponentForm();
        if (on == null || !on.getAnimationManager().isAnimating()) {
            drawDue = false;
            draw(written);
            return;
        }
        // While something moves, a toast sliding away for one, a container only
        // queues what is removed and added. The fields of the page as it was would
        // stay on the screen for that long, and what is typed into them would be
        // lost. So the page stays in use, with what is known now in its fields,
        // and is drawn again after that with what they have then.
        showWritten(written);
        if (!drawDue) {
            drawDue = true;
            on.getAnimationManager().flushAnimation(this::drawLate);
        }
    }

    private void drawLate() {
        if (!drawDue) {
            return;
        }
        drawDue = false;
        if (isClosed(job)) {
            draw(job.notes());
            return;
        }
        takeCheckNotes();
        draw(notes == null ? job.notes() : notes.getText());
    }

    /// Puts what was written into the fields that are on the screen, and leaves those
    /// alone that have it: somebody may be typing there.
    private void showWritten(String written) {
        boolean closed = isClosed(job);
        if (notes != null) {
            if (!eq(Work.notes(notes.getText()), Work.notes(written))) {
                notes.setText(written == null ? "" : written);
            }
            notes.setEditable(!closed);
        }
        for (Integer index : new ArrayList<Integer>(checkNotes.keySet())) {
            if (index.intValue() >= checks.size()) {
                checkNotes.remove(index);
                continue;
            }
            TextArea field = checkNotes.get(index);
            String note = checks.get(index.intValue()).note();
            if (!eq(Work.note(field.getText()), Work.note(note))) {
                field.setText(note == null ? "" : note);
            }
            field.setEditable(!closed);
        }
    }

    private void draw(String written) {
        JobDto loaded = job;
        if (changed == null) {
            form.setTitle(Lang.tr(TodayForm.kind(loaded.kind())));
        }
        page.removeAll();
        // The photo grid, findings, report and signature outlive a refill (a
        // status change fills the page again) and are still inside the cards
        // of the last one: they are taken out before they go into the new.
        photoGrid.remove();
        photoCount.remove();
        findings.remove();
        report.remove();
        signature.remove();
        page.add(hero());
        page.add(stepper(loaded.status()));
        if (loaded.description() != null && loaded.description().length() > 0) {
            Container reported = Ui.card();
            reported.add(Ui.label("Reported problem", "FlCardCaption"));
            reported.add(Ui.text(loaded.description(), "FlCardText"));
            reported.add(Ui.label(loaded.assetType() + (loaded.assetModel().length() == 0 ? ""
                    : Ui.DOT + loaded.assetModel()), "FlCardDetail"));
            page.add(reported);
        }

        // Where the cards go: down the page, or the checklist and the notes on
        // the left and the photos, the assistant and the sign-off on the right.
        Container left = page;
        Container right = page;
        if (twoColumns) {
            Container cols = new Container(new com.codename1.ui.layouts.GridLayout(1, 2));
            cols.setUIID("FlJobColumns");
            left = new Container(BoxLayout.y());
            left.setUIID("FlJobColumn");
            right = new Container(BoxLayout.y());
            right.setUIID("FlJobColumn");
            cols.add(left).add(right);
            page.add(cols);
        }
        Ui.section(left, "Checklist");
        left.add(checklist());

        Ui.section(right, "Photos");
        Container photos = Ui.card();
        photos.add(photoGrid);
        photos.add(photoCount);
        photos.add(findings);
        Container add = new Container(new GridLayout(1, 2));
        add.add(Ui.secondary("Take photo", "takePhoto", e -> Photos.camera(this::upload)));
        add.add(Ui.secondary("From gallery", "pickPhoto", e -> Photos.gallery(this::upload)));
        photos.add(add);
        if (!Prefs.aiAssist()) {
            photos.add(Ui.text("AI diagnosis is off in Settings: photos are kept with the "
                    + "job but not looked at.", "WlMuted"));
        }
        right.add(photos);
        loadPhotos(Ui::fail);

        Ui.section(left, "Notes");
        notes = new TextArea(written == null ? "" : written, 3, 30);
        notes.setUIID("WlField");
        notes.setHint(Lang.tr("What you found and what you did"));
        notes.setName("notes");
        notes.setMaxSize(Work.MAX_NOTES);
        notes.setEditable(!isClosed(loaded));
        notes.setGrowByContent(true);
        notes.addActionListener(e -> saveChecklist(null));
        left.add(notes);

        Ui.section(right, "Assistant");
        Container ai = Ui.card();
        ai.add(Ui.row(FontImage.MATERIAL_AUTO_AWESOME, "Ask about this job",
                "The assistant knows the equipment, the checklist and your photos", null));
        Container aiButtons = new Container(new GridLayout(1, 2));
        aiButtons.add(Ui.secondary("Ask", "askJob", e -> AssistantForm.show(form, job.id())));
        Button draft = Ui.secondary("Draft report", "draftReport", e -> draftReport());
        draft.setEnabled(!isClosed(loaded));
        aiButtons.add(draft);
        ai.add(aiButtons);
        if (isClosed(loaded)) {
            // A draft has nowhere to go any more.
            report.removeAll();
        }
        ai.add(report);
        right.add(ai);

        Ui.section(right, "Sign-off");
        signature.removeAll();
        right.add(signature);
        showSignature();
        page.add(Ui.label(" ", "FlSpacer"));
        updateBar();
        Ui.relayout(form, null);
    }

    private Container hero() {
        Container hero = new Container(BoxLayout.y());
        hero.setUIID("FlHero");
        Container chips = new Container(new FlowLayout());
        chips.add(Ui.badge(Ui.status(job.status()), Ui.statusBadge(job.status())));
        if (job.priority() >= 4) {
            chips.add(Ui.badge("Urgent", "FlBadgeUrgent"));
        }
        chips.add(Ui.badge(job.id(), "FlBadgeKind"));
        hero.add(chips);
        hero.add(Ui.text(job.title(), "FlHeroTitle"));
        hero.add(Ui.label(job.siteName(), "FlHeroSite"));
        hero.add(Ui.label(job.address(), "FlHeroDetail"));
        if (job.plannedStart() > 0) {
            hero.add(Ui.label(Ui.clock(job.plannedStart()) + " - " + Ui.clock(job.plannedEnd())
                    + Ui.DOT + Ui.duration(job.durationMinutes()), "FlHeroDetail"));
        }
        Container actions = new Container(new GridLayout(1, 3));
        actions.setUIID("FlHeroActions");
        actions.add(Ui.action(FontImage.MATERIAL_CALL, "Call", "callCustomer", e -> {
            if (job.contactPhone() != null && job.contactPhone().length() > 0) {
                CN.dial(job.contactPhone());
            }
        }));
        actions.add(Ui.action(FontImage.MATERIAL_DIRECTIONS, "Directions", "directions",
                e -> CN.execute("https://www.google.com/maps/dir/?api=1&destination="
                        + job.lat() + "," + job.lng())));
        actions.add(Ui.action(FontImage.MATERIAL_AUTO_AWESOME, "Assistant", "heroAssistant",
                e -> AssistantForm.show(form, job.id())));
        hero.add(actions);
        Container who = Ui.row(FontImage.MATERIAL_PERSON, job.customer(),
                Ui.phone(job.contactPhone()), null);
        hero.add(who);
        return hero;
    }

    /// Scheduled, en route, on site, done: where the job is, as four dots on a
    /// line, the ones passed filled in.
    private static Container stepper(String status) {
        String[] steps = {"SCHEDULED", "EN_ROUTE", "ON_SITE", "COMPLETED"};
        int at = 0;
        for (int i = 0; i < steps.length; i++) {
            if (steps[i].equals(status)) {
                at = i;
            }
        }
        Container row = new Container(new GridLayout(1, steps.length));
        row.setUIID("FlStepper");
        row.setName("stepper");
        for (int i = 0; i < steps.length; i++) {
            Container step = new Container(BoxLayout.y());
            Label dot = new Label("", i < at ? "FlStepDone" : i == at ? "FlStepNow" : "FlStep");
            Ui.icon(dot, i < at ? FontImage.MATERIAL_CHECK_CIRCLE
                    : i == at ? FontImage.MATERIAL_RADIO_BUTTON_CHECKED
                            : FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, 3.6f);
            step.add(FlowLayout.encloseCenter(dot));
            step.add(FlowLayout.encloseCenter(Ui.label(Ui.status(steps[i]),
                    i <= at ? "FlStepLabelNow" : "FlStepLabel")));
            row.add(step);
        }
        return row;
    }

    private Label progress;
    /// The notes under the checklist lines, by the index of the line.
    private final Map<Integer, TextArea> checkNotes = new HashMap<Integer, TextArea>();

    /// What is typed under the lines, also before the field is left.
    private void takeCheckNotes() {
        for (Map.Entry<Integer, TextArea> entry : checkNotes.entrySet()) {
            int index = entry.getKey().intValue();
            CheckDto was = checks.get(index);
            String text = entry.getValue().getText();
            if (!eq(Work.note(text), Work.note(was.note()))) {
                checks.set(index, new CheckDto(was.index(), was.label(), was.result(), text));
            }
        }
    }

    private Container checklist() {
        Container list = Ui.card();
        list.setName("checklist");
        checkNotes.clear();
        boolean locked = job.signed() || "COMPLETED".equals(job.status());
        progress = Ui.label(answeredText(), "FlCardCaption");
        list.add(progress);
        for (int i = 0; i < checks.size(); i++) {
            final int index = i;
            CheckDto c = checks.get(i);
            Container line = new Container(BoxLayout.y());
            line.setUIID("FlCheck");
            line.add(Ui.text(c.label(), "FlCheckLabel"));
            String current = c.result() == null ? "" : c.result();
            if (locked) {
                line.add(FlowLayout.encloseIn(Ui.badge(current.length() == 0 ? "-"
                        : name(current), badge(current))));
            } else {
                line.add(Ui.choice("check-" + i, RESULT_NAMES, RESULTS, current,
                        value -> answer(index, value)));
            }
            if ("FAIL".equals(current) || c.note() != null && c.note().length() > 0) {
                final TextArea note = new TextArea(c.note() == null ? "" : c.note(), 1, 30);
                note.setUIID("WlField");
                note.setHint(Lang.tr("What failed?"));
                note.setName("checkNote-" + i);
                note.setMaxSize(Work.MAX_NOTE);
                note.setEditable(!locked);
                note.addActionListener(e -> saveChecklist(null));
                if (!locked) {
                    checkNotes.put(Integer.valueOf(index), note);
                }
                line.add(note);
            }
            list.add(line);
        }
        return list;
    }

    private String answeredText() {
        int answered = 0;
        for (CheckDto c : checks) {
            if (c.result() != null && c.result().length() > 0) {
                answered++;
            }
        }
        return Lang.tr("{0} of {1} answered", String.valueOf(answered),
                String.valueOf(checks.size()));
    }

    private void answer(int index, String value) {
        CheckDto was = checks.get(index);
        checks.set(index, new CheckDto(was.index(), was.label(), value, was.note()));
        // The count above the lines is read when the card is built; an answer
        // that does not rebuild it (anything but a change to or from Fail)
        // updates it here, or it keeps saying "0 of 5" after every tap.
        if (progress != null) {
            progress.setText(answeredText());
        }
        saveChecklist(() -> {
            // A failed line opens a note under it, so the screen is redrawn.
            if ("FAIL".equals(value) != "FAIL".equals(was.result())) {
                refill();
            } else {
                updateBar();
            }
        });
    }

    private void refill() {
        stale = false;
        read(this::update, Ui::fail);
    }

    private void saveChecklist(Runnable done) {
        saveChecklist(done, this::unsaved);
    }

    /// Saving was refused or failed. After a conflict the job is shown as it is
    /// now, with what was typed: update() tells when its record is closed.
    private void unsaved(int status, String message) {
        if (status != 409) {
            Ui.fail(status, message);
            return;
        }
        read(now -> {
            update(now);
            if (!isClosed(now)) {
                Ui.fail(status, message);
            }
        }, (code, why) -> Ui.fail(status, message));
    }

    private void saveChecklist(final Runnable done, Net.Failed failed) {
        if (job == null || isClosed(job)) {
            return;
        }
        String text = notes == null ? job.notes() : notes.getText();
        takeCheckNotes();
        touched();
        FieldWork.saveChecklist(job.id(), new ChecklistDto(checks, text), saved -> {
            writes++;
            boolean drawn = !replanned(job, saved);
            job = saved;
            if (done != null) {
                done.run();
            }
            if (openShown != open()) {
                // An answer that could not be stored before was stored with this.
                updateBar();
            }
            if (!drawn && job == saved) {
                // News of the plan came with the answer.
                update(saved);
            }
        }, failed);
    }

    private void loadPhotos(Net.Failed failed) {
        photoDue = false;
        final int mine = ++photoReads;
        FieldWork.photos(job.id(), new HashSet<String>(thumbs.keySet()), list -> {
            if (mine != photoReads) {
                return;
            }
            photoGrid.removeAll();
            findings.removeAll();
            int shown = 0;
            // The newest, or the one just taken would not be there.
            int older = Math.max(0, list.size() - FieldWork.PICTURES);
            photoCount.setText(older == 0 ? "" : Lang.count(list.size(), "1 photo", "{0} photos"));
            photoCount.setHidden(older == 0);
            for (PhotoDto p : list) {
                if (older > 0) {
                    older--;
                } else {
                    photoGrid.add(thumb(p));
                    shown++;
                }
                if (p.diagnosis() != null) {
                    if (EXPECTED.remove(p.id()) != null) {
                        Telemetry.photoDiagnosed();
                    }
                    findings.add(diagnosis(p.diagnosis()));
                } else if (isExpected(p.id())) {
                    findings.addComponent(0, thinking());
                }
            }
            // Those still on their way are not in the list yet.
            for (Map.Entry<Component, Component> upload : uploads.entrySet()) {
                photoGrid.add(upload.getKey());
                shown++;
                if (Prefs.aiAssist()) {
                    findings.addComponent(0, upload.getValue());
                }
            }
            photoGrid.setLayout(new GridLayout(Math.max(1, (shown + 2) / 3), 3));
            form.revalidate();
        }, (status, message) -> {
            if (mine != photoReads) {
                return;
            }
            // The next news asks again.
            photoDue = true;
            failed.failed(status, message);
        });
    }

    /// Whether the assistant may still have something to say about a photo. It
    /// says nothing when it is switched off on the server or fails.
    private boolean isExpected(String photo) {
        Long until = EXPECTED.get(photo);
        long now = System.currentTimeMillis();
        if (until == null) {
            return false;
        }
        if (FieldWork.isOffline()) {
            EXPECTED.put(photo, Long.valueOf(now + DIAGNOSIS_MILLIS));
        } else if (now > until.longValue()) {
            // Kept: it is counted when it comes after all.
            return false;
        }
        if (!waking) {
            waking = true;
            CN.setTimeout(DIAGNOSIS_MILLIS / 3, () -> {
                waking = false;
                Form on = page.getComponentForm();
                if (on != null && (changed != null || on == CN.getCurrentForm())) {
                    loadPhotos((status, message) -> { });
                } else {
                    // Looked at when this screen is back.
                    stale = true;
                }
            });
        }
        return true;
    }

    private static Container thinking() {
        Container card = Ui.card();
        card.setUIID("FlDiagnosisPending");
        boolean offline = FieldWork.isOffline();
        card.add(Ui.row(FontImage.MATERIAL_AUTO_AWESOME,
                offline ? "Your photo is not sent yet" : "Looking at your photo...",
                offline ? "The assistant looks at it once you are back online"
                        : "The assistant checks it against the equipment and the checklist", null));
        return card;
    }

    private Component thumb(PhotoDto p) {
        Label image = new Label("", "FlThumb");
        Image known = thumbs.get(p.id());
        if (known != null) {
            image.setIcon(known);
        } else if (p.data() != null && p.data().length() > 0) {
            try {
                byte[] bytes = Base64.decode(p.data().getBytes());
                Image img = Image.createImage(bytes, 0, bytes.length);
                int side = CN.convertToPixels(24f);
                Image small = img.fill(side, side);
                thumbs.put(p.id(), small);
                image.setIcon(small);
            } catch (RuntimeException bad) {
                Ui.icon(image, FontImage.MATERIAL_BROKEN_IMAGE, 6f);
            }
        } else {
            Ui.icon(image, FontImage.MATERIAL_IMAGE, 6f);
        }
        return image;
    }

    private void upload(byte[] jpeg, Image picture) {
        final Label pending = new Label("", "FlThumb");
        int side = CN.convertToPixels(24f);
        final Image small = picture.fill(side, side);
        pending.setIcon(small);
        photoGrid.add(pending);
        final Container thinking = thinking();
        uploads.put(pending, thinking);
        if (Prefs.aiAssist()) {
            findings.addComponent(0, thinking);
        }
        form.revalidate();
        String data = Base64.encodeNoNewline(jpeg);
        touched();
        FieldWork.addPhoto(job.id(), new PhotoUploadDto(data, "image/jpeg", ""),
                photo -> {
                    thumbs.put(photo.id(), small);
                    if (photo.diagnosis() == null && FieldWork.isLocal(job.id()) && Prefs.aiAssist()) {
                        // On the phone's own copy the photo goes to the server
                        // in its own time, and the diagnosis comes back like
                        // any other change: see workChanged().
                        EXPECTED.put(photo.id(), Long.valueOf(System.currentTimeMillis() + DIAGNOSIS_MILLIS));
                    }
                    Telemetry.photoTaken();
                    if (photo.diagnosis() != null) {
                        Telemetry.photoDiagnosed();
                    }
                    uploads.remove(pending);
                    thinking.remove();
                    // The job counts one photo more, and shows it with what was
                    // seen in it.
                    photoDue = true;
                    // A list that was asked for before does not have it.
                    photoReads++;
                    touched();
                    check(changed == null ? form : root);
                }, (status, message) -> {
                    uploads.remove(pending);
                    thinking.remove();
                    pending.remove();
                    form.revalidate();
                    Ui.fail(status, message);
                });
    }

    /// What the assistant saw in a photo: the issue in large type, a severity
    /// band down the side, then cause, action and parts, and a safety note in
    /// its own colour when there is one.
    static Component diagnosis(DiagnosisDto d) {
        String severity = d.severity() == null ? "LOW" : d.severity();
        Container card = new Container(new BorderLayout());
        card.setUIID("FlDiagnosis");
        card.setName("diagnosis");
        Label band = new Label("", "FlSeverity" + severityStyle(severity));
        card.add(BorderLayout.WEST, band);
        Container body = new Container(BoxLayout.y());
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, Ui.text(d.issue(), "FlDiagnosisIssue"));
        head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
                Ui.badge(severityName(severity), "FlBadge" + severityStyle(severity))));
        body.add(head);
        if (d.likelyCause() != null && d.likelyCause().length() > 0) {
            body.add(Ui.label("Likely cause", "FlCardCaption"));
            body.add(Ui.text(d.likelyCause(), "FlCardText"));
        }
        if (d.recommendedAction() != null && d.recommendedAction().length() > 0) {
            body.add(Ui.label("Recommended", "FlCardCaption"));
            body.add(Ui.text(d.recommendedAction(), "FlCardText"));
        }
        if (d.parts() != null && !d.parts().isEmpty()) {
            Container parts = new Container(new FlowLayout());
            for (String part : d.parts()) {
                parts.add(Ui.chip(part, FontImage.MATERIAL_BUILD));
            }
            body.add(parts);
        }
        if (d.safetyNote() != null && d.safetyNote().length() > 0) {
            Container safety = new Container(new BorderLayout());
            safety.setUIID("FlSafety");
            Label icon = new Label("", "FlSafetyIcon");
            Ui.icon(icon, FontImage.MATERIAL_WARNING, 3.4f);
            safety.add(BorderLayout.WEST, icon);
            safety.add(BorderLayout.CENTER, Ui.text(d.safetyNote(), "FlSafetyText"));
            body.add(safety);
        }
        body.add(confidence(d.confidence(), d.source()));
        card.add(BorderLayout.CENTER, body);
        return card;
    }

    private static Component confidence(final int pct, String source) {
        Container row = new Container(new BorderLayout());
        row.setUIID("FlConfidenceRow");
        Component meter = new Component() {
            @Override
            public void paint(com.codename1.ui.Graphics g) {
                int h = Math.max(4, getHeight() / 2);
                int y = getY() + (getHeight() - h) / 2;
                g.setAntiAliased(true);
                g.setColor(getStyle().getBgColor());
                g.fillRoundRect(getX(), y, getWidth(), h, h, h);
                g.setColor(getStyle().getFgColor());
                g.fillRoundRect(getX(), y, Math.max(h, getWidth() * pct / 100), h, h, h);
            }

            @Override
            protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                return new com.codename1.ui.geom.Dimension(CN.convertToPixels(20f),
                        CN.convertToPixels(2.4f));
            }
        };
        meter.setUIID("FlConfidence");
        row.add(BorderLayout.CENTER, meter);
        String who = "demo".equals(source) ? Lang.tr("demo") : Lang.tr("AI");
        row.add(BorderLayout.EAST, Ui.label(Lang.tr("{0}% sure", String.valueOf(pct)) + Ui.DOT
                + who, "FlCardDetail"));
        return row;
    }

    private static String severityStyle(String severity) {
        if ("CRITICAL".equals(severity) || "HIGH".equals(severity)) {
            return "High";
        }
        return "MEDIUM".equals(severity) ? "Medium" : "Low";
    }

    private static String severityName(String severity) {
        if ("CRITICAL".equals(severity)) {
            return "Critical";
        }
        if ("HIGH".equals(severity)) {
            return "High";
        }
        return "MEDIUM".equals(severity) ? "Medium" : "Low";
    }

    private void draftReport() {
        saveChecklist(null);
        report.removeAll();
        report.add(Ui.label("Drafting...", "WlMuted"));
        form.revalidate();
        FieldWork.afterSending(SENDING, () -> Api.field().draftReport(job.id(), Net.to(this::showReport, this::noReport)));
    }

    private void noReport(int status, String message) {
        report.removeAll();
        form.revalidate();
        Ui.fail(status, message);
    }

    private void showReport(ReportDto r) {
        report.removeAll();
        if (isClosed(job)) {
            form.revalidate();
            Ui.say("This job is signed off; its record is closed");
            return;
        }
        Container card = new Container(BoxLayout.y());
        card.setUIID("FlReport");
        card.setName("report");
        card.add(Ui.label("Draft report", "FlCardCaption"));
        card.add(Ui.text(r.summary(), "FlCardText"));
        if (r.findings() != null && !r.findings().isEmpty()) {
            card.add(Ui.label("Findings", "FlCardCaption"));
            for (String f : r.findings()) {
                card.add(Ui.text("\u2022 " + f, "FlCardText"));
            }
        }
        if (r.followUps() != null && !r.followUps().isEmpty()) {
            card.add(Ui.label("Follow-up", "FlCardCaption"));
            for (String f : r.followUps()) {
                card.add(Ui.text("\u2022 " + f, "FlCardText"));
            }
        }
        card.add(Ui.link("Use as my notes", "useReport", e -> {
            StringBuilder text = new StringBuilder(r.summary());
            if (r.findings() != null) {
                for (String f : r.findings()) {
                    text.append("\n- ").append(f);
                }
            }
            // As much as is stored, for them to see.
            notes.setText(Work.notes(text.toString()));
            saveChecklist(() -> Ui.say("Added to your notes"), Ui::fail);
        }));
        report.add(card);
        Ui.relayout(form, null);
    }

    private void showSignature() {
        if (job.signed()) {
            FieldWork.signature(job.id(), this::signed, Ui::fail);
        }
    }

    /// The card that asks for the signature, which waits for the last answer: the
    /// record is closed with it.
    private void offerSignature() {
        if (job.signed()) {
            return;
        }
        signature.removeAll();
        if (!Catalog.isOpen(job.status())) {
            // Only what is still worked on is signed.
            return;
        }
        Container card = Ui.card();
        boolean onSite = "ON_SITE".equals(job.status());
        int open = open();
        card.add(Ui.row(FontImage.MATERIAL_DRAW, "Customer signature",
                !onSite ? "Available once you have checked in on site"
                        : open > 0 ? Lang.count(open, "1 checklist item to answer", "{0} checklist items to answer")
                        : "The customer signs on your screen; the record is sealed with a hash", null));
        Button sign = Ui.primary("Get signature", "getSignature", null);
        sign.addActionListener(e -> {
            if (!signing) {
                signing = true;
                sign.setEnabled(false);
                storeToSign();
            }
        });
        sign.setEnabled(onSite && open == 0 && !signing);
        card.add(sign);
        signature.add(card);
    }

    /// Saves before the sign-off, so that they sign what is on the screen; again when
    /// that changed while it was stored.
    private void storeToSign() {
        final List<String> sent = written();
        saveChecklist(() -> {
            if (open() == 0 && !sent.equals(written())) {
                storeToSign();
                return;
            }
            signing = false;
            updateBar();
            // Not over a screen that was opened meanwhile.
            if (open() == 0 && page.getComponentForm() == CN.getCurrentForm()) {
                SignOffForm.show(form, job, this::refill);
            }
        }, (status, message) -> {
            signing = false;
            updateBar();
            Ui.fail(status, message);
        });
    }

    /// What is on the screen of the record, text by text.
    private List<String> written() {
        takeCheckNotes();
        List<String> out = new ArrayList<String>();
        for (CheckDto c : checks) {
            out.add(c.result() == null ? "" : c.result());
            out.add(Work.note(c.note()));
        }
        out.add(Work.notes(notes == null ? job.notes() : notes.getText()));
        return out;
    }

    private void signed(SignatureDto s) {
        inked = s.png() != null && s.png().length() > 0;
        signature.removeAll();
        Container card = new Container(BoxLayout.y());
        card.setUIID("FlSigned");
        card.setName("signed");
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, Ui.label(Lang.tr("Signed by {0}", s.signerName()),
                "FlSignedTitle"));
        head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(s.verified()
                ? Ui.badge("Verified", "FlBadgeDone") : Ui.badge("Altered", "FlBadgeHigh")));
        card.add(head);
        if (inked) {
            try {
                byte[] bytes = Base64.decode(s.png().getBytes());
                Label ink = new Label(Image.createImage(bytes, 0, bytes.length), "FlInk");
                card.add(ink);
            } catch (RuntimeException bad) {
                // The record stands without its picture.
            }
        }
        card.add(Ui.label(Ui.when(s.signedAt()), "FlCardDetail"));
        Label hash = Ui.label("SHA-256 " + shortHash(s.reportHash()), "FlHash");
        hash.setName("reportHash");
        card.add(hash);
        card.add(Ui.text(s.verified()
                ? "The checklist, photos, notes and signature still hash to this value."
                : "The record no longer matches what was signed.", "WlMuted"));
        signature.add(card);
        Ui.relayout(form, null);
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.length() < 16) {
            return hash == null ? "" : hash;
        }
        return hash.substring(0, 8) + "..." + hash.substring(hash.length() - 8);
    }

    private void updateBar() {
        openShown = open();
        offerSignature();
        bar.removeAll();
        String status = job.status();
        if ("COMPLETED".equals(status)) {
            bar.add(BorderLayout.CENTER, Ui.label(Lang.tr("Completed at {0}",
                    Ui.clock(job.actualEnd() > 0 ? job.actualEnd() : System.currentTimeMillis())),
                    "FlBarDone"));
            form.revalidate();
            return;
        }
        String missing = missing();
        Container text = new Container(BoxLayout.y());
        if ("ON_SITE".equals(status) && missing != null) {
            text.add(Ui.label(missing, "FlBarHint"));
        }
        String label = "ON_SITE".equals(status) ? "Complete job" : TodayForm.action(status);
        Button go = Ui.primary(label, "jobAction", null);
        // Saved before: finishing the job closes its record.
        go.addActionListener(e -> {
            if (advancing) {
                return;
            }
            // Until the step is answered: a second tap would ask for the next.
            advancing = true;
            go.setEnabled(false);
            if (isClosed(job)) {
                // Signed off, which left nothing to save.
                advance(status);
                return;
            }
            saveChecklist(() -> advance(status), (code, why) -> {
                advancing = false;
                updateBar();
                unsaved(code, why);
            });
        });
        go.setEnabled(!advancing && (!"ON_SITE".equals(status) || missing == null));
        bar.add(BorderLayout.NORTH, text);
        bar.add(BorderLayout.CENTER, go);
        form.revalidate();
    }

    /// Goes on to the status after `from`, which the button was offered for. Not
    /// when the job went on meanwhile: the step after that is another one, to be
    /// asked for by itself.
    private void advance(String from) {
        if (!eq(from, job.status())) {
            advancing = false;
            updateBar();
            return;
        }
        String to = "ON_SITE".equals(from) ? "COMPLETED" : "EN_ROUTE".equals(from) ? "ON_SITE" : "EN_ROUTE";
        // The server can take its time over the plan: the step shows here, and is
        // worked on, before it answers with the job as it was at the step.
        final int before = writes;
        final int mine = ++reads;
        JobActions.set(job.id(), to, updated -> {
            // On the phone's own copy that is at once, and the second of two quick
            // taps would be on the button for the step after this.
            CN.setTimeout(REST, () -> {
                advancing = false;
                updateBar();
            });
            boolean overtaken = before != writes || mine < answered;
            writes++;
            if (changed == null && "COMPLETED".equals(to)) {
                close();
                return;
            }
            if (overtaken) {
                refill();
            } else {
                answered = mine;
                update(updated);
            }
            if (changed != null) {
                changed.run();
            }
        }, (code, why) -> {
            advancing = false;
            updateBar();
            unsaved(code, why);
        });
    }

    private int open() {
        int open = 0;
        for (CheckDto c : checks) {
            if (c.result() == null || c.result().length() == 0) {
                open++;
            }
        }
        return open;
    }

    /// What still stands between an on-site job and finishing it, in words.
    private String missing() {
        int open = open();
        if (open > 0) {
            return Lang.count(open, "1 checklist item to answer", "{0} checklist items to answer");
        }
        if ("INSPECTION".equals(job.kind()) && !job.signed()) {
            return Lang.tr("Needs the customer's signature");
        }
        return null;
    }

    static String name(String result) {
        for (int i = 0; i < RESULTS.length; i++) {
            if (RESULTS[i].equals(result)) {
                return RESULT_NAMES[i];
            }
        }
        return result;
    }

    private static String badge(String result) {
        if ("PASS".equals(result)) {
            return "FlBadgeDone";
        }
        return "FAIL".equals(result) ? "FlBadgeHigh" : "FlBadge";
    }
}
