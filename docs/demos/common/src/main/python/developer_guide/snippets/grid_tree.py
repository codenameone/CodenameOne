# Python twin of grid-tree.
from java.com.codename1.ui.table import TreeTableModel
from java.java.util import Vector


# tag::grid-tree[]
class Item:
    # A folder or a file: what the tree model below shows.
    def __init__(self, name, size, kind, children=None):
        self.name = name
        self.size = size
        self.kind = kind
        self.children = children


def file_item(name, size, kind):
    return Item(name, size, kind, None)


def folder(name, *children):
    total = 0
    for c in children:
        total += c.size
    return Item(name, total, "Folder", list(children))


class Files(TreeTableModel):
    # The tree model: the grid asks it for a node's children only when the
    # node first opens.
    def __init__(self, roots):
        super().__init__()
        self.roots = roots

    def getChildren(self, parent):
        items = self.roots if parent is None else parent.children
        v = Vector()
        if items is not None:
            for i in items:
                v.addElement(i)
        return v

    def isLeaf(self, node):
        return node.children is None

    def getColumnCount(self):
        return 3

    def getColumnName(self, column):
        return "Name" if column == 0 else ("Kind" if column == 1 else "Size (KB)")

    def getValueAt(self, node, column):
        if column == 0:
            return node.name
        return node.kind if column == 1 else node.size

    def isCellEditable(self, node, column):
        return False

    def setValueAt(self, node, column, value):
        pass
# end::grid-tree[]
