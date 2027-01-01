/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package reviewrules;

import java.util.Set;
import java.util.regex.Pattern;

/// What the rules know about the JDK, the framework and the platforms. Everything else is worked out from these.
final class Known {
    /// "type.method" whose function argument runs after the call returned, or on another thread.
    private static final Pattern LATER = Pattern.compile("(java\\.lang\\.Thread\\.<init>|java\\.util\\.Timer\\.schedule.*"
            + "|java\\.util\\.concurrent\\..*(Executor|Service|Pool|Future)\\.(execute|submit|schedule.*|runAsync|supplyAsync|then.*|whenComplete.*|exceptionally|handle.*)"
            + "|com\\.codename1\\.ui\\.(Display|CN|CN1Constants)\\.(callSerially(OnIdle)?|setTimeout|setInterval|startThread|scheduleBackgroundTask)"
            + "|com\\.codename1\\.util\\.(AsyncResource|promise\\.Promise)\\.(ready|except|onResult|addObserver|then|thenAsync)"
            + "|com\\.codename1\\.util\\.EasyThread\\.run|com\\.codename1\\.ui\\.util\\.UITimer\\.(timer|<init>|schedule)"
            + "|com\\.codename1\\.io\\.ConnectionRequest\\.add(Response|Exception|ResponseCode)Listener"
            + "|com\\.codename1\\.io\\.NetworkManager\\.add(Progress|Error)Listener"
            + "|android\\.os\\.Handler\\.post.*|android\\.app\\.Activity\\.runOnUiThread|.*\\.addOn(Success|Failure|Complete)Listener"
            + "|org\\.teavm\\.jso\\.browser\\.Window\\.(setTimeout|setInterval|requestAnimationFrame))\\(.*\\)#\\d+");
    private static final Pattern BLOCKS = Pattern.compile("(java\\.lang\\.Thread\\.(sleep|join)|java\\.lang\\.Object\\.wait"
            + "|java\\.util\\.concurrent\\..*\\.(await|get|take|acquire|invokeAll|awaitTermination)"
            + "|java\\.lang\\.Process\\.waitFor|java\\.net\\..*\\.(connect|accept|getInputStream|getResponseCode|openStream)"
            + "|com\\.codename1\\.io\\.NetworkManager\\.addToQueueAndWait|com\\.codename1\\.ui\\.(Display|CN)\\.(invokeAndBlock|callSeriallyAndWait)"
            + "|com\\.codename1\\.io\\.ConnectionRequest\\.(get|post|getResponse.*|fetchJSON.*)|com\\.codename1\\.util\\.AsyncResource\\.(get|await))\\(.*");
    static final Pattern WAITS = Pattern.compile("(java\\.lang\\.Thread\\.(sleep|<init>|start)|java\\.lang\\.Object\\.wait\\(\\)|java\\.util\\.Timer\\..*"
            + "|java\\.util\\.concurrent\\.Executor.*|com\\.codename1\\.io\\.NetworkManager\\.addToQueue.*).*");
    /// Names that say a class tells somebody else's code.
    static final Pattern LISTENER = Pattern.compile("(?i).*(listener|callback|observer|hook)$");
    /// Results that say whether the work was done.
    static final Pattern OUTCOME = Pattern.compile("(java\\.io\\.File\\.(delete|renameTo|createNewFile|setLastModified|setExecutable)"
            + "|java\\.util\\.concurrent\\..*\\.(tryLock|tryAcquire|offer|await|awaitTermination)|java\\.lang\\.Process\\.waitFor\\(long.*"
            + "|java\\.io\\.\\w*InputStream\\.(read|skip))\\(.*|java\\.io\\.\\w*InputStream\\.(read|skip)\\(.*");
    /// Collections and fields that keep state between calls.
    static final Set<String> CHANGES = Set.of("put", "add", "remove", "clear", "addAll", "removeAll", "putAll", "poll", "push", "pop", "offer");

    private Known() {
    }

    static boolean isLater(String place) {
        return place.startsWith("sdk.") || LATER.matcher(place).matches();
    }

    static boolean isBlocking(String method) {
        return BLOCKS.matcher(method).matches();
    }
}
