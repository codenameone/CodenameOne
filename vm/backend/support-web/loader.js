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
// texts: the server sends every locale's loader texts, since this script is
// cached and shared; the visitor's language picks one here
var lang=s.getAttribute('data-lang')||navigator.language||'';if(!/^[A-Za-z]{2,3}([-_][A-Za-z0-9]{1,8})*$/.test(lang))lang='';
var TX=window.cn1SupportText&&typeof window.cn1SupportText==='object'?window.cn1SupportText:{};
function L(k,d){var l=lang.replace(/_/g,'-').replace(/[A-Z]/g,function(c){return String.fromCharCode(c.charCodeAt(0)+32);});var c=[l,l.split('-')[0],''];for(var i=0;i<c.length;i++){var m=TX[c[i]];if(m&&typeof m[k]==='string'&&m[k])return m[k];}return d;}
var label=s.getAttribute('data-label')||L('label','Chat with us');var side=s.getAttribute('data-position')==='left'?'left':'right';
// drafts: the server's setShareDrafts is the ceiling; the tag can only turn it off
var noDraft=s.getAttribute('data-share-draft')==='false';
var themeAttr=s.getAttribute('data-theme');if(themeAttr!=='light'&&themeAttr!=='dark')themeAttr='auto';
var mq=window.matchMedia?window.matchMedia('(prefers-color-scheme: dark)'):null;
function theme(){return themeAttr==='auto'?(mq&&mq.matches?'dark':'light'):themeAttr;}
var key='cn1support.c',vkey='cn1support.v',okey='cn1support.open',id=null,vid=null;
function lsGet(k){try{return localStorage.getItem(k);}catch(e){return null;}}function lsSet(k,v){try{localStorage.setItem(k,v);}catch(e){}}function lsDel(k){try{localStorage.removeItem(k);}catch(e){}}
function ssGet(k){try{return sessionStorage.getItem(k);}catch(e){return null;}}function ssSet(k,v){try{if(v)sessionStorage.setItem(k,v);else sessionStorage.removeItem(k);}catch(e){}}
function newVid(){var r=new Uint8Array(12);(window.crypto||{getRandomValues:function(a){for(var i=0;i<a.length;i++)a[i]=Math.random()*256;return a;}}).getRandomValues(r);vid='';for(var i=0;i<r.length;i++)vid+=('0'+r[i].toString(16)).slice(-2);lsSet(vkey,vid);}
id=lsGet(key);vid=lsGet(vkey);if(!vid)newVid();
var api=window.cn1Support&&typeof window.cn1Support==='object'?window.cn1Support:{};window.cn1Support=api;
function cap(v,n){v=v==null?'':String(v);return v.length>n?v.slice(0,n):v;}
function context(){var c={page:cap(location.href,500),title:cap(flashOn?baseTitle:document.title,200),referrer:cap(document.referrer,500),language:cap(navigator.language,20),screen:screen.width+'x'+screen.height,userAgent:cap(navigator.userAgent,300)};
 try{c.timezone=Intl.DateTimeFormat().resolvedOptions().timeZone;}catch(e){}
 var d=api.context;if(d&&typeof d==='object'){var n=0;for(var k in d){if(Object.prototype.hasOwnProperty.call(d,k)&&d[k]!=null&&n<20){c[cap(k,40)]=cap(d[k],200);n++;}}}
 var j=JSON.stringify(c);if(j.length>4000){delete c.userAgent;j=JSON.stringify(c).slice(0,4000);}return j;}
