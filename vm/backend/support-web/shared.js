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
function T(k,d){var t=window.cn1Text&&window.cn1Text[k];return typeof t==='string'&&t?t:d;}
function el(tag,cls,text){var e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=String(text);return e;}
function add(p){for(var i=1;i<arguments.length;i++){var c=arguments[i];if(c!=null&&c!==false)p.appendChild(typeof c==='string'?document.createTextNode(c):c);}return p;}
var ICONS={search:'M11 4a7 7 0 1 0 4.2 12.6l4.1 4.1 1.4-1.4-4.1-4.1A7 7 0 0 0 11 4zm0 2a5 5 0 1 1 0 10 5 5 0 0 1 0-10z',
clip:'M16.5 6.5v9.6a4.5 4.5 0 0 1-9 0V5.6a3 3 0 0 1 6 0v9.9a1.5 1.5 0 0 1-3 0V6.5H9v9a3 3 0 0 0 6 0V5.6a4.5 4.5 0 0 0-9 0v10.5a6 6 0 0 0 12 0V6.5z',
send:'M3.4 20.4 21 12 3.4 3.6 3.4 10l12.6 2-12.6 2z',
check:'M9 16.2 4.8 12l-1.4 1.4L9 19 21 7l-1.4-1.4z',
x:'M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z',
inbox:'M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm0 12h-4a3 3 0 0 1-6 0H5V5h14z',
user:'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-2.7 0-8 1.3-8 4v2h16v-2c0-2.7-5.3-4-8-4z',
users:'M16 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm-8 0a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm0 2c-2.3 0-7 1.2-7 3.5V19h14v-2.5C15 14.2 10.3 13 8 13zm8 0c-.3 0-.6 0-1 .1 1.2.8 2 2 2 3.4V19h6v-2.5c0-2.3-4.7-3.5-7-3.5z',
clock:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16zm.5-13H11v6l5.2 3.2.8-1.3-4.5-2.7z',
done:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2 15-5-5 1.4-1.4 3.6 3.6 7.6-7.6L19 8z',
flag:'M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6z',
bolt:'M7 2v11h3v9l7-12h-4l4-8z',
globe:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm6.9 6h-3a15.7 15.7 0 0 0-1.4-3.6A8 8 0 0 1 18.9 8zM12 4c.8 1.2 1.5 2.5 1.9 4h-3.8c.4-1.5 1.1-2.8 1.9-4zM4.3 14a8.2 8.2 0 0 1 0-4h3.4a16.5 16.5 0 0 0 0 4zm.8 2h3c.3 1.3.8 2.5 1.4 3.6A8 8 0 0 1 5.1 16zm3-8h-3a8 8 0 0 1 4.3-3.6C8.9 5.5 8.4 6.7 8.1 8zM12 20c-.8-1.2-1.5-2.5-1.9-4h3.8c-.4 1.5-1.1 2.8-1.9 4zm2.3-6H9.7a14.7 14.7 0 0 1 0-4h4.6a14.7 14.7 0 0 1 0 4zm.3 5.6c.6-1.1 1.1-2.3 1.4-3.6h3a8 8 0 0 1-4.4 3.6zm1.8-5.6a16.5 16.5 0 0 0 0-4h3.4a8.2 8.2 0 0 1 0 4z',
phone:'M16 1H8a2.5 2.5 0 0 0-2.5 2.5v17A2.5 2.5 0 0 0 8 23h8a2.5 2.5 0 0 0 2.5-2.5v-17A2.5 2.5 0 0 0 16 1zm-4 21a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm4.5-4h-9V4h9z',
doc:'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zm4 18H6V4h7v5h5z',
note:'M3 17.2V21h3.8l11-11-3.8-3.8zM20.7 7a1 1 0 0 0 0-1.4l-2.3-2.3a1 1 0 0 0-1.4 0l-1.8 1.8 3.8 3.8z',
list:'M3 13h2v-2H3zm0 4h2v-2H3zm0-8h2V7H3zm4 4h14v-2H7zm0 4h14v-2H7zM7 7v2h14V7z',
reply:'M10 9V5l-7 7 7 7v-4.1c5 0 8.5 1.6 11 5.1-1-5-4-10-11-11z',
warn:'M1 21h22L12 2zm12-3h-2v-2h2zm0-4h-2v-4h2z',
chev:'M7 10l5 5 5-5z',
panel:'M3 5v14h18V5zm16 12h-5V7h5z',
out:'M10 17v-3H3v-4h7V7l5 5zm9-14H11v2h8v14h-8v2h8a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2z',
chat:'M20 2H4a2 2 0 0 0-2 2v18l4-4h14a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2z',
spark:'M12 2l2.4 6.6L21 11l-6.6 2.4L12 20l-2.4-6.6L3 11l6.6-2.4z',
unlock:'M12 17a2 2 0 1 0 0-4 2 2 0 0 0 0 4zm6-9h-1V6a5 5 0 0 0-9.9-1l1.9.5A3 3 0 0 1 15 6v2H6a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V10a2 2 0 0 0-2-2zm0 12H6V10h12z',star:'M12 17.3 18.2 21l-1.6-7 5.4-4.7-7.2-.6L12 2 9.2 8.7l-7.2.6 5.4 4.7-1.6 7z',smile:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16zm-3.5-9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zm7 0a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM12 17.5a5.5 5.5 0 0 0 5.1-3.5H6.9a5.5 5.5 0 0 0 5.1 3.5z',mail:'M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 4-8 5-8-5V6l8 5 8-5z'};
function icon(n,s){var ns='http://www.w3.org/2000/svg',v=document.createElementNS(ns,'svg');s=s||16;v.setAttribute('width',s);v.setAttribute('height',s);v.setAttribute('viewBox','0 0 24 24');v.setAttribute('fill','currentColor');v.setAttribute('aria-hidden','true');var p=document.createElementNS(ns,'path');p.setAttribute('d',ICONS[n]);v.appendChild(p);return v;}
var PALETTE=['#1d6cf2','#0f9d8a','#e0592a','#c2338a','#5b5bd6','#2f8f3a','#b7791f','#0e7490','#9333ea','#d03a52'];
function colorFor(s){var h=0;s=String(s||'?');for(var i=0;i<s.length;i++){h=(h*31+s.charCodeAt(i))|0;}return PALETTE[Math.abs(h)%PALETTE.length];}
function initials(s){s=String(s||'').replace(/@.*/,'').trim();if(!s)return '?';var p=s.split(/[\s._-]+/).filter(function(x){return x;});return ((p[0]||'?').charAt(0)+(p.length>1?p[p.length-1].charAt(0):'')).toUpperCase();}
function avatar(name,size,color){var a=el('span','av',initials(name));size=size||32;a.style.width=a.style.height=size+'px';a.style.fontSize=Math.round(size*.38)+'px';a.style.background=color||colorFor(name);a.title=name||'';return a;}
function botAvatar(size){var a=el('span','av');size=size||32;a.style.width=a.style.height=size+'px';a.style.background='linear-gradient(135deg,#8b5cf6,#6d28d9)';a.appendChild(icon('spark',Math.round(size*.55)));return a;}
function pad(n){return (n<10?'0':'')+n;}
function hhmm(t){var d=new Date(t);return pad(d.getHours())+':'+pad(d.getMinutes());}
var DAYS=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MONTHS=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];
function dayLabel(t){var d=new Date(t),n=new Date();var a=new Date(d.getFullYear(),d.getMonth(),d.getDate()).getTime(),b=new Date(n.getFullYear(),n.getMonth(),n.getDate()).getTime();var diff=Math.round((b-a)/864e5);if(diff===0)return T('today','Today');if(diff===1)return T('yesterday','Yesterday');var L=document.documentElement.lang||undefined;try{if(diff<7)return d.toLocaleDateString(L,{weekday:'short'});return d.toLocaleDateString(L,d.getFullYear()!==n.getFullYear()?{month:'short',day:'numeric',year:'numeric'}:{month:'short',day:'numeric'});}catch(e){}if(diff<7)return DAYS[d.getDay()];return MONTHS[d.getMonth()]+' '+d.getDate()+(d.getFullYear()!==n.getFullYear()?', '+d.getFullYear():'');}
function rel(t){if(!t)return '';var s=(Date.now()-t)/1000;if(s<45)return 'now';if(s<3600)return Math.round(s/60)+'m';if(s<86400)return Math.round(s/3600)+'h';if(s<7*86400)return Math.round(s/86400)+'d';var d=new Date(t);return MONTHS[d.getMonth()]+' '+d.getDate();}
function size(n){n=+n||0;if(n<1024)return n+' B';if(n<1048576)return (n/1024).toFixed(n<10240?1:0)+' KB';return (n/1048576).toFixed(1)+' MB';}
function safeUrl(u){u=String(u||'');return /^https?:\/\//i.test(u)?u:null;}
function asciiName(n){return String(n||'file').replace(/[^\x20-\x7e]/g,'_').slice(0,120);}
// A signed-in visitor's files need the token, which never goes in a URL:
// they are fetched with the header and shown from a blob URL.
function authed(url,link,img,name){if(!window.cn1Auth){if(img)img.src=url;return;}var blob=null;
 function get(){return fetch(url,{headers:{Authorization:'Bearer '+window.cn1Auth}}).then(function(r){if(!r.ok)throw new Error(String(r.status));return r.blob();}).then(function(b){blob=blob||URL.createObjectURL(b);return blob;});}
 if(img){get().then(function(u){img.src=u;link.href=u;}).catch(function(){});return;}
 link.removeAttribute('target');link.onclick=function(e){e.preventDefault();get().then(function(u){var d=el('a');d.href=u;d.download=name||'file';document.body.appendChild(d);d.click();d.remove();}).catch(function(){});};}
function payloadNodes(m,base,onChoice){var p=m.payload,out=[];if(!p||!p.type)return out;
 if(p.type==='file'&&p.id){var url=base+'/files/'+encodeURIComponent(p.id);if(/^image\/(png|jpe?g|gif|webp)$/i.test(p.mime||'')){var a=el('a','thumb');a.href=url;a.target='_blank';a.rel='noopener';var im=el('img');im.alt=p.name||'image';im.loading='lazy';authed(url,a,im);a.appendChild(im);out.push(a);}
  else{var f=el('a','file');f.href=url;f.target='_blank';f.rel='noopener';authed(url,f,null,p.name);var fi=el('span','fi');fi.appendChild(icon('doc',18));var t=el('span');t.style.minWidth='0';add(t,el('b',null,p.name||'file'),el('small',null,size(p.size)));add(f,fi,t);out.push(f);}}
 else if(p.type==='choices'&&p.options&&p.options.length){var c=el('div','chips');p.options.forEach(function(o){var b=el('button','chip',o);b.type='button';if(onChoice){b.onclick=function(){onChoice(o,c,b);};}else{b.disabled=true;}c.appendChild(b);});out.push(c);}
 else if(p.type==='card'){var k=el('div','card');if(p.title)k.appendChild(el('div','ct',p.title));if(p.body)k.appendChild(el('div','cb',p.body));var u=safeUrl(p.url);if(u){var l=el('a',null,p.button||T('open','Open'));l.href=u;l.target='_blank';l.rel='noopener noreferrer';k.appendChild(l);}out.push(k);}
 return out;}
function isEvent(m){return m.author==='system'||(m.payload&&m.payload.type==='event');}
