# Python twin of the-components-of-codename-one-java-171.
from java.com.codename1.ui import Label


def snippet():
    # tag::the-components-of-codename-one-java-171[]
    def getListCellRendererComponent(list, value, index, isSelected):
        return Label(str(value))

    def getListFocusComponent(list):
        return None
    # end::the-components-of-codename-one-java-171[]
