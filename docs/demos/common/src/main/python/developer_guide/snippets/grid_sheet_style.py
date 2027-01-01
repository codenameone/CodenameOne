# Python twin of grid-sheet-style.
from java.com.codename1.spreadsheet import CellStyle, ConditionalFormat, Workbook


def snippet():
    # tag::grid-sheet-style[]
    book = Workbook()
    sheet = book.addSheet("Budget")
    # A style of a column is what the cells put into it from here on start with.
    amount = CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_RIGHT)
    sheet.setColumnStyle(1, amount)
    sheet.setColumnStyle(2, amount)

    sheet.addRow("Item", "Planned", "Spent")
    sheet.addRow("Venue", 4000.0, 4350.0)
    sheet.addRow("Catering", 2600.0, 2410.0)
    sheet.addRow("Printing", 500.0, 780.0)
    sheet.addRow("Travel", 1200.0, 990.0)

    sheet.setCellStyle(1, 0, CellStyle.DEFAULT.withBold(True).withFillColor(0xfff3c4))

    # Anything over 1,000 in column C is drawn in red, now and after every edit.
    sheet.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER,
            1, 2, 4, 2, 1000, 0, CellStyle.DEFAULT.withTextColor(0xc62828)))
    # end::grid-sheet-style[]
