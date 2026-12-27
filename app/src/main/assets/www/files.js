'use strict';
// Lee lo que se adjunta: fotos, PDF, Word, Excel, PowerPoint, texto y videos.
const MAXFILES=40, MAXTEXT=400000;
const TXT=/\.(txt|md|csv|tsv|json|xml|html?|css|js|ts|py|java|kt|c|cpp|h|cs|php|sql|yml|yaml|srt|vtt|log|tex|ini|r|m)$/i;
const loadImg=blob=>new Promise((ok,no)=>{const u=URL.createObjectURL(blob),i=new Image;i.onload=()=>{ok(i);URL.revokeObjectURL(u)};i.onerror=()=>{URL.revokeObjectURL(u);no(Error('No pude abrir esa imagen'))};i.src=u});
const toBlob=(c,t,q)=>new Promise(ok=>c.toBlob(ok,t,q));
async function shrink(blob,max=1568){const i=await loadImg(blob),k=Math.min(1,max/Math.max(i.naturalWidth,i.naturalHeight));
  if(k===1&&blob.size<9e5&&/image\/(png|jpeg|webp)/.test(blob.type))return blob;
  const c=document.createElement('canvas');c.width=Math.max(1,Math.round(i.naturalWidth*k));c.height=Math.max(1,Math.round(i.naturalHeight*k));const x=c.getContext('2d');x.fillStyle='#fff';x.fillRect(0,0,c.width,c.height);x.drawImage(i,0,0,c.width,c.height);return toBlob(c,'image/jpeg',.87)}
async function frames(blob,n=8){const v=document.createElement('video'),u=URL.createObjectURL(blob);v.muted=true;v.playsInline=true;v.preload='auto';v.src=u;
  const ev=(e,ms=9000)=>new Promise((ok,no)=>{v.addEventListener(e,ok,{once:true});v.addEventListener('error',()=>no(Error('No pude abrir ese video')),{once:true});setTimeout(()=>no(Error('El video tardó demasiado en abrir')),ms)});
  try{if(v.readyState<2)await ev('loadeddata',15000);const dur=isFinite(v.duration)?v.duration:0,out=[];const k=Math.min(1,640/Math.max(v.videoWidth,v.videoHeight));const c=document.createElement('canvas');c.width=v.videoWidth*k;c.height=v.videoHeight*k;
    for(let i=0;i<n;i++){const t=dur*(i+.5)/n;const s=ev('seeked');v.currentTime=t;await s;c.getContext('2d').drawImage(v,0,0,c.width,c.height);out.push(await toBlob(c,'image/jpeg',.75))}
    return{dur,out}}finally{URL.revokeObjectURL(u);v.removeAttribute('src')}}
const xml=s=>new DOMParser().parseFromString(s,'application/xml');
async function office(blob,name){const z=await JSZip.loadAsync(blob),rd=p=>z.file(p)?.async('string'),num=p=>+(p.match(/(\d+)\.xml$/)||[])[1];
  const tags=(d,t)=>[...d.getElementsByTagNameNS('*',t)];
  if(/\.docx$/i.test(name)){const d=xml(await rd('word/document.xml'));return tags(d,'p').map(p=>[...p.getElementsByTagNameNS('*','*')].map(e=>e.localName==='t'?e.textContent:e.localName==='tab'?'\t':e.localName==='br'?'\n':'').join('')).join('\n')}
  if(/\.pptx$/i.test(name)){const f=Object.keys(z.files).filter(p=>/^ppt\/slides\/slide\d+\.xml$/.test(p)).sort((a,b)=>num(a)-num(b));let o='';for(const p of f)o+=`\n--- Diapositiva ${num(p)} ---\n`+tags(xml(await rd(p)),'p').map(q=>tags(q,'t').map(t=>t.textContent).join('')).filter(Boolean).join('\n');return o}
  if(/\.xlsx$/i.test(name)){const ss=await rd('xl/sharedStrings.xml'),sh=ss?tags(xml(ss),'si').map(s=>tags(s,'t').map(t=>t.textContent).join('')):[];
    const names=tags(xml(await rd('xl/workbook.xml')),'sheet').map(s=>s.getAttribute('name'));const f=Object.keys(z.files).filter(p=>/^xl\/worksheets\/sheet\d+\.xml$/.test(p)).sort((a,b)=>num(a)-num(b));let o='';
    for(const[i,p]of f.entries()){o+=`\n--- Hoja ${names[i]||i+1} ---\n`;for(const r of tags(xml(await rd(p)),'row')){o+=tags(r,'c').map(c=>{const v=tags(c,'v')[0]?.textContent??tags(c,'t').map(t=>t.textContent).join('');return c.getAttribute('r')+'='+(c.getAttribute('t')==='s'?sh[+v]??'':v)}).join(' | ')+'\n';if(o.length>MAXTEXT)return o}}return o}}
