# Python twin of grid-tree-use.
from java.com.codename1.ui.table import DataGrid
from java.com.codename1.ui.table import TreeTableModel
from java.java.util import Vector


# The tree model of grid-tree, here so this twin stands alone.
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


# The project tree the sample shows, as the Java snippet builds it.
def project():
    return [
        folder("src",
               folder("main",
                      file_item("App.java", 14, "Java"),
                      file_item("Orders.java", 22, "Java"),
                      file_item("Grid.java", 31, "Java")),
               folder("test", file_item("OrdersTest.java", 9, "Java"))),
        folder("css", file_item("theme.css", 6, "CSS")),
        folder("images", file_item("logo.png", 48, "Image"), file_item("splash.png", 212, "Image")),
        file_item("README.md", 3, "Text"),
        file_item("pom.xml", 5, "XML"),
    ]


# tag::grid-tree-use[]
def tree():
    grid = DataGrid(Files(project()))
    grid.getColumn(0).setFlex(1)
    grid.getColumn(2).setWidthMM(18)
# end::grid-tree-use[]
