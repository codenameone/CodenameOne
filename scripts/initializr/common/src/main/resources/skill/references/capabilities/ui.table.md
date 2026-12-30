# com.codename1.ui.table

Public API in `com.codename1.ui.table` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractTableModel |  | com.codename1.ui.table.AbstractTableModel | This abstract class extends table model with various capabilities such as type information etc. | 
com.codename1.ui.table |  | com.codename1.ui.table | Tables of data. | 
DataGrid | data grid, spreadsheet grid, sortable filterable table, ag-grid, DataTable, editable grid | com.codename1.ui.table.DataGrid | A grid of data for large sets: a TableModel or a tree of rows, with sorting, filtering, grouping, frozen columns, resizable and movable columns, selection, keyboard navigation and editing in place. | 
DefaultGridCellEditor |  | com.codename1.ui.table.DefaultGridCellEditor | The editor a DataGrid uses for a column that has none: a text field for text and numbers, a date picker for dates and a picker of the column's choices. | 
DefaultGridCellRenderer |  | com.codename1.ui.table.DefaultGridCellRenderer | The renderer a DataGrid uses for a column that has none: text aligned by kind, a check box for a boolean, and an image scaled to the row. | 
DefaultTableModel |  | com.codename1.ui.table.DefaultTableModel | A default implementation of the table model based on a two dimensional array. | 
GridAggregate |  | com.codename1.ui.table.GridAggregate | What a group row of a DataGrid shows in a column: the values of the group's rows folded into one. | 
GridCell |  | com.codename1.ui.table.GridCell | One cell of a DataGrid as a renderer or an editor sees it. | 
GridCellEditor |  | com.codename1.ui.table.GridCellEditor | Edits the cells of a DataGrid column. | 
GridCellPicker |  | com.codename1.ui.table.GridCellPicker | Takes the taps on the cells of a grid while an editor wants them, the way a spreadsheet puts a reference into the formula being typed when a cell is tapped. | 
GridCellRenderer |  | com.codename1.ui.table.GridCellRenderer | Paints the cells of a DataGrid column. | 
GridCellStyler |  | com.codename1.ui.table.GridCellStyler | Gives single cells of a GridColumn a look of their own: bold or italic text, decorations, colours, alignment and wrapping. | 
GridColumn |  | com.codename1.ui.table.GridColumn | One column of a DataGrid: which column of the model it shows, its title and width, and how its values are painted, compared and edited. | 
GridFilter |  | com.codename1.ui.table.GridFilter | Decides which rows of a DataGrid are shown. | 
GridFormatter |  | com.codename1.ui.table.GridFormatter | Turns the values of a GridColumn into the text a cell shows, and the text typed into an editor back into a value. | 
GridRow |  | com.codename1.ui.table.GridRow | One row of the data under a DataGrid, as a filter sees it: a row of a TableModel or a node of a TreeTableModel. | 
GridSorter |  | com.codename1.ui.table.GridSorter | The sort a DataGrid orders its rows with, for any other list of rows. | 
SortableTableModel |  | com.codename1.ui.table.SortableTableModel | A proxy that wraps the table model providing sorting API that can be leveraged by the table | 
Table | table, JTable, grid of cells, HTML table | com.codename1.ui.table.Table | The Table class represents a grid of data that can be used for rendering a grid of components/labels. | 
TableLayout | table layout, column spans, TableLayout android | com.codename1.ui.table.TableLayout | TableLayout is a very elaborate constraint based layout manager that can arrange elements in rows/columns while defining constraints to control complex behavior such as spanning, alignment/weight etc. | 
TableModel |  | com.codename1.ui.table.TableModel | The table and table model class are complimentry classes allowing the quick construction of tabular data controls. | 
TreeRows |  | com.codename1.ui.table.TreeRows | The open nodes of a TreeTableModel, flattened into rows in the order they are shown: the row engine of a tree DataGrid, for any other view of a tree that needs rows. | 
TreeTableModel |  | com.codename1.ui.table.TreeTableModel | The data of a tree grid: a TreeModel whose every node also has a value in each column. | 
