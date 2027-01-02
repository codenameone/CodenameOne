# The review rules

`// cn1-rule: BracketsByHand - <why>` in a source means: the rule `BracketsByHand` speaks on this line, and
somebody read the code and found it right. This file says what each rule means.

- `scripts/check-review-rules.py --explain BracketsByHand` prints one entry.
- `scripts/check-review-rules.py --list BracketsByHand` shows every place the rule speaks, excused or not.
- A new rule needs an entry here. `--self-test` fails without one.

Exceptions are never listed here. They stay in the code, on the line they excuse.

## ActsOnOldAnswer

**Finds:** a map or list field is asked (`get`, `contains`), then listeners run, then the same key is changed
based on the old answer.

**Why it is a bug:** a listener can change the collection too. The answer from before is out of date, and the
change overwrites or removes what the listener put there.

```java
// bad
String old = objects.get(name);
if (old != null) {
    fireRemoved(old);
}
objects.put(name, value);

// good: change first, then tell
String old = objects.put(name, value);
if (old != null) {
    fireRemoved(old);
}
```

**Excuse it when:** the code that runs in between cannot reach this collection.

## AllowedOnceAllowedAlways

**Finds:** a listener, command or action that is created only inside a check such as `isEditable()` or
`isEnabled()`, and that changes something without asking again.

**Why it is a bug:** the menu or button can still be on the screen after the answer became no. The action then
edits something that is read only by now.

```java
// bad
public void actionPerformed(ActionEvent e) {
    field.setText("");
}

// good
public void actionPerformed(ActionEvent e) {
    if (isEditable()) {
        field.setText("");
    }
}
```

**Excuse it when:** the permission cannot change while the action is on offer.

## AnimatesForever

**Finds:** a component that calls `registerAnimated(this)` on its form and does not deregister when it is removed.

**Why it is a bug:** the form holds on to the component and keeps animating it after it left the screen. That
costs battery and memory for as long as the form lives.

```java
// bad
protected void initComponent() {
    getComponentForm().registerAnimated(this);
}

// good: the same, and its counterpart
protected void deinitialize() {
    getComponentForm().deregisterAnimated(this);
}
```

**Excuse it when:** the component stays on its form for the form's whole life.

## AppendsPastTheEnd

**Finds:** a loop that appends a whole string until a length is reached.

**Why it is a bug:** the last round can add far more than is missing. Padding to 10 characters with a text of a
million makes a million.

```java
// bad
while (sb.length() < n) {
    sb.append(fill);
}

// good
while (sb.length() < n) {
    sb.append(fill, 0, Math.min(fill.length(), n - sb.length()));
}
```

**Excuse it when:** the piece is known to be short, and the rest is cut off.

## BracketsByHand

**Finds:** a loop that looks for the end of something by counting brackets, in a method that does nothing about
quotes or escapes.

**Why it is a bug:** a bracket inside a text counts as well. In `foo("a)b")` the loop stops at the `)` in the
quotes and cuts the code in the wrong place.

```java
// bad
if (c == '(') {
    depth++;
} else if (c == ')') {
    depth--;
}

// good: step over a quoted text first
if (c == '"') {
    i = endOfQuoted(s, i);
} else if (c == '(') {
    depth++;
} else if (c == ')') {
    depth--;
}
```

**Excuse it when:** the input cannot hold a quoted bracket. A CSS filter list such as
`blur(4px) brightness(0.5)` holds only numbers, and a source whose texts were already taken out is safe as well.

## CapturedOnce

**Finds:** `if (field == null)` installs a listener once, and that listener uses a local variable worked out from
the method's argument.

**Why it is a bug:** the listener is made for the first call only. Every later call gets the value of the first.

```java
// bad
final boolean multiline = cmp.isMultiline();
if (editor == null) {
    editor = new Editor();
    editor.addActionListener(e -> finish(multiline));
}

// good: the listener reads what is current
current = cmp;
if (editor == null) {
    editor = new Editor();
    editor.addActionListener(e -> finish(current.isMultiline()));
}
```

**Excuse it when:** every call brings the same value.

## ChangedBeforeTry

**Finds:** a field is changed, something else is called, and only then starts the `try` whose `finally` puts the
field back.

