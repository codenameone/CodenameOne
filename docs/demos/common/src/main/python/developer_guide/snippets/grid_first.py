# Python twin of grid-first.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DataGrid, DefaultTableModel


def snippet():
    # tag::grid-first[]
    model = DefaultTableModel(
        ["Name", "Team", "Score", "Active"],
        [
            ["Dana", "Red", 7, True],
            ["Ann", "Blue", 3, False],
            ["Carl", "Red", 3, True],
            ["Bea", "Green", 9, True],
            ["Eli", "Blue", 5, False],
        ], True)
    grid = DataGrid(model)
    form = Form("Players", BorderLayout())
    form.add(BorderLayout.CENTER, grid)
    form.show()
    # end::grid-first[]
