# com.codename1.util

Public API in `com.codename1.util` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AsyncResource | async result, Future, ListenableFuture, deferred value | com.codename1.util.AsyncResource | A wrapper for an object that needs to be loaded asynchronously. | 
AsyncResult |  | com.codename1.util.AsyncResult | A callback used by AsyncResource to be able to handle both the success and error case in a single method. | 
Base64 | Base64, encode base64, decode base64 | com.codename1.util.Base64 | This class implements Base64 encoding/decoding functionality as specified in RFC 2045 (http://www.ietf.org/rfc/rfc2045.txt). | 
Bidi |  | com.codename1.util.Bidi | The Unicode Bidirectional Algorithm (UAX #9): the embedding level of every character of a paragraph of mixed left-to-right and right-to-left text, and the order the characters are displayed in. | 
BigDecimal | BigDecimal, arbitrary precision decimal, money math | com.codename1.util.BigDecimal | Class representing a simple version of a big decimal. | 
BigInteger |  | com.codename1.util.BigInteger | A simplified version of big integer from the bouncy castle implementation | 
Callback |  | com.codename1.util.Callback | Simple interface that allows asynchronous code to perform a parameterized callback or failure in a similar way to GWT's callback interface. | 
CallbackAdapter |  | com.codename1.util.CallbackAdapter | Adapter for the {Callback} interface. | 
CallbackDispatcher |  | com.codename1.util.CallbackDispatcher | A utility class for calling Callbacks on the EDT. | 
CaseInsensitiveOrder |  | com.codename1.util.CaseInsensitiveOrder | A string comparator equivalent to String.CASE_INSENSITIVE_ORDER which isn't available in Codename One | 
CharacterArrayCharacterIterator |  | com.codename1.util.regex.CharacterArrayCharacterIterator | Encapsulates char[] as CharacterIterator | 
CharacterIterator |  | com.codename1.util.regex.CharacterIterator | Encapsulates different types of character sources - String, InputStream, ... | 
com.codename1.util |  | com.codename1.util | General utilities classes | 
com.codename1.util.promise |  | com.codename1.util.promise | JavaScript-style Promise for asynchronous Codename One code. | 
com.codename1.util.regex |  | com.codename1.util.regex | Regular expressions that are portable across all platforms. | 
CStringBuilder |  | com.codename1.util.CStringBuilder | This is generally the Apache String builder class refactored here so we can use it regardless of vm limitations/differences for increased performance. | 
DateUtil | date utilities, date math, time ago, same day | com.codename1.util.DateUtil | Utility class for working with dates and timezones. | 
EasyThread | background thread, worker thread, AsyncTask, ExecutorService, coroutine, DispatchQueue, Isolate | com.codename1.util.EasyThread | An easy API for working with threads similar to call serially/and wait that allows us to create a thread and dispatch tasks to it. | 
ExecutorFunction |  | com.codename1.util.promise.ExecutorFunction | Promise API function com.codename1.util.promise.Promise | 
FailureCallback |  | com.codename1.util.FailureCallback | Simple interface that allows asynchronous code to perform a parameterized callback in a similar way to GWT's callback interface. | 
Functor |  | com.codename1.util.promise.Functor | Promise API functor com.codename1.util.promise.Promise | 
Jpeg2000 |  | com.codename1.util.Jpeg2000 | A pure-Java JPEG 2000 decoder, for platforms whose image APIs cannot read the format (most of them) and for the backend, which has no image support of its own for it. | 
LazyValue |  | com.codename1.util.LazyValue | Useful when passing a value that might not exist to a function, e.g. | 
Linkify |  | com.codename1.util.Linkify | Finds web addresses, email addresses and phone numbers in plain text. | 
Matcher |  | com.codename1.util.regex.Matcher | The same shape as java.util.regex.Matcher, over this package's Pattern. | 
MatchResult |  | com.codename1.util.regex.MatchResult | What one match found: the same shape as java.util.regex.MatchResult. | 
MathUtil |  | com.codename1.util.MathUtil | MathUtil for Java ME. | 
OnComplete |  | com.codename1.util.OnComplete | Invoked when a process is completed, this is a generic interface designed to replace the SuccessCallback interface. | 
Pattern |  | com.codename1.util.regex.Pattern | java.util.regex.Pattern for the Codename One runtime: a backtracking matcher written for this module, with the JDK's syntax and the JDK's answers for the constructs it has. | 
PatternSyntaxException |  | com.codename1.util.regex.PatternSyntaxException | The same shape as java.util.regex.PatternSyntaxException: a pattern that is not one, or that uses a construct this runtime does not have -- the description says which. | 
Promise | Promise, Future, CompletableFuture, async await, then | com.codename1.util.promise.Promise | An implementation of Promise for use with Codename One applications. | 
RE | regex, regular expression, Pattern, Matcher, RegExp | com.codename1.util.regex.RE | RE is an efficient, lightweight regular expression evaluator/matcher class. | 
ReaderCharacterIterator |  | com.codename1.util.regex.ReaderCharacterIterator | Encapsulates java.io.Reader as CharacterIterator | 
RECharacter |  | com.codename1.util.regex.RECharacter | (class) | 
RECompiler |  | com.codename1.util.regex.RECompiler | A regular expression compiler class. | 
REDebugCompiler |  | com.codename1.util.regex.REDebugCompiler | A subclass of RECompiler which can dump a regular expression program for debugging purposes. | 
REProgram |  | com.codename1.util.regex.REProgram | A class that holds compiled regular expressions. | 
RESyntaxException |  | com.codename1.util.regex.RESyntaxException | Exception thrown to indicate a syntax error in a regular expression. | 
REUtil |  | com.codename1.util.regex.REUtil | This is a class that contains utility helper methods for this package. | 
RunnableWithResult |  | com.codename1.util.RunnableWithResult | A Runnable like interface that can return a result possibly asynchronously | 
RunnableWithResultSync |  | com.codename1.util.RunnableWithResultSync | A Runnable like interface that can return a result synchronously | 
Simd |  | com.codename1.util.Simd | Portable SIMD API with Java fallback implementations. | 
StreamCharacterIterator |  | com.codename1.util.regex.StreamCharacterIterator | Encapsulates java.io.InputStream as CharacterIterator. | 
StringCharacterIterator |  | com.codename1.util.regex.StringCharacterIterator | Encapsulates String as CharacterIterator. | 
StringReader |  | com.codename1.util.regex.StringReader | (class) | 
StringRegex |  | com.codename1.util.regex.StringRegex | The methods of java.lang.String that take a regular expression, over this package's Pattern: matches, split, replaceAll and replaceFirst, with the JDK's syntax. | 
StringUtil | string utilities, split string, replace all, tokenize, join | com.codename1.util.StringUtil | Various utility methods for manipulating strings | 
SuccessCallback |  | com.codename1.util.SuccessCallback | Simple interface that allows asynchronous code to perform a parameterized callback in a similar way to GWT's callback interface. | 
UndoableEdit |  | com.codename1.util.UndoableEdit | One step an UndoHistory can take back and apply again. | 
UndoHistory | undo redo, undo manager, NSUndoManager | com.codename1.util.UndoHistory | The edits a user made, in order, so they can be undone and redone. | 
UndoHistoryListener |  | com.codename1.util.UndoHistoryListener | Told when what an UndoHistory can undo or redo changes. | 
Wrapper |  | com.codename1.util.Wrapper | Generic object wrapper, as workaround for the issue "Local variables referenced from a lambda expression must be final or effectively final". | 