**Why it is a bug:** when the call in between throws, the `finally` never runs and the field stays changed.

```java
// bad
int before = depth;
depth = 0;
prepare();
try {
    work();
} finally {
    depth = before;
}

// good
int before = depth;
try {
    depth = 0;
    prepare();
    work();
} finally {
    depth = before;
}
```

**Excuse it when:** the object is not used again after a failure.

## ChargesNothing

**Finds:** in the script engines, a `charge...` method that charges only inside `if (... > 0)`, with no `else`.

**Why it is a bug:** scripts have a budget so that a hostile one cannot run forever. For a zero or a negative
number this method charges nothing, and the caller still does the work.

```java
// bad
static void chargeRepeat(Ctx c, int line, int size, long n) {
    if (n > 0 && size > 0) {
        c.charge(n * size, line);
    }
}

// good
static void chargeRepeat(Ctx c, int line, int size, long n) {
    c.charge(Math.max(1, n * size), line);
}
```

**Excuse it when:** there is no work to do in the case that is not charged.

## ClippedBeforeQuotes

**Finds:** `text.substring(Math.max(0, at - N), ...)` handed to a method that tracks quotes from the start of what
it gets.

**Why it is a bug:** the cut can fall inside a quoted text. From there on the method takes text for code and code
for text.

```java
// bad
int start = statementStart(line.substring(Math.max(0, at - 300), at));

// good
int start = statementStart(line.substring(0, at));
```

**Excuse it when:** the cut is known to fall outside any text.

## DeviceLacks

**Finds:** core code that calls a JDK method or constructor that `Ports/CLDC11` or `vm/JavaAPI` does not have, or
gives a type argument to a class that takes none there. In `vm/ByteCodeTranslator` it compares with `vm/JavaAPI`
alone.

**Why it is a bug:** it compiles here against a full JDK, and fails when an application is built for a device.

```java
// bad: a device has no String.matches
return s.matches("[0-9]+");

// good
for (int i = 0; i < s.length(); i++) {
    if (s.charAt(i) < '0' || s.charAt(i) > '9') {
        return false;
    }
}
return s.length() > 0;
```

**Excuse it when:** the code only ever runs on a JDK, as the translator itself does.

## DropsProblems

**Finds:** a call whose result is a list of errors, problems, conflicts or the like, and nobody takes the result.

**Why it is a bug:** the callee says what went wrong by returning it. Here it goes nowhere, and a failure looks like
a success.

```java
// bad
compile(source);

// good
List<Problem> problems = compile(source);
if (!problems.isEmpty()) {
    show(problems);
}
```

**Excuse it when:** the same problems are reported in another place, or there can be none.

## FalseIsAnything

**Finds:** in a test, `assertEquals(expected, x instanceof T)` where `expected` is a variable.

**Why it is a bug:** when `expected` is false, the test passes for every other type and for null. It does not say
what should have come instead.

```java
// bad
assertEquals(fails, thrown instanceof IOException);

// good
assertEquals(fails ? IOException.class : null, thrown == null ? null : thrown.getClass());
```

**Excuse it when:** any other result really is right.

## GrowsPieceByPiece

**Finds:** a piece is joined to a stored string with `+` and worked out again as a whole, in a method that is called
in a loop.

**Why it is a bug:** every piece copies all that came before it. Ten times the pieces take a hundred times as long.

```java
// bad
void add(String text) {
    text = last.text + text;
    last.text = text;
}

// good
void add(String text) {
    last.builder.append(text);
}
```

**Excuse it when:** the whole stays short, such as one printed line.

## JoinsAfterTelling

**Finds:** a method that runs listeners first and then does `field = this`, which is how an object takes its place
in a queue or chain.

**Why it is a bug:** a listener that does the same thing again finds the old state, and the two then replace each
other.

```java
// bad
fireStarted();
last = this;

// good
last = this;
fireStarted();
```

**Excuse it when:** nothing that runs there looks at the field.

## KeepsOldRows

**Finds:** a `@Modifying` query without `clearAutomatically`, where some caller reads the same object before and after
the update.

**Why it is a bug:** the update changes the database and not the objects that the session already loaded. The second
read answers with the old values.

