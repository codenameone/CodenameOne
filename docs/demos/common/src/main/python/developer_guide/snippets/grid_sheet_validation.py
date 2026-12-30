# Python twin of grid-sheet-validation.
from java.com.codename1.components import ToastBar
from java.com.codename1.spreadsheet import DataValidation


def snippet(sheet):
    # tag::grid-sheet-validation[]
    # Rows 2 to 5 of column A hold one of three names, and column B a number up to 5,000.
    sheet.addDataValidation(DataValidation.list(1, 0, 4, 0, "Venue,Catering,Travel"))
    sheet.addDataValidation(DataValidation.between(DataValidation.DECIMAL, 1, 1, 4, 1, 0, 5000)
            .withMessage("Enter an amount up to 5,000"))
    sheet.setValidationListener(lambda s, row, column, message:
            ToastBar.showErrorMessage(message))
    # end::grid-sheet-validation[]
