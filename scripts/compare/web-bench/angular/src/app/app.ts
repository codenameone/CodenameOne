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
