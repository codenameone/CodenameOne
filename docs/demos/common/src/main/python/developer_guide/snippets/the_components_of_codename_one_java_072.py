# Python twin of the-components-of-codename-one-java-072 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DefaultTableModel, Table


def snippet():
    # tag::the-components-of-codename-one-java-072[]
    hi = Form("Table", BorderLayout())
    model = DefaultTableModel(
        ["Col 1", "Col 2", "Col 3"],
        [
            ["Row 1", "Row A", 1],
            ["Row 2", "Row B", 4],
            ["Row 3", "Row C", 7.5],
            ["Row 4", "Row D", 2.24],
        ])
    table = Table(model)
    table.setSortSupported(True)
    hi.add(BorderLayout.CENTER, table)
    hi.add(BorderLayout.NORTH, Button("Button"))
    hi.show()
    # end::the-components-of-codename-one-java-072[]
