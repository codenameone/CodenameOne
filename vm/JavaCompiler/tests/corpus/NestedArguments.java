/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Class bodies and lambdas in the arguments of nested calls, which are typed more than once. */
public class NestedArguments {
    abstract static class Two {
        abstract Object of(Object x, Object y);
    }

    static Object[] all(Object... values) {
        return values;
    }

    static String text(Object o) {
        return o instanceof Object[] ? Arrays.deepToString((Object[]) o)
                : o instanceof Two ? text(((Two) o).of("x", "y")) : String.valueOf(o);
    }

    static Object button(String name, Consumer<Object[]> listener) {
        Object[] event = {name};
        listener.accept(event);
        return event[0];
    }

    static Object made(Supplier<Object> maker) {
        return maker.get();
    }

    static final byte[] BYTES = {10, -85, 127, -128, (byte) 200};
    static final char[] CHARS = {65, 'B', 67};
    static final short[] SHORTS = {-32768, 5, 32767};

    final Object field = all(all(new Two() {
        Object of(Object x, Object y) {
            Object z = y;
            return z;
        }
    }))[0];

    public static void main(String[] args) {
        final String outside = "outside";
        Object[] nested = all(1, all(2, all(new Two() {
            Object of(final Object x, final Object y) {
                class Local {
                    Object q = y;
                }
                final Object[] seen = new Object[1];
                Runnable r = () -> seen[0] = all(all(new Two() {
                    Object of(Object a, Object b) {
                        return x + "" + a + b + outside;
                    }
                }));
                r.run();
                Object inner = ((Object[]) seen[0])[0];
                return text(inner) + new Local().q;
            }
        }, new Two() {
            Object of(Object x, Object y) {
                return x;
            }
        })));
        Object[] deepest = (Object[]) ((Object[]) nested[1])[1];
        System.out.println(nested[0] + " " + text(deepest[0]) + " " + text(deepest[1]));
        System.out.println(deepest[0].getClass().getName() + " " + deepest[1].getClass().getName());
        System.out.println(text(new NestedArguments().field));
        Runnable[] run = {null};
        all(all(run[0] = () -> System.out.println("ran " + outside)));
        run[0].run();
        System.out.println(text(all(all(button("Go", e -> {
            class Counter {
                int n;

                void tick() {
                    Runnable r = () -> n++;
                    r.run();
                    e[0] = e[0] + " " + n;
                }
            }
            new Counter().tick();
        })))));
        System.out.println(text(all(all(made(() -> {
            enum Size { SMALL }
            record Pair(Object a, Object b) { }
            class Maker {
                Object make() {
                    return new Two() {
                        Object of(Object x, Object y) {
                            return new Pair(x, y) + Size.SMALL.name() + outside;
                        }
                    }.of(1, 2);
                }
            }
            return new Maker().make();
        })))));
        System.out.println(made(() -> {
            String word = outside + "!";
            class Base {
                String go() {
                    return word;
                }
            }
            class Derived extends Base {
                final String tail;

                Derived(String tail) {
                    super();
                    this.tail = tail;
                }
            }
            class Last extends Derived {
                Last() {
                    super("?");
                }
            }
            Supplier<Object> late = () -> new Derived("~") {
                String go() {
                    return super.go() + tail + word.length();
                }
            }.go();
            return new Derived("#").go() + new Last().go() + new Last().tail + new Base() { }.go() + late.get();
        }));
        System.out.println(made(() -> {
            int factor = outside.length();
            class Node {
                final int value;

                Node(int value) {
                    this.value = value;
                }

                // Before the first use of factor.
                Node next() {
                    return new Node(value + 1) {
                        int get() {
                            return super.get() * 2;
                        }
                    };
                }

                Node named() {
                    class Third extends Node {
                        Third() {
                            super(3);
                        }
                    }
                    return new Third();
                }

                int get() {
                    return value * factor;
                }
            }
            return new Node(1).next().get() + " " + new Node(1).named().get();
        }));
        System.out.println(Arrays.toString(BYTES) + Arrays.toString(CHARS) + Arrays.toString(SHORTS));
        byte b = 7;
        b = -3;
        Byte boxed = 5;
        System.out.println(b + boxed);
    }
}
