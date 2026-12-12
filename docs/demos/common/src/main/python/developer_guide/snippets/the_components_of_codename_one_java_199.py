# Python twin of the-components-of-codename-one-java-199.


def snippet(bc):
    # tag::the-components-of-codename-one-java-199[]
    bc.execute(
        "jQuery('#bio').text(${0}); jQuery('#age').text(${1})",
        ["A multi-line\n string with \"quotes\"", 27]
    )
    # end::the-components-of-codename-one-java-199[]
