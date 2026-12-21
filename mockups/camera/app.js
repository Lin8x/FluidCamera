{
/* FluidCamera mockup: simulates screens and states only. Not app code. */
const $ = s => document.querySelector(s);
const scr = $('#screen');
const esc = s => String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const ic = (n, cls='') => `<span class="ms ${cls}" aria-hidden="true">${n}</span>`;
const pad2 = n => String(n).padStart(2,'0');
const clock = () => { const d=new Date(); return d.getHours()+':'+pad2(d.getMinutes()); };
const dur = s => pad2(Math.floor(s/60))+':'+pad2(s%60);

/* QR pattern, drawn once */
{ let h=''; let x=7; for(let r=0;r<11;r++)for(let c=0;c<11;c++){x=(x*1103515245+12345)&0x7fffffff;const fin=(r<3&&c<3)||(r<3&&c>7)||(r>7&&c<3);if(fin||(x>>8)%2)h+=`<rect x="${196+c*4}" y="${312+r*4}" width="4" height="4" fill="#111"/>`;}
  $('#qr').innerHTML=`<rect x="192" y="308" width="52" height="52" fill="#fff"/>${h}<rect x="216" y="360" width="4" height="30" fill="#4b3a2b"/>`; }

const CATS={photo:[['night','Night'],['portrait','Portrait'],['photo','Normal'],['doc','Document'],['pano','Panorama'],['pro','Pro'],['bgmode','Background']],video:[['slowmo','Slow motion'],['video','Normal'],['timelapse','Timelapse'],['bgmode','Background']]};
const MODES=[...CATS.photo,...CATS.video];
const VMORE=new Set(['hyperlapse','webcam','motion','monitor']);
const catOf=id=>id==='bgmode'?(S.bg?pst(S.bg).kind:S.cat):(CATS.video.some(m=>m[0]===id)||VMORE.has(id))?'video':'photo';
const MORE=[
 ['Capture',[['burst','burst_mode','Burst','30 frames a second'],['gif','gif_box','GIF and boomerang','2 s loop'],['slowmo','slow_motion_video','Slow motion','Up to 240 fps'],['timelapse','timelapse','Timelapse','1 frame a second'],['hyperlapse','directions_walk','Hyperlapse','Stabilised walk'],['macro','local_florist','Macro','Closest lens'],['astro','nights_stay','Astro','Tripod, up to 4 min'],['longexp','shutter_speed','Long exposure','Silky water'],['sphere','panorama_photosphere','Photo sphere','360° photo']]],
 ['Tools',[['qr','qr_code_scanner','QR and barcodes','Offline'],['ocr','text_fields','Copy text','Offline OCR'],['webcam','videocam','Webcam','Over USB'],['motion','motion_sensor_active','Motion trigger','Records on movement'],['monitor','lan','LAN monitor','Wi-Fi only']]]];
const MORE_FLAT=Object.fromEntries(MORE.flatMap(g=>g[1]).map(m=>[m[0],m]));
const FRAMES=[['polaroid','Instant','Date underneath'],['film','Film strip','Sprocket edges'],['postcard','Postcard','Greetings from'],['party','Party','Confetti stickers'],['heart','Hearts','Corner stickers'],['ticket','Ticket','Admit one'],['cover','Magazine','Cover lines']];
const NOFRAME=new Set(['pano','sphere','doc','qr','ocr','webcam','monitor','motion','bgmode']);
const frameName=id=>(FRAMES.find(f=>f[0]===id)||S.myFrames.find(f=>f[0]===id)||[0,''])[1];
function frameHTML(id){
  if(!id) return '';
  const st=(n,x,y,r,c,s)=>`<span class="stk" style="left:${x}%;top:${y}%;transform:rotate(${r}deg);color:${c};font-size:${s}cqw">${ic(n)}</span>`;
  const fx={
   polaroid:`<b class="cap">Dec 12 · the lake</b>`,
   film:`<i class="sp l"></i><i class="sp r"></i><b class="fn">FLUID 400</b>`,
   postcard:`<b class="g1">Greetings from</b><b class="g2">THE LAKE</b><span class="stamp">${ic('landscape')}</span>`,
   party:`${st('celebration',4,4,-14,'#ffb02e',13)}${st('star',80,6,12,'#ff5fa2',9)}${st('star',70,16,-8,'#5fd4d0',6)}${st('cake',76,78,8,'#fff',14)}${st('auto_awesome',8,80,0,'#ffe066',10)}<i class="conf"></i>`,
   heart:`${st('favorite',3,3,-18,'#ff5f8f',12)}${st('favorite',84,4,16,'#ff8fb1',8)}${st('favorite',82,82,-10,'#ff5f8f',12)}${st('auto_awesome',6,84,0,'#fff',8)}`,
   ticket:`<b class="adm">ADMIT ONE · Nº 0412</b>`,
   cover:`<b class="mt">FLUID</b><b class="cl">Lakeside<br>escape<small>12 places to see this winter</small></b><i class="bc"></i>`};
  if(fx[id]) return `<div class="frm f-${id}" aria-hidden="true">${fx[id]}</div>`;
  return `<div class="frm f-mine" aria-hidden="true">${st('pets',4,5,-10,'#fff',11)}<b class="cap">Our trip</b></div>`;
}
const STYPES=[['doc','description','Document'],['id','badge','ID card'],['passport','id_card','Passport'],['book','menu_book','Book'],['board','developer_board','Whiteboard']];
const SFILT=[['orig','Original'],['auto','Auto'],['magic','Vivid'],['gray','Grey'],['bw','Black & white'],['light','Lighten'],['noshadow','No shadows']];
const QAUTO={doc:[[88,246],[214,234],[224,374],[96,386]],book:[[40,250],[260,250],[268,378],[32,378]],board:[[30,120],[270,124],[266,300],[34,296]],passport:[[70,250],[230,250],[230,362],[70,362]],id:[[78,262],[222,262],[222,354],[78,354]]};
const QFULL=[[0,0],[300,0],[300,400],[0,400]];
const sc0=()=>({type:'doc',auto:1,pages:[],cur:0,idBack:false,edit:null,q:null,tab:'filter',all:1,name:'Scan '+new Date().toISOString().slice(0,10),fmt:0,size:0,pw:0,dest:0,ocr:0});
function pageHTML(p,small){
  const f='sf-'+p.filter, r=p.rot?` style="transform:rotate(${p.rot}deg)"`:'';
  const lines=n=>Array.from({length:n},(_,i)=>`<i style="width:${[92,86,95,70,88,60,90,78][i%8]}%"></i>`).join('');
  let in_='';
  if(p.type==='id') in_=`<div class="idc"><div class="ph">${ic('person')}</div><div class="tx"><b>IDENTITY CARD</b>${lines(4)}</div></div><div class="idc back"><div class="tx">${lines(3)}</div><div class="mrz">IDXYZ0412&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;<br>8805123F3012315&lt;&lt;&lt;</div></div>`;
  else if(p.type==='passport') in_=`<div class="pp"><div class="ph">${ic('person')}</div><div class="tx"><b>PASSPORT</b>${lines(5)}</div><div class="mrz">P&lt;XYZSAMPLE&lt;&lt;ALEX&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;&lt;<br>X0412345&lt;6XYZ8805123F301231&lt;&lt;&lt;</div></div>`;
  else if(p.type==='board') in_=`<svg viewBox="0 0 100 70" class="wb"><path d="M8 14 h40" stroke="#1d5fd1" stroke-width="2.4" fill="none" stroke-linecap="round"/><path d="M8 26 q10-8 20 0 t20 0" stroke="#d1301d" stroke-width="2" fill="none"/><rect x="58" y="10" width="30" height="20" rx="3" stroke="#1a8a3a" stroke-width="2" fill="none"/><path d="M60 46 L88 46 M74 34 L74 58" stroke="#1d5fd1" stroke-width="2"/><path d="M10 50 c6-8 14 8 22 0 s10-6 16 2" stroke="#222" stroke-width="2" fill="none"/></svg>`;
  else in_=`<div class="hd"><span class="lg"></span><b>${p.type==='book'?'Chapter '+(p.n||1):'Invoice Nº 0412'}</b></div>${lines(5)}<div class="tb">${lines(6)}</div>${lines(3)}${p.type==='book'?'':'<span class="stm">PAID</span><svg class="sig" viewBox="0 0 60 20"><path d="M2 14 c6-12 10 6 16-2 s6-10 10 2 8 4 12-6 6 8 16 2" fill="none" stroke="#1d3fa8" stroke-width="1.6"/></svg>'}`;
  return `<div class="pg t-${p.type} ${f} ${small?'sm':''}"${r}>${in_}</div>`;
}
function quadSVG(q,look,big){
  const pts=q.map(p=>p.join(',')).join(' ');
  const hole=`M0 0H300V400H0Z M${q.map(p=>p.join(' ')).join(' L')}Z`;
  const mids=big?q.map((p,i)=>{const n=q[(i+1)%4];return `<rect class="qm" data-mid="${i}" x="${(p[0]+n[0])/2-7}" y="${(p[1]+n[1])/2-7}" width="14" height="14" rx="7"/>`;}).join(''):'';
  const hs=big?q.map((p,i)=>`<circle class="qhit" data-qh="${i}" cx="${p[0]}" cy="${p[1]}" r="22"/><circle class="qh" cx="${p[0]}" cy="${p[1]}" r="8"/>`).join(''):'';
  return `<svg class="qsvg" id="${big?'qsvg':''}" viewBox="0 0 300 400" preserveAspectRatio="xMidYMid ${big?'meet':'slice'}">${big?`<g class="sc ${look}"><use class="bgl" href="#bg"/><use class="docl" href="#doc"/><use class="fgl" href="#fg"/></g>`:''}<path d="${hole}" fill-rule="evenodd" class="qdim"/><polygon points="${pts}" class="qline"/>${mids}${hs}</svg>`;
}
function scanCropHTML(){
  const s=S.scan, q=s.q;
  return `<div class="rev scan">${sbar()}<div class="ab"><button class="ib" data-a="scanretake" aria-label="Retake">${ic('arrow_back')}</button><h2 style="font-size:16px">Adjust corners<br><small style="opacity:.6;font-weight:400">${s.edit!=null?'Page '+(s.edit+1):'Page '+(s.pages.length+1)} · ${STYPES.find(t=>t[0]===s.type)[2]}</small></h2></div>
  <div class="ph"><div class="cropbox ${s.type==='book'?'':'doc'}">${quadSVG(q,'doc',1)}<div class="loupe" id="loupe" hidden><svg viewBox="0 0 60 60"><g id="lg"><use class="bgl" href="#bg"/><use class="docl" href="#doc"/><use class="fgl" href="#fg"/></g><polygon id="lq" fill="none" stroke="#5fd4d0" stroke-width="1.2"/><path d="M30 24v12M24 30h12" stroke="#fff" stroke-width=".8"/></svg></div></div>
  <p class="chint">Drag a corner or an edge. Corners snap to the page edge it found.</p></div>
  <div class="acts"><button data-a="qauto">${ic('auto_fix_high')}Auto</button><button data-a="qfull">${ic('crop_free')}Whole photo</button><button data-a="qrot">${ic('rotate_right')}Rotate</button><button data-a="scanretake">${ic('replay')}Retake</button><button class="go" data-a="qnext">${ic('check')}${s.edit!=null?'Done':'Next'}</button></div></div>`;
}
function scanPagesHTML(){
  const s=S.scan, p=s.pages[s.cur]; if(!p) return scanCropHTML();
  const tools=[['filter','tune','Filters'],['crop','crop','Crop'],['rot','rotate_right','Rotate'],['text','text_fields','Text'],['add','add_a_photo','Add page'],['del','delete','Delete']];
  let row='';
  if(s.tab==='filter') row=`<div class="fstrip">${SFILT.map(([k,l])=>`<button class="${p.filter===k?'on':''}" data-a="sfilt" data-v="${k}">${pageHTML({...p,filter:k,rot:0},1)}<span>${l}</span></button>`).join('')}</div><button class="allp" data-a="sall" role="switch" aria-checked="${!!s.all}">${ic(s.all?'check_box':'check_box_outline_blank','s')}Use on all pages</button>`;
  return `<div class="rev scan">${sbar()}<div class="ab"><button class="ib" data-a="scanclose" aria-label="Close">${ic('close')}</button><button class="sname" data-a="sname">${esc(s.name)} ${ic('edit','s')}</button><button class="savebtn" data-a="ssave">Save</button></div>
  <div class="ph pgs"><div class="pgwrap">${pageHTML(p)}</div>
   ${s.cur>0?`<button class="ib nav l" data-a="spage" data-v="${s.cur-1}" aria-label="Previous page">${ic('chevron_left')}</button>`:''}${s.cur<s.pages.length-1?`<button class="ib nav r" data-a="spage" data-v="${s.cur+1}" aria-label="Next page">${ic('chevron_right')}</button>`:''}</div>
  <div class="pstrip">${s.pages.map((x,i)=>`<button class="${i===s.cur?'on':''}" data-a="spage" data-v="${i}" aria-label="Page ${i+1}">${pageHTML(x,1)}<b>${i+1}</b></button>`).join('')}<button class="padd" data-a="stool" data-v="add" aria-label="Add a page">${ic('add')}</button>${s.pages.length>1?`<button class="mv" data-a="smove" data-v="-1" aria-label="Move page left" ${s.cur===0?'disabled':''}>${ic('arrow_back','s')}</button><button class="mv" data-a="smove" data-v="1" aria-label="Move page right" ${s.cur===s.pages.length-1?'disabled':''}>${ic('arrow_forward','s')}</button>`:''}</div>
  ${row}
  <div class="acts tools">${tools.map(([k,i,l])=>`<button class="${s.tab===k?'on':''}" data-a="stool" data-v="${k}">${ic(i)}${l}</button>`).join('')}</div></div>`;
}
function scanSaveSheet(){
  const s=S.scan, ch=(k,opts)=>`<div class="seg">${opts.map((o,i)=>`<button class="${s[k]===i?'on':''}" data-a="sopt" data-v="${k}:${i}">${o}</button>`).join('')}</div>`;
  return `<div class="scrim" data-a="close"></div><div class="sheet"><div class="grab"></div><h3>Save ${s.pages.length} page${s.pages.length>1?'s':''}</h3>
  <h4>Format</h4>${ch('fmt',['PDF','Images','Both'])}
  <h4>Page size</h4>${ch('size',['Fit to scan','A4','Letter'])}
  <h4>Save to</h4>${ch('dest',['Documents','Vault','Pick folder'])}
  <button class="it" data-a="spw" role="switch" aria-checked="${!!s.pw}">${ic('lock')}<span class="t">Protect the PDF with a password<small>Asked when you open it</small></span><i class="sw ${s.pw?'on':''}"></i></button>
  <button class="it" data-a="socr" role="switch" aria-checked="${!!s.ocr}">${ic('text_fields')}<span class="t">Make the text searchable<small>Read on the phone, offline</small></span><i class="sw ${s.ocr?'on':''}"></i></button>
  <button class="btn wide" data-a="sdone">Save</button></div>`;
}
function scanTextSheet(){return `<div class="scrim" data-a="close"></div><div class="sheet"><div class="grab"></div><h3>Text on page ${S.scan.cur+1}</h3><p class="sub">Read on the phone, offline.</p><div class="ocrt">Invoice Nº 0412<br>Lakeside Supplies · 14 Harbour Road<br>2 × Trail map ........ 8.00<br>1 × Head torch ...... 24.50<br>Total ............... 32.50<br>PAID</div><div class="row"><button class="btn" data-a="toast" data-v="Text copied">Copy</button><button class="btn t" data-a="toast" data-v="Android share sheet opens">Share</button></div></div>`;}
const VIDEO=new Set(['video','slowmo','timelapse','hyperlapse']);
const NAME=id=>(MODES.find(m=>m[0]===id)||[0,MORE_FLAT[id]?.[2]])[1];

const PRESET_OPTS={lens:['Rear','Front','No camera (audio only)'],plens:['Rear','Front'],res:['720p 30','1080p 30','1080p 60','4K 30'],audio:['Microphone on','Microphone off'],store:['Private (only FluidCamera)','Phone gallery','SD card','Encrypted vault','Pick a folder…'],mini:['Off','On'],dual:['Off','Picture-in-picture','Side by side','Two separate files'],vlight:['Off','Torch'],limit:['No limit','15 min','1 h','3 h'],space:['Never','When 1 GB is left','When 5 GB is left'],sound:['Silent','Vibrate on start and stop','Sound on start and stop'],loop:['Off','30 min','2 h','8 h'],split:['Every 5 min','Every 15 min','Every 1 h'],interval:['Each volume-up press','Every 5 s','Every 10 s','Every 30 s','Every 1 min'],photoq:['12 MP JPEG','50 MP JPEG','RAW + JPEG'],light:['Off','Flash','Torch'],batt:['Never','At 15%','At 25%']};
const GROUPS={video:[['Camera',['lens','dual','res','audio','vlight']],['Saving',['store','loop','split']],['While running',['mini','sound']],['Stopping',['limit','batt','space']]],photo:[['Camera',['plens','dual','photoq','light']],['Timing',['interval','limit']],['Saving',['store']],['While running',['mini','sound']],['Stopping',['batt','space']]]};
const FIELDS={video:['lens','res','audio','store','mini','loop','split','batt'],photo:['plens','interval','photoq','light','store','mini','batt']};
const QUICK={video:['lens','res','audio','store'],photo:['plens','mini','light','store']};
const IVS=[0,5,10,30,60];
const PRESET_LBL={dual:'Dual camera',vlight:'Torch',z:'Zoom',limit:'Stop after',space:'Stop when storage is low',sound:'Start and stop feedback',mini:'Floating preview',lens:'Camera',plens:'Camera',res:'Quality',audio:'Microphone',store:'Save to',loop:'Loop recording',split:'Split files',interval:'Take a photo',photoq:'Photo quality',light:'Light',batt:'Stop when battery is low'};
const presets=[
 {id:'video',kind:'video',name:'Background video',short:'Video',icon:'videocam',lens:0,res:1,audio:0,store:0,z:1,dual:0,vlight:0,loop:0,split:1,batt:1,mini:1,limit:0,space:1,sound:1},
 {id:'photo',kind:'photo',name:'Background photo',short:'Photo',icon:'photo_camera',plens:0,z:1,dual:0,interval:2,photoq:0,light:0,store:0,batt:1,mini:1,limit:0,space:1,sound:1}];
const pst=id=>presets.find(p=>p.id===id);
const NODUAL=new Set(['doc','qr','ocr','slowmo','timelapse','pro','night','portrait']);
const DUALN=['Off','Picture-in-picture','Side by side','Two separate files'];
const torchOn=()=>{if(S.mode==='bgmode'&&S.screen==='cam'){const p=pst(S.bg)||pst(S.bgSel);return p.kind==='video'?!!p.vlight:p.light===2;}return S.torchOn;};
const dualOf=()=>{if(S.mode==='bgmode'){const p=pst(S.bg)||pst(S.bgSel);return p.dual;}return S.dual;};
const ZR={rear:[0.5,200],front:[0.8,10]};
const fz=z=>(z<10?(Math.round(z*10)/10).toString().replace(/^0\./,'.'):Math.round(z))+'×';
const z2t=(z,r)=>Math.round(1000*Math.log(z/r[0])/Math.log(r[1]/r[0])), t2z=(t,r)=>r[0]*Math.pow(r[1]/r[0],t/1000);
const isFront=p=>(p.kind==='photo'?p.plens:p.lens)===1;
const camLbl=p=>p.kind==='video'&&p.lens===2?'Audio only':(isFront(p)?'Front ':'Rear ')+fz(p.z);
const ZC=[['r',0.5],['r',1],['r',2],['r',5],['r',10],['f',1]];
const pv0=(p,k)=>PRESET_OPTS[k][p[k]];
const pv=(p,k)=>(k==='lens'||k==='plens')?camLbl(p):pv0(p,k);
const short=v=>v.replace('No camera (audio only)','Audio only').replace(/^Off$/,'No light').replace('Microphone ','Mic ').replace('Each volume-up press','Volume key').replace(' (only FluidCamera)','').replace(/ \(.*\)/,'');
const psum0=p=>p.kind==='photo'?[pv(p,'plens'),pv(p,'interval').toLowerCase(),pv(p,'photoq')].join(' · '):(p.lens===2?['Audio only',pv(p,'audio')==='Microphone off'?'mic off!':'AAC 128k']:[pv(p,'lens'),pv(p,'res'),p.audio?'Mic off':'Mic on']).join(' · ');
const psum=p=>psum0(p)+(p.dual?' · dual':'');
const bgStat=()=>{const p=pst(S.bg);if(!p)return '';if(p.kind==='photo'){const iv=IVS[p.interval];const n=iv?Math.floor(S.bgT/iv)+1:S.bgShots;return n+' photo'+(n===1?'':'s')+(iv?'':' · press volume up for another');}return (S.bgT*(p.lens===2?0.016:0.21)).toFixed(1)+' MB'+(S.bgShots?` · ${S.bgShots} photo${S.bgShots>1?'s':''}`:'');};

const SET=[
 ['Profile',[{k:'profile',i:'person',t:'Active profile',d:'Each profile keeps its own modes, quality and buttons',c:['Everyday','Night walk','Evidence']}]],
 ['Privacy',[
  {k:'loc',i:'location_off',t:'Location in photos and videos',d:'FluidCamera asks for location only if you pick Save',c:['Never saved','Save location']},
  {k:'stripDev',i:'smartphone',t:'Leave out phone model and serial number'},
  {k:'net',i:'wifi_off',t:'Network use',d:'Update checks only. No accounts, ads, analytics or crash reports.',info:1}]],
 ['On-device processing',[
  {k:'ai',i:'auto_awesome',t:'Enhance photos on the phone',d:'Fully offline, nothing leaves the phone. Adds about 6 MB.'},
  {k:'hdr',i:'hdr_on',t:'Multi-frame HDR'},
  {k:'nightStack',i:'nightlight',t:'Night stacking'},
  {k:'denoise',i:'grain',t:'Noise reduction',c:['Off','Light','Balanced','Strong']},
  {k:'superres',i:'zoom_in',t:'Super-resolution zoom',d:'At 2× and above'},
  {k:'scene',i:'center_focus_strong',t:'Suggest modes',d:'Offers Night, Macro or Document when it fits'},
  {k:'blur',i:'blur_on',t:'Blur faces and number plates',c:['Off','Background recordings','All photos and videos']},
  {k:'keepOrig',i:'content_copy',t:'Keep the original too'}]],
 ['Editing',[{k:'editor',i:'edit',t:'Default editor',d:'FluidCamera has no editor. Edit opens this app.',c:['Ask every time','Lumen Edit','Tint Studio','Gallery (system)']}]],
 ['Saving',[
  {k:'save',i:'folder',t:'Save to',c:['Phone · DCIM/FluidCamera','SD card','Pick a folder…','Encrypted vault']},
  {k:'fmt',i:'image',t:'Photo format',c:['JPEG','HEIC','JPEG + RAW (DNG)']},
  {k:'codec',i:'movie',t:'Video format',c:['H.264 (plays everywhere)','HEVC (smaller)','AV1 (newest phones)']},
  {k:'log',i:'contrast',t:'Video colour',c:['Standard','HDR10','Log (for grading)']},
  {k:'pre',i:'history',t:'Pre-capture buffer',d:'Keeps the moment just before you press',c:['Off','1.5 s','3 s']},
  {k:'sound',i:'volume_up',t:'Shutter sound',c:['Follow the phone','Off (where the law allows)']}]],
 ['Overlays',[
  {k:'stamp',i:'schedule',t:'Date and time stamp'},
  {k:'mark',i:'branding_watermark',t:'Watermark',c:['Off','Shot on FluidCamera','Custom text…']}]],
 ['Buttons and gestures',[
  {k:'volUp',i:'volume_up',t:'Volume up',c:['Shutter','Zoom in','Volume']},
  {k:'volDn',i:'volume_down',t:'Volume down',c:['Shutter','Zoom out','Volume']},
  {k:'volLong',i:'touch_app',t:'Long-press volume down',c:['Start background video','Start background photos','Nothing']},
  {k:'headset',i:'headphones',t:'Headset or Bluetooth button takes a photo'},
  {k:'swipe',i:'swipe',t:'Swipe the viewfinder to change mode'}]],
 ['Background recording',[
  {go:'bg',i:'radio_button_checked',t:'Background video and photo defaults',d:'Camera, quality, microphone, where to save, loop recording'}]],
 ['Vault and lock',[
  {go:'vault',i:'lock',t:'Open the vault'},
  {k:'unlock',i:'pin',t:'Unlock with',c:['PIN','Password']},
  {k:'bio',i:'fingerprint',t:'Fingerprint unlock too'},
  {k:'decoy',i:'theater_comedy',t:'Decoy PIN',d:'Opens a harmless vault instead'},
  {k:'erase',i:'delete_forever',t:'Erase vault after 10 wrong tries',d:'Warns from the 7th try'},
  {k:'lockOff',i:'screen_lock_portrait',t:'Lock when the screen turns off'}]],
 ['Accessibility',[
  {k:'grid',i:'grid_on',t:'Grid lines',c:['Off','3 × 3','Golden ratio']},
  {k:'level',i:'straighten',t:'Level'},
  {k:'large',i:'text_increase',t:'Larger controls'},
  {k:'haptics',i:'vibration',t:'Haptics'},
  {k:'speak',i:'record_voice_over',t:'Read mode names with TalkBack'}]],
 ['Language',[{k:'lang',i:'translate',t:'Language',d:'English. More languages are welcome.',info:1}]],
 ['About',[{go:'about',i:'info',t:'About and updates',d:'Version 0.1.0 · up to date'}]]];
const S={qrPhoto:1,qrPill:1,scan:sc0(),frame:null,myFrames:[],cat:'photo',lastBy:{photo:'photo',video:'video'},extraBy:{photo:null,video:null},dual:0,torchOn:false,bgTab:'video',sched:[{when:'Weekdays 7:30 AM',end:'8:15 AM',kind:'Background video',on:0}],bgLib:[{kind:'video',t:'Today 8:02 AM',len:'24:10',size:'312 MB',look:''},{kind:'photo',t:'Today 8:05 AM',look:'warm'},{kind:'photo',t:'Today 8:05 AM',look:'cool'},{kind:'video',t:'Yesterday 6:40 PM',len:'1:02:18',size:'780 MB',look:'nightcap'}],libSel:null,mini:{x:null,y:null},screen:'cam',stack:['home'],mode:'photo',extra:null,flash:'off',torch:60,timer:0,ratio:'r43',motion:true,zoom:1,front:false,vidRes:0,mic:true,raw:false,peak:false,
 pro:{ISO:'Auto',S:'Auto',WB:'Auto',F:'Auto',EV:'0'},proSel:null,rec:false,recT:0,busy:null,focus:null,caps:[],rev:0,sheet:null,state:'normal',
 bg:null,bgT:0,bgSel:'video',bgShots:0,off:false,armed:false,mon:false,editAlways:false,lastDel:null,
 v:{locked:true,kind:'pin',entry:'',tries:0,wait:0,decoy:false,err:''},upd:'idle',
 set:{frameOrig:1,autoBt:0,autoCharge:0,profile:0,loc:0,stripDev:1,ai:1,hdr:1,nightStack:1,denoise:2,superres:1,scene:0,blur:0,keepOrig:1,editor:0,save:0,fmt:0,codec:0,log:0,pre:0,sound:0,stamp:0,mark:0,volUp:0,volDn:1,volLong:0,headset:1,swipe:1,batt:1,unlock:0,bio:1,decoy:1,erase:0,lockOff:1,grid:0,level:0,large:0,haptics:1,speak:1,auto:0,when:0,chan:0}};
const RES=['4K 30','4K 60','1080p 30','1080p 60'];
const EDITORS=['Lumen Edit','Tint Studio','Gallery (system)'];
const vaultItems=[['video','Background video','2:14:08',''],['video','Background video','1:58:40','cool'],['photo','Receipt','','warm'],['video','Background video','12:31','mono'],['audio','Audio note','4:02',''],['photo','Passport scan','','doc'],['photo','Lake','','nightcap'],['photo','Lake','','warm']];
const decoyItems=[['photo','Lake','',''],['photo','Lake','','warm'],['photo','Lake','','cool']];

let snackT;
function snack(msg, act, fn){ S.toast={msg,act}; S.toastFn=fn; clearTimeout(snackT); snackT=setTimeout(()=>{S.toast=null;render();},3200); render(); }

/* ---------- pieces ---------- */
const scene=(look='',vb='0 0 300 400')=>`<svg class="sc ${look}" viewBox="${vb}" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><use class="bgl" href="#bg"/><use class="stars" href="#stars"/><use class="docl" href="#doc"/><use class="qrl" href="#qr"/><use class="fgl" href="#fg"/></svg>`;
function sbar(light){
  const cam=S.screen==='cam'&&S.state!=='denied'&&S.state!=='busy'||S.bg;
  return `<div class="sb" style="color:${light?'var(--ink)':'#fff'}"><span>${clock()}${S.bg&&S.screen!=='cam'?`<span class="recchip"><span class="blink"></span><span data-bgt>${dur(S.bgT)}</span></span>`:''}</span><span class="r">${cam?'<i class="dot" title="Android camera in use indicator"></i>':''}${ic('signal_cellular_alt')}${ic('wifi')}${ic('battery_5_bar')}</span></div>`;
}
const looks=m=>({night:'night',portrait:'portrait',astro:'night',doc:'doc',ocr:'doc',qr:'qr',pro:S.peak?'peak':''}[m]||'');
const capLook={night:'nightcap',astro:'nightcap',portrait:'portrait',doc:'doc mono',ocr:'doc'};

/* ---------- camera ---------- */
function camHTML(){
  const m=S.mode, vid=VIDEO.has(m);
  if(S.state==='denied') return `<div class="cam">${sbar()}<div class="vf"><div class="ovl" style="position:static;margin:20px">${ic('no_photography')}<b>FluidCamera needs the camera</b>It's only used to take photos and videos on this phone. The microphone is asked for the first time you record video.<div class="row"><button class="btn" data-a="state" data-v="normal">Allow camera</button><button class="btn t" data-a="go" data-v="settings">Settings</button></div></div></div></div>`;
  if(S.state==='busy') return `<div class="cam">${sbar()}<div class="vf"><div class="ovl" style="position:static;margin:20px">${ic('videocam_off')}<b>Another app is using the camera</b>Close the other app, or stop a video call, then try again.<div class="row"><button class="btn" data-a="state" data-v="normal">Try again</button></div></div></div></div>`;
  const flashI={off:'flash_off',auto:'flash_auto',on:'flash_on'}[S.flash];
  const bgp=m==='bgmode'?(pst(S.bg)||pst(S.bgSel)):null, tOn=torchOn(), dl=dualOf(), dOK=!NODUAL.has(m)&&!(bgp&&bgp.kind==='video'&&bgp.lens===2);
  let top=`<button class="ib" data-a="go" data-v="settings" aria-label="Settings">${ic('settings')}</button>`;
  if(!vid&&m!=='bgmode') top+=`<button class="ib ${S.flash!=='off'?'on':''}" data-a="flash" aria-label="Flash: ${S.flash}">${ic(flashI)}</button>`;
  if(!(bgp&&bgp.kind==='video'&&bgp.lens===2)) top+=`<button class="ib ${tOn?'on':''}" data-a="torchtog" aria-label="Torch ${tOn?'on':'off'}">${ic(tOn?'flashlight_on':'flashlight_off',tOn?'f':'')}</button>`;
  if(dOK) top+=`<button class="ib ${dl?'on':''}" data-a="dualtog" aria-label="Dual camera: ${DUALN[dl]}">${ic(dl===2?'splitscreen_left':'picture_in_picture',dl?'f':'')}${dl?`<span class="lbl">${dl===1?'PiP':dl===2?'Split':'2 files'}</span>`:''}</button>`;
  if(m==='photo') top+=`<button class="ib ${S.qrPhoto?'on':''}" data-a="qrphoto" aria-label="Scan QR codes in Photo: ${S.qrPhoto?'on':'off'}">${ic('qr_code_scanner',S.qrPhoto?'f':'')}</button>`;
  if(!NOFRAME.has(m)) top+=`<button class="ib ${S.frame?'on':''}" data-a="frames" aria-label="Frames: ${S.frame?esc(frameName(S.frame)):'none'}">${ic('filter_frames',S.frame?'f':'')}</button>`;
  let more='';
  if(!vid&&m!=='bgmode') more+=`<button class="ib ${S.timer?'on':''}" data-a="timer" aria-label="Timer ${S.timer||'off'}">${ic(S.timer?'timer_'+S.timer:'timer_off')}</button>`;
  more+=`<button class="ib" data-a="ratio" aria-label="Aspect ratio">${ic('aspect_ratio')}<span class="lbl">${{r43:'4:3',r169:'16:9',r11:'1:1',rfull:'Full'}[S.ratio]}</span></button>`;
  if(m==='photo') top+=`<button class="ib ${S.motion?'on':''}" data-a="motion" aria-label="Motion photo ${S.motion?'on':'off'}">${ic(S.motion?'motion_photos_on':'motion_photos_off')}</button>`;
  if(vid) top+=`<button class="ib" data-a="flip" aria-label="Switch camera" ${S.rec?'disabled style="opacity:.35"':''}>${ic('cameraswitch')}</button><button class="ib ${S.mic?'on':''}" data-a="mic" aria-label="Microphone">${ic(S.mic?'mic':'mic_off')}</button><button class="chip" data-a="vres">${m==='slowmo'?'1080p 240':RES[S.vidRes]}</button>`;
  if(m==='pro') top+=`<button class="ib ${S.raw?'on':''}" data-a="raw" aria-label="RAW">${ic(S.raw?'raw_on':'raw_off')}</button>`; if(m==='pro') more+=`<button class="ib ${S.peak?'on':''}" data-a="peak" aria-label="Focus peaking">${ic('filter_center_focus')}</button>`;
  more+=`<button class="ib ${S.set.ai?'on':''}" data-a="ai" aria-label="On-device enhancement ${S.set.ai?'on':'off'}">${ic('auto_awesome',S.set.ai?'f':'')}</button>`;

  let o='';
  if(S.set.grid) o+='<div class="grid"></div>';
  if(S.set.level) o+='<div class="level"></div>';
  if(tOn) o+=`<div class="glow" style="opacity:${S.torch/100}"></div><div class="torch">${ic('flashlight_on','s')}<input type="range" min="5" max="100" value="${S.torch}" aria-label="Torch brightness" data-in="torch"><small style="font-size:10px">${S.torch}%</small></div>`;
  if(!S.front) o+=`<div class="mm" id="mm" style="display:${S.zoom>=10?'block':'none'}">${scene('')}<i style="width:${0.5/S.zoom*100}%;height:${0.5/S.zoom*100}%"></i></div>`;
  if(S.focus) o+=`<div class="focus" style="left:${S.focus[0]}%;top:${S.focus[1]}%"></div>`;
  if(m==='pro') o+=`<div class="hist">${[2,4,7,10,14,18,22,26,30,34,30,24,28,36,40,30,20,14,9,5].map(h=>`<i style="height:${h*2.4}%"></i>`).join('')}</div>`;
  if(dOK&&dl===1) o+=`<div class="pip">${ic('face')}</div>`;
  if(dOK&&dl>=2) o+=`<div class="split"><div>${ic('face')}<small>Front</small></div></div>`;
  if(m==='qr') o+=`<div class="qrbox"></div><div class="ovl">${ic('qr_code_2')}<b>example.org/menu</b>Codes are read on the phone. Links never open by themselves.<div class="row"><button class="btn" data-a="toast" data-v="Opens in your browser after you confirm">Open link</button><button class="btn t" data-a="toast" data-v="Copied">Copy</button></div></div>`;
  if(m==='ocr') o+=`<div class="ovl">${ic('text_fields')}<b>5 lines of text found</b>"Trail map · North loop 4.2 km · Gate closes at sunset…"<div class="row"><button class="btn" data-a="toast" data-v="Text copied">Copy text</button><button class="btn t" data-a="toast" data-v="Android share sheet opens">Share</button></div></div>`;
  if(m==='doc'){const s=S.scan,t=s.type;
    o+=`<div class="stypes">${STYPES.map(([k,i,l])=>`<button class="${t===k?'on':''}" data-a="stype" data-v="${k}">${ic(i,'s')}${l}</button>`).join('')}</div>`;
    if(t==='id'||t==='passport') o+=`<div class="sguide g-${t}"><span>${t==='id'?(s.idBack?'Back of the card':'Front of the card'):'Photo page, opened flat'}</span></div>`;
    else o+=`<div class="qlive">${quadSVG(t==='doc'?QAUTO.doc:QAUTO[t],'',0)}</div>`;
    o+=`<div class="badge sbadge">${ic(s.auto?'center_focus_strong':'crop_free','s')} ${t==='id'&&s.idBack?'Flip the card over':t==='book'?'Two pages found · saved as 2':t==='board'?'Board found':(t==='doc'?'Page edges found':'Card edges found')}${s.auto?' · hold steady':''}</div>`;
    o+=`<button class="pill autot ${s.auto?'on':''}" data-a="sauto" aria-pressed="${!!s.auto}">${ic('motion_photos_auto','s')}Auto ${s.auto?'on':'off'}</button>`;
    if(s.pages.length) o+=`<button class="pill pagesb" data-a="scango">${ic('library_books','s')}${s.pages.length} page${s.pages.length>1?'s':''} · Done</button>`;}
  if(m==='webcam') o+=`<div class="ovl">${ic('usb')}<b>Plug the phone into a computer</b>It shows up as a normal USB webcam (Android 14 and newer). Video stays on the cable, never the internet.<div class="row"><button class="btn" data-a="toast" data-v="Waiting for USB connection…">I've plugged it in</button></div></div>`;
  if(m==='motion') o+=`<div class="ovl">${ic('motion_sensor_active')}<b>${S.armed?'Watching for movement':'Motion trigger'}</b>${S.armed?'Records 10 s clips when something moves. Screen dims to save battery.':'Records a short clip when something moves in the frame.'}<div class="row"><button class="btn" data-a="arm">${S.armed?'Stop watching':'Start watching'}</button></div></div>`;
  if(m==='monitor') o+=`<div class="ovl">${ic('lan')}<b>${S.mon?'Streaming on your Wi-Fi':'LAN monitor'}</b>${S.mon?'Open https://192.168.1.48:8443 on a device on the same Wi-Fi and enter code 482 913. Nothing goes over the internet.':'Watch this camera from a browser on the same Wi-Fi, protected by a one-time code.'}<div class="row"><button class="btn" data-a="mon">${S.mon?'Stop':'Start streaming'}</button></div></div>`;
  if(m==='bgmode'){const run=pst(S.bg), p=run||pst(S.bgSel);
    o+=run?`<div class="badge red"><span class="blink"></span>${run.kind==='photo'?'Photos':'Recording'} · <span data-bgt>${dur(S.bgT)}</span> · <span data-bgs>${bgStat().split(' · press')[0]}</span></div>`
      :'';
    o+=`<div class="bgbar">${run?`${run.kind==='video'&&run.lens!==2?`<button class="pill" data-a="snap">${ic('photo_camera','s')}Photo</button>`:''}<button class="pill" data-a="screenoff">${ic('mobile_off','s')}Screen off</button><button class="pill" data-a="go" data-v="bglib">${ic('photo_library','s')}Captures</button>`
      :`${QUICK[p.kind].slice(0,3).map(k=>`<button class="pill" data-a="choice" data-v="b:${p.id}:${k}" aria-label="${PRESET_LBL[k]}: ${esc(pv(p,k))}">${esc(k==='mini'?'Preview '+pv(p,k).toLowerCase():short(pv(p,k)))}</button>`).join('')}<button class="pill ic" data-a="go" data-v="bg" aria-label="All background settings">${ic('tune','s')}</button>`}</div>`;
    if(!run) o+=`<div class="bghint">Keeps going with the screen off or the app closed</div>`;}
  else if(S.bg) o+=`<button class="badge red" data-a="mode" data-v="bgmode" style="top:auto;bottom:10px"><span class="blink"></span>Background · <span data-bgt>${dur(S.bgT)}</span></button>`;
  if(S.rec) o+=`<div class="badge red"><span class="blink"></span><span data-rect>${dur(S.recT)}</span>${m==='timelapse'?' · 30×':m==='slowmo'?' · 240 fps':''}</div>`;
  if(S.armed&&m==='motion') o+=`<div class="badge">${ic('sensors','s')} Armed</div>`;
  if(S.busy){const b=S.busy; if(b.k==='timer') o+=`<div class="big">${b.n}</div>`; else o+=`<div class="hint">${{night:'Hold still…',astro:'Keep the phone on a tripod',pano:'Move slowly to the right →',sphere:'Point at the dots, all the way round',gif:'Recording 2 s loop',longexp:'Hold still…',burst:''}[b.k]||''}${b.k==='burst'?b.n+' photos':''}</div><div class="prog"><i style="width:${b.p*100}%"></i></div>`;}
  if(S.state==='storage') o+=`<div class="banner">${ic('sd_card_alert')}<span><b>Storage almost full.</b> 1.2 GB left, about 4 minutes of 4K video.</span></div>`;
  if(S.state==='hot') o+=`<div class="banner">${ic('device_thermostat')}<span><b>Phone is warm.</b> 4K and 60 fps are paused until it cools down. Flash is off.</span></div>`;
  if((m==='pano'||m==='sphere')&&!S.busy) o+=`<div class="badge">${ic('panorama','s')} Tap the shutter, then pan</div>`;

  const zooms=S.front?[0.8,1]:[0.5,1,2,5];const zr=S.front?ZR.front:ZR.rear;const near=zooms.reduce((a,b)=>Math.abs(Math.log(b/S.zoom))<Math.abs(Math.log(a/S.zoom))?b:a);
  const exid=S.extraBy[S.cat], ex=exid?[[exid,NAME(exid)]]:[];
  const strip=[...CATS[S.cat],...ex,['more','More']].map(([id,l])=>`<button class="${id===m?'on':''}" data-a="${id==='more'?'more':'mode'}" data-v="${id}">${esc(l)}</button>`).join('');
  const last=S.caps[S.caps.length-1];
  let proRow='';
  if(m==='pro'){proRow=`<div class="pro">${Object.entries(S.pro).map(([k,v])=>`<button class="${S.proSel===k?'on':''}" data-a="prosel" data-v="${k}">${k==='F'?'Focus':k}<b>${v}</b></button>`).join('')}</div>`;
    if(S.proSel){const opts={ISO:['Auto','50','100','200','400','800','1600','3200'],S:['Auto','1/4000','1/1000','1/250','1/60','1/15','1/2','2s'],WB:['Auto','Daylight','Cloudy','Shade','Tungsten','5200K'],F:['Auto','Macro','0.5 m','1 m','3 m','∞'],EV:['-2','-1','-0.3','0','+0.3','+1','+2']}[S.proSel];
      proRow+=`<div class="slide">${opts.map(v=>`<button class="${S.pro[S.proSel]===v?'on':''}" data-a="proval" data-v="${v}">${v}</button>`).join('')}</div>`;}}
  const sh=vid?(S.rec?'vid rec':'vid'):m==='bgmode'?(S.bg?'vid rec':'vid'):'';
  const shIcon={bgmode:S.bg?'':'radio_button_checked',night:'bedtime',astro:'nights_stay',gif:'gif',burst:'burst_mode',pano:'panorama',sphere:'panorama_photosphere',doc:'document_scanner'}[m];
  return `<div class="cam">${sbar()}<div class="top">${top}<button class="ib ${S.topMore?'on':''}" data-a="topmore" aria-label="More options" aria-expanded="${!!S.topMore}">${ic(S.topMore?'expand_less':'expand_more')}</button></div>${S.topMore?`<div class="top tm2">${more}</div>`:''}
   <div class="vf" id="vf"><div class="pv ${S.ratio}" id="pv" style="--z:${(S.zoom/0.5).toFixed(3)}">${scene(looks(m))}${NOFRAME.has(m)?'':frameHTML(S.frame)}${o}${m==='photo'&&S.qrPhoto&&S.qrPill?`<div class="qrpill" data-a="qrcard">${ic('qr_code_2','s')}<span>example.org</span><button data-a="qropen">Open</button><button data-a="qrclose" aria-label="Dismiss">${ic('close','s')}</button></div>`:''}</div></div>
   ${proRow}<div class="zoom" id="zrow">${zooms.map(z=>{const on=z===near;return `<button class="${on?'on':''}" data-a="zoom" data-v="${z}" aria-label="Zoom ${fz(z)}">${on?fz(S.zoom):fz(z).replace('×','')}</button>`;}).join('')}<div class="dial" id="dial" aria-hidden="true"><b id="dialv">${fz(S.zoom)}</b><div class="ruler" id="ruler" style="--t:${z2t(S.zoom,zr)}"></div></div></div>
   <div class="modes sub" id="modes">${strip}</div>
   <div class="cats" role="tablist" aria-label="Photo or video">${['photo','video'].map(c=>`<button role="tab" aria-selected="${S.cat===c}" class="${S.cat===c?'on':''}" data-a="cat" data-v="${c}">${c==='photo'?'Photo':'Video'}</button>`).join('')}</div>
   <div class="ctl"><button class="thumb" data-a="thumb" aria-label="Last photo">${last?scene(last.look):ic('photo_library')}</button>
    <button class="shut ${sh}" id="shut" aria-label="Shutter"><i>${shIcon&&!S.rec?ic(shIcon):''}</i></button>
    ${vid?`<button class="snap" data-a="snap" aria-label="Take a photo${S.rec?' without stopping the video':''}"><i></i></button>`:m==='doc'?`<button class="ib" data-a="simport" aria-label="Scan a photo from the gallery" style="background:rgba(255,255,255,.1);width:52px;height:52px">${ic('add_photo_alternate')}</button>`:`<button class="ib" data-a="flip" aria-label="Switch camera" style="background:rgba(255,255,255,.1);width:52px;height:52px">${ic('cameraswitch')}</button>`}</div>
   <div class="flash" id="fl"></div></div>`;
}

function framesSheet(){
  const tile=([id,n,dsc],mine)=>`<div class="ftw"><button class="ftile ${S.frame===id?'on':''}" data-a="framepick" data-v="${id||''}" aria-pressed="${S.frame===id}"><div class="fprev">${id?scene(''):`<span class="none">${ic('block')}</span>`}${frameHTML(id)}</div><span>${esc(n)}</span>${dsc?`<small>${esc(dsc)}</small>`:''}</button>${mine?`<button class="fdel" data-a="framedel" data-v="${id}" aria-label="Delete ${esc(n)}">${ic('close','s')}</button>`:''}</div>`;
  return `<div class="scrim" data-a="close"></div><div class="sheet"><div class="grab"></div><h3>Frames</h3><p class="sub">You see the frame in the viewfinder, and it's saved into the photo exactly as shown.</p>
  <div class="fg">${tile([null,'None',''])}${FRAMES.map(f=>tile(f)).join('')}</div>
  <h4>Your frames</h4><div class="fg">${S.myFrames.map(f=>tile(f,1)).join('')}<button class="ftile add" data-a="frameadd"><div class="fprev">${ic('add_photo_alternate')}</div><span>Add your own</span><small>PNG, see-through middle</small></button></div>
  <h4>Make your own</h4><p class="sub" style="margin-top:0">Download a blank, see-through template with the safe area marked, draw on it in any app, then add it above.</p>
  <div class="frow">${['4:3','16:9','1:1','9:16'].map(r=>`<button class="pill" data-a="frametpl" data-v="${r}">${ic('download','s')}${r}</button>`).join('')}</div>
  ${S.frame&&FRAMES.some(f=>f[0]===S.frame)?`<button class="it" data-a="framecopy">${ic('content_copy')}<span class="t">Save "${esc(frameName(S.frame))}" as an image<small>Start your own from a built-in frame</small></span></button>`:''}
  <button class="it" data-a="tog" data-v="frameOrig" role="switch" aria-checked="${!!S.set.frameOrig}">${ic('photo_library')}<span class="t">Also keep the photo without the frame</span><i class="sw ${S.set.frameOrig?'on':''}"></i></button></div>`;
}
function moreSheet(){
  return `<div class="scrim" data-a="close"></div><div class="sheet"><div class="grab"></div><h3>More ${S.cat} modes</h3><p class="sub">Pick one to add it to the ${S.cat} row.</p>
  ${MORE.map(([g,items])=>[g,items.filter(x=>(S.cat==='video')===VMORE.has(x[0])&&x[0]!=='slowmo'&&x[0]!=='timelapse')]).filter(g=>g[1].length).map(([g,items])=>`<h4>${g}</h4><div class="mg">${items.map(([id,i,l,d])=>`<button class="${S.mode===id?'on':''}" data-a="pick" data-v="${id}">${ic(i)}${esc(l)}<small>${esc(d)}</small></button>`).join('')}</div>`).join('')}</div>`;
}

/* ---------- review ---------- */
function revHTML(){
  const c=S.caps[S.rev];
  if(!c) return `<div class="rev">${sbar()}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button></div><div class="ph"><div class="empty">${ic('photo_camera')}No photos yet.<br>Take one and it shows up here.</div></div></div>`;
  const wide=c.type==='pano';
  const tag={live:'Motion photo',video:'Video · '+c.len,gif:'GIF · 2 s loop',pano:'Panorama',burst:'Burst · 24 photos',raw:'RAW + JPEG',doc:'PDF · 1 page',photo:'Photo'}[c.type];
  const canGif=['live','video','burst'].includes(c.type);
  return `<div class="rev">${sbar()}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2 style="font-size:16px">${tag}<br><small style="opacity:.6;font-weight:400">${c.t} · ${S.rev+1} of ${S.caps.length}</small></h2>
   <button class="ib" data-a="info" aria-label="Details">${ic('info')}</button></div>
   <div class="ph"><div class="fr ${wide?'wide':''}">${scene(c.look,wide?'-200 120 700 280':'0 0 300 400')}${frameHTML(c.frame)}</div>
   ${c.type==='live'?`<div class="badge" style="top:12px">${ic('motion_photos_on','s')} Press and hold to play</div>`:''}
   ${S.rev>0?`<button class="ib" style="position:absolute;left:4px;top:50%" data-a="rprev" aria-label="Previous">${ic('chevron_left')}</button>`:''}
   ${S.rev<S.caps.length-1?`<button class="ib" style="position:absolute;right:4px;top:50%" data-a="rnext" aria-label="Next">${ic('chevron_right')}</button>`:''}</div>
   <div class="acts"><button data-a="share">${ic('share')}Share</button><button data-a="edit">${ic('edit')}Edit</button>
   ${canGif?`<button data-a="mkgif">${ic('gif_box')}Make GIF</button>`:''}<button data-a="tovault">${ic('lock')}Vault</button><button data-a="del">${ic('delete')}Delete</button></div></div>`;
}
function editSheet(){
  return `<div class="scrim" data-a="close"></div><div class="sheet lt"><div class="grab"></div><h3>Edit with</h3><p class="sub">FluidCamera doesn't edit photos. It opens a copy in the editor you pick, and keeps the original.</p>
  ${EDITORS.map(e=>`<button class="it" data-a="editpick" data-v="${e}">${ic('edit')}<span class="t">${e}</span></button>`).join('')}
  <button class="it" data-a="editalways">${ic(S.editAlways?'check_box':'check_box_outline_blank')}<span class="t">Always use this app<small>Change it later in Settings → Editing</small></span></button></div>`;
}
function infoSheet(){
  const c=S.caps[S.rev];
  const rows=[['Location',S.set.loc?'Saved':'Not saved'],['Phone model','Removed'],['Taken',c.t],['Size',c.size],['On-device enhancement',c.enh],...(c.frame?[['Frame',frameName(c.frame)+(S.set.frameOrig?' · a copy without the frame is kept too':'')]]:[]),['Saved to',['Phone · DCIM/FluidCamera','SD card','Your chosen folder','Encrypted vault'][S.set.save]]];
  return `<div class="scrim" data-a="close"></div><div class="sheet lt"><div class="grab"></div><h3>Details</h3>${rows.map(([a,b])=>`<div class="it" style="min-height:48px"><span class="t">${a}<small>${esc(b)}</small></span></div>`).join('')}</div>`;
}
function delDlg(){return `<div class="scrim" data-a="close"></div><div class="dlg"><h3>Delete this ${S.caps[S.rev].type==='video'?'video':'photo'}?</h3><p>It goes to the phone's trash for 30 days.</p><div class="acts"><button class="tb" data-a="close">Cancel</button><button class="tb" data-a="delok">Delete</button></div></div>`;}

/* ---------- settings ---------- */
function setHTML(){
  return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>Settings</h2></div><div class="list">
  ${SET.map(([sec,items])=>`<div class="sec">${sec}</div>`+items.map(it=>{
    if(it.go) return `<button class="it" data-a="go" data-v="${it.go}">${ic(it.i)}<span class="t">${it.t}${it.d?`<small>${it.d}</small>`:''}</span>${ic('chevron_right')}</button>`;
    if(it.info) return `<div class="it">${ic(it.i)}<span class="t">${it.t}<small>${it.d}</small></span></div>`;
    if(it.c) return `<button class="it" data-a="choice" data-v="${it.k}">${ic(it.i)}<span class="t">${it.t}<small>${esc(it.c[S.set[it.k]])}${it.d?' · '+it.d:''}</small></span></button>`;
    const warn=it.k==='erase'&&S.set.erase?' · Server backups are not touched':'';
    return `<button class="it" data-a="tog" data-v="${it.k}" role="switch" aria-checked="${!!S.set[it.k]}">${ic(it.i)}<span class="t">${it.t}${it.d||warn?`<small>${it.d||''}${warn}</small>`:''}</span><i class="sw ${S.set[it.k]?'on':''}"></i></button>`;
  }).join('')).join('')}</div></div>`;
}
function findSet(k){for(const [,items] of SET)for(const it of items)if(it.k===k)return it;return {auto:{t:'Check for updates',c:['Daily','Weekly','Only when I tap Check']},when:{t:'When an update is found',c:['Notify me','Download, then ask before installing']},chan:{t:'Update channel',c:['Stable','Beta (pre-releases)']}}[k];}
function camDlg(p,f){const fr=isFront(p),r=fr?ZR.front:ZR.rear,au=p.kind==='video'&&p.lens===2;const stops=fr?[0.8,1,2,5,10]:[0.5,1,2,5,10,30,100,200];
  return `<div class="scrim" data-a="close"></div><div class="dlg" role="dialog" aria-label="${p.name}: camera"><h3>${p.name}: camera</h3>${PRESET_OPTS[f].map((o,i)=>`<button class="radio ${p[f]===i?'on':''}" data-a="camlens" data-v="${p.id}:${f}:${i}"><i></i>${esc(o)}</button>`).join('')}
  ${au?'':`<div class="zl"><span>Zoom</span><b id="bzv">${fz(p.z)}</b></div><input class="zr" type="range" min="0" max="1000" value="${z2t(p.z,r)}" data-in="bz" data-v="${p.id}" aria-label="Zoom"><div class="zs">${stops.map(z=>`<button class="${Math.abs(p.z-z)<.05?'on':''}" data-a="bzset" data-v="${p.id}:${z}">${fz(z)}</button>`).join('')}</div><p style="margin:8px 0 0">Any value from ${fz(r[0])} to ${fz(r[1])}. Past the lenses it uses super-resolution zoom.</p>`}
  <div class="acts"><button class="tb" data-a="close">Done</button></div></div>`;}
function choiceDlg(k){let it,cur;if(k.startsWith('b:')){const [,id,f]=k.split(':');const p=pst(id);if(f==='lens'||f==='plens')return camDlg(p,f);it={t:p.name+': '+PRESET_LBL[f].toLowerCase(),c:PRESET_OPTS[f]};cur=p[f];}else{it=findSet(k);cur=S.set[k];}return `<div class="scrim" data-a="close"></div><div class="dlg" role="dialog" aria-label="${it.t}"><h3>${it.t}</h3>${it.c.map((o,i)=>`<button class="radio ${cur===i?'on':''}" data-a="choose" data-v="${k}:${i}"><i></i>${esc(o)}</button>`).join('')}<div class="acts"><button class="tb" data-a="close">Cancel</button></div></div>`;}

function aboutHTML(){
  const u=S.upd;
  const st={idle:'Last checked today at 7:02 AM',checking:'Checking…',found:'Version 0.2.0 is available',dl:'Downloading 0.2.0… 6.1 of 11.8 MB',done:'Updated to 0.2.0'}[u];
  return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>About and updates</h2></div><div class="list">
   <div class="card"><h3>${ic('photo_camera','f')} FluidCamera ${u==='done'?'0.2.0':'0.1.0'}</h3><p>${st}</p><p>Installed from GitHub, so updates install from inside the app.</p>
    ${u==='found'?`<p style="color:var(--ink);margin-top:10px"><b>What's new</b><br>Astro mode on more phones · Faster motion photos · Fix: SD card permission after reboot</p>`:''}
    <div class="row">${u==='found'?`<button class="btn" data-a="updnow">${ic('download','s')}Update now</button>`:`<button class="btn" data-a="updcheck" ${u==='checking'||u==='dl'?'disabled':''}>Check for updates</button>`}</div></div>
   <div class="note">${ic('verified','f')}<span><b>Matches the official FluidCamera key.</b><br>Signing certificate SHA-256<br><code style="font-size:12px">3F:A1:7C:22:9B:E0:54:D8:61:0C:AA:47:93:1E:B5:6F (made up)</code></span></div>
   <div class="sec">Automatic updates</div>
   ${['auto','when','chan'].map(k=>{const it=findSet(k);return `<button class="it" data-a="choice" data-v="${k}">${ic({auto:'update',when:'notifications',chan:'science'}[k])}<span class="t">${it.t}<small>${it.c[S.set[k]]}</small></span></button>`;}).join('')}
   <div class="sec">Project</div>
   <div class="it">${ic('code')}<span class="t">Source code<small>github.com/Lin8x/FluidCamera</small></span></div>
   <div class="it">${ic('gavel')}<span class="t">License<small>Apache-2.0</small></span></div>
   <div class="it">${ic('shield')}<span class="t">Privacy<small>Collects nothing. Update checks send no personal data.</small></span></div>
   <button class="it" data-a="toast" data-v="Diagnostics copied, with no personal data">${ic('content_copy')}<span class="t">Copy diagnostics</span></button></div></div>`;
}

/* ---------- background recorder ---------- */
function bgHTML(){
  const run=pst(S.bg), p=pst(S.bgTab||'video');
  return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>Background</h2><button class="ib" data-a="go" data-v="bglib" aria-label="Background captures">${ic('photo_library')}</button></div>
   <div class="tabs" role="tablist">${presets.map(x=>`<button role="tab" aria-selected="${x.id===p.id}" class="${x.id===p.id?'on':''}" data-a="bgtab" data-v="${x.id}">${ic(x.icon,'s')} ${x.short}</button>`).join('')}</div><div class="list">
   ${run?`<div class="card live"><h3>${ic(run.icon)} ${run.name}</h3><div class="tm" data-bgt>${dur(S.bgT)}</div><p><span data-bgs>${bgStat()}</span></p>
     <div class="row"><button class="btn" data-a="bgstop" style="background:#fff;color:#3a0f0b">${ic('stop','s')}Stop</button><button class="btn t" data-a="screenoff">${ic('mobile_off','s')}Screen off</button></div></div>`
    :`<div style="padding:8px 16px 4px"><button class="btn wide" data-a="bgstart" data-v="${p.id}">${ic(p.icon,'s')}Start background ${p.short.toLowerCase()}</button></div>`}
   ${GROUPS[p.kind].map(([g,ks])=>`<div class="sec">${g}</div>${ks.map(k=>`<button class="it" data-a="choice" data-v="b:${p.id}:${k}"><span class="t">${PRESET_LBL[k]}<small>${esc(pv(p,k))}</small></span></button>`).join('')}`).join('')}
   <div class="sec">Start automatically</div>
   ${S.sched.map((x,i)=>`<button class="it" data-a="schedtog" data-v="${i}" role="switch" aria-checked="${!!x.on}">${ic('schedule')}<span class="t">${esc(x.when)}<small>${esc(x.kind)} · stops at ${esc(x.end)}</small></span><i class="sw ${x.on?'on':''}"></i></button>`).join('')}
   <button class="it" data-a="toast" data-v="Pick days, start and stop time, and Video or Photo">${ic('add')}<span class="t">Add a schedule</span></button>
   ${[['autoBt','bluetooth','When a Bluetooth device connects','Pick devices, such as your car'],['autoCharge','power','When the charger is plugged in','Stops when unplugged']].map(([k,i,t,d])=>`<button class="it" data-a="tog" data-v="${k}" role="switch" aria-checked="${!!S.set[k]}">${ic(i)}<span class="t">${t}<small>${d}</small></span><i class="sw ${S.set[k]?'on':''}"></i></button>`).join('')}
   <div class="note">${ic('info','f')}<span>Android only lets apps start the camera on their own while the floating preview is allowed, so automatic starts need "Display over other apps". Android always shows a notification and the green camera dot while the camera is in use, and FluidCamera won't hide them. Check local laws before recording other people.</span></div></div></div>`;
}

/* ---------- background captures library ---------- */
function libHTML(){
  return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>Background captures</h2></div><div class="list">
   <div class="note">${ic('lock_open','f')}<span>Saved in FluidCamera's private storage, so your gallery and other apps can't see them. Move any of them to your phone gallery or the vault. Change where new ones go in Background settings → Save to.</span></div>
   ${S.bgLib.length?`<div style="padding:4px 16px 10px"><button class="btn" data-a="liball">${ic('drive_file_move','s')}Move all to gallery</button></div>
   <div class="vg">${S.bgLib.map((it,i)=>`<button data-a="libitem" data-v="${i}" aria-label="${it.kind} ${esc(it.t)}">${it.kind==='audio'?`<div style="position:absolute;inset:0;display:grid;place-items:center;background:var(--card2)">${ic('graphic_eq')}</div>`:scene(it.look)}${it.len?`<span class="tagv">${ic(it.kind==='audio'?'mic':'videocam','s')}${it.len}</span>`:''}</button>`).join('')}</div>`
   :`<div class="empty" style="color:var(--mut)">${ic('radio_button_checked')}Nothing here yet.<br>Background videos and photos land here.</div>`}</div></div>`;
}
function libSheet(){const it=S.bgLib[S.libSel];return `<div class="scrim" data-a="close"></div><div class="sheet lt"><div class="grab"></div><h3>${it.kind==='video'?'Video':it.kind==='audio'?'Audio':'Photo'} · ${esc(it.t)}</h3><p class="sub">${it.len?esc(it.len)+' · '+esc(it.size):''} Private to FluidCamera.</p>
  <button class="it" data-a="libmove" data-v="gallery">${ic('photo_library')}<span class="t">Move to phone gallery<small>DCIM/FluidCamera, visible to other apps</small></span></button>
  <button class="it" data-a="libmove" data-v="vault">${ic('lock')}<span class="t">Move to vault<small>Encrypted, needs your PIN</small></span></button>
  <button class="it" data-a="toast" data-v="Android share sheet opens">${ic('share')}<span class="t">Share</span></button>
  <button class="it" data-a="libdel">${ic('delete')}<span class="t">Delete</span></button></div>`;}
/* ---------- vault ---------- */
function vaultHTML(){
  const v=S.v;
  if(v.locked){
    let body;
    if(v.kind==='pin') body=`<div class="dots">${'<i></i>'.repeat(v.entry.length)}</div><div class="cnt">${v.entry.length} / 12 digits${v.entry.length&&v.entry.length<4?` · ${4-v.entry.length} more`:''}</div>
      <div class="pad">${[1,2,3,4,5,6,7,8,9].map(n=>`<button data-a="pin" data-v="${n}" ${v.wait?'disabled':''}>${n}</button>`).join('')}<button data-a="pindel" aria-label="Delete digit">${ic('backspace')}</button><button data-a="pin" data-v="0" ${v.wait?'disabled':''}>0</button><button data-a="pinok" aria-label="Unlock" ${v.entry.length<4||v.wait?'disabled':''} style="background:var(--acc);color:var(--onacc)">${ic('check')}</button></div>`;
    else body=`<form id="pwf" style="width:100%;display:flex;flex-direction:column;align-items:center;gap:8px"><input class="pw" id="pw" type="password" autocomplete="current-password" maxlength="64" aria-label="Password" placeholder="Password" ${v.wait?'disabled':''}><div class="cnt" id="pwc">0 / 64 characters · 12 more</div><button class="btn" ${v.wait?'disabled':''}>Unlock</button></form>`;
    return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>Vault</h2></div>
     <div class="pin">${ic('lock','lk f')}<h3>Unlock the vault</h3><div class="seg" role="group" aria-label="Unlock with"><button class="${v.kind==='pin'?'on':''}" data-a="vkind" data-v="pin">PIN</button><button class="${v.kind==='pw'?'on':''}" data-a="vkind" data-v="pw">Password</button></div>
     ${body}<div class="err">${v.wait?`Too many tries. Try again in ${v.wait} s`:esc(v.err)}</div>${S.set.bio?`<button class="tb" data-a="toast" data-v="Fingerprint isn't simulated here. Use PIN 2580.">${ic('fingerprint')} Use fingerprint</button>`:''}</div></div>`;
  }
  const items=v.decoy?decoyItems:[...vaultMoved.map(c=>[c.type==='video'?'video':'photo','Moved here','',c.look]),...vaultItems];
  return `<div class="app">${sbar(1)}<div class="ab"><button class="ib" data-a="back" aria-label="Back">${ic('arrow_back')}</button><h2>Vault</h2><button class="ib" data-a="vlock" aria-label="Lock vault">${ic('lock')}</button></div><div class="list">
   <div class="note">${ic('lock','f')}<span>Encrypted on this phone with a key held by Android Keystore. Screenshots are blocked here, and files open only in this viewer.</span></div>
   <div class="vg">${items.map(([t,l,d,look])=>`<button data-a="toast" data-v="Opens in the private viewer. Nothing is decrypted to shared storage." aria-label="${esc(l)}">${t==='audio'?`<div style="position:absolute;inset:0;display:grid;place-items:center;background:var(--card2)">${ic('graphic_eq')}</div>`:scene(look)}${d?`<span class="tagv">${ic(t==='audio'?'mic':'videocam','s')}${d}</span>`:''}</button>`).join('')}</div></div></div>`;
}