var NS='http://www.w3.org/2000/svg';function svg(d,sz,fill){var v=document.createElementNS(NS,'svg');v.setAttribute('viewBox','0 0 24 24');v.setAttribute('width',sz||'26');v.setAttribute('height',sz||'26');v.setAttribute('fill',fill||'#fff');v.setAttribute('aria-hidden','true');var p=document.createElementNS(NS,'path');p.setAttribute('d',d);v.appendChild(p);return v;}
var CHAT='M12 3C6.5 3 2 6.6 2 11c0 2.4 1.3 4.6 3.4 6.1L4.5 21l4.3-2.3c1 .2 2.1.3 3.2.3 5.5 0 10-3.6 10-8s-4.5-8-10-8z',CLOSE='M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z';
var FONT='font:14px/1.4 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;';
var b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);b.title=label;b.appendChild(svg(CHAT));
b.style.cssText='position:fixed;'+side+':20px;bottom:20px;width:58px;height:58px;border-radius:29px;border:0;padding:0;display:flex;align-items:center;justify-content:center;background:'+color+';box-shadow:0 6px 20px rgba(16,24,40,.25);cursor:pointer;z-index:2147483646;transition:transform .15s';
b.onmouseenter=function(){b.style.transform='scale(1.06)';};b.onmouseleave=function(){b.style.transform='';};
var badge=document.createElement('span');badge.setAttribute('aria-hidden','true');badge.style.cssText=FONT+'position:absolute;top:-3px;'+(side==='left'?'left':'right')+':-3px;min-width:20px;height:20px;padding:0 5px;box-sizing:border-box;border-radius:10px;background:#e5484d;color:#fff;font-size:11px;font-weight:700;line-height:20px;text-align:center;box-shadow:0 0 0 2px #fff;display:none';
// the preview card is a plain container holding two sibling buttons: the
// message (opens the chat) and dismiss; no button sits inside another
var card=document.createElement('div');
card.style.cssText=FONT+'position:fixed;'+side+':20px;bottom:90px;width:280px;max-width:calc(100vw - 40px);box-sizing:border-box;border-radius:14px;box-shadow:0 10px 32px rgba(16,24,40,.2);z-index:2147483646;display:none';
var cardBtn=document.createElement('button');cardBtn.type='button';cardBtn.style.cssText=FONT+'display:block;width:100%;box-sizing:border-box;border:0;margin:0;background:transparent;color:inherit;border-radius:14px;padding:12px 34px 12px 14px;cursor:pointer;text-align:left';
var cardName=document.createElement('span');cardName.style.cssText='display:block;font-size:12px;font-weight:650;opacity:.7;margin-bottom:3px';
var cardText=document.createElement('span');cardText.style.cssText='display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden;word-break:break-word';
var cardX=document.createElement('button');cardX.type='button';cardX.setAttribute('aria-label',L('dismiss','Dismiss'));cardX.appendChild(svg(CLOSE,'14','#9ca3af'));cardX.style.cssText='position:absolute;top:6px;right:6px;width:24px;height:24px;border:0;background:transparent;border-radius:6px;cursor:pointer;display:flex;align-items:center;justify-content:center;padding:0';
cardBtn.appendChild(cardName);cardBtn.appendChild(cardText);card.appendChild(cardBtn);card.appendChild(cardX);
cardX.onclick=function(){card.style.display='none';b.focus({preventScroll:true});};
// one handler for click, Enter and Space (a native button gives all three),
// so a proactive message keeps its context however the card is opened
cardBtn.onclick=function(){if(pro){send({cn1proactive:pro});pro=null;}toggle(true);};
function lsGetW(){try{return localStorage.getItem('cn1support.wipe')==='1';}catch(e){return false;}}
var f=null,open=false,ready=false,queue=[],unread=0,baseTitle=document.title,flashT=0,flashOn=false,listeners=[],resetting=false,rateL=[],unreadL=[],openL=[],closeL=[],pro=null,locked=false,prevOverflow='',inerted=[],hidden=false,wipe=lsGetW();
function paint(){var dk=theme()==='dark';card.style.background=dk?'#1f2530':'#fff';card.style.color=dk?'#e6e9ef':'#1f2937';badge.style.boxShadow='0 0 0 2px '+(dk?'#1f2530':'#fff');
 if(f){f.dataset.base='position:fixed;border:0;background:'+(dk?'#151a22':'#fff')+';z-index:2147483647;color-scheme:'+(dk?'dark':'light')+';';place();}}
function mobile(){return window.innerWidth<=480;}
// full screen on a phone is modal: the rest of the page goes inert
function setInert(on){if(on){inerted=[];[].forEach.call(document.body.children,function(c){if(c===f||c===b||c===card||c.inert||c.tagName==='SCRIPT')return;c.inert=true;inerted.push(c);});}
 else{inerted.forEach(function(c){c.inert=false;});inerted=[];}}
