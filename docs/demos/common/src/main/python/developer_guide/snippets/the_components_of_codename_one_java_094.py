# Python twin of the-components-of-codename-one-java-094.
def snippet(hi):
    # tag::the-components-of-codename-one-java-094[]
    title = hi.getToolbar().getTitleComponent().createStyleAnimation("Title", 200)
    hi.getAnimationManager().onTitleScrollAnimation(title)
    # end::the-components-of-codename-one-java-094[]