/* ---------- home, shade, off ---------- */
function homeHTML(){
  const d=new Date();
  return `<div class="home">${sbar()}<div><div class="clock">${clock()}</div><div class="date">${d.toLocaleDateString(undefined,{weekday:'long',month:'long',day:'numeric'})}</div></div>
   <div class="wid"><div class="h">${ic('photo_camera','s f')}<span style="flex:1">FluidCamera background</span><button class="ib" style="width:36px;height:36px" data-a="go" data-v="bg" aria-label="Background defaults">${ic('settings','s')}</button></div>
   ${presets.map(p=>{const on=S.bg===p.id;const q=p.kind==='video'?['lens','res','audio']:['plens','mini','light'];return `<div class="wr"><button class="ws ${on?'on':''}" data-a="${on?'bgstop':'bgstart'}" data-v="${p.id}" ${S.bg&&!on?'disabled':''}>${ic(on?'stop':p.icon)}<span>${on?`<span data-bgt>${dur(S.bgT)}</span>`:p.short}</span></button><div class="wq">${on&&p.kind==='video'&&p.lens!==2?`<button data-a="snap" style="grid-column:1/-1;background:rgba(255,255,255,.16);font-size:13px;font-weight:600">${ic('photo_camera','s')} Take photo</button>`:''}${(on&&p.kind==='video'&&p.lens!==2?[]:q).map(k=>`<button data-a="pcycle" data-v="${p.id}:${k}" aria-label="${PRESET_LBL[k]}: ${esc(pv(p,k))}, tap to change" ${on?'disabled':''}>${esc(k==='mini'?'Preview '+pv(p,k).toLowerCase():short(pv(p,k)))}</button>`).join('')}</div></div>`;}).join('')}</div>
   <button class="pull" data-a="go" data-v="shade">${ic('expand_more','s')}<br>Pull down for quick settings</button>
   <div class="apps">${[['call','Phone'],['chat','Messages'],['public','Browser'],['photo_library','Gallery']].map(([i,l])=>`<button data-a="toast" data-v="Not part of this mockup"><i>${ic(i)}</i>${l}</button>`).join('')}
   <button data-a="go" data-v="cam"><i class="fc">${ic('camera','f')}</i>FluidCamera</button><button data-a="go" data-v="vault"><i>${ic('lock')}</i>Vault</button></div></div>`;
}
function shadeHTML(){
  return `<div class="shade" data-a="back">${sbar()}<div class="qs" data-a="noop">
   <button class="on" data-a="toast" data-v="System tile">${ic('wifi')}<span>Internet<small>Home</small></span></button><button data-a="toast" data-v="System tile">${ic('bluetooth')}<span>Bluetooth<small>Off</small></span></button>
   <button class="${S.torchOn?'on':''}" data-a="toast" data-v="System flashlight">${ic('flashlight_on')}<span>Flashlight</span></button><button data-a="toast" data-v="System tile">${ic('do_not_disturb_on')}<span>Do not disturb</span></button>
   ${presets.slice(0,2).map(p=>`<button class="${S.bg===p.id?'rec':''}" data-a="${S.bg===p.id?'bgstop':'bgstart'}" data-v="${p.id}">${ic(p.icon)}<span>${p.name}<small>${S.bg===p.id?'Running · tap to stop':'FluidCamera · '+esc(psum(p))}</small></span></button>`).join('')}</div>
   ${S.bg?`<div class="ntf" data-a="noop"><div class="h">${ic('photo_camera','s')} FluidCamera · now</div><b>${pst(S.bg).name} · <span data-bgt>${dur(S.bgT)}</span></b>Camera and microphone in use<div class="row"><button data-a="bgstop">Stop</button><button data-a="go" data-v="bg">Open</button></div></div>`:`<div class="ntf" style="opacity:.7">No notifications</div>`}
   <p style="font-size:12px;opacity:.6;text-align:center;margin-top:auto">Tap outside or press Esc to close</p></div>`;
}

