# com.codename1.spreadsheet

Public API in `com.codename1.spreadsheet` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CellError |  | com.codename1.spreadsheet.CellError | An error a cell holds instead of a value, such as #DIV/0!. | 
CellStyle |  | com.codename1.spreadsheet.CellStyle | How a cell looks, apart from its number format: the weight and decoration of its text, the colours of its text and background, where its value sits and whether it wraps. | 
com.codename1.spreadsheet |  | com.codename1.spreadsheet | Spreadsheet files and formulas. | 
ConditionalFormat |  | com.codename1.spreadsheet.ConditionalFormat | A rule that changes how the cells of a rectangle look while their values meet a condition, as a spreadsheet's conditional formatting does: numbers over a limit in red, the three largest in bold, or a background shaded... | 
CustomFunctions |  | com.codename1.spreadsheet.CustomFunctions | Functions an application adds to formulas, such as ones a user wrote in a script. | 
DataValidation |  | com.codename1.spreadsheet.DataValidation | A rule for what may be typed into a range of cells: one of a list of choices, a whole or decimal number between two bounds, or text of a length between two bounds. | 
FormulaBar |  | com.codename1.spreadsheet.FormulaBar | The bar a spreadsheet application has over its cells: the address of the selected cell, and its formula, or its value, in an editor of one line. | 
GoalSeek |  | com.codename1.spreadsheet.GoalSeek | Goal seek, as a spreadsheet's Data menu has it: finds the number for one cell that makes a formula in another answer a target value. | 
Sheet |  | com.codename1.spreadsheet.Sheet | One sheet of a Workbook: a grid of cells with no fixed size, each empty or holding a number, text, a logical value, an error or a formula. | 
SheetChart |  | com.codename1.spreadsheet.SheetChart | A chart on a sheet: the cells it plots, how it plots them and where it sits. | 
SheetChartListener |  | com.codename1.spreadsheet.SheetChartListener | Told when the charts of a sheet change: one added, removed, edited, moved by an insert or removal of rows, or restored by undo. | 
SheetLayoutListener |  | com.codename1.spreadsheet.SheetLayoutListener | Told when the layout of a sheet changes: a column given a width, set back to the default width, or restored by undo, cells merged or split, and the sheets of the workbook added, removed, renamed or moved, and rows or... | 
SheetPdfExport |  | com.codename1.spreadsheet.SheetPdfExport | Prints a workbook to PDF, as a spreadsheet prints: each sheet's used cells cut into pages down and then across, with the cells' looks, the column widths and row heights, merged cells and, when the sheet shows them, it... | 
SheetPicture |  | com.codename1.spreadsheet.SheetPicture | A picture floating over a sheet: an image held to a cell and covering a block of rows and columns from it, as a chart is. | 
SheetSparkline |  | com.codename1.spreadsheet.SheetSparkline | A sparkline: a small chart of one row or column of values, drawn inside one cell, as Excel's Insert > Sparklines makes it. | 
SheetTable |  | com.codename1.spreadsheet.SheetTable | A named range of a sheet read as a table of records: a header row naming typed columns and one record per row below it. | 
TableDefinition |  | com.codename1.spreadsheet.TableDefinition | An Excel table (a "list object"): a named range of a sheet with a header row, column names, an optional auto filter and a table style. | 
ThreadedComment |  | com.codename1.spreadsheet.ThreadedComment | One entry of a cell's comment thread: the first entry is the comment, the rest are replies to it. | 
Workbook | spreadsheet, excel, xlsx, formulas, workbook | com.codename1.spreadsheet.Workbook | A spreadsheet: sheets of cells that hold numbers, text, dates, logical values and formulas, read from and written to Excel (.xlsx), OpenDocument (.ods), CSV and TSV files. | 
WorkbookHistory |  | com.codename1.spreadsheet.WorkbookHistory | Undo and redo for every change made to a Workbook's cells, rows and columns, however the change was made: through the Sheet methods, a com.codename1.ui.table.DataGrid editing a cell, or a FormulaBar. | 
WorkbookListener |  | com.codename1.spreadsheet.WorkbookListener | Told about every edit to a workbook's cells and rows, as it happens, so a caller can mirror the workbook elsewhere: a collaborative replica, an autosave, an audit log. | 
