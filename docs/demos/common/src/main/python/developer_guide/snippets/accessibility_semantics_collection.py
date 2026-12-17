# Python twin of accessibility-semantics-collection (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityCollectionInfo, AccessibilityCollectionItemInfo


def snippet(grid, cell):
    # tag::accessibility-semantics-collection[]
    grid.getSemantics().setCollectionInfo(
            AccessibilityCollectionInfo(20, 3, False,
                    AccessibilityCollectionInfo.SELECTION_MULTIPLE))

    cell.getSemantics().setCollectionItemInfo(
            AccessibilityCollectionItemInfo(
                    4, 1, 2, 1, 5, 20, 1, False))
    # end::accessibility-semantics-collection[]
