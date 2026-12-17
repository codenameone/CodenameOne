# Python twin of the-components-of-codename-one-java-184.
from java.com.codename1.ui.tree import TreeModel
from java.com.codename1.xml import Element
from java.java.util import Vector


# tag::the-components-of-codename-one-java-184[]
class XMLTreeModel(TreeModel):
    # Walks a parsed XML document as a tree: the document element is the single
    # root, and a node's children are the element's children.
    def __init__(self, e):
        super().__init__()
        self.root = e

    def getChildren(self, parent):
        if parent is None:
            c = Vector()
            c.addElement(self.root)
            return c
        result = Vector()
        e = parent
        for i in range(e.getNumChildren()):
            result.addElement(e.getChildAt(i))
        return result

    def isLeaf(self, node):
        e = node
        return e.getNumChildren() == 0
# end::the-components-of-codename-one-java-184[]