/* ---------- render ---------- */
function render(){
  let h={scancrop:scanCropHTML,scanpages:scanPagesHTML,bglib:libHTML,cam:camHTML,review:revHTML,settings:setHTML,about:aboutHTML,bg:bgHTML,vault:vaultHTML,home:homeHTML,shade:()=>homeHTML()+shadeHTML()}[S.screen]();
  const sh=S.sheet;
  if(sh){ if(sh==='more')h+=moreSheet(); else if(sh==='frames')h+=framesSheet(); else if(sh==='ssave')h+=scanSaveSheet(); else if(sh==='stext')h+=scanTextSheet(); else if(sh==='edit')h+=editSheet(); else if(sh==='info')h+=infoSheet(); else if(sh==='del')h+=delDlg(); else if(sh==='lib')h+=libSheet();
    else if(sh.startsWith('choice:'))h+=choiceDlg(sh.slice(7)); }
  if(S.toast) h+=`<div class="snack ${S.screen==='cam'||S.screen==='review'||S.screen.startsWith('scan')?'tp':''}" role="status"><span>${esc(S.toast.msg)}</span>${S.toast.act?`<button data-a="snackact">${esc(S.toast.act)}</button>`:''}</div>`;
  {const p=pst(S.bg); if(p&&p.mini&&!(p.kind==='video'&&p.lens===2)&&!(S.screen==='cam'&&S.mode==='bgmode')&&!S.off){const sz=[56,76];const x=S.mini.x??(340-sz[0]),y=S.mini.y??120;h+=`<div class="mini" id="mini" style="width:${sz[0]}px;height:${sz[1]}px;left:${x}px;top:${y}px" role="button" aria-label="Background preview, drag to move, tap to open">${scene(p.kind==='video'&&p.lens===1?'':'')}<i class="blink"></i><button data-a="miniclose" aria-label="Hide preview">${ic('close','s')}</button></div>`;}}
  if(S.off) h+=`<div class="off" data-a="wake">${S.bg?'<i class="dot"></i>':''}<p style="text-align:center;margin:0">Screen off · ${S.bg?`${pst(S.bg).name} still running<br><span>${bgStat()}</span><br>`:''}tap or press power to wake</p></div>`;
  scr.innerHTML=h;
  if(!(S.screen==='cam'&&S.mode==='doc'&&S.scan.auto)){clearTimeout(autoT);autoT=null;} else armAuto();
  if(S.flashNow){S.flashNow=0;const fl=$('#fl');if(fl)requestAnimationFrame(()=>fl.classList.add('go'));}
  const ms=$('#modes'),on=ms&&ms.querySelector('.on');
  if(on) ms.scrollLeft=on.offsetLeft-ms.clientWidth/2+on.offsetWidth/2;
  document.querySelectorAll('#jumps button').forEach(b=>b.classList.toggle('on',b.dataset.v===curJump()));
  document.querySelectorAll('#states button').forEach(b=>b.classList.toggle('on',b.dataset.v===S.state));
}
const curJump=()=>S.off?'screenoff':S.sheet==='more'?'more':S.sheet==='frames'?'frames':S.screen==='scancrop'?'doccrop':S.screen==='scanpages'?'docpages':S.screen==='cam'&&S.mode==='doc'?'docscan':S.screen==='cam'&&S.mode==='pro'?'pro':S.screen==='cam'&&S.mode==='bgmode'?'bgmode':S.screen;

