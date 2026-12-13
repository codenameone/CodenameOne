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
var cfg=JSON.parse(document.getElementById('cn1cfg').textContent);window.cn1Text=cfg.text||{};
if(cn1Text.lang&&/^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$/.test(cn1Text.lang))document.documentElement.lang=cn1Text.lang;
(function(){var t=document.getElementById('text');t.placeholder=T('placeholder',t.placeholder);t.setAttribute('aria-label',T('placeholder','Message'));var a=document.getElementById('attach');a.setAttribute('aria-label',T('attach','Attach a file'));a.title=T('attach','Attach a file');document.getElementById('send').setAttribute('aria-label',T('send','Send'));var eb=document.getElementById('emojibtn');eb.setAttribute('aria-label',T('emoji','Emoji'));eb.title=T('emoji','Emoji');document.getElementById('emoji').setAttribute('aria-label',T('emoji','Emoji'));document.getElementById('mailchip').textContent=T('mailChip','Get replies by email');})();
var VAPI=cfg.prefix+'/api/conversations';
var TK='cn1support.token';function tok(){try{return localStorage.getItem(TK);}catch(e){return W&&W.tokMem||null;}}function setTok(v){if(W)W.tokMem=v;try{if(v)localStorage.setItem(TK,v);else localStorage.removeItem(TK);}catch(e){}window.cn1Auth=v||null;}window.cn1Auth=null;
var qs={};location.search.slice(1).split('&').forEach(function(p){var i=p.indexOf('=');if(i>0){try{qs[decodeURIComponent(p.slice(0,i))]=decodeURIComponent(p.slice(i+1).replace(/\+/g,' '));}catch(e){}}});
// reset() before the frame was up: the previous user's token and read marks
// live in this origin's storage, so wipe them before anything reads them
if(qs.reset==='1'){try{for(var ri=localStorage.length-1;ri>=0;ri--){var rk=localStorage.key(ri);if(rk&&rk.indexOf('cn1support.')===0)localStorage.removeItem(rk);}}catch(e){}}
if(/^#[0-9a-fA-F]{3,8}$/.test(qs.color||'')){document.documentElement.style.setProperty('--brand',qs.color);document.documentElement.style.setProperty('--brand-l',qs.color+'1a');}
function setTheme(t){document.documentElement.classList.toggle('dark',t==='dark');}setTheme(qs.theme);
// draft text reaches agents only when the server shares drafts and the tag did not opt out
var SHARE=!!cfg.shareDrafts&&qs.draft!=='0';var MAXF=+cfg.maxFile||5242880;
var PO=/^https?:\/\/[^\/?#]+$/.test(qs.o||'')?qs.o:null;
// messages go to the embedding page's own origin only, never '*'
function up(m){if(PO&&parent!==window)parent.postMessage(m,PO);}
var ctx=null;try{var h=location.hash.slice(1);if(h.indexOf('ctx=')===0&&h.length<6000){var o=JSON.parse(decodeURIComponent(h.slice(4)));if(o&&typeof o==='object'){ctx={};Object.keys(o).slice(0,30).forEach(function(k){if(o[k]!=null)ctx[String(k).slice(0,40)]=String(o[k]).slice(0,500);});}}}catch(e){}
var W={visible:false,ident:{},conv:cfg.conv||null,msgs:[],last:0,es:null,agentTyping:null,emailOpen:true,picked:{},sending:false,draftT:0,draftSent:''};
if(W.conv){W.msgs=W.conv.messages||[];W.msgs.forEach(function(m){W.last=Math.max(W.last,m.id);});W.conv.messages=null;W.agentTyping=W.conv.agentTyping||null;}
var $=function(id){return document.getElementById(id);};
function vapi(method,path,body,file){var o={method:method,headers:{}};var t=tok();if(t)o.headers.Authorization='Bearer '+t;if(file){o.body=file;o.headers['X-File-Name']=asciiName(file.name);o.headers['Content-Type']='application/octet-stream';}else if(body!==undefined){o.body=JSON.stringify(body);o.headers['Content-Type']='application/json';}
 return fetch(VAPI+path,o).then(function(r){return r.text().then(function(t){var j={};try{j=t?JSON.parse(t):{};}catch(e){j={error:t};}if(r.status===401&&t&&path!=='/token'){setTok(null);}if(!r.ok)throw new Error(r.status===429?T('tooFast','You are sending messages too quickly. Try again in a moment.'):(j.error||T('error','Something went wrong.')));return j;});});}
function cid(){return '/'+encodeURIComponent(W.conv.id);}
function lastAgent(){for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='agent')return W.msgs[i].name;}return null;}
function away(){return W.conv?!!W.conv.away:!!cfg.away;}
function awayText(){var b=W.conv?W.conv.backAt:cfg.backAt;if(!b)return T('away','The team is away. We\u2019ll reply by email.');var d=new Date(b);return T('awayBack','Away \u00b7 back {when}').replace('{when}',(function(){try{return d.toLocaleDateString(document.documentElement.lang||undefined,{weekday:'short'});}catch(e){return DAYS[d.getDay()];}})()+' '+hhmm(b));}
function renderHead(){var h=$('wh');h.textContent='';var c=W.conv;var ai=c?c.aiActive:cfg.ai;var agent=W.agentTyping||lastAgent();var tx=el('div','tx');tx.appendChild(el('b',null,cfg.team));var sub=el('small');
 if(ai){add(sub,el('span','ai-badge','AI'),T('aiInstant','{name} \u00b7 answers instantly').replace('{name}',cfg.assistantName||T('assistant','AI assistant')));h.appendChild(botAvatar(38));}
 else if(agent&&c&&c.human){add(sub,el('span','ol'),T('helping','{name} is helping you').replace('{name}',agent));h.appendChild(avatar(agent,38));}
 else{add(sub,away()?awayText():c&&c.human?T('personSoon','A person will reply soon'):T('replyTime','We usually reply in a few minutes'));var a=el('span','av');a.style.width=a.style.height='38px';a.style.background='rgba(255,255,255,.2)';a.appendChild(icon('chat',18));h.appendChild(a);}
 tx.appendChild(sub);var x=el('button','x');x.type='button';x.setAttribute('aria-label',T('close','Close chat'));x.appendChild(icon('x',18));x.onclick=function(){up({cn1supportClose:true});};add(h,tx,x);
 var hb=$('human');hb.textContent='';hb.hidden=!(c&&ai&&c.status!=='closed');if(!hb.hidden){var b=el('button',null,T('talkToPerson','Talk to a person'));b.type='button';b.onclick=function(){b.disabled=true;vapi('POST',cid()+'/human',{}).then(function(){refresh();}).catch(function(e){showErr(e.message);b.disabled=false;});};add(hb,icon('user',15),el('span',null,T('chattingWithAi','Chatting with our AI assistant.')),b);}}
