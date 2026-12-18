"""What the learner bought, and Lingo Pro."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui

# Pro, a month.
PRO_CENTS = 999


def show(previous):
    f = ui.form(lang.tr("Purchases"), "Wallet")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.setName("wallet")
    page.add(Skeleton(4, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()

    def loaded(wallet):
        page.removeAll()
        if len(wallet.receipts()) == 0:
            page.add(ui.empty(FontImage.MATERIAL_RECEIPT_LONG, lang.tr("Nothing bought yet"),
                              lang.tr("Paid courses, live classes and tips show up here.")))
        found = Container(BoxLayout.y())
        found.setUIID("LnBlock")
        for r in wallet.receipts():
            found.add(ui.row(_icon(r.kind()), r.description(), ui.day(r.createdAt()),
                             Label(kit.money(r.amountCents()), "LnLeaderXp")))
        if found.getComponentCount() > 0:
            page.add(found)
        page.revalidate()

    api.community().wallet(Net.to(loaded, ui.failed(page, None)))


def pro(previous):
    from lingo.learn import checkout, learnhome
    f = ui.form(lang.tr("Lingo Pro"), "Pro")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setUIID("LnCanvas")
    page.add(ui.text(lang.tr("Practise without limits"), "LnScreenTitle"))
    page.add(ui.text(lang.tr("Lingo is free. Pro pays for the creators and the servers, and gives you more."),
                     "LnScreenText"))
    member = learnhome.stats is not None and learnhome.stats.pro()
    page.add(_plan(lang.tr("Free"), kit.money(0), False,
                   ["Every AI course", "On-device AI tutor", "Signed certificates", "One streak freeze"]))
    page.add(_plan("Pro", kit.money(PRO_CENTS) + lang.tr(" / month"), True,
                   ["Everything in Free", "Cloud AI tutor on any phone", "Three streak freezes a week",
                    "10% off live classes", "Support the creators you learn from"]))
    f.add(BorderLayout.CENTER, page)
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)
    if member:
        foot.add(kit.pill(FontImage.MATERIAL_VERIFIED, lang.tr("You're a Pro member. Thank you!"), "LnVerified"))
    else:
        foot.add(ui.primary(lang.tr("Go Pro for {0}", kit.money(PRO_CENTS)), "go-pro",
                            lambda e: checkout.show("pro", "pro", PRO_CENTS, "Lingo Pro",
                                                    lang.tr("Monthly, cancel any time"),
                                                    lambda r: learnhome.showTab(learnhome.ME))))
    f.add(BorderLayout.SOUTH, foot)
    f.show()


def _plan(name, price, isPro, ticks):
    card = Container(BoxLayout.y())
    card.setUIID("LnPlanPro" if isPro else "LnPlan")
    card.add(Label(name, "LnStepTitle"))
    card.add(Label(price, "LnPlanPrice"))
    for t in ticks:
        card.add(kit.pill(FontImage.MATERIAL_CHECK, lang.tr(t), "LnTick"))
    return card


def _icon(kind):
    if kind == "live":
        return FontImage.MATERIAL_SENSORS
    if kind == "tip":
        return FontImage.MATERIAL_VOLUNTEER_ACTIVISM
    if kind == "pro":
        return FontImage.MATERIAL_WORKSPACE_PREMIUM
    return FontImage.MATERIAL_SCHOOL