/* ---------- capture ---------- */
let busyT, recT;
function addCap(type){
  const m=S.mode, look=(capLook[m]||'')+(S.mode==='pro'&&S.set.ai?'':'');
  const enh=S.set.ai?({night:'Night stacking · 12 frames',astro:'Night stacking · 30 frames',portrait:'Depth blur · HDR 6 frames'}[m]||(S.zoom>=2&&S.set.superres?'Super-resolution · 8 frames':'HDR · 6 frames')):'Off';
  S.caps.push({frame:NOFRAME.has(m)||type==='pano'?null:S.frame,type,look,t:'Today '+clock(),size:{video:'86 MB',gif:'3.4 MB',pano:'14 MB',raw:'28 MB',burst:'62 MB',doc:'420 KB'}[type]||'4.2 MB',enh,len:dur(Math.max(1,S.recT))});
  S.rev=S.caps.length-1;
  S.flashNow=1;
}
function runBusy(k,ms,done){ S.busy={k,p:0,n:0}; const t0=Date.now(); clearInterval(busyT);
  busyT=setInterval(()=>{const p=Math.min(1,(Date.now()-t0)/ms); S.busy.p=p; if(k==='burst')S.busy.n=Math.round(p*24); render(); if(p>=1){clearInterval(busyT);S.busy=null;done();render();}},100); render(); }
