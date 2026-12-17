# Python twin of paginator (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import Paginator
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.table import DataGrid, DefaultTableModel


def snippet():
    # tag::paginator[]
    rows = [["Order " + str(i + 1)] for i in range(95)]
    grid = DataGrid(DefaultTableModel(["Order"], rows))
    grid.setPageSize(20)
    pages = Paginator(grid.getPageCount())
    pages.addActionListener(lambda e: grid.setPage(pages.getPage()))
    form = Form("Orders", BorderLayout())
    form.add(BorderLayout.CENTER, grid)
    form.add(BorderLayout.SOUTH, pages)
    form.show()
    # end::paginator[]