function place(){if(!f)return;if(mobile()){f.style.cssText=f.dataset.base+'inset:0;width:100%;height:100%;max-width:none;max-height:none;border-radius:0;';}
 else{f.style.cssText=f.dataset.base+side+':20px;bottom:90px;width:380px;height:620px;max-width:calc(100vw - 40px);max-height:calc(100vh - 110px);border-radius:16px;box-shadow:0 12px 40px rgba(16,24,40,.22);';}
 f.style.display=open?'block':'none';b.style.display=hidden&&!open||open&&mobile()?'none':'flex';
 var lock=open&&mobile();if(lock!==locked){locked=lock;setInert(lock);if(lock){prevOverflow=document.documentElement.style.overflow;document.documentElement.style.overflow='hidden';}else{document.documentElement.style.overflow=prevOverflow;}}}
function send(m){if(f&&ready){f.contentWindow.postMessage(m,origin);}else{queue.push(m);}}
function frame(){if(f)return;f=document.createElement('iframe');f.title=label;f.setAttribute('allow','clipboard-write');
 f.src=base+'/widget?v='+encodeURIComponent(vid)+'&color='+encodeURIComponent(color)+'&o='+encodeURIComponent(location.origin)+'&theme='+theme()+(lang?'&lang='+encodeURIComponent(lang):'')+(noDraft?'&draft=0':'')+(id?'&c='+encodeURIComponent(id):'')+(wipe?'&reset=1':'')+'#ctx='+encodeURIComponent(context());
 paint();document.body.appendChild(f);}
function fire(a,v){a.slice().forEach(function(fn){try{fn(v);}catch(x){}});}
function setUnread(n){var was=unread;unread=n;badge.textContent=n>9?'9+':String(n);badge.style.display=n>0&&!open?'block':'none';
 var al=n>0?label+', '+L('unreadLabel','{n} unread').replace('{n}',n):label;b.setAttribute('aria-label',al);b.title=al;
 if(n>0&&(!open||document.hidden)){if(!flashT){baseTitle=document.title;flashT=setInterval(function(){flashOn=!flashOn;document.title=flashOn?L('titleFlash','({n}) New message').replace('{n}',unread):baseTitle;},1500);}}
 else{clearInterval(flashT);flashT=0;if(flashOn){flashOn=false;document.title=baseTitle;}}
 if(n!==was)fire(unreadL,n);}
function toggle(show){if(show===open&&f)return;var was=open;open=show;ssSet(okey,show?'1':'');if(show){frame();card.style.display='none';badge.style.display='none';}
 place();b.replaceChild(svg(show?CLOSE:CHAT),b.firstChild);b.setAttribute('aria-expanded',show?'true':'false');send({cn1visible:show});
 if(show&&ready)f.focus();if(!show&&b.style.display!=='none')b.focus({preventScroll:true});if(show!==was)fire(show?openL:closeL);}
b.onclick=function(){toggle(!open);};
window.addEventListener('resize',place);
if(mq&&themeAttr==='auto'){var onTheme=function(){paint();send({cn1theme:theme()});};if(mq.addEventListener)mq.addEventListener('change',onTheme);else if(mq.addListener)mq.addListener(onTheme);}
window.addEventListener('message',function(e){if(e.origin!==origin||!f||e.source!==f.contentWindow)return;var d=e.data||{};
 // after reset() the old frame may still report the conversation it was
 // creating; nothing it says is kept until the replacement frame is built
 if(resetting){if(d.cn1resetDone)rebuild();return;}
 if(d.cn1ready){ready=true;wipe=false;lsDel('cn1support.wipe');var q=queue;queue=[];f.contentWindow.postMessage({cn1visible:open},origin);q.forEach(function(m){f.contentWindow.postMessage(m,origin);});if(open)f.focus();}
 if(typeof d.cn1support==='string'&&/^[A-Za-z0-9_-]{1,80}$/.test(d.cn1support)){id=d.cn1support;lsSet(key,id);}
 if(typeof d.cn1unread==='number'&&d.cn1unread>=0){setUnread(Math.min(99,d.cn1unread|0));
  if(!open&&!hidden&&d.cn1unread>0&&d.preview&&typeof d.preview.text==='string'){cardName.textContent=cap(d.preview.name||label,60);cardText.textContent=cap(d.preview.text,300);card.style.display='block';}
  if(d.cn1unread===0)card.style.display='none';}
 if(d.cn1message&&typeof d.cn1message==='object'){var m={author:cap(d.cn1message.author,20),name:cap(d.cn1message.name,80),text:cap(d.cn1message.text,2000)};fire(listeners,m);}
 if(typeof d.cn1rating==='number'&&d.cn1rating>=1&&d.cn1rating<=5){fire(rateL,d.cn1rating|0);}
 if(d.cn1resetDone)rebuild();
 if(d.cn1supportClose)toggle(false);});
