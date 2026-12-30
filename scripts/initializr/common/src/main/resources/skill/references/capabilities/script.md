# com.codename1.script

Public API in `com.codename1.script` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.script |  | com.codename1.script | Sandboxed JavaScript and Python interpreters for scripting an application. | 
ScriptDebugger |  | com.codename1.script.ScriptDebugger | A debugger for the JavaScript and Python interpreters: breakpoints, stepping, pausing, the call stack, the variables of each frame and watch expressions. | 
ScriptEngine |  | com.codename1.script.ScriptEngine | Runs JavaScript or Python source inside the application, with no reflection and no access to anything the host did not hand it. | 
ScriptException |  | com.codename1.script.ScriptException | A script failed: a syntax error, a runtime error, an uncaught throw or raise, or a limit on steps or call depth. | 
ScriptFunction |  | com.codename1.script.ScriptFunction | A function scripts can call: a host function the application registers, or a script function handed back to Java. | 
ScriptObject |  | com.codename1.script.ScriptObject | An application object scripts can use: office.sheet.value("A1") reads member sheet of the object bound to office, then calls its member value. | 
