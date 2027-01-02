"""One job, from the drive there to the customer's signature.

Top to bottom it is the order the work is done in: where and who, what was
reported, the checklist, photos -- each looked at by the assistant, which
answers with what it sees and what to do -- a drafted report, and the
sign-off. The bar at the bottom always holds the one next step, and says what
is still missing when that step is finishing the job.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Component, Container, FontImage, Image, Label, TextArea
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.util import Base64
from java.com.codenameone.examples.fieldline.api import CheckDto, ChecklistDto, PhotoUploadDto
from java.com.codenameone.examples.fieldline.domain import Catalog, Work
from java.java.lang import System
from java.java.util import ArrayList

from fieldline import prefs, telemetry
from fieldline.field import answers, jobactions, todayform
from fieldline.live import livechannel
from fieldline.net import api
from fieldline.ui import lang, photos, ui

# How many photos are shown.
_PICTURES = 6
# How long the button for the next step waits after the one before it.
_REST = 1000
_RESULTS = ["PASS", "FAIL", "NA"]
_RESULT_NAMES = ["Pass", "Fail", "N/A"]


class _Local:
    # When this device last changed a job itself. The server pushes that
    # change back like any other, often before the request's own response
    # arrives, and the technician should not be told about their own tap.
    changeAt = 0


_local = _Local()


def touched():
    """Records that this device is about to change a job."""
    _local.changeAt = System.currentTimeMillis()


def moved(a, b):
    """Whether the job changed in a way the screen shows: who, when, status, or
    what was recorded."""
    if (_replanned(a, b) or a.photos() != b.photos() or (a.notes() or "") != (b.notes() or "")
            or a.checklist().size() != b.checklist().size()):
        return True
    return any(not _same(a.checklist().get(i), b.checklist().get(i)) for i in range(a.checklist().size()))


def _replanned(a, b):
    return (a.status() != b.status() or a.techId() != b.techId() or a.plannedStart() != b.plannedStart()
            or a.plannedEnd() != b.plannedEnd() or a.signed() != b.signed())


def _isHome(f):
    from fieldline.ui import nav
    return nav.isHome(f)


def _same(a, b):
    # Notes as they are stored, trimmed and cut.
    return (a.index() == b.index() and a.label() == b.label() and (a.result() or "") == (b.result() or "")
            and Work.note(a.note()) == Work.note(b.note()))


def _closed(job):
    return job.signed() or job.status() == "COMPLETED"


class _Live(livechannel.Adapter):
    def __init__(self, screen, owner):
        self._screen = screen
        self._owner = owner

    def jobChanged(self, id, status):
        if self._screen._jobId == id:
            self._screen._check(self._owner)

    def workChanged(self):
        self._screen._check(self._owner)

    def scheduleChanged(self, runId, summary):
        self._screen._check(self._owner)


class _Meter(Component):
    def __init__(self, pct):
        super().__init__()
        self._pct = pct

    def paint(self, g):
        h = max(4, self.getHeight() // 2)
        y = self.getY() + (self.getHeight() - h) // 2
        g.setAntiAliased(True)
        g.setColor(self.getStyle().getBgColor())
        g.fillRoundRect(self.getX(), y, self.getWidth(), h, h, h)
        g.setColor(self.getStyle().getFgColor())
        g.fillRoundRect(self.getX(), y, max(h, self.getWidth() * self._pct // 100), h, h, h)

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(20.0), CN.convertToPixels(2.4))


class JobForm:
    def __init__(self, previous, jobId, on=None, changed=None, twoColumns=False):
        """A standalone screen over ``previous`` when ``on`` is None, else a
        pane of ``on``. ``changed`` is what a pane tells the screen it is on
        when the job changes; a standalone screen goes back to ``previous``
        instead. ``twoColumns`` is whether the cards go side by side."""
        self._previous = previous
        self._jobId = jobId
        self._page = ui.page()
        self._bar = Container(BorderLayout())
        self._job = None
        self._checks = ArrayList()
        self._photoGrid = Container(GridLayout(1, 3))
        self._photoCount = ui.label("", "FlCardDetail")
        self._findings = Container(BoxLayout.y())
        self._report = Container(BoxLayout.y())
        self._signature = Container(BoxLayout.y())
        self._notes = None
        # Whether the page is to be drawn again once nothing on the form moves.
        self._drawDue = False
        self._progress = None
        self._changed = changed
        self._twoColumns = twoColumns
        # A live frame arrived while another form covered this one.
        self._stale = False
        # Counts what was stored, to tell an answer from before it, and the
        # questions for the photos: only the last is answered.
        self._writes = 0
        # Whether the sign-off waits for the record to be stored.
        self._signing = False
        # How many lines were open when the buttons were drawn.
        self._openShown = 0
        # Counts the questions for the job, and says which one was last answered.
        self._reads = 0
        self._answered = 0
        self._photoReads = 0
        # Whether a photo was added that the grid was not read again for, and
        # the pictures being stored, each with its card.
        self._photoDue = False
        self._uploads = []
        # Whether the next step was asked for and not answered yet, or only
        # just.
        self._advancing = False
        # The notes under the checklist lines, by the index of the line.
        self._checkNotes = {}
        self.root = Container(BorderLayout())
        self._bar.setUIID("FlActionBar")
        if on is not None:
            self._form = on
            self.root.setName("jobPane")
            self.root.add(BorderLayout.CENTER, self._page)
            self.root.add(BorderLayout.SOUTH, self._bar)
            self._page.add(ui.label("Loading...", "WlMuted"))
            self._live(self.root)
            return
        self._form = ui.form("Job", "Job")

        def leave():
            self._saveChecklist(None)
            self._close()

        ui.back(self._form, leave)

        def shown(e):
            # Listening again is harmless when it never stopped: a second
            # listen for the same owner replaces the first.
            self._live(self._form)
            if self._stale:
                self._stale = False
                self._check(self._form)

        self._form.addShowListener(shown)
        self._bar.setSafeArea(True)
        self._form.add(BorderLayout.CENTER, self._page)
        self._form.add(BorderLayout.SOUTH, self._bar)
        self._page.add(ui.label("Loading...", "WlMuted"))
        self._live(self._form)

    def _live(self, owner):
        # Keeps the open job current: a dispatcher moving it, the planner
        # re-timing it or a colleague closing it is pushed over the live
        # channel, and the job is fetched again. It is redrawn only when
        # something the dispatcher controls changed, so a technician halfway
        # through the checklist does not lose what they typed. Stops listening
        # once the job is no longer on screen.
        livechannel.listen(owner, _Live(self, owner))

    def _close(self):
        # Leaves the standalone job form for good.
        livechannel.unlisten(self._form)
        self._previous.showBack()

    def _check(self, owner):
        if owner is self._form:
            # Not current: covered by sign-off, the assistant or the camera,
            # or left for good (sign-out, a notification). Which one cannot be
            # told here, so stop listening either way and remember the frame:
            # the show listener listens again and re-reads the job if the form
            # comes back, and nothing is left registered if not.
            if CN.getCurrentForm() is not self._form:
                livechannel.unlisten(owner)
                self._stale = True
                return
        elif owner.getComponentForm() is None or not _isHome(self._form):
            # The route shows another job, or the whole day was built again.
            livechannel.unlisten(owner)
            return
        if self._job is None:
            # It could not be read when the screen was opened.
            api.field().job(self._jobId, answers.job(self._first, self._unread))
            return

        def answered(now):
            if moved(self._job, now):
                self._update(now)
                if System.currentTimeMillis() - _local.changeAt > 8000:
                    ui.say(lang.tr("This job was updated"))
            elif self._photoDue:
                # News of the photo came before the answer to the upload.
                self._loadPhotos(lambda status, message: None)

        self._read(answered, self._unread)

    def _read(self, ok, failed):
        # Reads the job, again when something was stored meanwhile: the answer
        # may be from before that, and would take it off the screen. One that was
        # overtaken by the answer to a later question is older than what is shown,
        # which stands.
        before = self._writes
        self._reads += 1
        mine = self._reads

        def answered(now):
            if before != self._writes:
                self._read(ok, failed)
            elif mine < self._answered:
                ok(self._job)
            else:
                self._answered = mine
                ok(now)

        api.field().job(self._job.id(), answers.job(answered, failed))

    def _unread(self, status, message):
        # News of the job could not be read. The next asks again, unless the job
        # is somebody else's by now, or gone.
        if status != 403 and status != 404:
            return
        if self._changed is None:
            if CN.getCurrentForm() is self._form:
                self._close()
                ui.fail(status, message)
            return
        livechannel.unlisten(self.root)
        self._drawDue = False
        self._page.removeAll()
        self._bar.removeAll()
        self._page.add(ui.text(message, "WlMuted"))
        self._form.revalidate()

    def _update(self, now):
        # Shows the job as it is now, keeping what the user typed since it was
        # last read: saving sends the whole record, and must not send old
        # answers. Compared as they are stored, trimmed and cut.
        was = self._job
        typed = None if self._notes is None else self._notes.getText()
        if typed is not None and Work.notes(typed) == Work.notes(was.notes()):
            typed = None
        self._takeCheckNotes()
        closed = _closed(now)
        lost = closed and typed is not None and Work.notes(typed) != Work.notes(now.notes())
        answered = ArrayList(now.checklist())
        for i in range(min(self._checks.size(), was.checklist().size(), answered.size())):
            mine = self._checks.get(i)
            if not _same(mine, was.checklist().get(i)):
                if not closed:
                    answered.set(i, mine)
                elif not _same(mine, answered.get(i)):
                    lost = True
        if closed:
            # What is shown now is the record, and nothing is added to it.
            self._fill(now)
            if lost:
                ui.say("This job is signed off; its record is closed")
            return
        self._fill(now, answered, typed)

    def _takeCheckNotes(self):
        # What is typed under the lines, also before the field is left.
        for index, note in self._checkNotes.items():
            was = self._checks.get(index)
            if Work.note(note.getText()) != Work.note(was.note()):
                self._checks.set(index, CheckDto(was.index(), was.label(), was.result(), note.getText()))

    def _first(self, loaded):
        # The job is here, unless an earlier question for it was answered before.
        if self._job is None:
            self._fill(loaded)

    def _isClosed(self):
        return _closed(self._job)

    def _fill(self, loaded, answered=None, written=None):
        self._job = loaded
        self._checks = ArrayList(loaded.checklist()) if answered is None else answered
        if written is None:
            written = loaded.notes()
        on = self._page.getComponentForm()
        if on is None or not on.getAnimationManager().isAnimating():
            self._drawDue = False
            self._draw(written)
            return
        # While something moves, a toast sliding away for one, a container only
        # queues what is removed and added. The fields of the page as it was would
        # stay on the screen for that long, and what is typed into them would be
        # lost. So the page stays in use, with what is known now in its fields,
        # and is drawn again after that with what they have then.
        self._showWritten(written)
        if not self._drawDue:
            self._drawDue = True
            on.getAnimationManager().flushAnimation(self._drawLate)

    def _drawLate(self):
        if not self._drawDue:
            return
        self._drawDue = False
        if self._isClosed():
            self._draw(self._job.notes())
            return
        self._takeCheckNotes()
        self._draw(self._job.notes() if self._notes is None else self._notes.getText())

    def _showWritten(self, written):
        # Puts what was written into the fields that are on the screen, and leaves
        # those alone that have it: somebody may be typing there.
        closed = self._isClosed()
        if self._notes is not None:
            if Work.notes(self._notes.getText()) != Work.notes(written):
                self._notes.setText(written or "")
            self._notes.setEditable(not closed)
        for index in list(self._checkNotes.keys()):
            if index >= self._checks.size():
                del self._checkNotes[index]
                continue
            field = self._checkNotes[index]
            note = self._checks.get(index).note()
            if Work.note(field.getText()) != Work.note(note):
                field.setText(note or "")
            field.setEditable(not closed)

    def _draw(self, written):
        loaded = self._job
        if self._changed is None:
            self._form.setTitle(lang.tr(todayform.kind(loaded.kind())))
        page = self._page
        page.removeAll()
        # The photo grid, findings, report and signature outlive a refill (a
        # status change fills the page again) and are still inside the cards
        # of the last one: they are taken out before they go into the new.
        self._photoGrid.remove()
        self._photoCount.remove()
        self._findings.remove()
        self._report.remove()
        self._signature.remove()
        page.add(self._hero())
        page.add(_stepper(loaded.status()))
        if loaded.description():
            reported = ui.card()
            reported.add(ui.label("Reported problem", "FlCardCaption"))
            reported.add(ui.text(loaded.description(), "FlCardText"))
            model = loaded.assetModel()
            reported.add(ui.label(loaded.assetType() + ("" if not model else ui.DOT + model), "FlCardDetail"))
            page.add(reported)
        # Where the cards go: down the page, or the checklist and the notes on
        # the left and the photos, the assistant and the sign-off on the right.
        left = page
        right = page
        if self._twoColumns:
            cols = Container(GridLayout(1, 2))
            cols.setUIID("FlJobColumns")
            left = Container(BoxLayout.y())
            left.setUIID("FlJobColumn")
            right = Container(BoxLayout.y())
            right.setUIID("FlJobColumn")
            cols.add(left).add(right)
            page.add(cols)
        ui.section(left, "Checklist")
        left.add(self._checklist())
        ui.section(right, "Photos")
        pics = ui.card()
        pics.add(self._photoGrid)
        pics.add(self._photoCount)
        pics.add(self._findings)
        add = Container(GridLayout(1, 2))
        add.add(ui.secondary("Take photo", "takePhoto", lambda e: photos.camera(self._upload)))
        add.add(ui.secondary("From gallery", "pickPhoto", lambda e: photos.gallery(self._upload)))
        pics.add(add)
        if not prefs.aiAssist():
            pics.add(ui.text("AI diagnosis is off in Settings: photos are kept with the "
                             "job but not looked at.", "WlMuted"))
        right.add(pics)
        self._loadPhotos(ui.fail)
        ui.section(left, "Notes")
        self._notes = TextArea(written or "", 3, 30)
        self._notes.setUIID("WlField")
        self._notes.setHint(lang.tr("What you found and what you did"))
        self._notes.setName("notes")
        self._notes.setMaxSize(Work.MAX_NOTES)
        self._notes.setEditable(not self._isClosed())
        self._notes.setGrowByContent(True)
        self._notes.addActionListener(lambda e: self._saveChecklist(None))
        left.add(self._notes)
        ui.section(right, "Assistant")
        ai = ui.card()
        ai.add(ui.row(FontImage.MATERIAL_AUTO_AWESOME, "Ask about this job",
                      "The assistant knows the equipment, the checklist and your photos", None))
        aiButtons = Container(GridLayout(1, 2))
        aiButtons.add(ui.secondary("Ask", "askJob", lambda e: self._assistant()))
        draft = ui.secondary("Draft report", "draftReport", lambda e: self._draftReport())
        draft.setEnabled(not self._isClosed())
        aiButtons.add(draft)
        ai.add(aiButtons)
        if self._isClosed():
            # A draft has nowhere to go any more.
            self._report.removeAll()
        ai.add(self._report)
        right.add(ai)
        ui.section(right, "Sign-off")
        self._signature.removeAll()
        right.add(self._signature)
        self._showSignature()
        page.add(ui.label(" ", "FlSpacer"))
        self._updateBar()
        ui.relayout(self._form, None)

    def _assistant(self):
        from fieldline.field import assistantform
        assistantform.show(self._form, self._job.id())

    def _hero(self):
        job = self._job
        hero = Container(BoxLayout.y())
        hero.setUIID("FlHero")
        chips = Container(FlowLayout())
        chips.add(ui.badge(ui.status(job.status()), ui.statusBadge(job.status())))
        if job.priority() >= 4:
            chips.add(ui.badge("Urgent", "FlBadgeUrgent"))
        chips.add(ui.badge(job.id(), "FlBadgeKind"))
        hero.add(chips)
        hero.add(ui.text(job.title(), "FlHeroTitle"))
        hero.add(ui.label(job.siteName(), "FlHeroSite"))
        hero.add(ui.label(job.address(), "FlHeroDetail"))
        if job.plannedStart() > 0:
            hero.add(ui.label(ui.clock(job.plannedStart()) + " - " + ui.clock(job.plannedEnd()) + ui.DOT
                              + ui.duration(job.durationMinutes()), "FlHeroDetail"))
        actions = Container(GridLayout(1, 3))
        actions.setUIID("FlHeroActions")

        def call(e):
            if job.contactPhone():
                CN.dial(job.contactPhone())

        actions.add(ui.action(FontImage.MATERIAL_CALL, "Call", "callCustomer", call))
        actions.add(ui.action(FontImage.MATERIAL_DIRECTIONS, "Directions", "directions",
                              lambda e: CN.execute("https://www.google.com/maps/dir/?api=1&destination="
                                                   + str(job.lat()) + "," + str(job.lng()))))
        actions.add(ui.action(FontImage.MATERIAL_AUTO_AWESOME, "Assistant", "heroAssistant",
                              lambda e: self._assistant()))
        hero.add(actions)
        hero.add(ui.row(FontImage.MATERIAL_PERSON, job.customer(), ui.phone(job.contactPhone()), None))
        return hero

    def _checklist(self):
        job = self._job
        lst = ui.card()
        self._checkNotes = {}
        lst.setName("checklist")
        locked = job.signed() or job.status() == "COMPLETED"
        self._progress = ui.label(self._answeredText(), "FlCardCaption")
        lst.add(self._progress)
        for i in range(self._checks.size()):
            c = self._checks.get(i)
            line = Container(BoxLayout.y())
            line.setUIID("FlCheck")
            line.add(ui.text(c.label(), "FlCheckLabel"))
            current = "" if c.result() is None else c.result()
            if locked:
                line.add(FlowLayout.encloseIn(ui.badge("-" if not current else _name(current), _badge(current))))
            else:
                line.add(ui.choice("check-" + str(i), _RESULT_NAMES, _RESULTS, current,
                                   lambda value, index=i: self._answer(index, value)))
            if current == "FAIL" or c.note():
                note = TextArea("" if c.note() is None else c.note(), 1, 30)
                note.setUIID("WlField")
                note.setHint(lang.tr("What failed?"))
                note.setName("checkNote-" + str(i))
                note.setMaxSize(Work.MAX_NOTE)
                note.setEditable(not locked)
                note.addActionListener(lambda e: self._saveChecklist(None))
                if not locked:
                    self._checkNotes[i] = note
                line.add(note)
            lst.add(line)
        return lst

    def _answeredText(self):
        answered = 0
        for c in self._checks:
            if c.result():
                answered += 1
        return lang.tr("{0} of {1} answered", str(answered), str(self._checks.size()))

    def _answer(self, index, value):
        was = self._checks.get(index)
        self._checks.set(index, CheckDto(was.index(), was.label(), value, was.note()))
        # The count above the lines is read when the card is built; an answer
        # that does not rebuild it (anything but a change to or from Fail)
        # updates it here, or it keeps saying "0 of 5" after every tap.
        if self._progress is not None:
            self._progress.setText(self._answeredText())

        def saved():
            # A failed line opens a note under it, so the screen is redrawn.
            if (value == "FAIL") != (was.result() == "FAIL"):
                self._refill()
            else:
                self._updateBar()

        self._saveChecklist(saved)

    def _refill(self):
        self._stale = False
        self._read(self._update, ui.fail)

    def _unsaved(self, status, message):
        # Saving was refused or failed. After a conflict the job is shown as it
        # is now, with what was typed: _update() tells when its record is closed.
        if status != 409:
            ui.fail(status, message)
            return

        def answered(now):
            self._update(now)
            if not _closed(now):
                ui.fail(status, message)

        self._read(answered, lambda code, why: ui.fail(status, message))

    def _saveChecklist(self, done, refused=None):
        job = self._job
        if job is None or job.signed() or job.status() == "COMPLETED":
            return
        words = job.notes() if self._notes is None else self._notes.getText()
        self._takeCheckNotes()
        touched()

        def saved(answer):
            self._writes += 1
            drawn = not _replanned(self._job, answer)
            self._job = answer
            if done is not None:
                done()
            if self._openShown != self._open():
                # An answer that could not be stored before was stored with this.
                self._updateBar()
            if not drawn and self._job is answer:
                # News of the plan came with the answer.
                self._update(answer)

        api.field().saveChecklist(job.id(), ChecklistDto(self._checks, words),
                                 answers.job(saved, self._unsaved if refused is None else refused))

    def _loadPhotos(self, failed):
        self._photoDue = False
        self._photoReads += 1
        mine = self._photoReads

        def loaded(lst):
            if mine != self._photoReads:
                return
            self._photoGrid.removeAll()
            self._findings.removeAll()
            shown = 0
            # The newest, or the one just taken would not be there.
            older = max(0, lst.size() - _PICTURES)
            self._photoCount.setText("" if older == 0 else lang.count(lst.size(), "1 photo", "{0} photos"))
            self._photoCount.setHidden(older == 0)
            for p in lst:
                if older > 0:
                    older -= 1
                else:
                    self._photoGrid.add(_thumb(p))
                    shown += 1
                if p.diagnosis() is not None:
                    self._findings.add(diagnosis(p.diagnosis()))
            # Those still on their way are not in the list yet.
            for pending, thinking in self._uploads:
                pending.remove()
                thinking.remove()
                self._photoGrid.add(pending)
                shown += 1
                if prefs.aiAssist():
                    self._findings.addComponent(0, thinking)
            self._photoGrid.setLayout(GridLayout(max(1, (shown + 2) // 3), 3))
            self._form.revalidate()

        def unread(status, message):
            if mine != self._photoReads:
                return
            # The next news asks again.
            self._photoDue = True
            failed(status, message)

        api.field().photos(self._job.id(), Net.to(loaded, unread))

    def _upload(self, jpeg, picture):
        pending = Label("", "FlThumb")
        side = CN.convertToPixels(24.0)
        pending.setIcon(picture.fill(side, side))
        self._photoGrid.add(pending)
        thinking = ui.card()
        thinking.setUIID("FlDiagnosisPending")
        thinking.add(ui.row(FontImage.MATERIAL_AUTO_AWESOME, "Looking at your photo...",
                            "The assistant checks it against the equipment and the checklist", None))
        upload = (pending, thinking)
        self._uploads.append(upload)
        if prefs.aiAssist():
            self._findings.addComponent(0, thinking)
        self._form.revalidate()
        data = Base64.encodeNoNewline(jpeg)
        touched()

        def added(photo):
            self._uploads.remove(upload)
            thinking.remove()
            telemetry.photoTaken()
            if photo.diagnosis() is not None:
                telemetry.photoDiagnosed()
            # The job counts one photo more, and shows it with what was seen in
            # it. A list that was asked for before does not have it.
            self._photoDue = True
            self._photoReads += 1
            touched()
            self._check(self._form if self._changed is None else self.root)

        def failed(status, message):
            self._uploads.remove(upload)
            thinking.remove()
            pending.remove()
            self._form.revalidate()
            ui.fail(status, message)

        api.field().addPhoto(self._job.id(), PhotoUploadDto(data, "image/jpeg", ""), Net.to(added, failed))

    def _draftReport(self):
        self._saveChecklist(None)
        self._report.removeAll()
        self._report.add(ui.label("Drafting...", "WlMuted"))
        self._form.revalidate()
        api.field().draftReport(self._job.id(), Net.to(self._showReport, self._noReport))

    def _noReport(self, status, message):
        self._report.removeAll()
        self._form.revalidate()
        ui.fail(status, message)

    def _showReport(self, r):
        self._report.removeAll()
        if self._isClosed():
            self._form.revalidate()
            ui.say("This job is signed off; its record is closed")
            return
        card = Container(BoxLayout.y())
        card.setUIID("FlReport")
        card.setName("report")
        card.add(ui.label("Draft report", "FlCardCaption"))
        card.add(ui.text(r.summary(), "FlCardText"))
        if r.findings() is not None and not r.findings().isEmpty():
            card.add(ui.label("Findings", "FlCardCaption"))
            for f in r.findings():
                card.add(ui.text("• " + f, "FlCardText"))
        if r.followUps() is not None and not r.followUps().isEmpty():
            card.add(ui.label("Follow-up", "FlCardCaption"))
            for f in r.followUps():
                card.add(ui.text("• " + f, "FlCardText"))

        def use(e):
            words = r.summary()
            if r.findings() is not None:
                for f in r.findings():
                    words += "\n- " + f
            # As much as is stored, for them to see.
            self._notes.setText(Work.notes(words))
            self._saveChecklist(lambda: ui.say("Added to your notes"), ui.fail)

        card.add(ui.link("Use as my notes", "useReport", use))
        self._report.add(card)
        ui.relayout(self._form, None)

    def _showSignature(self):
        job = self._job
        if job.signed():
            api.field().signature(job.id(), Net.to(self._signed, ui.fail))

    def _offerSignature(self):
        # The card that asks for the signature, which waits for the last answer:
        # the record is closed with it.
        from fieldline.field import signoffform
        job = self._job
        if job.signed():
            return
        self._signature.removeAll()
        if not Catalog.isOpen(job.status()):
            # Only what is still worked on is signed.
            return
        card = ui.card()
        onSite = job.status() == "ON_SITE"
        unanswered = self._open()
        if not onSite:
            words = "Available once you have checked in on site"
        elif unanswered > 0:
            words = lang.count(unanswered, "1 checklist item to answer", "{0} checklist items to answer")
        else:
            words = "The customer signs on your screen; the record is sealed with a hash"
        card.add(ui.row(FontImage.MATERIAL_DRAW, "Customer signature", words, None))
        sign = ui.primary("Get signature", "getSignature", None)

        def store():
            sent = self._written()

            def saved():
                if self._written() != sent and self._open() == 0:
                    # Changed while it was stored: they sign that, not what was.
                    store()
                    return
                ready()

            self._saveChecklist(saved, refused)

        def ready():
            self._signing = False
            self._updateBar()
            # Not over a screen that was opened meanwhile.
            if self._open() == 0 and self._page.getComponentForm() is CN.getCurrentForm():
                signoffform.show(self._form, self._job, self._refill)

        def refused(status, message):
            self._signing = False
            self._updateBar()
            ui.fail(status, message)

        def tapped(e):
            if self._signing:
                return
            # Saved before, so that they sign what is on the screen.
            self._signing = True
            sign.setEnabled(False)
            store()

        sign.addActionListener(tapped)
        sign.setEnabled(onSite and unanswered == 0 and not self._signing)
        card.add(sign)
        self._signature.add(card)

    def _signed(self, s):
        self._signature.removeAll()
        card = Container(BoxLayout.y())
        card.setUIID("FlSigned")
        card.setName("signed")
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, ui.label(lang.tr("Signed by {0}", s.signerName()), "FlSignedTitle"))
        head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
            ui.badge("Verified", "FlBadgeDone") if s.verified() else ui.badge("Altered", "FlBadgeHigh")))
        card.add(head)
        if s.png():
            try:
                raw = Base64.decode(s.png().encode())
                card.add(Label(Image.createImage(raw, 0, len(raw)), "FlInk"))
            except Exception:
                # The record stands without its picture.
                pass
        card.add(ui.label(ui.when(s.signedAt()), "FlCardDetail"))
        hashed = ui.label("SHA-256 " + _shortHash(s.reportHash()), "FlHash")
        hashed.setName("reportHash")
        card.add(hashed)
        card.add(ui.text("The checklist, photos, notes and signature still hash to this value." if s.verified()
                         else "The record no longer matches what was signed.", "WlMuted"))
        self._signature.add(card)
        ui.relayout(self._form, None)

    def _written(self):
        # What is on the screen of the record.
        self._takeCheckNotes()
        return ([(c.result(), Work.note(c.note())) for c in self._checks],
                Work.notes(self._job.notes() if self._notes is None else self._notes.getText()))

    def _updateBar(self):
        self._openShown = self._open()
        self._offerSignature()
        job = self._job
        bar = self._bar
        bar.removeAll()
        status = job.status()
        if status == "COMPLETED":
            bar.add(BorderLayout.CENTER, ui.label(lang.tr("Completed at {0}", ui.clock(
                job.actualEnd() if job.actualEnd() > 0 else System.currentTimeMillis())), "FlBarDone"))
            self._form.revalidate()
            return
        missing = self._missing()
        words = Container(BoxLayout.y())
        if status == "ON_SITE" and missing is not None:
            words.add(ui.label(missing, "FlBarHint"))
        label = "Complete job" if status == "ON_SITE" else todayform.action(status)

        def refused(code, message):
            self._advancing = False
            self._updateBar()
            self._unsaved(code, message)

        def advance():
            # Not when the job went on meanwhile: the step after that is another
            # one, to be asked for by itself.
            if self._job.status() != status:
                self._advancing = False
                self._updateBar()
                return
            to = "COMPLETED" if status == "ON_SITE" else "ON_SITE" if status == "EN_ROUTE" else "EN_ROUTE"

            def rested():
                self._advancing = False
                self._updateBar()

            # The server can take its time over the plan: the step shows here, and is
            # worked on, before it answers with the job as it was at the step.
            before = self._writes
            self._reads += 1
            mine = self._reads

            def updated(answer):
                # The second of two quick taps would be on the button for the
                # step after this.
                CN.setTimeout(_REST, rested)
                overtaken = before != self._writes or mine < self._answered
                self._writes += 1
                if self._changed is None and to == "COMPLETED":
                    self._close()
                    return
                if overtaken:
                    self._refill()
                else:
                    self._answered = mine
                    self._update(answer)
                if self._changed is not None:
                    self._changed()

            jobactions.set_(self._job.id(), to, updated, refused)

        button = ui.primary(label, "jobAction", None)

        def go(e):
            if self._advancing:
                return
            # Until the step is answered: a second tap would ask for the next.
            self._advancing = True
            button.setEnabled(False)
            if self._isClosed():
                # Signed off, which left nothing to save.
                advance()
                return
            # Saved before: finishing the job closes its record.
            self._saveChecklist(advance, refused)

        button.addActionListener(go)
        button.setEnabled(not self._advancing and (status != "ON_SITE" or missing is None))
        bar.add(BorderLayout.NORTH, words)
        bar.add(BorderLayout.CENTER, button)
        self._form.revalidate()

    def _open(self):
        unanswered = 0
        for c in self._checks:
            if not c.result():
                unanswered += 1
        return unanswered

    def _missing(self):
        # What still stands between an on-site job and finishing it, in words.
        unanswered = self._open()
        if unanswered > 0:
            return lang.count(unanswered, "1 checklist item to answer", "{0} checklist items to answer")
        if self._job.kind() == "INSPECTION" and not self._job.signed():
            return lang.tr("Needs the customer's signature")
        return None


def pane(on, jobId, changed, twoColumns):
    """The job as a pane of a screen that is already up: the tablet's day,
    beside the route. ``on`` is the screen it is on, which the signature and
    the assistant come back to; ``changed`` runs after the job's status
    changes, for the route; ``twoColumns`` is whether there is room for the
    cards side by side."""
    p = JobForm(None, jobId, on, changed, twoColumns)
    api.field().job(jobId, answers.job(p._first, ui.fail))
    return p.root


def show(previous, jobId):
    screen = JobForm(previous, jobId)
    screen._form.show()
    api.field().job(jobId, answers.job(screen._first, ui.fail))


def _stepper(status):
    # Scheduled, en route, on site, done: where the job is, as four dots on a
    # line, the ones passed filled in.
    steps = ["SCHEDULED", "EN_ROUTE", "ON_SITE", "COMPLETED"]
    at = 0
    for i, step in enumerate(steps):
        if step == status:
            at = i
    row = Container(GridLayout(1, len(steps)))
    row.setUIID("FlStepper")
    row.setName("stepper")
    for i, name in enumerate(steps):
        step = Container(BoxLayout.y())
        dot = Label("", "FlStepDone" if i < at else "FlStepNow" if i == at else "FlStep")
        ui.icon(dot, FontImage.MATERIAL_CHECK_CIRCLE if i < at else FontImage.MATERIAL_RADIO_BUTTON_CHECKED
                if i == at else FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, 3.6)
        step.add(FlowLayout.encloseCenter(dot))
        step.add(FlowLayout.encloseCenter(ui.label(ui.status(name), "FlStepLabelNow" if i <= at else "FlStepLabel")))
        row.add(step)
    return row


def _thumb(p):
    image = Label("", "FlThumb")
    if p.data():
        try:
            raw = Base64.decode(p.data().encode())
            img = Image.createImage(raw, 0, len(raw))
            side = CN.convertToPixels(24.0)
            image.setIcon(img.fill(side, side))
        except Exception:
            ui.icon(image, FontImage.MATERIAL_BROKEN_IMAGE, 6.0)
    else:
        ui.icon(image, FontImage.MATERIAL_IMAGE, 6.0)
    return image


def diagnosis(d):
    """What the assistant saw in a photo: the issue in large type, a severity
    band down the side, then cause, action and parts, and a safety note in its
    own colour when there is one."""
    severity = "LOW" if d.severity() is None else d.severity()
    card = Container(BorderLayout())
    card.setUIID("FlDiagnosis")
    card.setName("diagnosis")
    band = Label("", "FlSeverity" + _severityStyle(severity))
    card.add(BorderLayout.WEST, band)
    body = Container(BoxLayout.y())
    head = Container(BorderLayout())
    head.add(BorderLayout.CENTER, ui.text(d.issue(), "FlDiagnosisIssue"))
    head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
        ui.badge(_severityName(severity), "FlBadge" + _severityStyle(severity))))
    body.add(head)
    if d.likelyCause():
        body.add(ui.label("Likely cause", "FlCardCaption"))
        body.add(ui.text(d.likelyCause(), "FlCardText"))
    if d.recommendedAction():
        body.add(ui.label("Recommended", "FlCardCaption"))
        body.add(ui.text(d.recommendedAction(), "FlCardText"))
    if d.parts() is not None and not d.parts().isEmpty():
        parts = Container(FlowLayout())
        for part in d.parts():
            parts.add(ui.chip(part, FontImage.MATERIAL_BUILD))
        body.add(parts)
    if d.safetyNote():
        safety = Container(BorderLayout())
        safety.setUIID("FlSafety")
        icon = Label("", "FlSafetyIcon")
        ui.icon(icon, FontImage.MATERIAL_WARNING, 3.4)
        safety.add(BorderLayout.WEST, icon)
        safety.add(BorderLayout.CENTER, ui.text(d.safetyNote(), "FlSafetyText"))
        body.add(safety)
    body.add(_confidence(d.confidence(), d.source()))
    card.add(BorderLayout.CENTER, body)
    return card


def _confidence(pct, source):
    row = Container(BorderLayout())
    row.setUIID("FlConfidenceRow")
    meter = _Meter(pct)
    meter.setUIID("FlConfidence")
    row.add(BorderLayout.CENTER, meter)
    who = lang.tr("demo") if source == "demo" else lang.tr("AI")
    row.add(BorderLayout.EAST, ui.label(lang.tr("{0}% sure", str(pct)) + ui.DOT + who, "FlCardDetail"))
    return row


def _severityStyle(severity):
    if severity == "CRITICAL" or severity == "HIGH":
        return "High"
    return "Medium" if severity == "MEDIUM" else "Low"


def _severityName(severity):
    if severity == "CRITICAL":
        return "Critical"
    if severity == "HIGH":
        return "High"
    return "Medium" if severity == "MEDIUM" else "Low"


def _shortHash(h):
    if h is None or len(h) < 16:
        return "" if h is None else h
    return h[:8] + "..." + h[-8:]


def _name(result):
    for code, name in zip(_RESULTS, _RESULT_NAMES):
        if code == result:
            return name
    return result


def _badge(result):
    if result == "PASS":
        return "FlBadgeDone"
    return "FlBadgeHigh" if result == "FAIL" else "FlBadge"
