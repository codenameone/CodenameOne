# Python twin of the-components-of-codename-one-java-070.
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codename1.ui.table import DefaultTableModel, Table


class CellModel(DefaultTableModel):
    def __init__(self):
        super().__init__(["Col 1", "Col 2", "Col 3"], [
            ["Row 1", "Row A", "Row X"],
            ["Row 2", "Row B can now stretch", None],
            ["Row 3", "Row C", "Row Z"],
            ["Row 4", "Row D", "Row K"],
        ])

    def isCellEditable(self, row, col):
        return col != 0


def snippet():
    # tag::the-components-of-codename-one-java-070[]
    class PickerTable(Table):
        def createCell(self, value, row, column, editable):
            if row == 1 and column == 1:
                p = Picker()
                p.setType(Display.PICKER_TYPE_STRINGS)
                p.setStrings("Row B can now stretch", "This is a good value",
                             "So Is This", "Better than text field")
                p.setSelectedString(value)
                p.setUIID("TableCell")
                p.addActionListener(lambda e: self.getModel().setValueAt(row, column, p.getSelectedString()))
                cell = p
            else:
                cell = super().createCell(value, row, column, editable)
            if row > -1 and row % 2 == 0:
                cell.getAllStyles().setBgColor(0xeeeeee)
                cell.getAllStyles().setBgTransparency(255)
            return cell

        def createCellConstraint(self, value, row, column):
            con = super().createCellConstraint(value, row, column)
            if row == 1 and column == 1:
                con.setHorizontalSpan(2)
            con.setWidthPercentage(33)
            return con

    hi = Form("Table", BorderLayout())
    table = PickerTable(CellModel())
    hi.add(BorderLayout.CENTER, table)
    hi.show()
    # end::the-components-of-codename-one-java-070[]
