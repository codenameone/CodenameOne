# Python twin of the-components-of-codename-one-java-183.
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.tree import Tree
from java.com.codename1.xml import Element, XMLParser
from java.java.io import IOException, StringReader
from java.java.util import Vector
from java.com.codename1.ui.tree import TreeModel


class XMLTreeModel(TreeModel):
    # as in the-components-of-codename-one-java-184
    def __init__(self, e):
        super().__init__()
        self.root = e

    def getChildren(self, parent):
        if parent is None:
            c = Vector()
            c.addElement(self.root)
            return c
        result = Vector()
        for i in range(parent.getNumChildren()):
            result.addElement(parent.getChildAt(i))
        return result

    def isLeaf(self, node):
        return node.getNumChildren() == 0


# tag::the-components-of-codename-one-java-183[]
class XmlTree(Tree):
    def childToDisplayLabel(self, child):
        if isinstance(child, Element):
            # getTagName() throws for the elements that carry text
            if child.isTextElement():
                return child.getText()
            return child.getTagName()
        return str(child)


def snippet():
    hi = Form("XML Tree", BorderLayout())
    # Parsed inline so the sample runs as it stands; in an application this
    # would come from the network or from a packaged resource.
    xml = ("<project name=\"demo\">"
           + "<target name=\"compile\"><javac srcdir=\"src\"/></target>"
           + "<target name=\"jar\"><zip destfile=\"demo.jar\"/></target>"
           + "</project>")
    r = StringReader(xml)
    try:
        e = XMLParser().parse(r)
        tree = XmlTree(XMLTreeModel(e))
        hi.add(BorderLayout.CENTER, tree)
    except IOException as err:
        Log.e(err)
    finally:
        r.close()
    hi.show()
# end::the-components-of-codename-one-java-183[]
