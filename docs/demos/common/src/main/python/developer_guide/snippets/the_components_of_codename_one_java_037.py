# Python twin of the-components-of-codename-one-java-037.
from java.com.codename1.ui import Button, ComponentGroup, Label


def snippet(hi):
    # tag::the-components-of-codename-one-java-037[]
    (hi.add("Three Labels")
     .add(ComponentGroup.enclose(Label("GroupElementFirst UIID"), Label("GroupElement UIID"), Label("GroupElementLast UIID")))
     .add("One Label")
     .add(ComponentGroup.enclose(Label("GroupElementOnly UIID")))
     .add("Three Buttons")
     .add(ComponentGroup.enclose(Button("ButtonGroupFirst UIID"), Button("ButtonGroup UIID"), Button("ButtonGroupLast UIID")))
     .add("One Button")
     .add(ComponentGroup.enclose(Button("ButtonGroupOnly UIID"))))
    # end::the-components-of-codename-one-java-037[]
