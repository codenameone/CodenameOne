"""An editable list of conditions on players ("days away at least 7 and
purchases equals 0"), shared by the query tab and the pipelines."""
from java.com.codename1.ui import FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui import Container
from java.com.codenameone.examples.skirmish.api import ConditionDto

from skirmish.admin import desk

FIELDS = ["daysAway", "daysSinceJoin", "trophies", "battles", "wins", "gems", "coins", "purchases", "friends"]
FIELD_NAMES = ["Days away", "Days since joining", "Trophies", "Battles", "Wins", "Gems", "Coins", "Purchases",
               "Friends invited"]
FIELD_WORDS = ["days away", "days since joining", "trophies", "battles", "wins", "gems", "coins", "purchases",
               "friends invited"]
OPS = [">=", "<=", "=", ">", "<", "!="]
OP_NAMES = ["at least", "at most", "equals", "more than", "less than", "is not"]
MAX = 6


def index(all, s):
    return all.index(s) if s in all else 0


def describe(conditions):
    parts = [FIELD_WORDS[index(FIELDS, c.field())] + " " + OP_NAMES[index(OPS, c.op())] + " " + str(c.value())
             for c in conditions]
    return " and ".join(parts) if parts else "every player"


class Conditions:
    def __init__(self, name, start):
        self._name = name
        self._lines = [] if start is None else list(start)
        self._box = Container(BoxLayout.y())
        self._box.setName(name)
        self._build()

    def component(self):
        return self._box

    def value(self):
        return list(self._lines)

    def _build(self):
        box = self._box
        box.removeAll()
        for i in range(len(self._lines)):
            box.add(self._line(i))
        if len(self._lines) < MAX:
            def add(e):
                self._lines.append(ConditionDto("daysAway", ">=", 7))
                self._build()

            b = desk.button("Add condition", self._name + "-add", add)
            FontImage.setMaterialIcon(b, FontImage.MATERIAL_ADD)
            box.add(desk.actions(b))
        if box.getComponentForm() is not None:
            box.getComponentForm().revalidate()

    def _line(self, i):
        c = self._lines[i]
        n = self._name
        field = desk.choice(n + "-field-" + str(i), FIELD_NAMES, index(FIELDS, c.field()),
                            lambda v: self._set(i, FIELDS[v], None, None))
        op = desk.choice(n + "-op-" + str(i), OP_NAMES, index(OPS, c.op()), lambda v: self._set(i, None, OPS[v], None))
        value = desk.number(n + "-value-" + str(i), c.value(), lambda v: self._set(i, None, None, v))
        if desk.wide():
            fields = GridLayout.encloseIn(3, field, op, value)
        else:
            fields = BoxLayout.encloseY(field, GridLayout.encloseIn(2, op, value))

        def remove(e):
            del self._lines[i]
            self._build()

        rm = desk.button("", n + "-remove-" + str(i), remove)
        FontImage.setMaterialIcon(rm, FontImage.MATERIAL_CLOSE)
        row = Container(BorderLayout())
        row.setUIID("DeskConditionRow")
        joint = Label("Where" if i == 0 else "and", "DeskLabel")
        joint.setPreferredW(Label("Where", "DeskLabel").getPreferredW())
        row.add(BorderLayout.WEST, joint)
        row.add(BorderLayout.CENTER, fields).add(BorderLayout.EAST, rm)
        return row

    def _set(self, i, field, op, value):
        c = self._lines[i]
        self._lines[i] = ConditionDto(c.field() if field is None else field, c.op() if op is None else op,
                                      c.value() if value is None else value)
