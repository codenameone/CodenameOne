"""A course's questions and answers: learners ask, the creator and other
learners answer. One level of replies -- an answer to an answer joins the
question's thread."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Button, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import Style
from java.com.codenameone.examples.lingo.api import CommentDraftDto

from lingo.net import api
from lingo.ui import lang, ui


def show(course, previous):
    f = ui.form(lang.tr("Questions"), "Qa")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    found = Container(BoxLayout.y())
    found.setScrollableY(True)
    found.setScrollVisible(False)
    found.setUIID("LnCanvas")
    found.setName("comments")
    f.add(BorderLayout.CENTER, found)
    replyTo = [None]
    replying = Label("", "LnCourseMeta")
    compose = Container(BorderLayout())
    compose.setUIID("LnLessonFoot")
    compose.setSafeArea(True)
    field = TextField("", lang.tr("Ask a question"))
    field.setUIID("LnTypeField")
    field.setName("comment")
    send = Button("", "LnMic")
    send.setName("post")
    send.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
    send.getAllStyles().setPadding(3, 3, 3, 3)
    send.getAllStyles().setMargin(0, 0, 4, 0)
    FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND, 4.0)
    compose.add(BorderLayout.NORTH, replying)
    compose.add(BorderLayout.CENTER, field)
    compose.add(BorderLayout.EAST, BorderLayout.centerAbsolute(send))
    f.add(BorderLayout.SOUTH, compose)

    def answering(c):
        def start():
            replyTo[0] = c.id()
            replying.setText(lang.tr("Replying to {0}", c.authorName()))
            field.setHint(lang.tr("Write an answer"))
            field.startEditingAsync()
            f.revalidate()

        return start

    def loaded(comments):
        found.removeAll()
        if len(comments) == 0:
            found.add(ui.empty(FontImage.MATERIAL_FORUM, lang.tr("No questions yet"),
                               lang.tr("Be the first to ask {0}.", course.creatorName())))
        for c in comments:
            if not c.parentId():
                found.add(_comment(c, False, answering(c)))
                for r in comments:
                    if c.id() == r.parentId():
                        found.add(_comment(r, True, None))
        f.revalidate()

    def load():
        api.community().comments(course.id(), Net.to(loaded, ui.failed(found, load)))

    def saved(c):
        field.setText("")
        replyTo[0] = None
        replying.setText("")
        field.setHint(lang.tr("Ask a question"))
        load()

    def post(e):
        text = field.getText().strip()
        if not text:
            return
        api.community().comment(course.id(), CommentDraftDto(text, replyTo[0]), Net.to(saved, ui.fail))

    send.addActionListener(post)
    field.setDoneListener(post)
    found.add(Skeleton(4, "LnSkeleton"))
    f.show()
    load()


def _comment(c, reply, onReply):
    box = Container(BoxLayout.y())
    box.setUIID("LnReply" if reply else "LnComment")
    box.setName("comment-" + c.id())
    who = Container(BoxLayout.x())
    who.add(Label(c.authorName(), "LnCommentWho"))
    if c.creator():
        who.add(Label(lang.tr("Creator"), "LnCreatorTag"))
    who.add(Label(ui.DOT + ui.when(c.createdAt()), "LnStepMeta"))
    box.add(who)
    box.add(ui.text(c.text(), "LnCommentText"))
    if onReply is not None:
        box.add(BorderLayout.west(ui.link(lang.tr("Reply"), "reply-" + c.id(), lambda e: onReply())))
    return box
