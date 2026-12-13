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
(function(){var cfg=JSON.parse(document.getElementById('cn1cfg').textContent),m=document.getElementById('m');
fetch(cfg.prefix+'/api/token',{credentials:'same-origin'}).then(function(r){return r.ok?r.json():null;}).then(function(j){
 if(!j||!j.token){m.textContent="You're not signed in yet. Close this window and try again.";return;}
 if(window.opener){window.opener.postMessage({cn1token:j.token},location.origin);}
 m.textContent='Signed in. You can close this window.';setTimeout(function(){window.close();},300);
}).catch(function(){m.textContent='Sign-in failed. Close this window and try again.';});})();
