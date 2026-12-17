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

import React, {useState, useEffect, useMemo} from 'react';
import {createRoot} from 'react-dom/client';
import './style.css';
function App(){
  const [all,setAll]=useState([]); const [q,setQ]=useState(''); const [sel,setSel]=useState(null);
  useEffect(()=>{fetch('records.json').then(r=>r.json()).then(setAll);},[]);
  const shown=useMemo(()=>{const s=q.toLowerCase();return all.filter(r=>!s||r.name.toLowerCase().includes(s));},[all,q]);
  return (<><div id="l"><input id="q" placeholder="Filter" value={q} onChange={e=>setQ(e.target.value)}/>
    <div id="list">{shown.map(r=><div key={r.id} className={sel===r?'sel':''} onClick={()=>setSel(r)}>{r.name}</div>)}</div></div>
    <div id="d"><label>Name<b>{sel&&sel.name}</b></label><label>Email<b>{sel&&sel.email}</b></label>
    <label>Company<b>{sel&&sel.company}</b></label><label>City<b>{sel&&sel.city}</b></label><label>Notes<b>{sel&&sel.notes}</b></label></div></>);
}
createRoot(document.getElementById('root')).render(<App/>);
