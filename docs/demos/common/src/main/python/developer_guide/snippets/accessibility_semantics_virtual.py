# Python twin of accessibility-semantics-virtual (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityNode, AccessibilityRole
from java.java.util import ArrayList


def snippet(chart, points, formattedValue):
    # tag::accessibility-semantics-virtual[]
    def getAccessibilityChildren(owner):
        result = ArrayList()
        for point in points:
            node = AccessibilityNode("point-" + point.getId())
            (node.setRole(AccessibilityRole.IMAGE)
                    .setLabel(point.getLabel())
                    .setValue(formattedValue(point))
                    .setBounds(point.getBounds()))
            result.add(node)
        return result

    chart.getSemantics().setChildProvider(getAccessibilityChildren)
    # end::accessibility-semantics-virtual[]
