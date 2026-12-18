# Python twin of grid-sheet-resource (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.spreadsheet import Workbook
from java.com.codename1.ui import Display


# The class the resource is read relative to: the one the sample lives in.
class DataGridSnippets:
    pass


def snippet():
    # tag::grid-sheet-resource[]
    input_stream = Display.getInstance().getResourceAsStream(DataGridSnippets, "/regional-sales.xlsx")
    book = Workbook.read(input_stream, Workbook.Format.XLSX)
    # end::grid-sheet-resource[]