let autoT=null;
function scanShot(){const s=S.scan;clearTimeout(autoT);autoT=null;
  if(s.type==='id'){ if(!s.idBack){s.idBack=true;render();return snack('Front saved · now flip the card');} s.idBack=false; s.pages.push({type:'id',filter:'auto',rot:0,q:QAUTO.id}); s.cur=s.pages.length-1; S.stack.push('cam'); S.screen='scanpages'; s.tab='filter'; return render(); }
  s.q=(QAUTO[s.type]||QAUTO.doc).map(p=>[...p]); s.edit=null; S.stack.push('cam'); S.screen='scancrop'; render();}
function armAuto(){ if(S.screen==='cam'&&S.mode==='doc'&&S.scan.auto&&!S.sheet&&!autoT&&S.state==='normal') autoT=setTimeout(()=>{autoT=null; if(S.screen==='cam'&&S.mode==='doc'&&S.scan.auto&&!S.sheet){S.flashNow=1;scanShot();}},3200); }
function capture(){
  const m=S.mode;
  if(S.screen!=='cam'||S.state==='denied'||S.state==='busy') return;
  if(S.busy){ if(['pano','sphere'].includes(S.busy.k)){clearInterval(busyT);S.busy=null;addCap('pano');snack('Panorama saved');} return; }
  if(VIDEO.has(m)){ if(S.rec){S.rec=false;clearInterval(recT);addCap('video');snack(m==='timelapse'?'Timelapse saved':'Video saved');} else {S.rec=true;S.recT=0;clearInterval(recT);recT=setInterval(()=>{S.recT++;const e=$('[data-rect]');if(e)e.textContent=dur(S.recT);},1000);render();} return; }
  if(['qr','ocr','webcam','monitor'].includes(m)) return snack('This mode has no shutter. Use the card below.');
  if(m==='motion') return act('arm');
  if(m==='bgmode') return S.bg?bgStop():bgStart(S.bgSel);
  const go2=()=>{
    if(m==='night'||m==='longexp') return runBusy(m,2500,()=>{addCap('photo');snack(m==='night'?'Night photo saved · 12 frames merged':'Long exposure saved');});
    if(m==='astro') return runBusy('astro',4000,()=>{addCap('photo');snack('Astro photo saved');});
    if(m==='pano'||m==='sphere') return runBusy(m,3500,()=>{addCap('pano');snack(m==='sphere'?'Photo sphere saved':'Panorama saved');});
    if(m==='gif') return runBusy('gif',2000,()=>{addCap('gif');snack('GIF saved · also kept as MP4');});
    if(m==='doc'){S.flashNow=1;return scanShot();}
    if(m==='burst'){return runBusy('burst',1200,()=>{addCap('burst');snack('24 photos saved as one burst');});}
    addCap(m==='photo'&&S.motion?'live':m==='pro'&&S.raw?'raw':'photo'); render();
  };
  if(S.timer){ let n=S.timer; S.busy={k:'timer',n}; render(); clearInterval(busyT); busyT=setInterval(()=>{n--; if(n<=0){clearInterval(busyT);S.busy=null;go2();}else{S.busy.n=n;render();}},1000); }
  else go2();
}

