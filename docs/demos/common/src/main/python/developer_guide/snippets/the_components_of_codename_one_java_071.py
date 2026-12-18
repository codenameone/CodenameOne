# Python twin of the-components-of-codename-one-java-071.
from java.com.codename1.ui import Form, TextArea
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DefaultTableModel, Table


def snippet():
    # tag::the-components-of-codename-one-java-071[]
    class WrappingTable(Table):
        def createCell(self, value, row, column, editable):
            if row > -1 and column == 1:
                cell = TextArea(str(value))
                cell.setUIID("TableCell")
                cell.setEditable(False)
                cell.setGrowByContent(True)
                return cell
            return super().createCell(value, row, column, editable)

        def createCellConstraint(self, value, row, column):
            con = super().createCellConstraint(value, row, column)
            con.setWidthPercentage(50 if column == 1 else 25)
            return con

    hi = Form("Table", BorderLayout())
    model = DefaultTableModel(["Name", "Description", "Status"], [
        ["Row 1", "A short value", "OK"],
        ["Row 2", "A much longer value that wraps to multiple lines", "OK"],
        ["Row 3", "Another long table cell that needs wrapping", "Pending"],
    ])
    table = WrappingTable(model)
    hi.add(BorderLayout.CENTER, table)
    hi.show()
    # end::the-components-of-codename-one-java-071[]