async function addMedia(blob,name,kind){const m={id:uid(),blob,name,kind,t:Date.now()};await DB.put('media',m);return m}
// Devuelve una referencia ligera; el contenido se arma recién al enviarlo.
async function intake(f){const n=f.name||'archivo';
  if(f.type.startsWith('image/')||/\.(jpe?g|png|webp|gif|bmp|heic|avif)$/i.test(n)){const m=await addMedia(await shrink(f,reading>12?1200:1568),n,'image');return{type:'ref',id:m.id,as:'image',name:n}}
  const pdf=f.type==='application/pdf'||/\.pdf$/i.test(n),ep=/\.epub$/i.test(n);if(f.size>(pdf||ep?250:f.type.startsWith('video/')?60:30)*1048576)throw Error('pesa demasiado (máximo 250 MB si es libro, 60 si es video, 30 lo demás)');
  if(pdf||ep){const b=new Blob([f],{type:pdf?'application/pdf':'application/epub+zip'}),id=uid();let pages=[],toc=[];try{if(pdf){const r=await pdfPages(id,b,(i,t)=>toast(`Leyendo ${n}: página ${i} de ${t}`));pages=r.out;toc=r.toc}else pages=await epub(b)}catch(e){throw Error(/password/i.test(e.name||'')?'tiene contraseña':'no pude abrir ese libro')}
    if(!pages.length)throw Error('no encontré páginas');const scan=pages.filter(t=>t.length>40).length<pages.length*.25,big=ep||pages.length>30||f.size>8e6;await DB.put('media',{id,blob:b,name:n,kind:big?'libro':'pdf',pages,toc,scan,t:Date.now()});return{type:'ref',id,as:big?'libro':'pdf',name:n,size:big?0:f.size,n:pages.length}}
  if(f.type.startsWith('video/')){const fr=await frames(f),m=await addMedia(f,n,'video'),ids=[];for(const b of fr.out)ids.push((await addMedia(b,'cuadro','frame')).id);return{type:'ref',id:m.id,as:'video',name:n,frames:ids,dur:Math.round(fr.dur*10)/10}}
  let t;if(/\.(docx|xlsx|pptx)$/i.test(n))t=await office(f,n);else if(f.type.startsWith('text/')||TXT.test(n))t=await f.text();else throw Error('todavía no sé leer ese tipo de archivo');
  if(!t.trim())throw Error('no encontré texto adentro');
  const cut=t.length>MAXTEXT;const m=await addMedia(new Blob([t.slice(0,MAXTEXT)],{type:'text/plain'}),n,'text');return{type:'ref',id:m.id,as:'text',name:n,cut}}
// Convierte una referencia en lo que entiende el modelo
async function expand(r){const m=await DB.get('media',r.id),T=t=>({type:'text',text:t});if(!m)return[T(`[El archivo ${r.name} ya no está guardado]`)];
  const im=async b=>({type:'image_url',image_url:{url:'data:'+(b.type||'image/jpeg')+';base64,'+await b64(b)}});
  if(r.as==='image')return[T(`[Imagen id=${r.id} nombre="${r.name}"]`),await im(m.blob)];
  if(r.as==='text')return[T(`[Archivo "${r.name}"${r.cut?', recortado porque es muy largo':''}]\n<archivo>\n${await m.blob.text()}\n</archivo>`)];
  if(r.as==='libro'){const i=m.toc?.length?'ÍNDICE:\n'+m.toc.join('\n').slice(0,3500):m.scan?'':'PRIMERAS PÁGINAS:\n'+m.pages.slice(0,6).join('\n').slice(0,3000);return[T(`[Libro "${r.name}" id=${r.id}, ${m.pages.length} páginas${m.scan?', escaneado (míralo como imagen con leer_libro)':''}. No lo tienes completo: usa leer_libro para buscar temas y leer páginas antes de responder, y cita la página.]\n${i}`)]}
  if(r.as==='pdf'){if(!m.scan)return[T(`[PDF "${r.name}" id=${r.id}, ${m.pages.length} páginas. Si necesitas ver figuras o ejercicios con dibujo, usa leer_libro con ver=true]\n<archivo>\n${m.pages.map((t,i)=>`--- pág. ${i+1} ---\n${t}`).join('\n').slice(0,150000)}\n</archivo>`)];const o=[T(`[PDF escaneado "${r.name}" id=${r.id}, ${m.pages.length} páginas; ves las primeras ${Math.min(6,m.pages.length)}. Para las demás, leer_libro]`)];for(let p=1;p<=Math.min(6,m.pages.length);p++)o.push(await im(await pageImage(m.id,m.blob,p,1200)));return o}
  const o=[T(`[Video "${r.name}" dura ${r.dur} s. Ves ${r.frames.length} cuadros en orden, no el audio]`)];for(const i of r.frames){const f=await DB.get('media',i);if(f)o.push(await im(f.blob))}return o}