```java
// bad
@Modifying
@Query("update Account a set a.open = false where a.id = :id")
int block(String id);

// good
@Modifying(clearAutomatically = true)
@Query("update Account a set a.open = false where a.id = :id")
int block(String id);
```

**Excuse it when:** the caller uses nothing that the update changes.

## KeywordsByHand

**Finds:** a loop over keywords such as `"class"` or `"import"` that looks each one up in a source with `indexOf`,
`find` or `search`.

**Why it is a bug:** the word is found in comments and strings too. `// this class is old` then counts as a class.

```java
// bad
for (String k : new String[] {"class", "interface"}) {
    at = indexOfWord(source, k);
}

// good
String code = withoutCommentsAndTexts(source);
for (String k : new String[] {"class", "interface"}) {
    at = indexOfWord(code, k);
}
```

**Excuse it when:** comments and texts are already out of the source.

## LatchOfAllTests

**Finds:** a `CountDownLatch`, `CompletableFuture` or `CyclicBarrier` in a field of a test class with
`@TestInstance(PER_CLASS)` and more than one test.

**Why it is a bug:** all tests share the field. The first test opens the latch, and the others no longer wait for
anything.

```java
// bad
private final CountDownLatch done = new CountDownLatch(1);

// good: each test makes its own
@Test
void saves() {
    CountDownLatch done = new CountDownLatch(1);
}
```

**Excuse it when:** the tests mean to share one event.

## LineStartEveryTime

**Finds:** `text.lastIndexOf('\n', pos)` in a method that is called in a loop over the same text.

**Why it is a bug:** every call goes back to the start of the line. In a minified file the line is the whole file, so
twice the size takes four times as long.

```java
// bad
for (int i = 0; i < src.length(); i++) {
    column = i - src.lastIndexOf('\n', i - 1);
}

// good
int lineStart = 0;
for (int i = 0; i < src.length(); i++) {
    column = i - lineStart + 1;
    if (src.charAt(i) == '\n') {
        lineStart = i + 1;
    }
}
```

**Excuse it when:** the loop goes round only a few times for a file.

## NameWithoutUnderscore

**Finds:** a `while` loop that walks along a name with `Character.isLetterOrDigit`, in a method that never mentions
`'_'`.

**Why it is a bug:** names may hold an underscore. `my_name` is cut in two.

```java
// bad
while (from > 0 && Character.isLetterOrDigit(s.charAt(from - 1))) {
    from--;
}

// good
while (from > 0 && (Character.isLetterOrDigit(s.charAt(from - 1)) || s.charAt(from - 1) == '_')) {
    from--;
}
```

**Excuse it when:** what is read is no name, or its language has no underscore in it.

## NeverAnswers

**Finds:** a `ConnectionRequest` that calls its callback when an answer arrives, and overrides none of the methods
that handle a failure.

**Why it is a bug:** when the connection fails, whoever waits for the callback waits forever.

```java
// bad
protected void postResponse() {
    callback.onSucess(result);
}

// good: the same, and
protected void handleException(Exception err) {
    callback.onError(this, err, 0, err.getMessage());
}
```

**Excuse it when:** the caller learns of a failure in another way.

## NeverNull

**Finds:** `getX() == null`, where the field behind `getX()` starts as an enum value and can never become null.

**Why it is a bug:** the test is always false. Whoever wrote it meant "not set", and for that the enum has a value of
its own.

```java
// bad
if (node.getState() == null) {
    useDefault();
}

// good
if (node.getState() == State.UNSET) {
    useDefault();
}
```

**Excuse it when:** a subclass can answer null.

## NotCharged

**Finds:** in the script engines, a loop or a copy that grows with the script's data, and no charge for it.

**Why it is a bug:** scripts have a budget so that a hostile one cannot run forever. One cheap call on a huge list
does a lot of work for free.

```java
// bad
static List<Object> concat(Ctx c, int line, List<Object> l) {
    return new ArrayList<Object>(l);
}

// good
static List<Object> concat(Ctx c, int line, List<Object> l) {
    c.charge(l.size(), line);
    return new ArrayList<Object>(l);
}
```

**Excuse it when:** the size has a small, fixed limit, or the caller has paid. Name which.

