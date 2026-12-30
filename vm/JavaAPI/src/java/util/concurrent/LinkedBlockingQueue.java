/*
 * Copyright (c) 2025, Codename One and/or its affiliates. All rights reserved.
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
package java.util.concurrent;

import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.NoSuchElementException;

public class LinkedBlockingQueue<E> extends AbstractQueue<E> implements BlockingQueue<E>, java.io.Serializable {
    private final LinkedList<E> list = new LinkedList<E>();
    private final int capacity;

    public LinkedBlockingQueue() {
        this(Integer.MAX_VALUE);
    }

    public LinkedBlockingQueue(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException();
        this.capacity = capacity;
    }

    public Iterator<E> iterator() {
        return list.iterator();
    }

    public int size() {
        synchronized(list) {
            return list.size();
        }
    }

    public boolean offer(E e) {
        if (e == null) throw new NullPointerException();
        synchronized(list) {
            if (list.size() >= capacity) return false;
            list.add(e);
            list.notifyAll();
            return true;
        }
    }

    public E poll() {
        synchronized(list) {
            if (list.isEmpty()) return null;
            E x = list.removeFirst();
            list.notifyAll();
            return x;
        }
    }

    public E peek() {
        synchronized(list) {
            return list.isEmpty() ? null : list.getFirst();
        }
    }

    public void put(E e) throws InterruptedException {
        if (e == null) throw new NullPointerException();
        synchronized(list) {
            while (list.size() >= capacity) {
                list.wait();
            }
            list.add(e);
            list.notifyAll();
        }
    }

    public boolean offer(E e, long timeout, TimeUnit unit) throws InterruptedException {
        if (e == null) throw new NullPointerException();
        long millis = unit.toMillis(timeout);
        long end = System.currentTimeMillis() + millis;
        synchronized(list) {
            while (list.size() >= capacity) {
                long delay = end - System.currentTimeMillis();
                if (delay <= 0) return false;
                list.wait(delay);
            }
            list.add(e);
            list.notifyAll();
            return true;
        }
    }

    public E take() throws InterruptedException {
        synchronized(list) {
            while (list.isEmpty()) {
                list.wait();
            }
            E x = list.removeFirst();
            list.notifyAll();
            return x;
        }
    }

    public E poll(long timeout, TimeUnit unit) throws InterruptedException {
        long millis = unit.toMillis(timeout);
        long end = System.currentTimeMillis() + millis;
        synchronized(list) {
            while (list.isEmpty()) {
                long delay = end - System.currentTimeMillis();
                if (delay <= 0) return null;
                list.wait(delay);
            }
            E x = list.removeFirst();
            list.notifyAll();
            return x;
        }
    }

    /// Removes one element equal to `o`, if there is one.
    @Override
    public boolean remove(Object o) {
        synchronized(list) {
            boolean removed = list.remove(o);
            if (removed) list.notifyAll();
            return removed;
        }
    }

    public int remainingCapacity() {
        synchronized(list) {
            return capacity - list.size();
        }
    }

    public int drainTo(Collection<? super E> c) {
        return drainTo(c, Integer.MAX_VALUE);
    }

    public int drainTo(Collection<? super E> c, int maxElements) {
        if (c == null) throw new NullPointerException();
        if (c == this) throw new IllegalArgumentException();
        synchronized(list) {
            int n = 0;
            while (n < maxElements && !list.isEmpty()) {
                c.add(list.removeFirst());
                n++;
            }
            if (n > 0) list.notifyAll();
            return n;
        }
    }
}
