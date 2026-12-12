# Python twin of grid-sheet-edit.


def snippet(book):
    # tag::grid-sheet-edit[]
    # Order 1045 was for 40 compressors, not 6. Units are column E of the Orders sheet.
    book.getSheet("Orders").setCellValue("E6", 40.0)
    # end::grid-sheet-edit[]