## NotesOnlyFirst

**Finds:** a cause is noted (`saw`, `noted`, `traced`, `hinted`) only inside an `if` that asks whether a flag is still
unset.

**Why it is a bug:** the first cause sets the flag, and all later ones are lost. A report that should name every
reason for a permission names one.

```java
// bad
if (!usesCamera && cls.startsWith("camera/")) {
    usesCamera = true;
    saw(cls);
}

// good
if (cls.startsWith("camera/")) {
    usesCamera = true;
    saw(cls);
}
```

**Excuse it when:** only the first one is the cause.

## NumberedOnArrival

**Finds:** a counter that tells new requests from old ones is raised in the code that receives an answer.

**Why it is a bug:** it counts answers and not requests. A late answer to an old request gets the highest number and
replaces the newer one.

```java
// bad
void show(String answer) {
    final int mine = ++newest;
    load(answer, x -> { if (mine == newest) { display(x); } });
}

// good: take the number when asking
void ask(String question) {
    final int mine = ++newest;
    send(question, x -> { if (mine == newest) { display(x); } });
}
```

**Excuse it when:** the answers are sure to arrive in the order they were asked for.

## OlderReplacesNewer

**Finds:** a result worked out beside the event thread is stored or shown through `callSerially`, and nothing asks
whether it is still wanted.

**Why it is a bug:** two of these can run at once. When the older one is slower, it arrives last and replaces the
newer result.

```java
// bad
String answer = load(query);
CN.callSerially(() -> results = answer);

// good
String answer = load(query);
CN.callSerially(() -> {
    if (turn == newestTurn) {
        results = answer;
    }
});
```

**Excuse it when:** only one can run at a time, or old answers are turned away before.

## QuotesByHand

**Finds:** code that flips a flag at every quote, or takes the next quote for the end of a text, and has no case for
a backslash.

**Why it is a bug:** an escaped quote ends the text too early. After `"a\"b"`, everything is read the wrong way
round.

```java
// bad
if (c == '"') {
    inText = !inText;
}

// good
if (c == '\\' && inText) {
    i++;
} else if (c == '"') {
    inText = !inText;
}
```

**Excuse it when:** the format has no escapes, or doubles its quotes as SQL does, and the result is still right.

## ReadsOnce

**Finds:** one `in.read(buffer)` whose count is used as if everything had arrived. This one reads tests too.

**Why it is a bug:** a stream may give a part. It works with a small file and fails now and then on a network.

```java
// bad
int n = in.read(b);
return new String(b, 0, n);

// good
int n = 0;
int r;
while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
    n += r;
}
return new String(b, 0, n);
```

**Excuse it when:** any part will do, for example because the caller comes back for the rest.

## RemovesThenRefuses

**Finds:** something is removed, closed or cleared, and the next call can refuse its argument with an exception.

**Why it is a bug:** when it refuses, the first step is already done. A move to a wrong position loses what was to be
moved.

```java
// bad
remove(from);
insert(to);

// good
if (to < 0 || to > size() - 1) {
    throw new IndexOutOfBoundsException();
}
remove(from);
insert(to);
```

**Excuse it when:** the argument was checked before, or losing it is what the caller expects.

## ReservedThenFails

**Finds:** a name is added to a set field, then comes a `try` with a `catch`, and nothing in the method removes the
name.

**Why it is a bug:** when the work fails, the name still counts as taken. A second try is refused although the first
one did nothing.

```java
// bad
taken.add(name);
try {
    save(name);
} catch (IOException e) {
    log(e);
}

// good
taken.add(name);
try {
    save(name);
} catch (IOException e) {
    taken.remove(name);
    log(e);
}
```

**Excuse it when:** the name should count as used after a failure too.

## SilentAndUnanswered

**Finds:** `setFailSilently(true)` on a `ConnectionRequest` that tells its caller through a callback.

**Why it is a bug:** when a silent request cannot connect, the network manager only logs it. None of the request's
handlers runs, so the callback is never called.

Inside the framework, a request that has to stay silent implements `com.codename1.impl.HandlesSilentFailure`, and is
then told.

