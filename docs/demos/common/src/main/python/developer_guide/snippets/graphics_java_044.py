# Python twin of graphics-java-044.

def snippet(name: str, date: str, coverURL: str):
    # tag::graphics-java-044[]
    entry = {}
    entry["Line1"] = name
    entry["Line2"] = date
    entry["icon_URLImage"] = coverURL
    entry["icon_URLImageName"] = name
    return entry
    # end::graphics-java-044[]
