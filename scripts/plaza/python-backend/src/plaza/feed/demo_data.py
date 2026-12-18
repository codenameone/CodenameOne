# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""The demo people, posts, photos and replies a development server starts with."""

PEOPLE = [
    ("ava", "Ava Chen", "Cyclist and amateur baker. Mornings are for sourdough."),
    ("ben", "Ben Okafor", "Backend engineer. Opinions on database indexes."),
    ("chloe", "Chloe Martin", "Photographer chasing the last light."),
    ("dev", "Dev Patel", "Building small apps for small teams."),
    ("elena", "Elena Rossi", "Private account. Books, trains and long walks."),
    ("finn", "Finn Larsen", "Runner. Slowly getting faster."),
]

POSTS = [
    ("ava", "Lemon and lavender loaf cooling on the rack. Sourdough number 41 can wait.", "baking,sourdough", "sourdough"),
    ("ben", "Rule of thumb: an index you cannot explain is an index you cannot remove.", "databases", ""),
    ("chloe", "Blue hour over the harbour tonight. No filter needed.", "photography", "travel-harbour"),
    ("dev", "Shipped the first beta to ten friends. Nobody crashed it yet.", "apps,beta", ""),
    ("finn", "Out on the ridge before breakfast. The sign says 50, my legs say no.", "running", "running-jogger"),
    ("ava", "Tuesday ride: 60 km, one flat tyre, zero regrets.", "cycling", "cycling-group"),
    ("ben", "Reading the query plan before blaming the ORM saves an afternoon.", "databases,tips", ""),
    ("member@plaza.example", "Hello Plaza, this is my first post. Meet the office manager.", "hello", "pet-dog"),
    ("chloe", "Film or digital? Today it is film.", "photography,film", "camera-film"),
    ("dev", "Small apps, small teams, short feedback loops.", "apps", ""),
    ("finn", "New shoes arrived. Testing them on the hills tomorrow.", "running,gear", "running-shoes"),
    ("ava", "Puff pastry with pancetta and asparagus. Hotter oven, wet towel for the first ten minutes.", "baking,tips", "baking-rolls"),
    ("member2@plaza.example", "Anyone up for a weekend ride along the coast?", "cycling", "coast-road"),
    ("ben", "Migration scripts belong in version control, always.", "databases", ""),
    ("chloe", "Blue hour on the trestle bridge, third attempt.", "photography", "architecture-bridge"),
    ("dev", "Dark mode shipped. The bug reports are about contrast, naturally.", "apps,design", ""),
    ("finn", "Rest day. Stretching and a very long coffee.", "running,rest", "coffee-beans"),
    ("elena", "Finished a novel on the 7:42 train. Highly recommended commute.", "books", "train-ride"),
    ("ava", "Rye and caraway this weekend, a bold experiment.", "baking", ""),
    ("ben", "Caches are easy. Invalidating them is the work.", "databases,tips", ""),
    ("moderator@plaza.example", "Reminder: be kind, report what is not.", "welcome", ""),
    ("chloe", "Prints are back from the lab: the skyline at sunset looks wonderful.", "photography,film", "city-skyline"),
    ("dev", "Idea: a feed that shows only what your friends actually wrote.", "apps,ideas", ""),
    ("finn", "Half marathon registration is open. I have signed up, rain or not.", "running", "running-trail"),
    ("member@plaza.example", "Coffee first, then code.", "coffee", "coffee-cup"),
    ("ava", "Lunch for the neighbours: pear, walnut and lettuce salad. Recipe in the comments.", "baking,recipes", "food-plate"),
    ("elena", "A quiet Sunday and a very long list of books.", "books", "interior-shelf"),
    ("ben", "Learned today that NULL is not equal to NULL. Again.", "databases", ""),
    ("member2@plaza.example", "Tailwind on the Sea Cliff Bridge road. Best ride of the month.", "cycling", "coast-cliffs"),
    ("admin@plaza.example", "Welcome to Plaza. Look around, post something, say hello.", "welcome", "mountains-lake"),
    ("elena", "Sunset ridge walk, back before dark.", "hiking", "hiking-trail"),
    ("ben", "A cafe with good light and decent wifi is a rare combination.", "coffee", "interior-cafe"),
    ("chloe", "Concrete, light and one good afternoon.", "photography,architecture", "architecture-modern"),
    ("ava", "Pasta night for six. The wine was the hard part.", "recipes,food", "recipe-pasta"),
    ("member2@plaza.example", "Spotted on the way to the market: a red commuter I would happily take home.", "cycling", "bike-gear"),
    ("dev", "The white bike got me through the whole commute today. Boring and reliable wins.", "cycling,tips", "bike-workshop"),
    ("finn", "Foggy morning trail, nobody else out.", "running,trail", "hiking-forest"),
    ("member@plaza.example", "Snowline above the lake. Worth the climb.", "hiking,mountains", "mountains-peak"),
    ("member2@plaza.example", "Found an old photo of my school friends. Same grins.", "friends", "friends-picnic"),
    ("ava", "The holiday table is set: dates, pomegranate, spiced cookies.", "baking,food", "party-lights"),
    ("chloe", "Sleeping on the job again.", "pets", "pet-cat"),
    ("dev", "Edinburgh by bike: hills, cobbles, no regrets.", "cycling,travel", "cycling-road"),
    ("chloe", "Johnson Street Bridge from underneath.", "photography,city", "city-street"),
]