function linkText(t){var d=el('div','text'),re=/https?:\/\/[^\s<>"]+/g,i=0,m;while((m=re.exec(t))){var u=m[0].replace(/[.,;:!?)\]]+$/,'');d.appendChild(document.createTextNode(t.slice(i,m.index)));var a=el('a',null,u);a.href=u;a.target='_blank';a.rel='noopener noreferrer';d.appendChild(a);i=m.index+u.length;re.lastIndex=i;}d.appendChild(document.createTextNode(t.slice(i)));return d;}
var EDIT_MS=15*60000;
function msgActions(m,file){var a=el('span','acts');if(!file){var e=el('button',null,T('edit','Edit'));e.type='button';e.onclick=function(){W.editing=m;ta.value=m.text;grow();sync();ta.focus();renderEditing();};a.appendChild(e);}
 var d=el('button',null,T('delete','Delete'));d.type='button';d.onclick=function(){if(!confirm(T('deleteConfirm','Delete this message?')))return;vapi('POST',cid()+'/messages/'+m.id+'/delete',{}).then(applyUpd).catch(function(x){showErr(x.message);});};a.appendChild(d);return a;}
function renderEditing(){var b=$('editing');if(!b)return;b.textContent='';b.hidden=!W.editing;if(!W.editing)return;var x=el('button',null,T('cancel','Cancel'));x.type='button';x.onclick=function(){W.editing=null;ta.value='';grow();sync();renderEditing();};add(b,el('span',null,T('editing','Editing your message')),x);}
function applyUpd(u){if(!u||!u.id)return;W.msgs.forEach(function(m,i){if(m.id===u.id)W.msgs[i]=u;});renderLog();}
function rateCard(){var c=el('div','rate');var r=W.conv.rating;if(r){c.appendChild(el('div',null,T('rated','Thanks for rating us {n} of 5.').replace('{n}',r)));return c;}
 c.appendChild(el('b',null,T('rateAsk','How did we do?')));var row=el('div','stars');var pick=0;var note=el('textarea');note.rows=2;note.maxLength=1000;note.placeholder=T('ratePlaceholder','Anything to add? (optional)');note.hidden=true;var send=el('button','si big',T('rateSend','Send rating'));send.type='button';send.hidden=true;
 for(var i=1;i<=5;i++)(function(n){var b=el('button',null);b.type='button';b.setAttribute('aria-label',T('rateStar','{n} of 5').replace('{n}',n));b.appendChild(icon('star',22));b.onclick=function(){pick=n;[].forEach.call(row.children,function(x,j){x.classList.toggle('on',j<n);});note.hidden=false;send.hidden=false;};row.appendChild(b);})(i);
 send.onclick=function(){if(!pick)return;send.disabled=true;vapi('POST',cid()+'/rating',{rating:pick,comment:note.value}).then(function(){W.conv.rating=pick;renderLog();up({cn1rating:pick});}).catch(function(e){send.disabled=false;showErr(e.message);});};add(c,row,note,send);return c;}
var EMOJI='\ud83d\ude00 \ud83d\ude03 \ud83d\ude04 \ud83d\ude01 \ud83d\ude06 \ud83d\ude05 \ud83d\ude02 \ud83d\ude42 \ud83d\ude09 \ud83d\ude0a \ud83d\ude07 \ud83d\ude0d \ud83e\udd29 \ud83d\ude18 \ud83d\ude0b \ud83e\udd14 \ud83e\udd10 \ud83d\ude10 \ud83d\ude44 \ud83d\ude0c \ud83d\ude14 \ud83d\ude22 \ud83d\ude2d \ud83d\ude31 \ud83d\ude21 \ud83d\ude4f \ud83d\udc4d \ud83d\udc4e \ud83d\udc4c \ud83d\udc4b \ud83d\udc4f \ud83d\ude4c \ud83d\udcaa \u2764\ufe0f \ud83d\udc94 \ud83d\udd25 \u2728 \ud83c\udf89 \u2705 \u274c \u26a0\ufe0f \u2753 \ud83d\udca1 \ud83d\ude80 \ud83d\udc1b \ud83d\udcf1 \ud83d\udcbb \u2615'.split(' ');
function emojiPanel(){var p=$('emoji');if(p.childNodes.length)return p;EMOJI.forEach(function(e){var b=el('button',null,e);b.type='button';b.setAttribute('aria-label',e);b.onclick=function(){var s=ta.selectionStart||ta.value.length,en=ta.selectionEnd||s;ta.value=ta.value.slice(0,s)+e+ta.value.slice(en);ta.selectionStart=ta.selectionEnd=s+e.length;grow();sync();ta.focus();};p.appendChild(b);});return p;}
function toggleEmoji(){var p=emojiPanel();p.hidden=!p.hidden;$('emojibtn').setAttribute('aria-expanded',String(!p.hidden));}
var R={};
function renderLog(){var log=$('log');var near=log.scrollHeight-log.scrollTop-log.clientHeight<120;log.textContent='';R={lastDay:'',prev:null,grp:null,base:W.conv?VAPI+cid():''};
 if(!W.conv||!W.msgs.length){var g=el('div','grp bot');var ai=cfg.ai&&!W.pro;g.className=ai?'grp bot':'grp';g.appendChild(ai?botAvatar(28):avatar(cfg.team,28));var st=el('div','stack');var nl=el('div','nmline');nl.appendChild(el('b',null,ai?(cfg.assistantName||T('assistant','AI assistant')):cfg.team));if(ai)nl.appendChild(el('span','ai-badge','AI'));add(st,nl,el('div','bub text',(W.pro||cfg.greeting||T('greeting','Hi! How can we help you today?'))));g.appendChild(st);log.appendChild(g);}
 R.lastMine=null;W.msgs.forEach(function(m){if(m.author==='visitor')R.lastMine=m;});
 var answered=false;for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='visitor'){answered=true;}W.msgs[i]._answered=answered;}
 W.msgs.forEach(function(m,i){renderMsg(log,m,W.msgs[i+1]);});
 renderTyping(log);scrollLog(log,near||!renderLog.done);renderLog.done=true;}
