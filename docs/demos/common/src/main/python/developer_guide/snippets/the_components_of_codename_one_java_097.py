# Python twin of the-components-of-codename-one-java-097.
def snippet(browserComponent):
    # tag::the-components-of-codename-one-java-097[]
    try:
        browserComponent.setURLHierarchy("/htmlFile.html")
    except OSError:
        pass  # omitted
    # end::the-components-of-codename-one-java-097[]
