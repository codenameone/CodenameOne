# Python twin of basics-java-033.
from java.com.codename1.ui import Button, Container, Form
from java.com.codename1.ui.layouts import BorderLayout, GridBagConstraints, GridBagLayout, Insets
from java.com.codename1.ui.plaf import Border, Style


def snippet():
    # tag::basics-java-033[]
    def gridButton(text):
        button = Button(text)
        button.setCapsText(False)
        style = button.getAllStyles()
        style.setBgColor(0xf4f8ff)
        style.setBgTransparency(255)
        style.setFgColor(0x0d47a1)
        style.setBorder(Border.createLineBorder(1, 0x2b5c9e))
        style.setPaddingUnit(Style.UNIT_TYPE_DIPS)
        style.setPadding(2, 2, 2, 2)
        return button

    def createForm():
        hi = Form("GridBagLayout", BorderLayout())
        grid = Container(GridBagLayout())
        gridStyle = grid.getAllStyles()
        gridStyle.setPaddingUnit(Style.UNIT_TYPE_DIPS)
        gridStyle.setPadding(4, 4, 4, 4)
        button = None
        c = GridBagConstraints()
        # natural height, maximum width
        c.fill = GridBagConstraints.HORIZONTAL
        button = gridButton("One")
        c.weightx = 0.5
        c.fill = GridBagConstraints.HORIZONTAL
        c.gridx = 0
        c.gridy = 0
        grid.addComponent(c, button)

        button = gridButton("Two")
        c.fill = GridBagConstraints.HORIZONTAL
        c.weightx = 0.5
        c.gridx = 1
        c.gridy = 0
        grid.addComponent(c, button)

        button = gridButton("Three")
        c.fill = GridBagConstraints.HORIZONTAL
        c.weightx = 0.5
        c.gridx = 2
        c.gridy = 0
        grid.addComponent(c, button)

        button = gridButton("Long-Named Button 4")
        c.fill = GridBagConstraints.HORIZONTAL
        c.ipady = 40  # make this component tall
        c.weightx = 0.0
        c.gridwidth = 3
        c.gridx = 0
        c.gridy = 1
        grid.addComponent(c, button)

        button = gridButton("5")
        c.fill = GridBagConstraints.HORIZONTAL
        c.ipady = 0  # reset to default
        c.weighty = 1.0  # request any extra vertical space
        c.anchor = GridBagConstraints.PAGE_END  # bottom of space
        c.insets = Insets(10, 0, 0, 0)  # top padding
        c.gridx = 1  # aligned with button 2
        c.gridwidth = 2  # 2 columns wide
        c.gridy = 2  # third row
        grid.addComponent(c, button)
        hi.add(BorderLayout.NORTH, grid)
        return hi
    # end::basics-java-033[]
    createForm().show()