PHOTOS = [
    ("architecture-bridge", "1080", "720"),
    ("architecture-modern", "720", "1080"),
    ("baking-rolls", "1080", "720"),
    ("bike-gear", "1080", "840"),
    ("bike-workshop", "1080", "709"),
    ("camera-film", "1080", "840"),
    ("city-skyline", "1080", "721"),
    ("city-street", "540", "960"),
    ("coast-cliffs", "768", "960"),
    ("coast-road", "1080", "608"),
    ("coffee-beans", "810", "1080"),
    ("coffee-cup", "1080", "851"),
    ("cycling-group", "1080", "720"),
    ("cycling-road", "1080", "782"),
    ("food-plate", "1080", "1044"),
    ("friends-picnic", "1080", "718"),
    ("hiking-forest", "720", "1080"),
    ("hiking-trail", "1080", "720"),
    ("interior-cafe", "720", "1080"),
    ("interior-shelf", "720", "1080"),
    ("mountains-lake", "1080", "810"),
    ("mountains-peak", "717", "1080"),
    ("party-lights", "569", "840"),
    ("pet-cat", "717", "1080"),
    ("pet-dog", "1080", "864"),
    ("recipe-pasta", "726", "1080"),
    ("running-jogger", "1080", "721"),
    ("running-shoes", "1080", "1080"),
    ("running-trail", "1080", "720"),
    ("sourdough", "1080", "864"),
    ("train-ride", "1080", "720"),
    ("travel-harbour", "1080", "720"),
]

REPLIES = {
    "": ["Love this.", "So true.", "Saving this one for later.", "Couldn't agree more!", "Made my morning."],
    "baking": ["Recipe please!", "That crumb looks perfect.", "How long did you proof it?", "I can almost smell it from here.", "Save me a slice."],
    "cycling": ["What a road!", "How many km was that?", "Next time I'm coming with you.", "That climb looks brutal.", "Great bike."],
    "running": ["Good luck, you've got this!", "What pace are you aiming for?", "See you at the start line.", "Rest days count too."],
    "photography": ["Stunning colours.", "What lens was this?", "The light is perfect.", "Print this one."],
    "coffee": ["Same, every single day.", "Which beans?", "Coffee first, always.", "Where is this place?"],
    "books": ["Which novel?", "Adding it to my list.", "Best way to spend a commute.", "Any other recommendations?"],
    "databases": ["Every. Single. Time.", "This is why we test with real data.", "Indexes fix everything, until they don't.", "Painfully true."],
    "hiking": ["Worth every step.", "Which trail is this?", "Adding it to the list for spring.", "What a view!"],
    "welcome": ["Hello everyone!", "Glad to be here.", "Thanks for setting this up."],
    "recipes": ["Recipe please!", "Looks delicious.", "Trying this tonight."],
    "pets": ["Adorable!", "Living the dream.", "What a face."],
}
