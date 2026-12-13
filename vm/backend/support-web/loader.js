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
(function(){var s=document.currentScript;if(!s||window.__cn1SupportLoaded)return;window.__cn1SupportLoaded=true;
var base=s.src.replace(/\/widget\.js(\?.*)?$/,'');var origin=new URL(base,location.href).origin;
var color=s.getAttribute('data-color')||'#1d6cf2';if(!/^#[0-9a-fA-F]{3,8}$/.test(color))color='#1d6cf2';
var label=s.getAttribute('data-label')||'Chat with us';var side=s.getAttribute('data-position')==='left'?'left':'right';
var key='cn1support.c',vkey='cn1support.v',okey='cn1support.open',id=null,vid=null;
function lsGet(k){try{return localStorage.getItem(k);}catch(e){return null;}}function lsSet(k,v){try{localStorage.setItem(k,v);}catch(e){}}
function ssGet(k){try{return sessionStorage.getItem(k);}catch(e){return null;}}function ssSet(k,v){try{if(v)sessionStorage.setItem(k,v);else sessionStorage.removeItem(k);}catch(e){}}
id=lsGet(key);vid=lsGet(vkey);
if(!vid){var r=new Uint8Array(12);(window.crypto||{getRandomValues:function(a){for(var i=0;i<a.length;i++)a[i]=Math.random()*256;return a;}}).getRandomValues(r);vid='';for(var i=0;i<r.length;i++)vid+=('0'+r[i].toString(16)).slice(-2);lsSet(vkey,vid);}
var api=window.cn1Support&&typeof window.cn1Support==='object'?window.cn1Support:{};window.cn1Support=api;
function cap(v,n){v=v==null?'':String(v);return v.length>n?v.slice(0,n):v;}
function context(){var c={page:cap(location.href,500),title:cap(flashOn?baseTitle:document.title,200),referrer:cap(document.referrer,500),language:cap(navigator.language,20),screen:screen.width+'x'+screen.height,userAgent:cap(navigator.userAgent,300)};
 try{c.timezone=Intl.DateTimeFormat().resolvedOptions().timeZone;}catch(e){}
 var d=api.context;if(d&&typeof d==='object'){var n=0;for(var k in d){if(Object.prototype.hasOwnProperty.call(d,k)&&d[k]!=null&&n<20){c[cap(k,40)]=cap(d[k],200);n++;}}}
 var j=JSON.stringify(c);if(j.length>4000){delete c.userAgent;j=JSON.stringify(c).slice(0,4000);}return j;}
var NS='http://www.w3.org/2000/svg';function svg(d,sz,fill){var v=document.createElementNS(NS,'svg');v.setAttribute('viewBox','0 0 24 24');v.setAttribute('width',sz||'26');v.setAttribute('height',sz||'26');v.setAttribute('fill',fill||'#fff');var p=document.createElementNS(NS,'path');p.setAttribute('d',d);v.appendChild(p);return v;}
var CHAT='M12 3C6.5 3 2 6.6 2 11c0 2.4 1.3 4.6 3.4 6.1L4.5 21l4.3-2.3c1 .2 2.1.3 3.2.3 5.5 0 10-3.6 10-8s-4.5-8-10-8z',CLOSE='M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z';
var FONT='font:14px/1.4 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;';
var b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);b.title=label;b.appendChild(svg(CHAT));
b.style.cssText='position:fixed;'+side+':20px;bottom:20px;width:58px;height:58px;border-radius:29px;border:0;padding:0;display:flex;align-items:center;justify-content:center;background:'+color+';box-shadow:0 6px 20px rgba(16,24,40,.25);cursor:pointer;z-index:2147483646;transition:transform .15s';
b.onmouseenter=function(){b.style.transform='scale(1.06)';};b.onmouseleave=function(){b.style.transform='';};
var badge=document.createElement('span');badge.setAttribute('aria-hidden','true');badge.style.cssText=FONT+'position:absolute;top:-3px;'+(side==='left'?'left':'right')+':-3px;min-width:20px;height:20px;padding:0 5px;box-sizing:border-box;border-radius:10px;background:#e5484d;color:#fff;font-size:11px;font-weight:700;line-height:20px;text-align:center;box-shadow:0 0 0 2px #fff;display:none';
var card=document.createElement('div');card.setAttribute('role','button');card.tabIndex=0;
card.style.cssText=FONT+'position:fixed;'+side+':20px;bottom:90px;width:280px;max-width:calc(100vw - 40px);box-sizing:border-box;background:#fff;color:#1f2937;border-radius:14px;padding:12px 34px 12px 14px;box-shadow:0 10px 32px rgba(16,24,40,.2);cursor:pointer;z-index:2147483646;display:none;text-align:left';
var cardName=document.createElement('div');cardName.style.cssText='font-size:12px;font-weight:650;color:#6b7280;margin-bottom:3px';
var cardText=document.createElement('div');cardText.style.cssText='display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden;word-break:break-word';
var cardX=document.createElement('button');cardX.type='button';cardX.setAttribute('aria-label','Dismiss');cardX.appendChild(svg(CLOSE,'14','#9ca3af'));cardX.style.cssText='position:absolute;top:6px;right:6px;width:24px;height:24px;border:0;background:transparent;border-radius:6px;cursor:pointer;display:flex;align-items:center;justify-content:center;padding:0';
card.appendChild(cardName);card.appendChild(cardText);card.appendChild(cardX);
cardX.onclick=function(e){e.stopPropagation();card.style.display='none';};
card.onclick=function(){if(pro){send({cn1proactive:pro});pro=null;}toggle(true);};card.onkeydown=function(e){if(e.key==='Enter'||e.key===' '){e.preventDefault();toggle(true);}};
var f=null,open=false,ready=false,queue=[],unread=0,baseTitle=document.title,flashT=0,flashOn=false,listeners=[],rateL=[],pro=null,locked=false,prevOverflow='';
function mobile(){return window.innerWidth<=480;}
function place(){if(!f)return;if(mobile()){f.style.cssText=f.dataset.base+'inset:0;width:100%;height:100%;max-width:none;max-height:none;border-radius:0;';}
 else{f.style.cssText=f.dataset.base+side+':20px;bottom:90px;width:380px;height:620px;max-width:calc(100vw - 40px);max-height:calc(100vh - 110px);border-radius:16px;box-shadow:0 12px 40px rgba(16,24,40,.22);';}
 f.style.display=open?'block':'none';b.style.display=open&&mobile()?'none':'flex';
 var lock=open&&mobile();if(lock!==locked){locked=lock;if(lock){prevOverflow=document.documentElement.style.overflow;document.documentElement.style.overflow='hidden';}else{document.documentElement.style.overflow=prevOverflow;}}}
function send(m){if(f&&ready){f.contentWindow.postMessage(m,origin);}else{queue.push(m);}}
function frame(){if(f)return;f=document.createElement('iframe');f.title=label;f.setAttribute('allow','clipboard-write');
 f.src=base+'/widget?v='+encodeURIComponent(vid)+'&color='+encodeURIComponent(color)+'&o='+encodeURIComponent(location.origin)+(id?'&c='+encodeURIComponent(id):'')+'#ctx='+encodeURIComponent(context());
 f.dataset.base='position:fixed;border:0;background:#fff;z-index:2147483647;color-scheme:normal;';place();document.body.appendChild(f);}
function setUnread(n){unread=n;badge.textContent=n>9?'9+':String(n);badge.style.display=n>0&&!open?'block':'none';
 if(n>0&&(!open||document.hidden)){if(!flashT){baseTitle=document.title;flashT=setInterval(function(){flashOn=!flashOn;document.title=flashOn?'('+unread+') New message':baseTitle;},1500);}}
 else{clearInterval(flashT);flashT=0;if(flashOn){flashOn=false;document.title=baseTitle;}}}
function toggle(show){if(show===open&&f)return;open=show;ssSet(okey,show?'1':'');if(show){frame();card.style.display='none';badge.style.display='none';}
 place();b.replaceChild(svg(show?CLOSE:CHAT),b.firstChild);b.setAttribute('aria-expanded',show?'true':'false');send({cn1visible:show});
 if(show&&ready)f.focus();if(!show)b.focus({preventScroll:true});}
b.onclick=function(){toggle(!open);};
window.addEventListener('resize',place);
window.addEventListener('message',function(e){if(e.origin!==origin||!f||e.source!==f.contentWindow)return;var d=e.data||{};
 if(d.cn1ready){ready=true;var q=queue;queue=[];f.contentWindow.postMessage({cn1visible:open},origin);q.forEach(function(m){f.contentWindow.postMessage(m,origin);});if(open)f.focus();}
 if(typeof d.cn1support==='string'&&/^[A-Za-z0-9_-]{1,80}$/.test(d.cn1support)){id=d.cn1support;lsSet(key,id);}
 if(typeof d.cn1unread==='number'&&d.cn1unread>=0){setUnread(Math.min(99,d.cn1unread|0));
  if(!open&&d.cn1unread>0&&d.preview&&typeof d.preview.text==='string'){cardName.textContent=cap(d.preview.name||label,60);cardText.textContent=cap(d.preview.text,300);card.style.display='block';}
  if(d.cn1unread===0)card.style.display='none';}
 if(d.cn1message&&typeof d.cn1message==='object'){var m={author:cap(d.cn1message.author,20),name:cap(d.cn1message.name,80),text:cap(d.cn1message.text,2000)};listeners.slice().forEach(function(fn){try{fn(m);}catch(x){}});}
 if(typeof d.cn1rating==='number'&&d.cn1rating>=1&&d.cn1rating<=5){var r=d.cn1rating|0;rateL.slice().forEach(function(fn){try{fn(r);}catch(x){}});}
 if(d.cn1supportClose)toggle(false);});
api.open=function(){toggle(true);};api.close=function(){toggle(false);};api.toggle=function(){toggle(!open);};api.isOpen=function(){return open;};
api.identify=function(o){if(!o||typeof o!=='object')return;var m={};if(typeof o.email==='string')m.email=cap(o.email,254);if(typeof o.name==='string')m.name=cap(o.name,80);frame();send({cn1identify:m});};
api.onMessage=function(fn){if(typeof fn==='function')listeners.push(fn);};
api.onRating=function(fn){if(typeof fn==='function')rateL.push(fn);};
// Messages the team offers before the visitor writes, shown once each in
// the preview card; only to a visitor with no conversation yet.
function proactive(){var rs=window.cn1SupportProactive;if(!Array.isArray(rs)||id)return;rs.slice(0,20).forEach(function(r){
 if(!r||typeof r.id!=='string'||typeof r.text!=='string')return;if(typeof r.page==='string'&&location.pathname.indexOf(r.page)<0)return;
 var k='cn1support.proactive.'+r.id;if(lsGet(k))return;setTimeout(function(){if(open||unread>0||id||lsGet(k)||card.style.display==='block')return;
 lsSet(k,'1');pro={id:r.id,text:cap(r.text,300)};cardName.textContent=label;cardText.textContent=pro.text;card.style.display='block';},Math.min(3600,Math.max(0,+r.after||0))*1000);});}
function boot(){document.body.appendChild(b);b.appendChild(badge);document.body.appendChild(card);
 if(ssGet(okey)==='1'){toggle(true);}else if(id){frame();}
 var q=api.q;function run(a){if(a&&typeof api[a[0]]==='function')api[a[0]].apply(null,a.slice(1));}
 // calls queued before the tag loaded run now; later pushes run at once
 proactive();api.q={push:run};if(q&&q.length){for(var i=0;i<q.length;i++)run(q[i]);}}
if(document.body){boot();}else{document.addEventListener('DOMContentLoaded',boot);}
})();
