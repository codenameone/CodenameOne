# Python twin of grid-editing.
from java.com.codename1.ui import Slider
from java.com.codename1.ui.table import DataGrid
from java.com.codename1.ui.table import GridCellEditor
from java.java.lang import Number


# Model columns of the orders sample.
ORDER = 0
SHIPPED = 5


# The PercentEditor of grid-editor, here so this twin stands alone.
class PercentEditor(GridCellEditor):
    # Edits a percentage with a slider rather than a text field.
    def createEditor(self, grid, cell):
        s = Slider()
        s.setEditable(True)
        s.setMinValue(0)
        s.setMaxValue(100)
        v = cell.getValue()
        s.setProgress(v.intValue() if isinstance(v, Number) else 0)
        # The edit ends when the finger lifts.
        s.addActionListener(lambda e: grid.commitEdit())
        return s

    def getEditorValue(self, editor, cell):
        return editor.getProgress()


# tag::grid-editing[]
def edit(grid):
    grid.getColumn(ORDER).setEditable(False)
    grid.getColumn(SHIPPED).setEditor(PercentEditor())
# end::grid-editing[]
