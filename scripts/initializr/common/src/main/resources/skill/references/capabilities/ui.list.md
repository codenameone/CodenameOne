# com.codename1.ui.list

Public API in `com.codename1.ui.list` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CellRenderer |  | com.codename1.ui.list.CellRenderer | (deprecated) This class is geared to replace the ListCellRenderer in the long run to provide a more generic rendering API. | 
com.codename1.ui.list |  | com.codename1.ui.list | Lists are highly customizable and serve as the basis for com.codename1.ui.ComboBox and other components (such as carousels etc) they employ a similar MVC approach to Swing including the renderer pattern, notice that w... | 
ContainerList |  | com.codename1.ui.list.ContainerList | (deprecated) This is a "list component" implemented as a container with a layout manager which provides some of the ui advantages of a Container and some of a list while pulling out some of the drawbacks of both. | 
DefaultListCellRenderer |  | com.codename1.ui.list.DefaultListCellRenderer | Default implementation of the renderer based on a label see the ListCellRenderer for more information about the use and purpose of this class | 
DefaultListModel |  | com.codename1.ui.list.DefaultListModel | Default implementation of the list model based on a List of elements. | 
FilterProxyListModel |  | com.codename1.ui.list.FilterProxyListModel | This class allows filtering/sorting a list model dynamically using a text field | 
GenericListCellRenderer |  | com.codename1.ui.list.GenericListCellRenderer | The generic list cell renderer can display containers or arbitrary Codename One components as items in a list, notice that we strongly discourage usage of lists.. | 
ListCellRenderer |  | com.codename1.ui.list.ListCellRenderer | A "rubber stamp" tool that allows us to extract a component (often the same component instance for all invocations) that is initialized to the value of the current item extracted from the model, this component is draw... | 
ListModel |  | com.codename1.ui.list.ListModel | Represents the data structure of the list, thus allowing a list to represent any potential data source by referencing different implementations of this interface, notice that we strongly discourage usage of lists.. | 
MultiList | list with renderer, ListView, legacy list, adapter list | com.codename1.ui.list.MultiList | A list with a com.codename1.components.MultiButton renderer, notice that we strongly discourage usage of lists.. | 
MultipleSelectionListModel |  | com.codename1.ui.list.MultipleSelectionListModel | Events ListModel to support multiple selection. | 
