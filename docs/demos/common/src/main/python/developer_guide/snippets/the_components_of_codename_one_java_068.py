# Python twin of the-components-of-codename-one-java-068.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DefaultTableModel, Table


class CellModel(DefaultTableModel):
    def __init__(self):
        super().__init__(["Col 1", "Col 2", "Col 3"], [
            ["Row 1", "Row A", "Row X"],
            ["Row 2", "Row B", "Row Y"],
            ["Row 3", "Row C", "Row Z"],
            ["Row 4", "Row D", "Row K"],
        ])

    def isCellEditable(self, row, col):
        return col != 0


def snippet():
    # tag::the-components-of-codename-one-java-068[]
    hi = Form("Table", BorderLayout())
    model = CellModel()
    table = Table(model)
    hi.add(BorderLayout.CENTER, table)
    hi.show()
    # end::the-components-of-codename-one-java-068[]