/* ---------- background recording ---------- */
let bgTimer;
function bgStart(id){ S.bg=id; S.bgT=0; S.bgShots=pst(id).kind==='photo'?1:0; clearInterval(bgTimer);
  bgTimer=setInterval(()=>{S.bgT++; document.querySelectorAll('[data-bgt]').forEach(e=>e.textContent=dur(S.bgT)); document.querySelectorAll('[data-bgs]').forEach(e=>e.textContent=bgStat()); const o=$('.off span'); if(o)o.textContent=bgStat();},1000);
  snack(pst(id).name+' started · notification shown'); }
function bgStop(){ const p=pst(S.bg); const st=bgStat(); clearInterval(bgTimer); S.bg=null;
  const where=PRESET_OPTS.store[p.store].replace(' (only FluidCamera)',' · open Background captures'); const t='Today '+clock();
  const nph=p.kind==='photo'?Math.min(6,parseInt(st)||1):S.bgShots;
  if(p.store===0){ if(p.kind==='video')S.bgLib.unshift({kind:p.lens===2?'audio':'video',t,len:dur(S.bgT),size:(S.bgT*0.21).toFixed(1)+' MB',look:''}); for(let i=0;i<Math.min(nph,6);i++)S.bgLib.unshift({kind:'photo',t,look:['','warm','cool'][i%3]}); }
  snack(p.kind==='photo'?`${p.name} stopped · ${st.split(' · ')[0]} · ${where}`:`${p.name} saved · ${dur(S.bgT)} · ${where}`); }

/* ---------- navigation ---------- */
function go(s){ if(S.screen!==s){S.stack.push(S.screen);S.screen=s;} S.sheet=null; render(); }
function back(){ if(S.off){S.off=false;return render();} if(S.sheet){S.sheet=null;return render();} if(S.proSel){S.proSel=null;return render();} S.screen=S.stack.pop()||'home'; render(); }

let vWaitT;
function vaultTry(val, isPin){
  const v=S.v, ok=isPin?val==='2580':val==='lakeside-cabin-47';
  if(ok||(isPin&&val==='0000'&&S.set.decoy)){ v.locked=false;v.decoy=!ok;v.tries=0;v.err='';v.entry='';return render(); }
  v.tries++; v.entry='';
  const left=(S.set.erase?10:5)-v.tries;
  if(v.tries%5===0){ v.wait=30*Math.pow(2,v.tries/5-1); v.err=''; clearInterval(vWaitT); vWaitT=setInterval(()=>{v.wait--; if(v.wait<=0){clearInterval(vWaitT);v.wait=0;} if(S.screen==='vault')render();},1000); }
  else v.err=S.set.erase&&v.tries>=7?`Wrong ${isPin?'PIN':'password'}. ${10-v.tries} tries before FluidCamera erases the vault.`:`Wrong ${isPin?'PIN':'password'}. ${5-v.tries%5} tries left before a wait.`;
  render();
}

