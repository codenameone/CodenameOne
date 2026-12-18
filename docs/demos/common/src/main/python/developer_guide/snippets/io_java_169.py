# Python twin of io-java-169.


def snippet(myContact, myNameTextField):
    # tag::io-java-169[]
    myNameTextField.setText(myContact.name.get())
    myNameTextField.addActionListener(lambda e: myContact.name.set(myNameTextField.getText()))
    # end::io-java-169[]
