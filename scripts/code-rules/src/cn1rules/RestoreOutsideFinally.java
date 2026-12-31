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
import net.sourceforge.pmd.lang.java.ast.ASTAssignmentExpression;
import net.sourceforge.pmd.lang.java.ast.ASTBlock;
import net.sourceforge.pmd.lang.java.ast.ASTExpression;
import net.sourceforge.pmd.lang.java.ast.ASTFinallyClause;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTVariableAccess;
import net.sourceforge.pmd.lang.java.ast.ASTVariableId;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRulechainRule;

/** A field is saved in a local, changed, and put back where a throw in between skips it. */
public class RestoreOutsideFinally extends AbstractJavaRulechainRule {
    /** What reads or compiles one input is thrown away when that fails, state and all. */
    private static final Pattern USED_ONCE = Pattern.compile(
            "\\w*(Reader|Writer|Parser|Compiler|Emitter|Transpiler|Translator|Lexer|Decoder|Format|Zstd)");

    public RestoreOutsideFinally() {
        super(ASTAssignmentExpression.class);
    }

    @Override
    public Object visit(ASTAssignmentExpression restore, Object data) {
        ASTExpression from = restore.getRightOperand();
        if (restore.isCompound() || !Trees.isField(restore.getLeftOperand()) || !(from instanceof ASTVariableAccess)
                || restore.ancestors(ASTFinallyClause.class).nonEmpty()) {
            return null;
        }
        ASTTypeDeclaration top = restore.ancestors(ASTTypeDeclaration.class).last();
        if (top != null && USED_ONCE.matcher(top.getSimpleName()).matches()) {
            return null;
        }
        ASTVariableAccess saved = (ASTVariableAccess) from;
        ASTVariableId local = saved.getReferencedSym() == null ? null : saved.getReferencedSym().tryGetNode();
        if (local == null || !local.isLocalVariable() || local.getInitializer() == null) {
            return null;
        }
        String field = Trees.text(restore.getLeftOperand());
        if (!Trees.text(local.getInitializer()).equals(field)) {
            return null;
        }
        ASTBlock scope = local.ancestors(ASTBlock.class).first();
        int changed = -1;
        for (ASTAssignmentExpression a : scope.descendants(ASTAssignmentExpression.class)) {
            if (a != restore && Trees.text(a.getLeftOperand()).equals(field)) {
                if (a.ancestors(ASTFinallyClause.class).nonEmpty()) {
                    return null;
                }
                if (Trees.start(a) > Trees.end(local) && Trees.start(a) < Trees.start(restore)) {
                    changed = changed < 0 ? Trees.end(a) : changed;
                }
            }
        }
        if (changed < 0) {
            return null;
        }
        for (ASTMethodCall c : scope.descendants(ASTMethodCall.class)) {
            if (Trees.start(c) > changed && Trees.end(c) < Trees.start(restore)) {
                asCtx(data).addViolation(restore, field, c.getMethodName(), c.getBeginLine());
                return null;
            }
        }
        return null;
    }
}
