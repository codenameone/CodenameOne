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