function act(a,v,el){
  switch(a){
  case 'go': return go(v);
  case 'back': return back();
  case 'close': S.sheet=null; return render();
  case 'frames': S.sheet='frames'; return render();
  case 'qrphoto': S.qrPhoto=!S.qrPhoto; S.qrPill=S.qrPhoto; return snack(S.qrPhoto?'Reading QR codes in Photo':'QR reading off in Photo');
  case 'qrcard': return snack('Full card: the code\'s text, Open, Copy, Share, Dismiss');
  case 'qropen': S.qrPill=0; return snack('Opening example.org in your browser · scanning carries on when you come back');
  case 'qrclose': S.qrPill=0; return render();
  case 'stype': S.scan.type=v; S.scan.idBack=false; clearTimeout(autoT); autoT=null; return render();
  case 'sauto': S.scan.auto=S.scan.auto?0:1; return snack(S.scan.auto?'Takes the shot by itself when the page is steady':'Auto capture off · press the shutter');
  case 'simport': S.scan.q=QAUTO.doc.map(p=>[...p]); S.scan.edit=null; S.stack.push('cam'); S.screen='scancrop'; render(); return snack('Photo picked from the gallery · edges found');
  case 'scango': S.stack.push('cam'); S.screen='scanpages'; S.scan.tab='filter'; return render();
  case 'scanretake': {const s=S.scan; if(s.edit!=null){s.edit=null;S.screen='scanpages';return render();} S.screen='cam'; S.stack.pop(); return render();}
  case 'qauto': S.scan.q=(QAUTO[S.scan.type]||QAUTO.doc).map(p=>[...p]); return render();
  case 'qfull': S.scan.q=QFULL.map(p=>[...p]); return render();
  case 'qrot': {const s=S.scan; s.rot=((s.rot||0)+90)%360; return snack('Rotated '+s.rot+'°');}
  case 'qnext': {const s=S.scan; if(s.edit!=null){s.pages[s.edit].q=s.q; s.edit=null; S.screen='scanpages'; return snack('Crop updated');}
    const add=n=>s.pages.push({type:s.type,filter:s.pages.length&&s.all?s.pages[s.pages.length-1].filter:'auto',rot:s.rot||0,q:s.q,n});
    if(s.type==='book'){add(1);add(2);} else add(); s.rot=0; s.cur=s.pages.length-1; S.screen='scanpages'; s.tab='filter'; render(); return snack(s.type==='book'?'Split into 2 pages and flattened':'Straightened and cleaned up');}
  case 'sfilt': {const s=S.scan; if(s.all) s.pages.forEach(p=>p.filter=v); else s.pages[s.cur].filter=v; return render();}
  case 'sall': S.scan.all=S.scan.all?0:1; return render();
  case 'spage': S.scan.cur=+v; return render();
  case 'smove': {const s=S.scan,i=s.cur,j=i+(+v); if(j<0||j>=s.pages.length)return; [s.pages[i],s.pages[j]]=[s.pages[j],s.pages[i]]; s.cur=j; return render();}
  case 'stool': {const s=S.scan,p=s.pages[s.cur];
    if(v==='filter'){s.tab=s.tab==='filter'?null:'filter';return render();}
    if(v==='crop'){s.edit=s.cur; s.q=p.q.map(x=>[...x]); S.screen='scancrop'; return render();}
    if(v==='rot'){p.rot=((p.rot||0)+90)%360; return render();}
    if(v==='text'){S.sheet='stext'; return render();}
    if(v==='add'){S.screen='cam'; S.stack.pop(); return render();}
    if(v==='del'){s.pages.splice(s.cur,1); if(!s.pages.length){S.screen='cam';S.stack.pop();render();return snack('Page deleted');} s.cur=Math.min(s.cur,s.pages.length-1); return snack('Page deleted');} return;}
  case 'sname': return snack('Rename opens a text field');
  case 'ssave': S.sheet='ssave'; return render();
  case 'sopt': {const [k,i]=v.split(':'); S.scan[k]=+i; return render();}
  case 'spw': S.scan.pw=S.scan.pw?0:1; return render();
  case 'socr': S.scan.ocr=S.scan.ocr?0:1; return render();
  case 'sdone': {const s=S.scan,n=s.pages.length; S.caps.push({type:'doc',look:'doc mono',t:'Today '+clock(),size:(n*0.42).toFixed(1)+' MB',enh:'Straightened · '+SFILT.find(f=>f[0]===s.pages[0].filter)[1],len:'00:00'}); const fm=['PDF','images','PDF and images'][s.fmt]; const dest=['Documents/FluidCamera','the vault','your folder'][s.dest]; S.scan={...sc0(),type:s.type,auto:s.auto}; S.sheet=null; S.screen='cam'; S.stack.pop(); return snack(`Saved ${n} page${n>1?'s':''} as ${fm} to ${dest}${s.pw?' · password protected':''}`);}
  case 'scanclose': S.scan={...sc0(),type:S.scan.type,auto:S.scan.auto}; S.screen='cam'; S.stack.pop(); return snack('Scan discarded');
  case 'frameoff': S.frame=null; return snack('Frame removed');
  case 'framepick': S.frame=v||null; S.sheet=null; return snack(v?frameName(v)+' frame on · it will be in your photos':'No frame');
  case 'frameadd': {const n=S.myFrames.length+1; const id='mine'+n; S.myFrames.push([id,'My frame '+n,'From your photos']); S.frame=id; S.sheet=null; return snack('Android photo picker opened · see-through parts show the camera');}
  case 'framedel': S.myFrames=S.myFrames.filter(f=>f[0]!==v); if(S.frame===v)S.frame=null; return snack('Frame deleted');
  case 'frametpl': return snack('Saved FluidCamera-frame-'+v.replace(':','x')+'.png to Downloads');
  case 'framecopy': return snack('Saved FluidCamera-frame-'+S.frame+'.png to Downloads');
  case 'topmore': S.topMore=!S.topMore; return render();
  case 'cat': {if(S.rec)return snack('Stop recording first'); S.cat=v; const nm=S.lastBy[v]; return act('mode',nm);}
  case 'mode': S.cat=catOf(v); if(v==='bgmode'&&!S.bg)S.bgSel=S.cat; S.lastBy[S.cat]=v; S.mode=v; S.rec=false; clearInterval(recT); S.proSel=null; return render();
  case 'more': S.sheet='more'; return render();
  case 'bgsel': S.bgSel=v; return render();
  case 'pick': S.sheet=null; S.extraBy[S.cat]=v; return act('mode',v);
  case 'flash': {const o=['off','auto','on'];S.flash=o[(o.indexOf(S.flash)+1)%3]; return snack({off:'Flash off',auto:'Flash auto',on:'Flash on'}[S.flash]);}
  case 'torchtog': {if(S.mode==='bgmode'){const p=pst(S.bg)||pst(S.bgSel); if(p.kind==='video')p.vlight=p.vlight?0:1; else p.light=p.light===2?0:2;} else S.torchOn=!S.torchOn; return snack(torchOn()?'Torch on · drag the slider for brightness':'Torch off');}
  case 'dualtog': {if(S.mode==='bgmode'){const p=pst(S.bg)||pst(S.bgSel); p.dual=(p.dual+1)%4;} else S.dual=(S.dual+1)%3; const d=dualOf(); return snack(d?'Dual camera · '+DUALN[d].toLowerCase()+' · front and back at once':'Dual camera off');}
  case 'timer': S.timer={0:3,3:10,10:0}[S.timer]; return render();
  case 'ratio': {const o=['r43','r169','r11','rfull'];S.ratio=o[(o.indexOf(S.ratio)+1)%4];return render();}
  case 'motion': S.motion=!S.motion; return snack(S.motion?'Motion photo on · saves 1.5 s around each shot':'Motion photo off');
  case 'mic': S.mic=!S.mic; return render();
  case 'vres': S.vidRes=(S.vidRes+1)%RES.length; return render();
  case 'raw': S.raw=!S.raw; return snack(S.raw?'Saving RAW (DNG) and JPEG':'RAW off');
  case 'peak': S.peak=!S.peak; return render();
  case 'ai': S.set.ai=S.set.ai?0:1; return snack(S.set.ai?'On-device enhancement on':'Enhancement off · photos straight from the sensor');
  case 'zoom': if(zdrag)return; S.zoom=+v; return render();
  case 'snap': {const bgv=pst(S.bg); if(S.screen==='cam'&&VIDEO.has(S.mode)){const m0=S.mode;S.mode='photo';addCap('photo');S.mode=m0;return snack(S.rec?'Photo saved · video keeps recording':'Photo saved');}
    if(bgv&&bgv.kind==='video'){S.bgShots++; document.querySelectorAll('[data-bgs],.off span').forEach(e=>e.textContent=bgStat()); return S.off?undefined:snack('Photo saved · background video keeps recording');} return;}
  case 'bgtab': S.bgTab=v; return render();
  case 'schedtog': S.sched[+v].on=!S.sched[+v].on; return render();
  case 'libitem': S.libSel=+v; S.sheet='lib'; return render();
  case 'libmove': {const it=S.bgLib.splice(S.libSel,1)[0]; S.sheet=null; if(v==='vault')vaultMoved.push({type:it.kind,look:it.look}); else S.caps.push({type:it.kind==='video'?'video':'photo',look:it.look,t:it.t,size:it.size||'4.2 MB',enh:'HDR · 6 frames',len:it.len||'00:00'}); return snack(v==='vault'?'Moved to the vault':'Moved to your phone gallery · DCIM/FluidCamera');}
  case 'liball': {const n=S.bgLib.length; S.bgLib.forEach(it=>S.caps.push({type:it.kind==='video'?'video':'photo',look:it.look,t:it.t,size:it.size||'4.2 MB',enh:'HDR · 6 frames',len:it.len||'00:00'})); S.bgLib=[]; return snack(n+' items moved to your phone gallery');}
  case 'libdel': {S.bgLib.splice(S.libSel,1); S.sheet=null; return snack('Deleted');}
  case 'miniclose': {const p=pst(S.bg); if(p)p.mini=0; return snack('Preview hidden · turn it back on in Background settings');}
  case 'flip': S.front=!S.front; S.zoom=1; return snack(S.front?'Front camera':'Rear camera');
  case 'thumb': if(S.caps.length)S.rev=S.caps.length-1; return go('review');
  case 'prosel': S.proSel=S.proSel===v?null:v; return render();
  case 'proval': S.pro[S.proSel]=v; return render();
  case 'arm': S.armed=!S.armed; render(); if(S.armed)setTimeout(()=>{if(S.armed&&S.mode==='motion'){S.recT=10;addCap('video');snack('Movement seen · 10 s clip saved');}},3500); return;
  case 'mon': S.mon=!S.mon; return render();
  case 'noop': return;
  case 'toast': return snack(v);
  case 'snackact': {const f=S.toastFn;S.toast=null;if(f)f();return render();}
  case 'rprev': S.rev--; return render();
  case 'rnext': S.rev++; return render();
  case 'info': S.sheet='info'; return render();
  case 'share': return snack(S.set.loc?'Android share sheet opens.':'Android share sheet opens. No location in the file.');
  case 'edit': if(S.set.editor) return snack('Opening a copy in '+EDITORS[S.set.editor-1]+'…','Change',()=>{S.sheet='edit';}); S.sheet='edit'; return render();
  case 'editalways': S.editAlways=!S.editAlways; return render();
  case 'editpick': S.sheet=null; if(S.editAlways)S.set.editor=EDITORS.indexOf(v)+1; return snack('Opening a copy in '+v+'…');
  case 'mkgif': {const src=S.caps[S.rev]; S.caps.push({...src,type:'gif',size:'3.1 MB'}); S.rev=S.caps.length-1; return snack('GIF made from this '+(src.type==='live'?'motion photo':src.type));}
  case 'tovault': {const c=S.caps.splice(S.rev,1)[0]; vaultMoved.push(c); S.rev=Math.max(0,S.rev-1); return snack('Moved to the vault · removed from the gallery');}
  case 'del': S.sheet='del'; return render();
  case 'delok': {const c=S.caps.splice(S.rev,1)[0]; const i=S.rev; S.rev=Math.max(0,S.rev-1); S.sheet=null; return snack('Moved to trash','Undo',()=>{S.caps.splice(i,0,c);S.rev=i;});}
  case 'tog': S.set[v]=S.set[v]?0:1; return render();
  case 'choice': S.sheet='choice:'+v; return render();
  case 'choose': {const q=v.split(':');if(q[0]==='b'){pst(q[1])[q[2]]=+q[3];}else S.set[q[0]]=+q[1];S.sheet=null;return render();}
  case 'updcheck': S.upd='checking'; render(); return setTimeout(()=>{S.upd='found';render();},1200);
  case 'updnow': S.upd='dl'; render(); return setTimeout(()=>{S.upd='done';snack('Signature verified · update installed · settings kept');},1800);
  case 'bgstart': return bgStart(v);
  case 'bgstop': return bgStop();
  case 'camlens': {const [id,f,i]=v.split(':');const p=pst(id);p[f]=+i;const r=isFront(p)?ZR.front:ZR.rear;p.z=Math.min(r[1],Math.max(r[0],p.z));return render();}
  case 'bzset': {const [id,z]=v.split(':');pst(id).z=+z;return render();}
  case 'pcycle': {const [id,k]=v.split(':');const p=pst(id);
    if(k==='lens'||k==='plens'){const cur=ZC.findIndex(([c,z])=>(c==='f')===isFront(p)&&Math.abs(z-p.z)<.05);const n=ZC[(cur+1)%ZC.length];p[k]=n[0]==='f'?1:0;p.z=n[1];return render();}p[k]=(p[k]+1)%PRESET_OPTS[k].length;return render();}
  case 'screenoff': S.off=true; return render();
  case 'wake': S.off=false; return render();
  case 'vkind': S.v.kind=v; S.v.entry=''; S.v.err=''; return render();
  case 'pin': if(S.v.entry.length<12){S.v.entry+=v;S.v.err='';} return render();
  case 'pindel': S.v.entry=S.v.entry.slice(0,-1); return render();
  case 'pinok': return vaultTry(S.v.entry,true);
  case 'vlock': S.v.locked=true; S.v.decoy=false; return render();
  case 'shape': document.body.dataset.shape=v; document.querySelectorAll('#shapes button').forEach(b=>b.classList.toggle('on',b.dataset.v===v)); return render();
  case 'state': S.state=v; if(S.screen!=='cam')go('cam'); return render();
  case 'jump': return jump(v);
  case 'hw':
    if(v==='power'){S.off=!S.off;return render();}
    {const p=pst(S.bg); if(p&&p.kind==='video'&&p.lens!==2&&v==='up'&&(S.off||S.screen!=='cam'||S.mode==='bgmode'))return act('snap');}
    {const p=pst(S.bg); if(p&&p.kind==='photo'&&!IVS[p.interval]&&v==='up'){S.bgShots++; document.querySelectorAll('[data-bgs],.off span').forEach(e=>e.textContent=bgStat()); return S.off?undefined:snack('Photo taken · '+p.name);}}
    if(S.off) return;
    if(S.screen==='cam'){ const f=[S.set.volUp,S.set.volDn][v==='up'?0:1]; if(f===0)return S.rec?act('snap'):capture(); if(f===1){setZoom(S.zoom*(v==='up'?1.25:0.8));return render();} }
    return snack('Volume '+v);
  }
}
const vaultMoved=[];
function jump(v){
  S.sheet=null; S.off=false;
  const map={home:()=>{S.screen='home';S.stack=[];},cam:()=>{S.stack=['home'];S.screen='cam';S.cat='photo';S.mode='photo';S.rec=false;},more:()=>{S.stack=['home'];S.screen='cam';S.sheet='more';},docscan:()=>{S.stack=['home'];S.screen='cam';S.cat='photo';S.mode='doc';S.scan={...sc0(),auto:0};},doccrop:()=>{S.stack=['home','cam'];S.cat='photo';S.mode='doc';S.scan={...sc0(),auto:0};S.scan.q=QAUTO.doc.map(p=>[...p]);S.screen='scancrop';},docpages:()=>{S.stack=['home','cam'];S.cat='photo';S.mode='doc';S.scan={...sc0(),auto:0};S.scan.pages=[{type:'doc',filter:'auto',rot:0,q:QAUTO.doc},{type:'doc',filter:'auto',rot:0,q:QAUTO.doc}];S.screen='scanpages';},frames:()=>{S.stack=['home'];S.screen='cam';S.cat='photo';S.mode='photo';S.sheet='frames';},pro:()=>{S.stack=['home'];S.screen='cam';S.cat='photo';S.mode='pro';},
   review:()=>{if(!S.caps.length){S.mode='photo';addCap('live');S.mode='night';addCap('photo');S.mode='photo';}S.stack=['home','cam'];S.screen='review';},
   bg:()=>{S.stack=['home'];S.screen='bg';},bgmode:()=>{S.stack=['home'];S.screen='cam';S.cat='video';if(!S.bg)S.bgSel='video';S.mode='bgmode';},bglib:()=>{S.stack=['home','bg'];S.screen='bglib';},screenoff:()=>{if(!S.bg)bgStart('video');S.off=true;},shade:()=>{S.screen='shade';S.stack=['home'];},vault:()=>{S.stack=['home'];S.screen='vault';},settings:()=>{S.stack=['home','cam'];S.screen='settings';},about:()=>{S.stack=['home','cam','settings'];S.screen='about';}};
  map[v](); render();
}

