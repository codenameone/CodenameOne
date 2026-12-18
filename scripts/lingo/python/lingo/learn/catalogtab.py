"""Every published course, AI-led and community-made, filtered by a row of
chips."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Button, Container, FontImage, Label
from java.com.codename1.ui.layouts import BoxLayout, GridLayout
from java.com.codename1.ui.plaf import Style

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui

_FILTERS = ["all", "mine", "ai", "community"]
_NAMES = ["All", "My courses", "AI tutor", "Community"]
_filter = "all"


def build(home):
    from lingo.learn import courseform, learnhome
    page = Container(BoxLayout.y())
    page.setUIID("LnCanvas")
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setSafeArea(True)
    page.setName("catalog")
    page.add(Label(lang.tr("Courses"), "LnScreenTitle"))
    page.add(ui.text(lang.tr("Practise with the AI tutor, or learn from people who teach."), "LnScreenText"))
    chips = Container(BoxLayout.x())
    chips.setUIID("LnScrollX")
    chips.setScrollableX(True)
    chips.setScrollVisible(False)
    page.add(chips)
    grid = Container(GridLayout(2))
    grid.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
    grid.getAllStyles().setPadding(0, 8, 3, 3)
    page.add(grid)
    grid.add(Skeleton(2, "LnSkeleton"))

    def picker(f):
        def picked(e):
            global _filter
            _filter = f
            show()

        return picked

    def opener(id):
        return lambda: courseform.show(id, home)

    def show():
        chips.removeAll()
        for i in range(len(_FILTERS)):
            f = _FILTERS[i]
            chip = Button(lang.tr(_NAMES[i]), "LnKindTag" if f == _filter else "LnEngine")
            chip.setName("filter-" + f)
            chip.addActionListener(picker(f))
            chips.add(chip)
        grid.removeAll()
        count = 0
        for c in learnhome.courses:
            if _matches(c):
                grid.add(kit.courseCard(c, 0.0, opener(c.id())))
                count += 1
        if count == 0:
            grid.setLayout(BoxLayout.y())
            grid.add(ui.empty(FontImage.MATERIAL_SCHOOL, lang.tr("Nothing here yet"),
                              lang.tr("Enrol in a course and it shows up here.")))
        else:
            grid.setLayout(GridLayout(2))
        page.revalidate()

    def loaded(found):
        learnhome.courses = found
        show()

    api.learn().courses(Net.to(loaded, ui.failed(grid, None)))
    return page


def _matches(c):
    if _filter == "mine":
        return c.enrolled() or c.owned()
    if _filter == "ai":
        return c.kind() == "ai"
    if _filter == "community":
        return c.kind() != "ai"
    return True
