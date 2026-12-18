# Python twin of io-java-095.
from java.com.codename1.io import FileSystemStorage, Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.tree import Tree, TreeModel
from java.java.io import IOException
from java.java.util import Vector


# tag::io-java-095[]
class FileTreeModel(TreeModel):
    def __init__(self):
        super().__init__()

    def getChildren(self, parent):
        fs = FileSystemStorage.getInstance()
        if parent is None:
            v = Vector()
            for s in fs.getRoots():
                v.addElement(s)
            return v
        try:
            files = fs.listFiles(parent)
        except IOException as err:
            Log.e(err)
            files = None
        if files is None:
            # the directory went away or cannot be read
            files = []
        sep = str(fs.getFileSystemSeparator())
        v = Vector()
        for s in files:
            v.addElement(parent + sep + s)
        return v

    def isLeaf(self, node):
        return not FileSystemStorage.getInstance().isDirectory(node)


class FileTree(Tree):
    def childToDisplayLabel(self, child):
        n = child
        # the paths above are built with the platform separator, which is
        # a backslash on Windows
        sep = FileSystemStorage.getInstance().getFileSystemSeparator()
        # roots arrive with a trailing separator
        while n.length() > 1 and n.charAt(n.length() - 1) == sep:
            n = n.substring(0, n.length() - 1)
        pos = n.lastIndexOf(sep)
        if pos < 0 or pos == n.length() - 1:
            return n  # a bare root has no basename to show
        return n.substring(pos + 1)


def snippet():
    hi = Form("FileSystemTree", BorderLayout())
    t = FileTree(FileTreeModel())
    hi.add(BorderLayout.CENTER, t)
    hi.show()
# end::io-java-095[]
