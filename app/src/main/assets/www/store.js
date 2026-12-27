'use strict';
// Todo se guarda dentro del celular (IndexedDB).
const $=s=>document.querySelector(s), uid=()=>Date.now().toString(36)+Math.random().toString(36).slice(2,8);
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const App=window.KunturApp;
const opened=new Promise((ok,no)=>{const r=indexedDB.open('kuntur',1);r.onupgradeneeded=()=>{for(const s of['chats','media','docs','kv'])r.result.createObjectStore(s,{keyPath:'id'})};r.onsuccess=()=>ok(r.result);r.onerror=()=>no(r.error)});
async function tx(s,mode,f){const d=await opened;return new Promise((ok,no)=>{const t=d.transaction(s,mode),q=f(t.objectStore(s));t.oncomplete=()=>ok(q.result);t.onerror=t.onabort=()=>no(t.error)})}
const DB={get:(s,id)=>tx(s,'readonly',o=>o.get(id)),all:s=>tx(s,'readonly',o=>o.getAll()),put:(s,v)=>tx(s,'readwrite',o=>o.put(v)),del:(s,id)=>tx(s,'readwrite',o=>o.delete(id))};
const S={me:'',bot:'Kuntur',model:'claude-opus-5-6',effort:'high',capUsd:3,capImg:10,capVid:2,aloud:false,mem:[],tasks:[],rem:[],use:{}};
const loadS=async()=>Object.assign(S,(await DB.get('kv','s'))?.v||{}), saveS=()=>DB.put('kv',{id:'s',v:JSON.parse(JSON.stringify(S))});
const today=()=>{const d=new Date();return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0')};
const used=()=>{if(S.use.day!==today())S.use={day:today(),usd:0,img:0,vid:0};return S.use};

// ---- Red (la parte nativa pone las llaves; aquí nunca se ven)
const pend={};
window.__net=(id,type,data)=>{const p=pend[id];if(!p)return;
  if(type==='chunk'){p.chunk?.(data);return}
  delete pend[id];
  if(type==='done')p.ok(+data);else p.no({kind:type==='stopped'?'stopped':'net',msg:data})};
function call(method,url,body,{chunk,signal}={}){const id=uid();
  const pr=new Promise((ok,no)=>{pend[id]={ok,no,chunk};if(signal?.aborted){delete pend[id];return no({kind:'stopped'})}
    signal?.addEventListener('abort',()=>App.cancel(id),{once:true});App.http(id,method,url,body?JSON.stringify(body):'',!!chunk)});
  return pr.then(code=>({id,code}))}
async function fetchBlob(method,url,body,o){const r=await call(method,url,body,o);try{const b=await(await fetch('https://kuntur.local/r/'+r.id)).blob();return{code:r.code,blob:b}}finally{App.forget(r.id)}}
async function fetchJson(method,url,body,o){const r=await fetchBlob(method,url,body,o);let j={};try{j=JSON.parse(await r.blob.text())}catch{}
  if(r.code>=400)throw{kind:'api',code:r.code,msg:(j.error?.message||j[0]?.error?.message||'Error '+r.code)};return j}
const b64=blob=>new Promise((ok,no)=>{const f=new FileReader;f.onload=()=>ok(f.result.slice(f.result.indexOf(',')+1));f.onerror=()=>no(f.error);f.readAsDataURL(blob)});
function unb64(s,type){const b=atob(s),u=new Uint8Array(b.length);for(let i=0;i<b.length;i++)u[i]=b.charCodeAt(i);return new Blob([u],{type})}
const urls={};const mediaUrl=async id=>{if(!urls[id]){const m=await DB.get('media',id);if(!m)return'';urls[id]=URL.createObjectURL(m.blob)}return urls[id]};