// New replies are appended to the log as it stands, so a screen reader's
// place and focus survive; anything else (edits, events, the visitor's own
// messages, which change earlier choices and the seen mark) rebuilds it.
function appendMsgs(list){var log=$('log');var near=log.scrollHeight-log.scrollTop-log.clientHeight<120;var ty=log.querySelector('.typing');if(ty)ty.remove();
 var m0=list[0],p=R.prev;if(p&&R.grp&&dayLabel(m0.time)===R.lastDay&&p.author===m0.author&&p.name===m0.name&&m0.time-p.time<300000){var st=R.grp.lastChild,mt=st&&st.lastChild;if(mt&&mt.className==='meta')mt.remove();}
 list.forEach(function(m,i){m._answered=false;renderMsg(log,m,list[i+1]);});renderTyping(log);scrollLog(log,near);}
function scrollLog(log,go){if(!go)return;log.scrollTop=log.scrollHeight;[].forEach.call(log.querySelectorAll('img'),function(i){if(!i.complete)i.addEventListener('load',function(){log.scrollTop=log.scrollHeight;});});}
function renderTyping(log){var o=log.querySelector('.typing');if(o)o.remove();if(!W.agentTyping)return;var t=el('div','typing');var g2=el('div','grp');g2.style.margin='0';g2.appendChild(avatar(W.agentTyping,28));var b2=el('div','bub');var d=el('span','dots');add(d,el('i'),el('i'),el('i'));b2.appendChild(d);g2.appendChild(b2);add(t,g2,el('span',null,T('typing','{name} is typing\u2026').replace('{name}',W.agentTyping)));log.appendChild(t);}
function renderMsg(log,m,nxt){var base=R.base;var day=dayLabel(m.time);if(day!==R.lastDay){log.appendChild(el('div','day',day));R.lastDay=day;R.prev=null;}
  if(isEvent(m)&&(m.payload||{}).event==='rate'){var old=log.querySelector('.rate');if(old)old.remove();log.appendChild(rateCard());R.prev=null;return;}
  if(isEvent(m)){log.appendChild(el('div','evt',m.text));R.prev=null;return;}
  var prev=R.prev,grp=R.grp;var mine=m.author==='visitor';var same=prev&&prev.author===m.author&&prev.name===m.name&&m.time-prev.time<300000;
  if(!same){grp=el('div','grp'+(mine?' me':'')+(m.author==='bot'?' bot':''));R.grp=grp;if(!mine)grp.appendChild(m.author==='bot'?botAvatar(28):avatar(m.name||cfg.team,28));var stack=el('div','stack');
   if(!mine){var nl=el('div','nmline');nl.appendChild(el('b',null,m.name||(m.author==='bot'?T('assistant','AI assistant'):cfg.team)));if(m.author==='bot')nl.appendChild(el('span','ai-badge','AI'));stack.appendChild(nl);}grp.appendChild(stack);log.appendChild(grp);}
  var st=grp.lastChild;var p=m.payload||{};var pn=payloadNodes(m,base,m.author!=='visitor'&&p.type==='choices'&&!m._answered&&!W.picked[m.id]?function(o,box,b){choose(m,o,box,b);}:null);
  if(p.type==='choices'&&pn[0]&&W.picked[m.id]){[].forEach.call(pn[0].children,function(b){if(b.textContent===W.picked[m.id])b.classList.add('picked');});}
  if(m.deleted){var db=el('div','bub del',T('deleted','This message was deleted.'));st.appendChild(db);}else if((m.text&&p.type!=='card')||p.type==='file'||!pn.length){var bub=el('div','bub'+(p.type==='file'?' media':''));if(m.text&&p.type!=='file')bub.appendChild(linkText(m.text));if(m.edited)bub.appendChild(el('span','edited',' '+T('edited','(edited)')));if(mine&&Date.now()-m.time<EDIT_MS)bub.appendChild(msgActions(m,p.type==='file'));if(p.type==='file')pn.forEach(function(x){bub.appendChild(x);});bub.title=hhmm(m.time);st.appendChild(bub);}
  if(p.type==='choices'||p.type==='card')pn.forEach(function(x){st.appendChild(x);});
  R.prev=m;if(!nxt||nxt.author!==m.author||nxt.name!==m.name||nxt.time-m.time>=300000||isEvent(nxt)){var meta=el('div','meta',hhmm(m.time));if(m===R.lastMine&&W.conv.seenAt&&W.conv.seenAt>=m.time){meta.appendChild(document.createTextNode(' \u00b7 '+T('seen','Seen')));}st.appendChild(meta);}}
