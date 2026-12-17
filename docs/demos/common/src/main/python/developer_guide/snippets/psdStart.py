# Python twin of psdStart (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Button, Component, Container, FontImage, Form, Label, TextField, Toolbar
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, LayeredLayout
from java.com.codename1.ui.table import TableLayout


def snippet(current, theme, createSeparator):
    # tag::psdStart[]
    if current is not None:
        current.show()
        return
    # The toolbar uses the layered mode so it resides on top of the background image, the theme makes
    # it transparent so we will see the image below it, we use border layout to place the background image on
    # top and the "Get started" button in the south
    psdTutorial = Form("Signup", BorderLayout())
    tb = Toolbar(True)
    psdTutorial.setToolbar(tb)

    # we create 4mm material arrow images for the back button and the Get started button
    iconStyle = psdTutorial.getUIManager().getComponentStyle("Title")
    leftArrow = FontImage.createMaterial(FontImage.MATERIAL_ARROW_BACK, iconStyle, 4)
    rightArrow = FontImage.createMaterial(FontImage.MATERIAL_ARROW_FORWARD, iconStyle, 4)

    # we place the back and done commands in the toolbar, we need to change UIID of the "Done" command
    # so we can color it in Red
    tb.addCommandToLeftBar("", leftArrow, lambda e: Log.p("Back pressed"))
    doneCommand = tb.addCommandToRightBar("Done", None, lambda e: Log.p("Done pressed"))
    tb.findCommandComponent(doneCommand).setUIID("RedCommand")

    # The camera button is comprised of 3 pieces. A label containing the image and the transparent button
    # with the camera icon on top. This is all wrapped in the title container where the title background image
    # is placed using the theme. We chose to use a Label rather than a background using the cameraLayer so
    # the label will preserve the original size of the image without scaling it and take up the space it needs
    cameraButton = Button(theme.getImage("camera.png"))
    cameraLayer = LayeredLayout.encloseIn(
        Label(theme.getImage("camera-button.png")),
        cameraButton)
    cameraButton.setUIID("CameraButton")
    titleContainer = Container.encloseIn(
        BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER),
        cameraLayer, BorderLayout.CENTER)
    titleContainer.setUIID("TitleContainer")

    firstName = TextField("", "First Name")
    lastName = TextField("", "Last Name")
    email = TextField("", "Email Address", 20, TextField.EMAILADDR)
    password = TextField("", "Choose a Password", 20, TextField.PASSWORD)
    phone = TextField("", "Phone Number", 20, TextField.PHONENUMBER)
    phonePrefix = Label("+1")
    phonePrefix.setUIID("TextField")

    # The phone and full name have vertical separators, we use two table layouts to arrange them correctly
    # so the vertical separator will be in the right place
    fullNameLayout = TableLayout(1, 3)
    fullName = Container(fullNameLayout)
    (fullName.add(fullNameLayout.createConstraint().widthPercentage(49), firstName)
     .add(fullNameLayout.createConstraint().widthPercentage(1), createSeparator())
     .add(fullNameLayout.createConstraint().widthPercentage(50), lastName))
    fullPhone = TableLayout.encloseIn(3, phonePrefix, createSeparator(), phone)

    # The button in the south portion needs the arrow icon to be on the right side so we place the text on the left
    southButton = Button("Get started", rightArrow)
    southButton.setTextPosition(Component.LEFT)
    southButton.setUIID("SouthButton")

    # we add the components and the separators the center portion contains all of the elements in a box
    # Y container which we allow to scroll. BorderLayout Containers implicitly disable scrolling
    by = BoxLayout.encloseY(
        fullName,
        createSeparator(),
        email,
        createSeparator(),
        password,
        createSeparator(),
        fullPhone,
        createSeparator()
    )
    by.setScrollableY(True)
    (psdTutorial.add(BorderLayout.NORTH, titleContainer)
     .add(BorderLayout.SOUTH, southButton)
     .add(BorderLayout.CENTER, by))

    psdTutorial.show()
    # end::psdStart[]