```java
// bad
request.setFailSilently(true);

// good: leave it out, and handle the failure in the request
protected void handleException(Exception err) {
    callback.onError(this, err, 0, err.getMessage());
}
```

**Excuse it when:** nobody waits for this answer.

## SizeFromInput

**Finds:** an array is allocated with a length that was just read from a stream, and nothing checks the length.

**Why it is a bug:** a broken or hostile file says two billion, and the application runs out of memory before it reads
a byte.

```java
// bad
int len = in.readInt();
byte[] data = new byte[len];

// good
int len = in.readInt();
if (len < 0 || len > MAX) {
    throw new IOException("length " + len);
}
byte[] data = new byte[len];
```

**Excuse it when:** our own code wrote the file, and no stranger can.

## SkipsPastTheEnd

**Finds:** `skip` or `skipBytes` on a file, buffered or data stream.

**Why it is a bug:** a file stream skips past its end and reports success. A truncated file is taken for a whole one.

```java
// bad
if (in.skip(n) < n) {
    throw new EOFException();
}

// good: the last byte is read, which shows that it is there
if (in.skip(n - 1) < n - 1 || in.read() < 0) {
    throw new EOFException();
}
```

**Excuse it when:** the bytes are in memory, or a read right after it fails past the end.

## SumOverflows

**Finds:** `a + b > size` as a range check, where both `a` and `b` are arguments of a method that is not private.

**Why it is a bug:** for large numbers the sum turns negative, and the check lets them pass.

```java
// bad
if (index < 0 || index + count > size()) {
    throw new IndexOutOfBoundsException();
}

// good
if (index < 0 || count < 0 || index > size() || count > size() - index) {
    throw new IndexOutOfBoundsException();
}
```

**Excuse it when:** both numbers are known to be small.

## TimerPastDeadline

**Finds:** `setTimeout` with a fixed time, reached from code that has a deadline.

**Why it is a bug:** the caller has two seconds left and the timer waits ten. The answer comes when nobody is
waiting any more.

```java
// bad
CN.setTimeout(10000, () -> answer(null));

// good
CN.setTimeout((int) Math.min(10000, deadline - System.currentTimeMillis()), () -> answer(null));
```

**Excuse it when:** nobody with a deadline waits for this timer.

## UnpaidOverload

**Finds:** in the script engines, a call to a method that has an overload taking the script's context (`Ctx`), and the
one without it is called.

**Why it is a bug:** the one with the context charges the script's budget for the work. This one does the work for
free.

```java
// bad
return Ops.toStr(v, true);

// good
return Ops.toStr(v, true, c);
```

**Excuse it when:** the value is known to be small, or the work is not done for the script.

## UnsafeCache

**Finds:** in backend code, a static field or array element that is filled on first use without a lock.

**Why it is a bug:** a server runs this on many threads. Another thread can see the object before it is complete, and
fail now and then.

```java
// bad
if (table == null) {
    table = build();
}
return table;

// good
private static synchronized int[] table() {
    if (table == null) {
        table = build();
    }
    return table;
}
```

**Excuse it when:** only one thread can get here.

## VisitsAgain

**Finds:** a method that calls itself for each interface, import or dependency, and keeps no note of where it has
been.

**Why it is a bug:** what two things share is visited twice, and doubles again at every level. A ring never ends.

```java
// bad
for (Type t : interfaces) {
    if (t.is(name)) {
        return true;
    }
}

// good
for (Type t : interfaces) {
    if (visited.add(t) && t.is(name, visited)) {
        return true;
    }
}
```

**Excuse it when:** it is known to nest only a few levels, and cannot form a ring.

## WrapperMissesThis

**Finds:** a public method that calls two or more public methods of its own class, where a class that wraps this one
passes on the others and not this one.

**Why it is a bug:** a wrapper that takes a lock for each call takes it for every step here and lets go in between.
Another thread can get in halfway.

```java
// bad: Locked wraps Store and overrides put and remove, but not replace
public void replace(String k, String v) {
    remove(k);
    put(k, v);
}

// good: in Locked
public void replace(String k, String v) {
    synchronized (lock) {
        inner.replace(k, v);
    }
}
```

**Excuse it when:** all calls come from one thread, or the steps need not stay together.