/* guide panel */
$('#jumps').innerHTML=[['home','home','Home screen and widget'],['cam','photo_camera','Viewfinder'],['more','apps','More modes'],['frames','filter_frames','Photo frames'],['docscan','document_scanner','Document mode'],['doccrop','crop','Document: adjust corners'],['docpages','library_books','Document: pages and filters'],['pro','tune','Pro controls'],['review','photo','Review and edit hand-off'],['bgmode','radio_button_checked','Background mode'],['bg','tune','Background settings'],['bglib','lock_open','Background captures'],['screenoff','mobile_off','Screen off while recording'],['shade','expand_more','Quick settings tile'],['vault','lock','Vault'],['settings','settings','Settings'],['about','system_update','About and updates']].map(([v,i,l])=>`<button data-a="jump" data-v="${v}">${ic(i,'s')}${l}</button>`).join('');
$('#shapes').innerHTML=[['phone','smartphone','Phone'],['land','stay_current_landscape','Phone sideways'],['fold','devices_fold','Foldable / small tablet'],['tab','tablet','Tablet landscape'],['short','splitscreen','Split screen (very short)']].map(([v,i,l])=>`<button data-a="shape" data-v="${v}" class="${v==='phone'?'on':''}">${ic(i,'s')}${l}</button>`).join('');
$('#states').innerHTML=[['normal','Normal'],['denied','Camera permission denied'],['busy','Camera in use'],['storage','Storage almost full'],['hot','Phone too warm']].map(([v,l])=>`<button data-a="state" data-v="${v}">${l}</button>`).join('');

/* events */
document.addEventListener('click',e=>{ if(e.target.closest('#shut')){ if(e.detail===0)capture(); return; } const t=e.target.closest('[data-a]'); if(!t)return; e.preventDefault(); act(t.dataset.a,t.dataset.v,t);});
document.addEventListener('input',e=>{ if(e.target.dataset.in==='torch'){S.torch=+e.target.value; const g=$('.glow'); if(g)g.style.opacity=S.torch/100; e.target.nextElementSibling.textContent=S.torch+'%';}
  if(e.target.id==='pw'){const n=e.target.value.length; $('#pwc').textContent=`${n} / 64 characters${n<12?` · ${12-n} more`:''}`;} });
document.addEventListener('submit',e=>{ if(e.target.id==='pwf'){e.preventDefault(); vaultTry($('#pw').value,false);} });
let holdT, held=false, sx=0, sy=0, vdT;
document.addEventListener('pointerdown',e=>{
  if(e.target.closest('#shut')){ held=false; holdT=setTimeout(()=>{ if(!VIDEO.has(S.mode)&&S.screen==='cam'){held=true;const m0=S.mode;S.mode='burst';runBusy('burst',1200,()=>{addCap('burst');S.mode=m0;snack('24 photos saved as one burst');});} },450); }
  if(e.target.closest('#vf')&&!e.target.closest('button,input,.ovl')){sx=e.clientX;sy=e.clientY;}
  if(e.target.closest('[data-v="down"].hw')){ vdT=setTimeout(()=>{vdT=null; if(S.set.volLong<2){const id=S.set.volLong?'photo':'video'; S.bg?bgStop():bgStart(id);}},600); }
});
document.addEventListener('pointerup',e=>{
  if(holdT){clearTimeout(holdT);holdT=null; if(!held&&e.target.closest('#shut'))capture();}
  if(vdT){clearTimeout(vdT);vdT=null;}
  const vf=e.target.closest('#vf');
  if(vf&&sx&&!e.target.closest('button,input,.ovl')){const dx=e.clientX-sx;
    if(Math.abs(dx)>40&&S.set.swipe){const all=[...CATS[S.cat].map(m=>m[0]),...(S.extraBy[S.cat]?[S.extraBy[S.cat]]:[])];const i=all.indexOf(S.mode);const n=all[Math.max(0,Math.min(all.length-1,i+(dx<0?1:-1)))];if(n!==S.mode)act('mode',n);}
    else{const pv=vf.querySelector('.pv').getBoundingClientRect();S.focus=[(e.clientX-pv.left)/pv.width*100,(e.clientY-pv.top)/pv.height*100];render();}}
  sx=0;
});

let md=null;
document.addEventListener('pointerdown',e=>{const m=e.target.closest('#mini'); if(!m||e.target.closest('button'))return; const r=m.getBoundingClientRect(),sr=scr.getBoundingClientRect(); md={dx:e.clientX-r.left,dy:e.clientY-r.top,sr,moved:false,el:m}; m.setPointerCapture(e.pointerId);});
document.addEventListener('pointermove',e=>{if(!md)return; md.moved=true; const x=Math.max(0,Math.min(md.sr.width-md.el.offsetWidth,e.clientX-md.sr.left-md.dx)),y=Math.max(30,Math.min(md.sr.height-md.el.offsetHeight,e.clientY-md.sr.top-md.dy)); md.el.style.left=x+'px'; md.el.style.top=y+'px'; S.mini={x,y};});
document.addEventListener('pointerup',()=>{if(!md)return; const t=md; md=null; if(!t.moved){S.stack.push(S.screen);S.screen='cam';S.mode='bgmode';render();}});

/* continuous zoom: drag the zoom row (dial), wheel or pinch on the preview */
let zdrag=null, dialT;
function setZoom(z){const r=S.front?ZR.front:ZR.rear; z=Math.min(r[1],Math.max(r[0],z)); for(const st of (S.front?[0.8,1]:[0.5,1,2,5]))if(Math.abs(Math.log(z/st))<0.03)z=st; S.zoom=z;}
function liveZoom(){const pv=$('#pv'); if(pv)pv.style.setProperty('--z',(S.zoom/0.5).toFixed(3)); const r=S.front?ZR.front:ZR.rear; const d=$('#dialv'); if(d)d.textContent=fz(S.zoom); const ru=$('#ruler'); if(ru)ru.style.setProperty('--t',z2t(S.zoom,r)); const on=$('#zrow button.on'); if(on)on.textContent=fz(S.zoom); const mm=$('#mm'); if(mm)mm.style.display=S.zoom>=10?'block':'none'; if(mm){const k=0.5/S.zoom*100;mm.querySelector('i').style.cssText=`width:${k}%;height:${k}%`;}}
function showDial(on){const d=$('#dial'); if(d)d.classList.toggle('on',on); clearTimeout(dialT); if(!on)dialT=setTimeout(()=>{},0);}
document.addEventListener('pointerdown',e=>{const row=e.target.closest('#zrow'); if(!row||S.screen!=='cam')return; zdrag={x:e.clientX,z0:S.zoom,moved:false};});
document.addEventListener('pointermove',e=>{if(!zdrag)return; const dx=e.clientX-zdrag.x; if(!zdrag.moved&&Math.abs(dx)<6)return; zdrag.moved=true; showDial(true); const r=S.front?ZR.front:ZR.rear; const t=z2t(zdrag.z0,r)-dx*3; const prev=fz(S.zoom); setZoom(t2z(Math.max(0,Math.min(1000,t)),r)); if(fz(S.zoom)!==prev&&navigator.vibrate&&[0.5,1,2,5,10,100].includes(S.zoom))try{navigator.vibrate(8)}catch(_){} liveZoom();});
document.addEventListener('pointerup',e=>{if(!zdrag)return; const t=zdrag; if(t.moved)setTimeout(()=>{zdrag=null;},0); else zdrag=null; if(t.moved){dialT=setTimeout(()=>{showDial(false);render();},900);}});
document.addEventListener('wheel',e=>{if(!e.target.closest('#vf')||S.screen!=='cam')return; e.preventDefault(); setZoom(S.zoom*Math.exp(-e.deltaY*0.0025)); showDial(true); liveZoom(); clearTimeout(dialT); dialT=setTimeout(()=>{showDial(false);render();},900);},{passive:false});
document.addEventListener('input',e=>{if(e.target.dataset.in==='bz'){const p=pst(e.target.dataset.v);const r=isFront(p)?ZR.front:ZR.rear;p.z=t2z(+e.target.value,r);for(const st of [0.5,0.8,1,2,5,10,30,100,200])if(Math.abs(Math.log(p.z/st))<0.03)p.z=st;$('#bzv').textContent=fz(p.z);}});
document.addEventListener('change',e=>{if(e.target.dataset.in==='bz')render();});
document.addEventListener('keydown',e=>{
  if(e.target.tagName==='INPUT')return;
  if(e.key==='Escape'){e.preventDefault();return back();}
  if(S.screen!=='cam'||S.sheet)return;
  if(e.key===' '){ if(e.target.closest('button'))return; e.preventDefault();capture();}
  else if(e.key==='ArrowRight'||e.key==='ArrowLeft'){const all=[...CATS[S.cat].map(m=>m[0]),...(S.extraBy[S.cat]?[S.extraBy[S.cat]]:[])];const i=all.indexOf(S.mode);const n=all[Math.max(0,Math.min(all.length-1,i+(e.key==='ArrowRight'?1:-1)))];act('mode',n);}
  else if(e.key==='+'||e.key==='='||e.key==='-'){setZoom(S.zoom*(e.key==='-'?0.8:1.25));render();}
});
setInterval(()=>{if(!document.hidden&&S.screen==='home'){const c=$('.clock');if(c)c.textContent=clock();}},30000);
render();

/* document corner dragging */
let qd=null;
const svgPt=(svg,e)=>{const p=svg.createSVGPoint();p.x=e.clientX;p.y=e.clientY;const r=p.matrixTransform(svg.getScreenCTM().inverse());return [Math.max(0,Math.min(300,r.x)),Math.max(0,Math.min(400,r.y))];};
function drawQ(){const q=S.scan.q,svg=$('#qsvg');if(!svg)return;svg.querySelector('.qline').setAttribute('points',q.map(p=>p.join(',')).join(' '));svg.querySelector('.qdim').setAttribute('d',`M0 0H300V400H0Z M${q.map(p=>p.join(' ')).join(' L')}Z`);
  svg.querySelectorAll('[data-qh]').forEach(c=>{const i=+c.dataset.qh;c.setAttribute('cx',q[i][0]);c.setAttribute('cy',q[i][1]);c.nextElementSibling.setAttribute('cx',q[i][0]);c.nextElementSibling.setAttribute('cy',q[i][1]);});
  svg.querySelectorAll('[data-mid]').forEach(r=>{const i=+r.dataset.mid,a=q[i],b=q[(i+1)%4];r.setAttribute('x',(a[0]+b[0])/2-7);r.setAttribute('y',(a[1]+b[1])/2-7);});}
function loupe(pt){const l=$('#loupe');if(!l)return;if(!pt){l.hidden=true;return;}l.hidden=false;l.querySelector('svg').setAttribute('viewBox',`${pt[0]-30} ${pt[1]-30} 60 60`);l.querySelector('path').setAttribute('d',`M${pt[0]} ${pt[1]-6}v12M${pt[0]-6} ${pt[1]}h12`);$('#lq').setAttribute('points',S.scan.q.map(p=>p.join(',')).join(' '));l.classList.toggle('rt',pt[0]<150&&pt[1]<160);}
document.addEventListener('pointerdown',e=>{const h=e.target.closest('[data-qh],[data-mid]');if(!h||S.screen!=='scancrop')return;e.preventDefault();const svg=$('#qsvg');qd={svg,i:h.dataset.qh!=null?+h.dataset.qh:null,mid:h.dataset.mid!=null?+h.dataset.mid:null,last:svgPt(svg,e)};});
document.addEventListener('pointermove',e=>{if(!qd)return;const q=S.scan.q,pt=svgPt(qd.svg,e);
  if(qd.i!=null){let p=pt;const a=(QAUTO[S.scan.type]||QAUTO.doc)[qd.i];if(Math.hypot(p[0]-a[0],p[1]-a[1])<10)p=[...a];q[qd.i]=p;loupe(p);}
  else{const dx=pt[0]-qd.last[0],dy=pt[1]-qd.last[1];[qd.mid,(qd.mid+1)%4].forEach(i=>{q[i]=[Math.max(0,Math.min(300,q[i][0]+dx)),Math.max(0,Math.min(400,q[i][1]+dy))];});qd.last=pt;}
  drawQ();});
document.addEventListener('pointerup',()=>{if(!qd)return;qd=null;loupe(null);});
}