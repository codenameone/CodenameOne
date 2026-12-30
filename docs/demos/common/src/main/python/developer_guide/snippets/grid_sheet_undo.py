# Python twin of grid-sheet-undo.


def snippet(book):
    # tag::grid-sheet-undo[]
    history = book.getHistory()
    sheet = book.getSheet(0)
    history.beginGroup()
    sheet.setCellValue("B2", 4200.0)
    sheet.setCellValue("B3", 2500.0)
    history.endGroup()

    history.undo()    # both cells have their old values again
    history.redo()
    # end::grid-sheet-undo[]
