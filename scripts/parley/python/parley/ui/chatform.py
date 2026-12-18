"""One conversation: the wall of messages, the composer, reactions, replies,
attachments and voice notes."""
import time

from java.com.codename1.capture import Capture
from java.com.codename1.components import SpanLabel
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.media import MediaManager, MediaRecorderBuilder
from java.com.codename1.ui import (Button, CN, Command, Component, Container, Dialog, Display, FontImage,
                                   Form, Label, TextArea, TextField)
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from parley import telemetry
from parley.chat import calls, messenger
from parley.chat import media as chatmedia
from parley.store import message as msg
from parley.store import store
from parley.ui import lang, mediaviewer, ui

_PAGE = 80
_REACTIONS = ["\U0001F44D", "❤️", "\U0001F602", "\U0001F62E", "\U0001F622", "\U0001F64F"]


class _State:
    forms = []


_s = _State()


def conversationOf(form):
    """The conversation a form shows, or None when it is not a chat."""
    if isinstance(form, ChatForm):
        return form.conversationId()
    return None


def show(conversationId, previous):
    form = ChatForm(conversationId, previous)
    form._build()
    form.show()


def _now():
    return int(time.time() * 1000)


class ChatForm(Form):
    def __init__(self, conversationId, previous):
        super().__init__(store.title(conversationId), BorderLayout())
        self._id = conversationId
        self._previous = previous
        self._wall = Container(BoxLayout.y())
        self._composer = Container(BorderLayout())
        self._replyBar = Container(BorderLayout())
        self._field = TextField("", "Message", 20, TextArea.ANY)
        self._subtitle = Label("", "PlChatPreview")
        self._send = Button()
        self._replyTo = None
        self._editing = None
        self._shown = _PAGE
        self._recorder = None
        self._recordingClock = None
        self._recording = None
        self._recordingStarted = 0
        self._storeListener = self._changed
        self._typingListener = self._typing
        self.setUIID("PlForm")
        self.getContentPane().setUIID("PlWallPane")
        self.setName("Chat")
        ui.watch(self)
        ui.fit(self)

        # Leaving drops a voice note still recording, so the microphone is
        # not left open behind a screen with no way to stop it, and stops
        # the store calling a screen nobody will see again. Not on hiding:
        # a dialog or a screen opened from here comes back to this one.
        def leave():
            self._stopRecording(False)
            store.unlisten(self._storeListener)
            previous.showBack()

        ui.back(self, leave)

    def conversationId(self):
        return self._id

    def _build(self):
        row = store.conversation(self._id)
        direct = row is None or row.kind() == "DIRECT"
        if row is not None and direct and not store.bridged(self._id):
            self._command("videoCall", FontImage.MATERIAL_VIDEOCAM, lambda: calls.start(self._id, True))
            self._command("voiceCall", FontImage.MATERIAL_CALL, lambda: calls.start(self._id, False))
        from parley.ui import conversationinfoform
        self._command("info", FontImage.MATERIAL_INFO_OUTLINE,
                      lambda: conversationinfoform.show(self._id, self))
        title = Label(store.title(self._id), "Title")
        title.setName("chatTitle")
        face = ui.avatar(store.title(self._id))
        face.setUIID("PlTitleAvatar")
        if not direct:
            FontImage.setMaterialIcon(face, FontImage.MATERIAL_GROUP, 2.6)
            face.setText("")
        # The name gets whatever the call buttons leave and ends in an
        # ellipsis there, instead of being painted under them.
        heading = Container(BorderLayout())
        heading.add(BorderLayout.WEST, BoxLayout.encloseYCenter(face))
        # Centred on the avatar and the call buttons; with no subtitle the
        # name alone sits on their centre line rather than above it.
        heading.add(BorderLayout.CENTER, BoxLayout.encloseYCenter(title, self._subtitle))
        self.getToolbar().setTitleCentered(False)
        self.getToolbar().setTitleComponent(heading)
        top = Container(BoxLayout.y())
        if store.bridged(self._id):
            if not _isBot(row):
                words = ("Linked to " + _network(row) + ". Messages here are not end-to-end "
                         "encrypted: the server relays them in the clear.")
            else:
                words = "This is a bot. Messages to it are not end-to-end encrypted."
            plain = SpanLabel(lang.tr(words), "PlPlainBanner")
            plain.setName("notEncrypted")
            top.add(plain)
        self.add(BorderLayout.NORTH, top)
        self._wall.setUIID("PlWall")
        self._wall.setScrollableY(True)
        self._wall.setName("messages")
        self.add(BorderLayout.CENTER, self._wall)
        self._composer.setUIID("PlComposer")
        if _canPost(row):
            self._buildComposer()
        else:
            self._composer.add(BorderLayout.CENTER, Label(lang.tr("Only admins can send messages here"),
                                                          "PlSystem"))
        # The composer, not the content pane, carries the safe area: padding
        # the pane left the home-indicator inset painted in the wallpaper
        # colour under the composer. The dock paints the composer's surface
        # into that inset instead.
        self.getContentPane().setSafeArea(False)
        dock = BoxLayout.encloseY(self._replyBar, self._composer)
        dock.setUIID("PlComposerDock")
        dock.setSafeArea(True)
        self.add(BorderLayout.SOUTH, dock)

        def shown(e):
            store.listen(self._storeListener)
            messenger.listenTyping(self._typingListener)
            messenger.read(self._id)
            self._refresh()

        self.addShowListener(shown)
        self.addShowListener(lambda e: self._scrollToEnd())
        self._refresh()

    def _command(self, name, icon, go):
        command = self.getToolbar().addMaterialCommandToRightBar("", icon, lambda e: go())
        button = self.getToolbar().findCommandComponent(command)
        if button is not None:
            button.setName(name)

    def _buildComposer(self):
        field = self._field
        field.setUIID("PlComposerField")
        field.setName("composer")
        field.setSingleLineTextArea(False)
        field.setRows(1)
        field.setGrowByContent(True)
        field.setMaxSize(4096)

        def typed(type_, index):
            self._sendIcon()
            if len(field.getText()) > 0:
                messenger.typing(self._id)

        field.addDataChangedListener(typed)
        field.setDoneListener(lambda e: self._submit())
        attach = Button("", "PlComposerTool")
        attach.setName("attach")
        FontImage.setMaterialIcon(attach, FontImage.MATERIAL_ATTACH_FILE, 4.4)
        attach.addActionListener(lambda e: self._attach(attach))
        if store.bridged(self._id):
            attach.setEnabled(False)
            attach.setVisible(False)
        self._send.setUIID("PlSend")
        self._send.setName("send")

        def sent(e):
            if self._recording is not None:
                self._stopRecording(True)
            elif len(field.getText().strip()) > 0 or self._editing is not None:
                self._submit()
            elif not store.bridged(self._id):
                self._startRecording()

        self._send.addActionListener(sent)
        self._sendIcon()
        self._composer.add(BorderLayout.WEST, attach)
        self._composer.add(BorderLayout.CENTER, field)
        self._composer.add(BorderLayout.EAST, self._send)
        self._replyBar.setUIID("PlComposer")
        self._replyBar.setHidden(True)

    def _sendIcon(self):
        text = (len(self._field.getText().strip()) > 0 or self._editing is not None
                or store.bridged(self._id))
        FontImage.setMaterialIcon(self._send, FontImage.MATERIAL_SEND if (self._recording is not None or text)
                                  else FontImage.MATERIAL_MIC, 4.0)

    def _submit(self):
        text = self._field.getText().strip()
        if len(text) == 0:
            return
        if self._editing is not None:
            messenger.edit(self._id, self._editing, text)
            self._editing = None
        else:
            messenger.sendText(self._id, text, self._replyTo)
            row = store.conversation(self._id)
            telemetry.messageSent(msg.TEXT, row is not None and row.kind() != "DIRECT")
        self._field.setText("")
        self._clearReply()
        self._sendIcon()
        self._scrollToEnd()

    # ----------------------------------------------------------------- draw
    def _changed(self, id_):
        if len(id_) > 0 and id_ != self._id:
            return
        current = CN.getCurrentForm()
        if current is None or not current.equals(self):
            return
        if id_ == self._id:
            messenger.read(self._id)
        atEnd = self._atEnd()
        self._refresh()
        if atEnd:
            self._scrollToEnd()

    def _typing(self, id_):
        current = CN.getCurrentForm()
        if id_ == self._id and current is not None and current.equals(self):
            self._describe()

    def _describe(self):
        from parley.ui import privacyform
        typists = messenger.typists(self._id)
        row = store.conversation(self._id)
        if len(typists) > 0:
            if row is not None and row.kind() != "DIRECT":
                self._subtitle.setText(self._name(typists[0]) + lang.tr(" is typing..."))
            else:
                self._subtitle.setText(lang.tr("typing..."))
            self._subtitle.setUIID("PlTyping")
        else:
            self._subtitle.setUIID("PlChatPreview")
            if row is None:
                self._subtitle.setText("")
            elif row.kind() == "DIRECT":
                if row.disappearingSeconds() > 0:
                    self._subtitle.setText(lang.tr("Disappearing messages: ")
                                           + privacyform.timer(row.disappearingSeconds()))
                else:
                    self._subtitle.setText("")
            else:
                members = row.members()
                self._subtitle.setText("" if members is None else str(members.size()) + lang.tr(" members"))
        self._subtitle.setHidden(len(self._subtitle.getText()) == 0)
        self.getToolbar().revalidate()

    def _refresh(self):
        self._describe()
        wall = self._wall
        wall.removeAll()
        everything = store.messages(self._id)
        start = max(0, len(everything) - self._shown)
        if start > 0:
            def earlier(e):
                self._shown += _PAGE
                self._refresh()

            wall.add(FlowLayout.encloseCenter(ui.link("Show earlier messages", "earlier", earlier)))
        lastDay = -1
        lastFrom = None
        me = messenger.me()
        group = store.kind(self._id) != "DIRECT"
        for i in range(start, len(everything)):
            each = everything[i]
            day = ui.dayNumber(each.at)
            if day != lastDay:
                wall.add(FlowLayout.encloseCenter(Label(ui.dayLabel(each.at), "PlDay")))
                lastDay = day
                lastFrom = None
            if each.kind == msg.SYSTEM:
                note = SpanLabel(each.text, "PlSystem")
                note.setTextUIID("PlSystem")
                wall.add(note)
                lastFrom = None
                continue
            wall.add(self._bubble(each, me, group and each.sender != lastFrom))
            lastFrom = each.sender
        if len(everything) == 0:
            if store.bridged(self._id):
                words = "No messages yet."
            else:
                words = ("Messages and calls are end-to-end encrypted. Nobody outside this "
                         "chat, not even the server, can read them.")
            wall.add(SpanLabel(lang.tr(words), "PlSystem"))
        self.revalidate()
        # A wrapped bubble only knows how tall it is once it knows how wide
        # it was laid out; the second pass measures it at that width, so
        # lines past the first are not cut off.
        self.revalidate()

    def _bubble(self, message, me, showAuthor):
        mine = message.mine(me)
        bubble = Container(BoxLayout.y())
        bubble.setUIID("PlBubbleOut" if mine else "PlBubbleIn")
        bubble.setName("bubble-" + message.clientId)
        if showAuthor and not mine:
            bubble.add(Label(self._name(message.sender), "PlBubbleAuthor"))
        if len(message.replyTo) > 0 and not message.deleted:
            quote = SpanLabel(message.replyText, "PlQuote")
            quote.setTextUIID("PlQuote")
            bubble.add(quote)
        if message.deleted:
            bubble.add(Label(lang.tr("You deleted this message") if mine else lang.tr("This message was deleted"),
                             "PlBubbleDeleted"))
        else:
            if message.media is not None:
                bubble.add(self._media(message))
            if len(message.text) > 0:
                text = SpanLabel(message.text, "PlBubbleText")
                text.setTextUIID("PlBubbleText")
                text.setName("text-" + message.clientId)
                bubble.add(text)
        meta = Container(FlowLayout(Component.RIGHT))
        stamp = ("edited  " if message.edited else "") + ui.clock(message.at)
        if message.expiresAt > 0:
            timer = Label("", "PlBubbleMeta")
            FontImage.setMaterialIcon(timer, FontImage.MATERIAL_TIMER, 2.2)
            meta.add(timer)
        meta.add(Label(stamp, "PlBubbleMeta"))
        if mine and not message.plain:
            meta.add(_tick(message))
        bubble.add(meta)
        if len(message.reactions) > 0:
            every = ""
            for emoji in message.reactions.values():
                if emoji not in every:
                    every += emoji
            if len(message.reactions) > 1:
                every += " " + str(len(message.reactions))
            reactions = Label(every, "PlReactions")
            reactions.setName("reactions-" + message.clientId)
            bubble.add(FlowLayout.encloseRight(reactions) if mine else FlowLayout.encloseIn(reactions))
        lead = Button()
        lead.addLongPressListener(lambda e: self._options(message))

        def tapped(e):
            if message.status == msg.FAILED and mine:
                messenger.retry(self._id, message)
            elif message.media is not None and not message.deleted:
                self._open(message)

        lead.addActionListener(tapped)
        bubble.add(lead)
        lead.setHidden(True)
        bubble.setLeadComponent(lead)
        line = Container(BorderLayout())
        line.add(BorderLayout.EAST if mine else BorderLayout.WEST, bubble)
        return line

    def _media(self, message):
        media = message.media
        if message.kind == msg.IMAGE or message.kind == msg.VIDEO:
            thumb = chatmedia.thumbImage(media)
            picture = Label("", "PlMediaThumb")
            if thumb is not None:
                width = min(CN.convertToPixels(55), Display.getInstance().getDisplayWidth() // 2)
                picture.setIcon(thumb.scaledWidth(width))
            else:
                FontImage.setMaterialIcon(picture, FontImage.MATERIAL_IMAGE, 12)
            if message.kind == msg.VIDEO:
                FontImage.setMaterialIcon(picture, FontImage.MATERIAL_PLAY_CIRCLE_FILLED, 12)
                picture.setText(_duration(_num(media.get("duration"))))
            return picture
        if message.kind == msg.VOICE:
            voice = Label(lang.tr("Voice message") + "  " + _duration(_num(media.get("duration"))), "PlBubbleText")
            FontImage.setMaterialIcon(voice, FontImage.MATERIAL_PLAY_ARROW, 4)
            voice.setName("voice-" + message.clientId)
            return voice
        file = Label(str(media.get("name") or ""), "PlBubbleText")
        FontImage.setMaterialIcon(file, FontImage.MATERIAL_INSERT_DRIVE_FILE, 4)
        return file

    def _name(self, username):
        row = store.conversation(self._id)
        if row is not None and row.members() is not None:
            for each in row.members():
                if each.username() == username:
                    return each.displayName()
        return username

    def _atEnd(self):
        return self._wall.getScrollY() + self._wall.getHeight() >= self._wall.getScrollDimension().getHeight() - 40

    def _scrollToEnd(self):
        def run():
            if self._wall.getComponentCount() > 0:
                self._wall.scrollComponentToVisible(self._wall.getComponentAt(self._wall.getComponentCount() - 1))

        CN.callSerially(run)

    # -------------------------------------------------------------- actions
    def _options(self, message):
        from parley.ui import newchatform
        if message.deleted and not message.mine(messenger.me()):
            return
        sheet = Dialog("", BoxLayout(BoxLayout.Y_AXIS))
        sheet.setName("messageOptions")

        def choose(then):
            def run(e):
                sheet.dispose()
                then()
            return run

        if not message.deleted and not message.plain:
            row = Container(FlowLayout(Component.CENTER))
            for i, emoji in enumerate(_REACTIONS):
                react = Button(emoji, "PlComposerTool")
                react.setName("react-" + str(i))
                react.addActionListener(choose(lambda emoji=emoji: messenger.react(self._id, message, emoji)))
                row.add(react)
            sheet.add(row)
        if not message.deleted:
            sheet.add(ui.action(FontImage.MATERIAL_REPLY, "Reply", "reply",
                                choose(lambda: self._reply(message))))
        if len(message.text) > 0:
            def copy():
                Display.getInstance().copyToClipboard(message.text)
                ui.say("Copied")

            sheet.add(ui.action(FontImage.MATERIAL_CONTENT_COPY, "Copy", "copy", choose(copy)))
        if not message.deleted and not message.plain:
            sheet.add(ui.action(FontImage.MATERIAL_FORWARD, "Forward", "forward",
                                choose(lambda: newchatform.forward(self, message))))
        if message.mine(messenger.me()) and not message.deleted and not message.plain:
            if message.kind == msg.TEXT:
                def edit():
                    self._editing = message
                    self._field.setText(message.text)
                    self._showBar("Editing", message.text)
                    self._field.startEditingAsync()

                sheet.add(ui.action(FontImage.MATERIAL_EDIT, "Edit", "edit", choose(edit)))
            sheet.add(ui.action(FontImage.MATERIAL_DELETE, "Delete for everyone", "deleteForAll",
                                choose(lambda: messenger.deleteForEveryone(self._id, message))))
        sheet.setDisposeWhenPointerOutOfBounds(True)
        sheet.showPopupDialog(self._wall)

    def _reply(self, message):
        self._replyTo = message
        self._editing = None
        self._showBar(lang.tr("You") if message.mine(messenger.me()) else self._name(message.sender),
                      store.preview(message))
        self._field.startEditingAsync()

    def _showBar(self, who, text):
        bar = self._replyBar
        bar.removeAll()
        quote = SpanLabel(who + ": " + text, "PlQuote")
        quote.setTextUIID("PlQuote")

        def cancel(e):
            if self._editing is not None:
                self._field.setText("")
            self._clearReply()

        close = ui.flat(FontImage.MATERIAL_CLOSE, "cancelReply", cancel)
        bar.add(BorderLayout.CENTER, quote).add(BorderLayout.EAST, close)
        bar.setHidden(False)
        self._sendIcon()
        self.revalidate()

    def _clearReply(self):
        self._replyTo = None
        self._editing = None
        self._replyBar.removeAll()
        self._replyBar.setHidden(True)
        self._sendIcon()
        self.revalidate()

    def _attach(self, source):
        sheet = Dialog("", BoxLayout(BoxLayout.Y_AXIS))

        def camera(e):
            sheet.dispose()

            def got(picked):
                if picked is not None and picked.getSource() is not None:
                    self._upload(str(picked.getSource()), "image/jpeg", msg.IMAGE, "photo.jpg", 0)

            Capture.capturePhoto(got)

        def gallery(e):
            sheet.dispose()

            def got(picked):
                if picked is None or picked.getSource() is None:
                    return
                path = str(picked.getSource())
                video = _isVideo(path)
                self._upload(path, "video/mp4" if video else "image/jpeg", msg.VIDEO if video else msg.IMAGE,
                             "video.mp4" if video else "photo.jpg", 0)

            Display.getInstance().openGallery(got, Display.GALLERY_ALL)

        def record(e):
            sheet.dispose()

            def got(picked):
                if picked is not None and picked.getSource() is not None:
                    self._upload(str(picked.getSource()), "video/mp4", msg.VIDEO, "video.mp4", 0)

            Capture.captureVideo(None, got)

        sheet.add(ui.action(FontImage.MATERIAL_PHOTO_CAMERA, "Camera", "camera", camera))
        sheet.add(ui.action(FontImage.MATERIAL_PHOTO_LIBRARY, "Photo or video", "gallery", gallery))
        sheet.add(ui.action(FontImage.MATERIAL_VIDEOCAM, "Record a video", "recordVideo", record))
        sheet.setDisposeWhenPointerOutOfBounds(True)
        sheet.showPopupDialog(source)

    def _upload(self, path, mime, kind, name, duration):
        sending = Label(lang.tr("Encrypting and sending..."), "PlSystem")
        self._wall.add(sending)
        self.revalidate()
        self._scrollToEnd()

        def done(media):
            self._wall.removeComponent(sending)
            messenger.sendMedia(self._id, kind, media, "")
            row = store.conversation(self._id)
            telemetry.messageSent(kind, row is not None and row.kind() != "DIRECT")

        def failed(status, message):
            self._wall.removeComponent(sending)
            ui.fail(status, message)
            self.revalidate()

        chatmedia.upload(path, mime, name, duration, done, failed)

    def _open(self, message):
        if message.kind == msg.IMAGE:
            mediaviewer.image(self, message.media)
        elif message.kind == msg.VIDEO:
            mediaviewer.video(self, message.media)
        elif message.kind == msg.VOICE:
            mediaviewer.voice(message.media)
        else:
            chatmedia.file(message.media, lambda path: Display.getInstance().execute(path), ui.fail)

    # ---------------------------------------------------------- voice notes
    def _startRecording(self):
        try:
            fs = FileSystemStorage.getInstance()
            home = fs.getAppHomePath() + "parley-open/"
            if not fs.exists(home):
                fs.mkdir(home)
            self._recording = home + "voice-" + str(_now()) + ".m4a"
            self._recorder = MediaManager.createMediaRecorder(
                MediaRecorderBuilder().path(self._recording).mimeType(_recordingMime()))
            self._recorder.play()
            self._recordingStarted = _now()
        except (OSError, RuntimeError):
            self._recording = None
            ui.say("Could not start recording")
            return
        self._replyBar.removeAll()
        clock = Label(lang.tr("Recording") + " 0:00", "PlTyping")
        clock.setName("recording")
        cancel = ui.flat(FontImage.MATERIAL_DELETE, "cancelRecording", lambda e: self._stopRecording(False))
        self._replyBar.add(BorderLayout.CENTER, clock).add(BorderLayout.EAST, cancel)
        self._replyBar.setHidden(False)
        self._sendIcon()
        self.revalidate()

        def tick():
            CN.callSerially(lambda: clock.setText(lang.tr("Recording") + " "
                                                  + _duration(_now() - self._recordingStarted)))

        self._recordingClock = CN.setInterval(500, tick)

    def _stopRecording(self, keep):
        if self._recorder is None:
            return
        if self._recordingClock is not None:
            self._recordingClock.cancel()
            self._recordingClock = None
        path = self._recording
        length = _now() - self._recordingStarted
        try:
            self._recorder.pause()
            self._recorder.cleanup()
        except RuntimeError:
            # Nothing more to stop.
            pass
        self._recorder = None
        self._recording = None
        self._clearReply()
        if keep and length > 700:
            self._upload(path, _recordingMime(), msg.VOICE, "voice.m4a", length)
        else:
            FileSystemStorage.getInstance().delete(path)


def _num(value):
    if isinstance(value, (int, float)):
        return int(value)
    return 0


def _isBot(row):
    return row is not None and row.bridge() == "BOT"


def _network(row):
    bridge = "" if row is None or row.bridge() is None else row.bridge()
    if bridge == "WHATSAPP":
        return "WhatsApp"
    if bridge == "TELEGRAM":
        return "Telegram"
    return "another network"


def _canPost(row):
    if row is None:
        return True
    adminsOnly = row.adminsOnly() or row.kind() == "CHANNEL"
    return not adminsOnly or row.myRole() == "OWNER" or row.myRole() == "ADMIN"


def _tick(message):
    if message.status == msg.READ:
        uiid = "PlTickRead"
    elif message.status == msg.FAILED:
        uiid = "PlTickFailed"
    else:
        uiid = "PlTick"
    tick = Label("", uiid)
    if message.status == msg.SENDING:
        icon = FontImage.MATERIAL_SCHEDULE
    elif message.status == msg.SENT:
        icon = FontImage.MATERIAL_DONE
    elif message.status == msg.FAILED:
        icon = FontImage.MATERIAL_ERROR_OUTLINE
    else:
        icon = FontImage.MATERIAL_DONE_ALL
    FontImage.setMaterialIcon(tick, icon, 2.6)
    tick.setName("tick-" + message.clientId + "-" + str(message.status))
    return tick


def _duration(millis):
    seconds = max(0, millis // 1000)
    return str(seconds // 60) + ":" + ("0" if seconds % 60 < 10 else "") + str(seconds % 60)


# Matched by hand without folding case: see CLAUDE.md on toLowerCase.
def _isVideo(path):
    for ending in (".mp4", ".mov", ".m4v", ".3gp", ".webm"):
        if len(path) >= len(ending) and path[len(path) - len(ending):].casefold() == ending:
            return True
    return False


def _recordingMime():
    types = MediaManager.getAvailableRecordingMimeTypes()
    if types is not None:
        for each in types:
            if "aac" in each or "mp4" in each:
                return each
        if len(types) > 0:
            return types[0]
    return "audio/aac"