// screen readers hear new replies from a separate status region, so a
// rebuilt log never reads out again
function announce(t){var s=$('status');s.textContent='';setTimeout(function(){s.textContent=t;},50);}
function online(ok){var o=$('offline');if(ok){o.hidden=true;o.textContent='';}else if(o.hidden){o.textContent=T('offline','Can\u2019t connect. Trying again\u2026');o.hidden=false;}}
function choose(m,o,box,b){if(W.sending)return;W.picked[m.id]=o;[].forEach.call(box.children,function(x){x.disabled=true;});b.classList.add('picked');post(o).catch(function(){delete W.picked[m.id];[].forEach.call(box.children,function(x){x.disabled=false;});b.classList.remove('picked');});}
function renderEmail(){var bar=$('emailbar');bar.textContent='';var need=W.conv&&W.conv.needsEmail;bar.hidden=true;$('mailchip').hidden=true;if(!need)return;
 if(!W.emailOpen){$('mailchip').hidden=false;return;}
 bar.hidden=false;var p=el('p');var si=cfg.login&&!W.conv.signedIn;var x=el('button');x.type='button';x.setAttribute('aria-label',T('notNow','Not now'));x.appendChild(icon('x',14));x.onclick=function(){W.emailOpen=false;renderEmail();};add(p,icon('mail',16),el('span',null,si?T('signInPrompt','Sign in so we know it\'s you, or get notified by email when we reply.'):T('notifyPrompt','Get notified by email when we reply, even after you leave.')),x);
 var f=el('form');var i=el('input');i.type='email';i.required=true;i.placeholder='you@example.com';i.setAttribute('aria-label',T('emailAddress','Email address'));var s=el('button',null,T('notify','Notify me'));var er=el('div','err');er.hidden=true;
 f.onsubmit=function(e){e.preventDefault();s.disabled=true;vapi('POST',cid()+'/email',{email:i.value.trim()}).then(function(){W.conv.needsEmail=false;W.conv.email=i.value.trim();renderEmail();renderFoot();}).catch(function(){er.hidden=false;er.textContent=T('badEmail','That does not look like an email address.');s.disabled=false;});};add(f,i,s);add(bar,p);if(si)bar.appendChild(signInButton('si big'));add(bar,f,er);}