api.open=function(){toggle(true);};api.close=function(){toggle(false);};api.toggle=function(){toggle(!open);};api.isOpen=function(){return open;};
api.identify=function(o){if(!o||typeof o!=='object')return;var m={};if(typeof o.email==='string')m.email=cap(o.email,254);if(typeof o.name==='string')m.name=cap(o.name,80);frame();send({cn1identify:m});};
api.onMessage=function(fn){if(typeof fn==='function')listeners.push(fn);};
api.onRating=function(fn){if(typeof fn==='function')rateL.push(fn);};
api.onUnread=function(fn){if(typeof fn==='function')unreadL.push(fn);};
api.onOpen=function(fn){if(typeof fn==='function')openL.push(fn);};
api.onClose=function(fn){if(typeof fn==='function')closeL.push(fn);};
// context set after load reaches a conversation that has not started yet;
// once the first message is sent the conversation keeps what it had
api.setContext=function(o){if(o&&typeof o==='object'){api.context=o;if(f)send({cn1context:JSON.parse(context())});}};
api.hide=function(){hidden=true;card.style.display='none';place();};
api.show=function(){hidden=false;place();};
// forgets this visitor: the frame clears its own storage (its origin is the
// support server's), then this page drops its keys and starts a new frame
api.reset=function(){Object.keys((function(){var o={};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k&&k.indexOf('cn1support.')===0)o[k]=1;}}catch(e){}return o;})()).forEach(lsDel);
 ssSet(okey,'');id=null;pro=null;newVid();setUnread(0);card.style.display='none';if(f&&ready){resetting=true;f.contentWindow.postMessage({cn1reset:true},origin);}else{wipe=true;try{localStorage.setItem('cn1support.wipe','1');}catch(e){}rebuild();}};
function rebuild(){resetting=false;var reopen=open;if(f){if(locked){locked=false;setInert(false);document.documentElement.style.overflow=prevOverflow;}f.remove();}f=null;ready=false;queue=[];open=false;
 b.replaceChild(svg(CHAT),b.firstChild);b.setAttribute('aria-expanded','false');place();b.style.display=hidden?'none':'flex';if(reopen)toggle(true);}
// Messages the team offers before the visitor writes, shown once each in
// the preview card; only to a visitor with no conversation yet. A rule's
// page is an exact path, or a prefix when it ends with *.
function pageMatch(p){var path=location.pathname;return p.charAt(p.length-1)==='*'?path.indexOf(p.slice(0,-1))===0:path===p;}
function proactive(){var rs=window.cn1SupportProactive;if(!Array.isArray(rs)||id)return;rs.slice(0,20).forEach(function(r){
 if(!r||typeof r.id!=='string'||typeof r.text!=='string')return;if(typeof r.page==='string'&&r.page&&!pageMatch(r.page))return;
 var k='cn1support.proactive.'+r.id;if(lsGet(k))return;setTimeout(function(){if(open||hidden||unread>0||id||lsGet(k)||card.style.display==='block')return;
 lsSet(k,'1');pro={id:r.id,text:cap(r.text,300)};cardName.textContent=label;cardText.textContent=pro.text;card.style.display='block';},Math.min(3600,Math.max(0,+r.after||0))*1000);});}
function boot(){document.body.appendChild(b);b.appendChild(badge);document.body.appendChild(card);paint();
 if(ssGet(okey)==='1'){toggle(true);}else if(id){frame();}
 var q=api.q;function run(a){if(a&&typeof api[a[0]]==='function')api[a[0]].apply(null,a.slice(1));}
 // calls queued before the tag loaded run now; later pushes run at once
 proactive();api.q={push:run};if(q&&q.length){for(var i=0;i<q.length;i++)run(q[i]);}}
if(document.body){boot();}else{document.addEventListener('DOMContentLoaded',boot);}
})();
