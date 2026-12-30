/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline;

import com.codename1.io.CharArrayReader;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.NetworkManager;
import com.codename1.io.RequestAuthorizer;
import com.codename1.ui.CN;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.net.Session;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The other person in a test. The app on screen is one user; a dispatcher
/// and a technician are two, so the second one acts through the API directly, with their own token.
///
/// Their requests opt out of the app's authorizer, which would otherwise put
/// the on-screen user's token on anything sent to `/api`.
public final class Actor {
    private final String token;
    /// What the last request was answered with; 0 for no answer.
    public int status;

    /// One sign-in for each account in a test. The server limits how often an
    /// address may sign in, as it should, and a test that signed in again for
    /// every step would be turned away by it.
    private static final Map<String, Actor> SIGNED_IN = new HashMap<String, Actor>();

    private Actor(String token) {
        this.token = token;
    }

    /// The server was started again, and knows none of the tokens.
    static void forget() {
        SIGNED_IN.clear();
    }

    /// The answer, or a failure that says what the server had against it.
    private Map<String, Object> answered(Map<String, Object> answer, String what) {
        if (status != 200) {
            throw new RuntimeException(what + " was answered with " + status);
        }
        return answer;
    }

    /// Signs `email` in the way the app does, and keeps the token to itself.
    public static Actor signIn(String email) {
        Actor known = SIGNED_IN.get(email);
        if (known != null) {
            return new Actor(known.token);
        }
        Actor fresh = authenticate(email);
        SIGNED_IN.put(email, fresh);
        return fresh;
    }

    /// Whether `email` can sign in at this moment, asked of the server and
    /// kept by nobody: this is how a test sees a blocked account refused.
    static boolean canSignIn(String email) {
        try {
            authenticate(email);
            return true;
        } catch (RuntimeException refused) {
            return false;
        }
    }

    private static Actor authenticate(String email) {
        final String[] token = new String[1];
        final String[] problem = new String[1];
        CN.callSerially(() -> Session.authenticate(email, E2e.PASSWORD,
                tokens -> token[0] = tokens.getAccessToken(),
                (status, message) -> problem[0] = status + " " + message));
        long deadline = System.currentTimeMillis() + 30000;
        while (token[0] == null && problem[0] == null && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException stop) {
                break;
            }
        }
        if (token[0] == null) {
            throw new RuntimeException("Could not sign " + email + " in: " + problem[0]);
        }
        return new Actor(token[0]);
    }

    /// A list is in what this answers under "root".
    public Map<String, Object> get(String path) {
        return send("GET", path, null);
    }

    public Map<String, Object> put(String path, String json) {
        return send("PUT", path, json);
    }

    public Map<String, Object> post(String path, String json) {
        return send("POST", path, json == null ? "{}" : json);
    }

    private Map<String, Object> send(String method, String path, String json) {
        ConnectionRequest request = new ConnectionRequest();
        request.setUrl(AppConfig.serverUrl() + path);
        request.setHttpMethod(method);
        request.setPost(json != null);
        if (json != null) {
            request.setContentType("application/json");
            request.setRequestBody(json);
        }
        request.addRequestHeader("Authorization", "Bearer " + token);
        request.setAuthorizer(RequestAuthorizer.NONE);
        request.setReadResponseForErrors(true);
        request.setFailSilently(true);
        request.setDuplicateSupported(true);
        NetworkManager.getInstance().addToQueueAndWait(request);
        status = request.getResponseCode();
        byte[] body = request.getResponseData();
        if (body == null || body.length == 0 || body[0] != '{' && body[0] != '[') {
            return new HashMap<String, Object>();
        }
        try {
            return new JSONParser().parseJSON(new CharArrayReader(
                    new String(body, "UTF-8").toCharArray()));
        } catch (IOException malformed) {
            return new HashMap<String, Object>();
        }
    }

    /// Gives `job` to whoever can take it, as a dispatcher.
    ///
    /// @return whether somebody could
    static boolean giveAway(JobDto job) {
        Actor dispatcher = signIn(E2e.DISPATCH);
        for (int tech = 101; tech <= 112; tech++) {
            if (!job.techId().equals("t" + tech)) {
                Map<String, Object> answer = dispatcher.answered(dispatcher.post("/api/dispatch/move", "{\"jobId\":\"" + job.id()
                        + "\",\"techId\":\"t" + tech + "\",\"start\":" + job.plannedStart() + ",\"apply\":true}"),
                        "Moving " + job.id());
                if ("true".equals(String.valueOf(answer.get("ok")))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The jobs of `techId` nobody has set off for, of any day: today may have only
    /// one left.
    static List<String> scheduled(String techId) {
        List<String> out = new ArrayList<String>();
        Actor dispatcher = signIn(E2e.DISPATCH);
        Map<String, Object> board = dispatcher.answered(dispatcher.get("/api/dispatch/board?day=0&days=7"), "The board");
        for (Object each : (List<?>) board.get("jobs")) {
            Map<?, ?> found = (Map<?, ?>) each;
            if (techId.equals(found.get("techId")) && "SCHEDULED".equals(found.get("status"))) {
                out.add(String.valueOf(found.get("id")));
            }
        }
        return out;
    }

    public static String text(Map<String, Object> json, String key) {
        Object value = json.get(key);
        return value instanceof String ? (String) value : "";
    }
}
