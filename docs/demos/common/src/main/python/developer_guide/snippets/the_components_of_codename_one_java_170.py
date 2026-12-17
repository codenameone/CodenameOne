# Python twin of the-components-of-codename-one-java-170 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.list import ListCellRenderer


# tag::the-components-of-codename-one-java-170[]
class _Renderer(ListCellRenderer):
    # This method is called by the List for each item, when the List paints itself.
    def getListCellRendererComponent(self, lst, value, index, isSelected):
        return Label(str(value))

    # This method returns the List animated focus which is animated when list selection changes
    def getListFocusComponent(self, lst):
        return Container()
# end::the-components-of-codename-one-java-170[]
