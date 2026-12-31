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
import net.sourceforge.pmd.lang.java.ast.ASTBlock;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTExpressionStatement;
import net.sourceforge.pmd.lang.java.ast.ASTLambdaExpression;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTPrimitiveType;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** A wait or an attempt says by its result whether it worked, and nobody looks. */
public class IgnoredOutcome extends AbstractJavaRulechainRule {
    private static final Pattern OURS = Pattern.compile("(await|waitFor|waitUntil|settle|onEdt|tryTo|tryLock|acquire)\\w*");

    private static final Pattern UNIT = Pattern.compile("(.*\\.)?((NANO|MICRO|MILLI)?SECONDS|MINUTES|HOURS|DAYS|\\w*[uU]nit)");

    private static final Pattern KILLED = Pattern.compile(".*(destroy(Forcibly)?|shutdownNow)\\(\\).*", Pattern.DOTALL);

    public IgnoredOutcome() {
        super(ASTMethodCall.class);
    }

    @Override
    public Object visit(ASTMethodCall call, Object data) {
        if (!(call.getParent() instanceof ASTExpressionStatement)) {
            return null;
        }
        String name = call.getMethodName();
        int args = call.getArguments().size();
        boolean timed = args == 2 && UNIT.matcher(Trees.text(call.getArguments().get(1))).matches() && (name.equals("await") || name.equals("awaitTermination") || name.equals("waitFor")
                || name.equals("tryLock") || name.equals("tryAcquire"));
        boolean attempt = args == 0 && call.getQualifier() != null
                && (name.equals("tryLock") || name.equals("tryAcquire"));
        if (!timed && !attempt && !(OURS.matcher(name).matches() && answersBoolean(call))) {
            return null;
        }
        if (timed && (isCleanup(call) || holdsAFake(call))) {
            return null;
        }
        asCtx(data).addViolation(call, name);
        return null;
    }

    /** After a kill there is nothing left to do about a process that stays. */
    private static boolean isCleanup(ASTMethodCall call) {
        ASTBlock block = call.ancestors(ASTBlock.class)
                .filter(b -> b.getParent() instanceof ASTExecutableDeclaration
                        || b.getParent() instanceof ASTLambdaExpression).first();
        return block != null && KILLED.matcher(Trees.text(block).substring(0,
                Trees.end(call) - Trees.start(block)).replaceAll("//[^\n]*", " ")).matches();
    }

    /** A worker that a test keeps busy until it is let go: the test itself asserts what follows. */
    private static boolean holdsAFake(ASTMethodCall call) {
        ASTTypeDeclaration top = call.ancestors(ASTTypeDeclaration.class).last();
        return top != null && top.getSimpleName().endsWith("Test")
                && (call.ancestors(ASTLambdaExpression.class).nonEmpty()
                || call.ancestors(ASTTypeDeclaration.class).first() != top);
    }

    private static boolean answersBoolean(ASTMethodCall call) {
        for (ASTMethodDeclaration m : Trees.sameClass(call)) {
            if (m.getResultTypeNode() instanceof ASTPrimitiveType
                    && "boolean".equals(Trees.text(m.getResultTypeNode()))) {
                return true;
            }
        }
        return false;
    }
}
