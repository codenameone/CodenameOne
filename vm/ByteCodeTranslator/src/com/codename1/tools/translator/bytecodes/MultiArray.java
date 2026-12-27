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

package com.codename1.tools.translator.bytecodes;

import com.codename1.tools.translator.ByteCodeClass;
import java.util.List;
import com.codename1.tools.translator.classfile.Opcodes;

public class MultiArray extends Instruction {
    private String desc;
    private int dims;
    private String actualType;
    
    public MultiArray(String desc, int dims) {
        super(Opcodes.MULTIANEWARRAY);
        this.desc = desc;
        this.dims = dims;
    }

    public String getDesc() {
        return desc;
    }

    public int getDimensionsToAllocate() {
        return dims;
    }
    
    @Override
    public void addDependencies(List<String> dependencyList) {
        String t = desc.replace('.', '_').replace('/', '_').replace('$', '_').replace('-', '_');
        t = unarray(t);
        actualType = t;
        if(t != null && !dependencyList.contains(t)) {
            dependencyList.add(t);
        }
        if(actualType == null) {
            // primitive array
            switch(desc.charAt(desc.length() - 1)) {
                case 'I':
                    actualType = "JAVA_INT";
                    break;
                case 'J':
                    actualType = "JAVA_LONG";
                    break;
                case 'B':
                    actualType = "JAVA_BYTE";
                    break;
                case 'S':
                    actualType = "JAVA_SHORT";
                    break;
                case 'F':
                    actualType = "JAVA_FLOAT";
                    break;
                case 'D':
                    actualType = "JAVA_DOUBLE";
                    break;
                case 'Z':
                    actualType = "JAVA_BOOLEAN";
                    break;
                case 'C':
                    actualType = "JAVA_CHAR";
                    break;
            }
        }
        // By rank, so `new int[2][3][][]` (rank four, two sizes) is refused here with the
        // message addArrayType gives for any array deeper than three. That is deliberate, not
        // a regression: registered and allocated by its two sizes it used to build, but as an
        // int[][] whose rows held 4-byte ints, so storing an int[][] in one wrote a pointer past
        // the row and the collector never marked it -- memory corruption, not a working array.
        // The runtime has no rank-four array class to give the outermost level, and
        // `new int[2][][][]` (ANEWARRAY) was already refused the same way.
        ByteCodeClass.addArrayType(actualType, getRank());
    }

    /// The rank of the array the instruction makes, from its descriptor: `new int[6][5][]`
    /// is `[[[I`, rank three, with only two dimensions on the stack. The allocator, the
    /// array classes and the element size of every level follow the rank, never the count
    /// of sizes -- read from the sizes, that array was an `int[][]` whose rows held ints, a
    /// reference stored in one wrote past its end and the collector never saw it.
    public int getRank() {
        int rank = 0;
        while (rank < desc.length() && desc.charAt(rank) == '[') {
            rank++;
        }
        return rank;
    }

    @Override
    public void appendInstruction(StringBuilder b, List<Instruction> l) {
        switch(getRank()) {
            case 2:
                b.append("    SP -= ").append(dims).append("; PUSH_OBJ(alloc2DArray(threadStateData, ");
                switch(dims) {
                    case 1:
                        // alloc2DArray takes the inner length first, as alloc3DArray does
                        b.append("-1, (*SP).data.i");
                        break;
                    case 2:
                        b.append("(*(SP+1)).data.i, (*SP).data.i");
                        break;
                }
                b.append(", &class_array2__");
                b.append(actualType);
                b.append(", &class_array1__");
                b.append(actualType);
                b.append(", sizeof(");
                if(actualType.startsWith("JAVA_")) {
                    b.append(actualType);
                } else {
                    b.append("JAVA_OBJECT");
                }
                b.append("))); /* MULTIANEWARRAY */\n");
                break;
                
            case 3:
                // alloc3DArray params are (innermost, middle, outermost).
                // JVM stack: outermost at the bottom, innermost-of-specified at
                // the top, so after "SP -= dims" SP[0]..SP[dims-1] hold the
                // values outermost..innermost. Any unspecified inner dims are
                // passed as -1.
                //
                // Emitting "alloc3DArray(td, POP_INT(), POP_INT(), POP_INT())"
                // is unsafe -- C does not specify function argument evaluation
                // order, so clang on iOS can pop them in reverse and silently
                // swap the dimensions. Use PEEK semantics with explicit SP
                // adjustment instead (same pattern as the 2D case above and
                // the PUTFIELD fix from issue #3108).
                b.append("    SP -= ").append(dims).append("; PUSH_OBJ(alloc3DArray(threadStateData, ");
                switch(dims) {
                    case 1:
                        b.append("-1, -1, (*SP).data.i");
                        break;

                    case 2:
                        b.append("-1, (*(SP+1)).data.i, (*SP).data.i");
                        break;

                    case 3:
                        b.append("(*(SP+2)).data.i, (*(SP+1)).data.i, (*SP).data.i");
                        break;
                }
                b.append(", &class_array3__");
                b.append(actualType);
                b.append(", &class_array2__");
                b.append(actualType);
                b.append(", &class_array1__");
                b.append(actualType);
                b.append(", sizeof(");
                if(actualType.startsWith("JAVA_")) {
                    b.append(actualType);
                } else {
                    b.append("JAVA_OBJECT");
                }
                b.append("))); /* MULTIANEWARRAY */\n");
                break;

            case 4:
                // See comment on case 3 -- same rationale. alloc4DArray params
                // are (innermost, depth-2, depth-3, outermost).
                b.append("    SP -= ").append(dims).append("; PUSH_OBJ(alloc4DArray(threadStateData, ");
                switch(dims) {
                    case 1:
                        b.append("-1, -1, -1, (*SP).data.i");
                        break;

                    case 2:
                        b.append("-1, -1, (*(SP+1)).data.i, (*SP).data.i");
                        break;

                    case 3:
                        b.append("-1, (*(SP+2)).data.i, (*(SP+1)).data.i, (*SP).data.i");
                        break;

                    case 4:
                        b.append("(*(SP+3)).data.i, (*(SP+2)).data.i, (*(SP+1)).data.i, (*SP).data.i");
                        break;
                }
                b.append(", &class_array4__");
                b.append(actualType);
                b.append(", &class_array3__");
                b.append(actualType);
                b.append(", &class_array2__");
                b.append(actualType);
                b.append(", &class_array1__");
                b.append(actualType);
                b.append(", sizeof(");
                if(actualType.startsWith("JAVA_")) {
                    b.append(actualType);
                } else {
                    b.append("JAVA_OBJECT");
                }
                b.append("))); /* MULTIANEWARRAY */\n");
                break;
        }
        
    }

}
