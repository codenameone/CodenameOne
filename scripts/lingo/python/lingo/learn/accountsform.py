"""The admin's list of accounts, and the roles of each. Registering makes a
learner; this is where a teacher is made a creator. The server checks every
change again: a non-admin who calls ``/api/admin`` is refused, whatever the
app shows."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.lingo.api import AccountChangeDto

from lingo.net import api, session
from lingo.ui import lang, ui


def show(previous):
    f = ui.form(lang.tr("Accounts"), "Accounts")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.setName("accounts")
    page.add(Skeleton(4, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()
    _load(f, page, previous)


def _load(f, page, previous):
    def opener(u):
        return lambda e: _account(f, u, lambda: show(previous))

    def loaded(users):
        page.removeAll()
        found = Container(BoxLayout.y())
        found.setUIID("LnBlock")
        for u in users:
            row = ui.row(FontImage.MATERIAL_VIDEO_CAMERA_FRONT if u.creator() else FontImage.MATERIAL_PERSON,
                         u.displayName(), u.username() + ui.DOT + _roles(u),
                         ui.badge(lang.tr("Suspended"), "LnDraftTag") if u.suspended() else None)
            found.add(ui.tap(row, "account-" + u.username(), opener(u)))
        page.add(found)
        page.revalidate()

    api.admin().accounts(Net.to(loaded, ui.failed(page, lambda: _load(f, page, previous))))


def _account(accounts, u, reload):
    f = ui.form(u.displayName(), "Account")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, accounts)
    page = ui.page()
    page.add(ui.person(u.displayName(), u.username(), None))
    r = [u.learner(), u.creator(), u.admin(), u.suspended()]
    me = session.user()
    self_ = me is not None and me.username() == u.username()

    def setter(i):
        def put(on):
            r[i] = on

        return put

    ui.section(page, "Roles")
    roles = Container(BoxLayout.y())
    roles.setUIID("LnBlock")
    roles.add(ui.row(FontImage.MATERIAL_SCHOOL, lang.tr("Learner"), lang.tr("Takes courses and practises with the tutor"),
                     ui.toggle("role-learner", r[0], setter(0))))
    roles.add(ui.row(FontImage.MATERIAL_VIDEO_CAMERA_FRONT, lang.tr("Creator"),
                     lang.tr("Publishes courses and holds live classes"), ui.toggle("role-creator", r[1], setter(1))))
    if not self_:
        # Your own admin role and your own account stay as they are; the
        # server refuses both changes anyway.
        roles.add(ui.row(FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, lang.tr("Admin"),
                         lang.tr("Grants roles to other accounts"), ui.toggle("role-admin", r[2], setter(2))))
        roles.add(ui.row(FontImage.MATERIAL_BLOCK, lang.tr("Suspended"), lang.tr("Cannot sign in"),
                         ui.toggle("role-suspended", r[3], setter(3))))
    page.add(roles)

    def saved(changed):
        ui.say(lang.tr("{0} saved", changed.displayName()))
        reload()

    page.add(ui.primary("Save", "saveAccount", lambda e: api.admin().changeAccount(
        AccountChangeDto(u.username(), r[0], r[1], r[2], r[3]), Net.to(saved, ui.fail))))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _roles(u):
    out = []
    if u.learner():
        out.append(lang.tr("Learner"))
    if u.creator():
        out.append(lang.tr("Creator"))
    if u.admin():
        out.append(lang.tr("Admin"))
    return ", ".join(out)