$('mailchip').onclick=function(){W.emailOpen=true;renderEmail();var i=document.querySelector('#emailbar input');if(i)i.focus();};
function renderFoot(){var f=$('foot');f.textContent='';if(W.conv&&W.conv.email){var b=el('button',null,T('transcript','Email me this conversation'));b.type='button';b.onclick=function(){vapi('POST',cid()+'/transcript',{}).then(function(){f.textContent=T('transcriptSent','Transcript sent to {email}').replace('{email}',W.conv.email);}).catch(function(){f.textContent=T('transcriptRecent','The transcript was sent recently.');});};f.appendChild(b);}}
function loginUrl(){var ret=location.origin+cfg.prefix+'/widget/signed-in'+(qs.lang?'?lang='+encodeURIComponent(qs.lang):'');var u=cfg.login;return u.indexOf('{return}')>=0?u.replace('{return}',encodeURIComponent(ret)):u+(u.indexOf('?')>=0?'&':'?')+'return='+encodeURIComponent(ret);}
function signIn(){W.popup=window.open(loginUrl(),'cn1signin','width=480,height=640');}
function signInButton(cls){var b=el('button',cls,T('signIn','Sign in'));b.type='button';b.onclick=signIn;return b;}
function renderTrust(){var t=$('trust');t.textContent='';var c=W.conv;t.hidden=!(c&&!c.signedIn&&(c.human||c.email));if(t.hidden)return;add(t,icon('unlock',15),el('span',null,T('notSecure',"You're not signed in, so we can't confirm who you are. Don't share passwords or payment details here.")));if(cfg.login)t.appendChild(signInButton('si'));}
function signedIn(){if(!W.conv){renderAll();return;}vapi('POST',cid()+'/account',{}).then(function(){refresh();}).catch(function(e){showErr(e.message);});}
function renderAll(){renderHead();renderTrust();renderLog();renderEmail();renderFoot();}
function showErr(m){var e=$('werr');e.hidden=!m;e.textContent=m||'';}
function merge(list){var added=[],had=W.msgs.length,top=W.last;list.forEach(function(m){if(W.msgs.some(function(x){return x.id===m.id;}))return;W.msgs.push(m);W.last=Math.max(W.last,m.id);added.push(m);});if(added.length){W.msgs.sort(function(a,b){return a.id-b.id;});
 var tail=had&&renderLog.done&&added.every(function(m){return m.id>top&&m.author!=='visitor'&&!isEvent(m);});if(tail)appendMsgs(added.slice().sort(function(a,b){return a.id-b.id;}));else renderLog();renderHead();
 added.forEach(function(m){if(m.author!=='visitor'&&!isEvent(m)){up({cn1message:{author:m.author,name:m.name||'',text:m.text||''}});announce(T('newFrom','New message from {name}:').replace('{name}',m.name||(m.author==='bot'?(cfg.assistantName||T('assistant','AI assistant')):cfg.team))+' '+(m.text||T('sentFile','Sent a file')));}});unread();}}
