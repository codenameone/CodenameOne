# Python twin of grid-sheet-name.


def snippet(book):
    # tag::grid-sheet-name[]
    # The schedule reads the yearly rate through the defined name Rate, which is Terms!B2.
    book.getSheet("Terms").setCellValue("B2", 0.089)
    # end::grid-sheet-name[]
