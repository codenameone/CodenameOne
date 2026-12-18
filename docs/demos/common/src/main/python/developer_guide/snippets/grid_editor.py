# Python twin of grid-editor.
from java.com.codename1.ui import Slider
from java.com.codename1.ui.table import GridCellEditor
from java.java.lang import Number


# tag::grid-editor[]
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
# end::grid-editor[]