function rkey(){return 'cn1support.read.'+W.conv.id;}
function readMark(){try{var v=localStorage.getItem(rkey());return v==null?-1:+v;}catch(e){return W.readMem==null?-1:W.readMem;}}
function setRead(v){W.readMem=v;try{localStorage.setItem(rkey(),String(v));}catch(e){}}
function unread(){if(!W.conv)return;var r=readMark();if(r<0||W.visible&&!document.hidden){setRead(W.last);if(W.sentUnread!==0){W.sentUnread=0;up({cn1unread:0});}return;}
 var n=0,lastM=null;W.msgs.forEach(function(m){if(m.id>r&&m.author!=='visitor'&&!isEvent(m)){n++;lastM=m;}});if(n===W.sentUnread)return;W.sentUnread=n;
 var msg={cn1unread:n};if(lastM){var p=lastM.payload||{};msg.preview={name:lastM.name||(lastM.author==='bot'?(cfg.assistantName||T('assistant','AI assistant')):cfg.team),text:lastM.text||(p.type==='file'?T('sentFile','Sent a file'):T('newMessage','New message'))};ping();}up(msg);}
function ping(){try{var C=window.AudioContext||window.webkitAudioContext;if(!C)return;var a=W.audio||(W.audio=new C());var o=a.createOscillator(),g=a.createGain();o.frequency.value=880;g.gain.setValueAtTime(0.0001,a.currentTime);g.gain.exponentialRampToValueAtTime(0.08,a.currentTime+0.02);g.gain.exponentialRampToValueAtTime(0.0001,a.currentTime+0.25);o.connect(g);g.connect(a.destination);o.start();o.stop(a.currentTime+0.26);}catch(e){}}
function refresh(){if(!W.conv)return;vapi('GET',cid()+'?after='+W.last+(W.conv.rev!=null?'&rev='+W.conv.rev:'')).then(function(c){online(true);var msgs=c.messages||[];(c.updated||[]).forEach(applyUpd);c.messages=null;var o=W.conv,em=o.email;W.conv=c;if(em&&!c.email)c.email=em;var ty=W.agentTyping;W.agentTyping=c.agentTyping||null;merge(msgs);renderHead();renderTrust();renderEmail();renderFoot();
 if(c.seenAt!==o.seenAt||c.rating!==o.rating)renderLog();else if(ty!==W.agentTyping)renderTyping($('log'));}).catch(function(e){if(e instanceof TypeError)online(false);});}
