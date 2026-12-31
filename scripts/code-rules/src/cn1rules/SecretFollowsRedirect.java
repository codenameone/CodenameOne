/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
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
package cn1rules;

import java.util.regex.Pattern;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** A secret in a header of its own name goes wherever a redirect sends it. */
public class SecretFollowsRedirect extends AbstractJavaRulechainRule {
    private static final Pattern SECRET = Pattern.compile(
            ".*([tT]oken|[sS]ecret|[pP]assword|[aA][pP][iI][-_]?[kK][eE][yY]|[cC]redential).*", Pattern.DOTALL);
    private static final Pattern DECIDED = Pattern.compile(".*[fF]ollowRedirects\\s*\\(.*", Pattern.DOTALL);

    public SecretFollowsRedirect() {
        super(ASTMethodCall.class);
    }

    @Override
    public Object visit(ASTMethodCall c, Object data) {
        String name = c.getMethodName();
        int args = c.getArguments().size();
        if (args != 2 || !(name.equals("addRequestHeader") || name.equals("setRequestProperty")
                || name.equals("addRequestProperty") || name.equals("header"))) {
            return null;
        }
        String header = Trees.text(c.getArguments().get(0));
        // ConnectionRequest and the JDK both drop these two when a redirect leaves the origin.
        if (header.equalsIgnoreCase("\"Authorization\"") || header.equalsIgnoreCase("\"Cookie\"")
                // Headers of an answer, not of a request.
                || header.startsWith("\"Set-") || header.startsWith("\"Access-Control-")
                || !SECRET.matcher(Trees.text(c.getArguments())).matches()) {
            return null;
        }
        if (Trees.text(c).startsWith("WebSocket.")) {
            return null; // its handshake is not redirected
        }
        ASTExecutableDeclaration m = Trees.method(c);
        if (m == null || m.getBody() == null
                || DECIDED.matcher(Trees.code(m.getBody())).matches()) {
            return null;
        }
        asCtx(data).addViolation(c, header.replace("\"", ""));
        return null;
    }
}
