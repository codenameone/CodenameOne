# Python twin of rich-text-and-code-editing-java-images (scripts/developer-guide/guide_languages.rb).


def snippet(view, myImageCache):
    # tag::rich-text-and-code-editing-java-images[]
    view.setImageResolver(lambda src: myImageCache.get(src))
    # end::rich-text-and-code-editing-java-images[]