// A signed-in visitor's stream opens with a single-use ticket, never the
// token itself in the URL; since a ticket cannot be replayed, the widget
// reconnects by itself instead of leaving it to EventSource.
function stream(){if(!W.conv||W.es||W.connecting)return;var t=tok();W.connecting=true;
 (t?vapi('POST',cid()+'/ticket',{}).then(function(j){return '&ticket='+encodeURIComponent(j.ticket);}):Promise.resolve('')).then(function(q){W.connecting=false;if(W.es||!W.conv)return;
  var es=new EventSource(VAPI+cid()+'/events?after='+W.last+q),opened=false;W.es=es;
  es.onopen=function(){opened=true;W.backoff=0;online(true);};
  es.onerror=function(){es.close();if(W.es===es)W.es=null;if(!opened)online(false);else refresh();retry(opened);};
  es.addEventListener('message',function(e){try{var m=JSON.parse(e.data);}catch(x){return;}merge([m]);if(m.author!=='visitor'&&W.agentTyping){W.agentTyping=null;renderTyping($('log'));}if(isEvent(m)||m.author!=='visitor')refreshSoon();});
  es.addEventListener('update',function(e){try{applyUpd(JSON.parse(e.data));}catch(x){}});
  es.addEventListener('typing',function(e){try{var d=JSON.parse(e.data);}catch(x){return;}W.agentTyping=d.agent||null;renderTyping($('log'));renderHead();});
 }).catch(function(){W.connecting=false;online(false);retry(false);});}
function retry(quick){clearTimeout(W.streamT);W.backoff=quick?500:Math.min(30000,(W.backoff||500)*2);W.streamT=setTimeout(stream,W.backoff);}
var rt=0;function refreshSoon(){clearTimeout(rt);rt=setTimeout(refresh,400);}
function ensure(){if(W.conv)return Promise.resolve(W.conv);var body={channel:'web',context:ctx||{}};if(W.proId)body.context.proactive=W.proId;if(qs.v)body.visitorId=qs.v.slice(0,64);if(W.ident.email)body.email=W.ident.email;if(W.ident.name)body.name=W.ident.name;
 return vapi('POST','',body).then(function(c){var msgs=c.messages||[];c.messages=null;W.conv=c;up({cn1support:c.id});setRead(0);merge(msgs);stream();renderAll();return c;});}
