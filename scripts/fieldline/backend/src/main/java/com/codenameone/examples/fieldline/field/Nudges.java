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
package com.codenameone.examples.fieldline.field;

import com.codename1.backend.annotations.Async;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.fieldline.domain.Technician;
import com.codenameone.examples.fieldline.live.LiveHub;
import com.codenameone.examples.fieldline.repository.TechnicianRepository;

import java.util.List;

/// Tells the phones of technicians whose work changed to come and get it. On a
/// thread of its own: it follows a commit, which should not wait for sockets. The
/// executor is its own too, or messages would wait behind photos being looked at.
@Component
public class Nudges {
    private final TechnicianRepository technicians;
    private final LiveHub live;

    public Nudges(TechnicianRepository technicians, LiveHub live) {
        this.technicians = technicians;
        this.live = live;
    }

    /// The dispatchers first, since a phone that hangs delays who comes after it.
    @Async("nudges")
    public void send(List<String> techIds) {
        live.workChanged(null);
        for (String id : techIds) {
            Technician tech = technicians.findById(id);
            if (tech != null) {
                live.workChanged(tech.getUsername());
            }
        }
    }

    /// Tells the whole crew.
    @Async("nudges")
    public void everybody() {
        live.workChanged(null);
        for (Technician tech : technicians.active()) {
            live.workChanged(tech.getUsername());
        }
    }
}
