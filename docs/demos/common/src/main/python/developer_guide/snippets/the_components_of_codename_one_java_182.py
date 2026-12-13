# Python twin of the-components-of-codename-one-java-182.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.tree import Tree, TreeModel
from java.java.util import Vector


class StringArrayTreeModel(TreeModel):
    def __init__(self):
        super().__init__()
        self.arr = [
            ["Colors", "Letters", "Numbers"],
            ["Red", "Green", "Blue"],
            ["A", "B", "C"],
            ["1", "2", "3"],
        ]

    def getChildren(self, parent):
        v = Vector()
        if parent is None:
            for x in self.arr[0]:
                v.addElement(x)
            return v
        for i in range(len(self.arr[0])):
            if parent == self.arr[0][i] and len(self.arr) > i + 1 and self.arr[i + 1] is not None:
                for x in self.arr[i + 1]:
                    v.addElement(x)
        return v

    def isLeaf(self, node):
        v = self.getChildren(node)
        return v is None or v.size() == 0


def snippet():
    # tag::the-components-of-codename-one-java-182[]
    dt = Tree(StringArrayTreeModel())
    hi = Form("Tree", BorderLayout())
    hi.add(BorderLayout.CENTER, dt)
    hi.show()
    # end::the-components-of-codename-one-java-182[]