// rejects when the message was not sent, so the caller can give it back
function post(text){W.sending=true;showErr(null);sendDraft('');return ensure().then(function(){return vapi('POST',cid()+'/messages',{text:text});}).then(function(m){merge([m]);refreshSoon();W.sending=false;sync();},function(e){showErr(e instanceof TypeError?T('offline','Can\u2019t connect. Trying again\u2026'):e.message);W.sending=false;sync();throw e;});}
var ta=$('text'),sb=$('send');
function sync(){sb.disabled=W.sending||!ta.value.trim();}
function grow(){ta.style.height='auto';ta.style.height=Math.min(120,ta.scrollHeight)+'px';}
// without SHARE only whether the visitor is typing goes out, never the text;
// a repeat every few seconds keeps the agents' indicator alive
function sendDraft(v){if(!W.conv)return;var k=SHARE?v:(v?'1':'');if(k===W.draftSent&&(!k||Date.now()-W.draftAt<4000))return;W.draftSent=k;W.draftAt=Date.now();vapi('POST',cid()+'/typing',SHARE?{draft:v.slice(0,500)}:{typing:!!v}).catch(function(){});}
ta.oninput=function(){grow();sync();clearTimeout(W.draftT);W.draftT=setTimeout(function(){sendDraft(ta.value);},300);};
ta.onblur=function(){clearTimeout(W.draftT);sendDraft('');};
ta.onkeydown=function(e){if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();go();}};
sb.onclick=go;
function go(){var t=ta.value.trim();if(!t||W.sending)return;if(W.editing){var em=W.editing;W.editing=null;renderEditing();ta.value='';grow();vapi('POST',cid()+'/messages/'+em.id+'/edit',{text:t}).then(applyUpd).catch(function(x){showErr(x.message);ta.value=t;W.editing=em;renderEditing();sync();});return;}clearTimeout(W.draftT);ta.value='';grow();post(t).catch(function(){ta.value=ta.value?t+'\n'+ta.value:t;grow();sync();});}
$('attach').onclick=function(){$('file').click();};$('emojibtn').onclick=toggleEmoji;
$('file').onchange=function(){var f=this.files[0];this.value='';upload(f);};
function upload(f){if(!f)return;if(f.size>MAXF){showErr(T('tooLarge','That file is larger than {size}.').replace('{size}',size(MAXF)));return;}W.sending=true;sync();showErr(null);ensure().then(function(){return vapi('POST',cid()+'/files',undefined,f);}).then(function(m){merge([m]);}).catch(function(e){showErr(e.message);}).then(function(){W.sending=false;sync();});}
$('log').addEventListener('scroll',function(){if(W.emailOpen&&W.conv&&W.conv.needsEmail&&this.scrollTop+this.clientHeight<this.scrollHeight-80){W.emailOpen=false;renderEmail();}},{passive:true});
window.addEventListener('message',function(e){if(W.popup&&e.source===W.popup&&e.origin===location.origin){var tk=e.data&&e.data.cn1token;if(typeof tk==='string'&&tk.indexOf('cn1s.')===0){setTok(tk);W.popup=null;signedIn();}return;}if(e.source!==parent||!PO||e.origin!==PO)return;var d=e.data||{};
 if(typeof d.cn1visible==='boolean'){W.visible=d.cn1visible;unread();if(W.visible){var lg=$('log');lg.scrollTop=lg.scrollHeight;setTimeout(function(){lg.scrollTop=lg.scrollHeight;ta.focus();},50);}}
 if(d.cn1identify&&typeof d.cn1identify==='object')identify(d.cn1identify);
 if(typeof d.cn1theme==='string')setTheme(d.cn1theme);
 if(d.cn1context&&typeof d.cn1context==='object'&&!W.conv){ctx={};Object.keys(d.cn1context).slice(0,30).forEach(function(k){if(d.cn1context[k]!=null)ctx[String(k).slice(0,40)]=String(d.cn1context[k]).slice(0,500);});}
 if(d.cn1reset){try{for(var i=localStorage.length-1;i>=0;i--){var k=localStorage.key(i);if(k&&k.indexOf('cn1support.')===0)localStorage.removeItem(k);}}catch(x){}W.tokMem=null;W.readMem=null;if(W.es)W.es.close();up({cn1resetDone:true});}
 if(d.cn1proactive&&typeof d.cn1proactive.text==='string'&&typeof d.cn1proactive.id==='string'&&!W.conv){W.pro=d.cn1proactive.text.slice(0,300);W.proId=d.cn1proactive.id.slice(0,40);renderLog();}});
document.addEventListener('visibilitychange',unread);
function identify(o){var em=typeof o.email==='string'?o.email.trim().slice(0,254):'',nm=typeof o.name==='string'?o.name.trim().slice(0,80):'';if(em)W.ident.email=em;if(nm)W.ident.name=nm;if(!W.conv)return;
 if(em&&em!==W.conv.email)vapi('POST',cid()+'/email',{email:em}).then(function(){W.conv.email=em;W.conv.needsEmail=false;renderEmail();renderFoot();}).catch(function(){});
 if(nm&&nm!==W.conv.name)vapi('POST',cid()+'/name',{name:nm}).then(function(){W.conv.name=nm;}).catch(function(){});}
document.addEventListener('keydown',function(e){if(e.key==='Escape'&&!e.defaultPrevented)up({cn1supportClose:true});});
ta.addEventListener('paste',function(e){var it=e.clipboardData&&e.clipboardData.files;if(it&&it.length){e.preventDefault();upload(it[0]);}});
document.body.addEventListener('dragover',function(e){e.preventDefault();});document.body.addEventListener('drop',function(e){e.preventDefault();var fl=e.dataTransfer&&e.dataTransfer.files;if(fl&&fl.length)upload(fl[0]);});
window.cn1Auth=tok();renderAll();sync();if(W.conv&&readMark()<0)setRead(W.last);unread();up({cn1ready:true});if(W.conv){up({cn1support:W.conv.id});stream();setInterval(refresh,10000);}else{setInterval(refresh,10000);}
