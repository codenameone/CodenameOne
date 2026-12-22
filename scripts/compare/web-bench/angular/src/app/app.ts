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

import {Component, signal, computed} from '@angular/core';
import {FormsModule} from '@angular/forms';
interface Rec {id:number;name:string;email:string;company:string;city:string;notes:string;}
@Component({
  selector: 'app-root', imports: [FormsModule],
  template: `<div id="l"><input id="q" placeholder="Filter" [ngModel]="q()" (ngModelChange)="q.set($event)"/>
    <div id="list">@for (r of shown(); track r.id) {<div [class.sel]="sel()===r" (click)="sel.set(r)">{{r.name}}</div>}</div></div>
    <div id="d"><label>Name<b>{{sel()?.name}}</b></label><label>Email<b>{{sel()?.email}}</b></label>
    <label>Company<b>{{sel()?.company}}</b></label><label>City<b>{{sel()?.city}}</b></label><label>Notes<b>{{sel()?.notes}}</b></label></div>`,
  styles: [':host{display:contents}'],
})
export class App {
  all = signal<Rec[]>([]); q = signal(''); sel = signal<Rec|null>(null);
  shown = computed(() => { const s = this.q().toLowerCase(); return this.all().filter(r => !s || r.name.toLowerCase().includes(s)); });
  constructor() { fetch('records.json').then(r => r.json()).then(j => this.all.set(j)); }
}
