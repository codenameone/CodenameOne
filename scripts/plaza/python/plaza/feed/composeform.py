"""Writing a post: the fields the network's post type has, pictures from the
gallery or the camera, a video, a group and who may see it."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.ui import Button, CN, Container, Display, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.util import Base64
from java.com.codenameone.examples.plaza.api import MediaUploadDto, NewPostDto
from java.java.io import IOException

from plaza.feed import network, postcache
from plaza.net import api
from plaza.ui import photos, ui

_LARGEST_VIDEO = 20 * 1024 * 1024


class ComposeForm:
    def __init__(self, previous, posted):
        self._previous = previous
        self._posted = posted
        self._fields = Container(BoxLayout.y())
        self._types = list(network.postable())
        self._images = []
        self._pictures = []
        self._groupIds = []
        self._groupNames = []
        self._title = None
        self._text = None
        self._link = None
        self._tags = None
        self._counter = None
        self._video = None
        self._group = ""
        self._form = ui.form("New post", "Compose")
        ui.back(self._form, previous)
        self._visibility = network.get().defaultVisibility()
        self._type = self._types[0]
        page = ui.page()
        if len(self._types) > 1:
            labels = [t.name() for t in self._types]
            values = [t.id() for t in self._types]
            page.add(ui.choice("type", labels, values, self._type.id(), self._typed, min(3, len(labels))))
        page.add(self._fields)
        page.add(ui.primary("Post", "publish", lambda e: self._publish()))
        self._form.add(BorderLayout.CENTER, page)
        self._build()

    def _typed(self, value):
        self._type = network.type(value)
        del self._images[:]
        del self._pictures[:]
        self._video = None
        self._build()

    def _build(self):
        t = self._type
        fields = self._fields
        fields.removeAll()
        self._title = None
        self._text = None
        self._link = None
        self._tags = None
        self._counter = None
        if t.title():
            self._title = ui.field(fields, "Title", "title", "")
        if t.text():
            fields.add(ui.label("Text", "PzLabel"))
            text = TextArea("", 4, 40)
            text.setUIID("PzField")
            text.setName("text")
            text.setGrowByContent(True)
            counter = ui.label("0 / " + str(t.textMax()), "PzMuted")
            counter.setShouldLocalize(False)
            counter.setName("counter")
            text.addDataChangedListener(lambda kind, index: counter.setText(str(len(text.getText())) + " / "
                                                                           + str(t.textMax())))
            fields.add(text).add(counter)
            self._text = text
            self._counter = counter
        if t.link():
            self._link = ui.field(fields, "Link", "link", "https://")
        if t.tags():
            self._tags = ui.field(fields, "Tags", "tags", "photo travel")
        if t.images() > 0:
            fields.add(ui.label("Picture" if t.images() == 1 else "Pictures", "PzLabel"))
            fields.add(self._strip())
        if t.video():
            fields.add(ui.label("Video", "PzLabel"))
            fields.add(ui.secondary("Choose a video" if self._video is None else "Video chosen", "pick-video",
                                    lambda e: self._chooseVideo()))
        if network.get().groups() and self._groupIds:
            fields.add(self._groupChoice())
        if network.get().visibilityChoice() and network.graph():
            fields.add(ui.label("Who can see it", "PzLabel"))
            second = "FRIENDS" if "FRIEND" == network.get().relationship() else "FOLLOWERS"
            fields.add(ui.choice("visibility", ["Everyone", "Friends" if "FRIENDS" == second else "Followers"],
                                 ["PUBLIC", second], self._visibility, self._seen))
        self._form.revalidate()

    def _seen(self, value):
        self._visibility = value

    def _strip(self):
        strip = Container(FlowLayout())
        strip.setName("pictures")
        for i in range(len(self._pictures)):
            picture = self._pictures[i]
            thumb = Button(picture.scaledWidth(CN.convertToPixels(18.0)), "PzGridCell")
            thumb.setName("picture-" + str(i))
            thumb.addActionListener(lambda e, i=i: self._drop(i))
            strip.add(thumb)
        if len(self._pictures) < self._type.images():
            strip.add(ui.secondary("Gallery", "add-gallery", lambda e: photos.gallery(self._added)))
            strip.add(ui.secondary("Camera", "add-camera", lambda e: photos.camera(self._added)))
        return strip

    def _drop(self, at):
        del self._pictures[at]
        del self._images[at]
        self._build()

    def _added(self, jpeg, picture):
        if jpeg is None or len(self._pictures) >= self._type.images():
            return
        self._images.append(jpeg)
        self._pictures.append(picture)
        self._build()

    def _chooseVideo(self):
        def chosen(e):
            if e is None or not isinstance(e.getSource(), str):
                return
            path = e.getSource()
            try:
                stream = FileSystemStorage.getInstance().openInputStream(path)
                data = Util.readInputStream(stream)
                Util.cleanup(stream)
                if len(data) > _LARGEST_VIDEO:
                    ui.say("That video is too large")
                    return
                self._video = data
                self._build()
            except IOException:
                ui.say("That video could not be read")

        Display.getInstance().openGallery(chosen, CN.GALLERY_VIDEO)

    def loadGroups(self):
        def found(groups):
            mine = [g for g in groups if g.joined()]
            for g in mine:
                self._groupIds.append(g.id())
            self._groupNames = ["No " + network.get().groupNoun()] + [g.name() for g in mine]
            self._build()

        api.social().groups(Net.to(found, lambda status, message: None))

    def _groupChoice(self):
        box = Container(BoxLayout.y())
        box.add(ui.label(network.groupName(), "PzLabel"))
        values = [""] + list(self._groupIds)
        box.add(ui.choice("group", self._groupNames, values, self._group, self._grouped, 2))
        return box

    def _grouped(self, value):
        self._group = value

    def _publish(self):
        t = self._type
        body = "" if self._text is None else self._text.getText().strip()
        head = _value(self._title)
        address = _value(self._link)
        if t.requireMedia() and not self._images and self._video is None:
            ui.say("This needs a picture or a video")
            return
        if len(body) > t.textMax():
            ui.say("The text is too long")
            return
        if len(body) == 0 and len(head) == 0 and len(address) == 0 and not self._images and self._video is None:
            ui.say("Write something first")
            return
        lower = address.lower()
        if len(address) > 0 and not lower.startswith("http://") and not lower.startswith("https://"):
            ui.say("The link must be a web address")
            return
        draft = NewPostDto(t.id(), head, body, address, self._tagList(), [], self._group, self._visibility, "")
        self._upload(0, [], draft)

    def _tagList(self):
        out = []
        raw = _value(self._tags)
        current = []
        for i in range(len(raw) + 1):
            c = raw[i] if i < len(raw) else " "
            if c == " " or c == "," or c == "\n":
                if current:
                    out.append("".join(current))
                    current = []
            elif c != "#":
                current.append(c)
        return out

    def _upload(self, index, made, draft):
        total = len(self._images) + (0 if self._video is None else 1)
        if index >= total:
            def published(post):
                postcache.put(post)
                if self._posted is not None:
                    self._posted()
                self._previous.showBack()

            api.post().publish(NewPostDto(draft.type(), draft.title(), draft.text(), draft.link(), draft.tags(),
                                          made, draft.group(), draft.visibility(), ""), Net.to(published, ui.fail))
            return
        if index < len(self._images):
            picture = self._pictures[index]
            media = MediaUploadDto("image/jpeg", Base64.encodeNoNewline(self._images[index]),
                                   picture.getWidth(), picture.getHeight())
        else:
            media = MediaUploadDto("video/mp4", Base64.encodeNoNewline(self._video), 0, 0)

        def stored(item):
            made.append(item.id())
            self._upload(index + 1, made, draft)

        api.post().upload(media, Net.to(stored, ui.fail))


def _value(field):
    return "" if field is None else field.getText().strip()


def show(previous, posted):
    if not network.postable():
        return
    screen = ComposeForm(previous, posted)
    screen._form.show()
    if network.get().groups():
        screen.loadGroups()
