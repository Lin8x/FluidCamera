{
/* FluidCamera Linux mockup: simulates screens and states only. Not app code. */
const $=s=>document.querySelector(s), stage=$('#stage'), win=$('#win'), box=$('#winbox');
const ic=(n,c='')=>`<span class="ms ${c}" aria-hidden="true">${n}</span>`;
const esc=s=>String(s).replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';');
const p2=n=>String(n).padStart(2,'0'), dur=s=>p2(Math.floor(s/60))+':'+p2(s%60);
{let h='',x=7;for(let r=0;r<11;r++)for(let c=0;c<11;c++){x=(x*1103515245+12345)&0x7fffffff;const f=(r<3&&c<3)||(r<3&&c>7)||(r>7&&c<3);if(f||(x>>8)%2)h+=`<rect x="${c*16}" y="${r*16}" width="16.5" height="16.5" fill="#111"/>`}$('#qr').innerHTML=h}

/* The one place that names the window sizes, same numbers as the Android app's Breakpoints */
const BP={medium:600,expanded:840,wide:1200,ultra:1500,short:480,veryShort:360,sideways:1.15};
const SHAPES=[['Phone',400,740],['Medium',740,760],['Wide',1080,680],['Very wide',1640,760],['Short and wide',860,440],['Very short',640,340]];
const CAMS=[{n:'Laptop webcam',d:'Built in · 1080p at 30',res:['1080p · 30 fps','720p · 30 fps'],s:0},{n:'Desk camera',d:'USB · 4K at 30, 1080p at 120',res:['4K · 30 fps','1080p · 60 fps','1080p · 120 fps'],s:1,fast:1}];
const MICS=['Laptop microphone','USB headset','No microphone'];
const M={photo:[['photo','Normal'],['night','Night'],['doc','Document'],['pro','Pro'],['burst','Burst'],['bg','Background']],video:[['video','Normal'],['slow','Slow motion'],['lapse','Timelapse'],['bg','Background']]};
const RAT=[['16:9',16/9],['4:3',4/3],['1:1',1],['9:16',9/16]];
const FR=[['','None'],['instant','Instant'],['film','Film strip'],['postcard','Postcard']];
const FILT=[['orig','Original'],['auto','Auto'],['gray','Grey'],['bw','Black and white']];
const KEYS=[['Take photo','Meta+Shift+P'],['Start or stop background video','Meta+Shift+R'],['Start or stop background photos','Not set'],['Show or hide the mini preview','Not set']];
const items=[
 {k:'photo',s:0,d:'Today, 18:04',z:1},{k:'video',s:0,d:'Today, 17:51',z:1.3,l:'02:14'},{k:'photo',s:1,d:'Today, 15:20',z:1},{k:'scan',s:1,d:'Today, 15:18',z:2,l:'PDF'},
 {k:'bg',s:0,d:'Yesterday, 21:30',z:1,l:'48:02'},{k:'photo',s:0,d:'Yesterday, 12:11',z:2.2},{k:'photo',s:1,d:'Dec 21, 10:02',z:1.8},{k:'video',s:1,d:'Dec 20, 16:40',z:1.2,l:'00:37'},{k:'bg',s:1,d:'Dec 19, 09:00',z:1,l:'photo'},{k:'photo',s:0,d:'Dec 18, 19:26',z:1.6}];
const S={w:1080,h:680,scr:'cam',cat:'photo',mode:'photo',cam:0,mic:0,res:[0,0],z:1,timer:0,ratio:0,grid:0,mirror:1,light:0,frame:'',hdr:1,dual:0,rec:null,sheet:'',dlg:'',tab:'all',sel:0,open:0,sec:'',state:'',pages:[],pg:0,gone:'',menu:0,noti:0,full:0,count:0,adj:{b:50,c:50,w:50,e:50,g:20,f:40},man:0,lockOn:0,locked:0,pin:'',upd:'',minStart:1,mini:1,snack:'',pip:[null,null],vz:[1,0,0],
 set:{open:'Photo camera',strip:1,sound:1,enh:1,keep:0,loop:0,stop:'Never',photos:'Pictures/FluidCamera',videos:'Videos/FluidCamera',bgto:'FluidCamera folder (not in galleries)',every:'10 s',chk:1,chan:'Stable',lang:'English',login:0}};
const cam=()=>CAMS[S.cam], ar=()=>RAT[S.ratio][1], catLabel=()=>S.cat==='photo'?'Photo':'Video';
const ns='xmlns="http://www.w3.org/2000/svg"';
const scene=(s,st='')=>`<svg class="sc" ${ns} viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice" style="${st}" aria-hidden="true"><use href="#s${s}"/></svg>`;
const frame=id=>!id?'':`<div class="frm f-${id}">${id==='instant'?'<b>Dec 23 · at home</b>':id==='postcard'?'<b>Greetings from<br>HOME</b>':''}</div>`;

/* layout: from the window's own width and height only */
function lay(){const w=S.w,h=S.h,c=[];
 const side=w>h*BP.sideways; c.push(side?'side':w<BP.medium?'stack':'mid');
 if(side&&w>=BP.wide&&h>=BP.short)c.push('xw'); if(side&&w>=BP.ultra&&h>=BP.short)c.push('xxw');
 if(h<BP.short)c.push('short'); if(h<BP.veryShort)c.push('vshort'); return c}
const has=c=>lay().includes(c);
const two=()=>S.w>=BP.medium;

/* tools */
function tools(){const bg=S.mode==='bg',doc=S.mode==='doc',t=[];
 if(S.cat==='video')t.push(['mic',S.mic===2?'mic_off':'mic','Microphone',S.mic!==2]);
 t.push(['light','light_mode','Screen light',S.light]);
 if(!doc)t.push(['dual','picture_in_picture','Dual camera',S.dual,S.dual===2?'2':'']);
 if(!doc&&!bg)t.push(['timer','timer','Timer',S.timer,S.timer||'']);
 if(!doc)t.push(['ratio','aspect_ratio','Shape',S.ratio,RAT[S.ratio][0]]);
 t.push(['grid','grid_on','Grid',S.grid],['mirror','flip','Mirror preview',S.mirror]);
 if(!doc&&!bg)t.push(['frames','filter_frames','Frames',S.frame]);
 if(S.cat==='photo'&&!doc&&!bg)t.push(['hdr','auto_awesome','Enhance',S.hdr]);
 return t}
const tb=t=>`<button class="ib r ${t[3]?'on':''}" data-a="${t[0]}" title="${t[2]}" aria-label="${t[2]}" aria-pressed="${!!t[3]}">${ic(t[1])}<span class="tx">${t[2]}</span>${t[4]?`<em>${t[4]}</em>`:''}</button>`;
function rail(){const all=tools(),dock=has('xw');
 const cap=Math.floor(((has('stack')?S.w-8:S.h-48)-(dock?44:88))/44); let sh=all,more='';
 if(all.length>cap){sh=all.slice(0,cap-1);more=tb(['sheet:more','more_horiz','More'])}
 return `<div class="rail">${sh.map(tb).join('')}${more}<span class="sp"></span>${dock?'':tb(['sheet:ctrl','tune','Camera controls',S.sheet==='ctrl'])}${tb(['go:set','settings','Settings'])}</div>`}

/* viewfinder */
function filt(){const a=S.adj;return `filter:brightness(${(.6+a.b/125+(S.man?(a.e-50)/90+(a.g-20)/200:0)).toFixed(2)}) contrast(${(.6+a.c/125).toFixed(2)}) sepia(${Math.max(0,(a.w-50)/120).toFixed(2)}) hue-rotate(${a.w<50?(50-a.w)/3:0}deg)`+(S.man&&S.mode==='pro'&&Math.abs(a.f-40)>12?` blur(${(Math.abs(a.f-40)-12)/8}px)`:'')}
const rate=()=>S.mode==='night'||S.mode==='slow'?`<span>${S.mode==='night'?'Hold still: 8 shots become one':'120 fps · plays 4× slower'}</span>`:'';
function pv(big=1){const mx=S.mirror&&S.cam===0?-1:1;
 return `<div class="pv ${S.mode==='night'?'night':''} ${S.dual===2?'sbs':''}" style="--ar:${ar()};--z:${S.z};--mx:${mx}">${scene(cam().s,S.mode==='night'?'':filt())}
 ${S.dual?`<div class="pip">${scene(1-cam().s,'transform:none')}</div>`:''}${S.grid?'<div class="grid"></div>':''}${S.mode==='doc'||S.mode==='bg'?'':frame(S.frame)}
 ${S.mode==='doc'?(S.cam===1?`<svg class="edges" viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice" style="transform:scale(${S.z})"><polygon points="566,110 1010,86 1046,770 548,786" fill="#5fd4d044" stroke="#5fd4d0" stroke-width="7"/></svg><span class="badge">Page found</span>`:`<span class="badge">Looking for the edges…</span>`):''}
 ${S.rec?`<span class="badge red"><i class="dot"></i><span class="tm">${recTxt()}</span></span>`:S.mode==='photo'&&S.cam===1&&S.z<1.4&&!S.dual?`<button class="pill qrp" data-a="say:Opens only when you choose to. Copied example.org/menu">${ic('qr_code_2','s')}<span>example.org/menu</span></button>`:rate()?`<span class="badge">${rate()}</span>`:''}
 ${S.count?`<div class="big">${S.count}</div>`:''}<div class="flash" id="flash"></div></div>`}
const recTxt=()=>S.rec.kind==='photo'?`${1+Math.floor(S.rec.t/3)} photos`:dur(S.rec.t)+(S.rec.pause?' paused':'');
const ST={none:['videocam_off','No camera found','Plug in a webcam, or check that a laptop shutter or camera key isn’t turned off. It appears here by itself.',''],busy:['videocam','Another app is using this camera','A video call has the Laptop webcam open. End it there, or use another camera.','<button class="btn" data-a="usedesk">Use Desk camera</button>'],perm:['shield','FluidCamera needs the camera','It’s used only to take photos and videos on this computer. Your desktop asks once, and you can change it in System Settings.','<button class="btn" data-a="allow">Allow camera</button>']};
function pills(){if(S.rec)return '';const b=S.mode==='bg';
 let p=[['sheet:cams','videocam',cam().n],['sheet:cams','high_quality',cam().res[S.res[S.cam]]]];
 if(S.mode==='lapse')p.push(['every','timelapse','A frame every '+S.set.every]);
 if(b)p=[p[0],S.cat==='photo'?['every','schedule','Every '+S.set.every]:['mic',S.mic===2?'mic_off':'mic',MICS[S.mic]],['sec:bg','tune','Background settings']];
 if(S.mode==='doc')p.push(['import','add_photo_alternate','Import images']);
 return `<div class="pills">${p.map(x=>`<button class="pill" data-a="${x[0]}">${ic(x[1],'s')}<span>${x[2]}</span></button>`).join('')}</div>`}
function vf(){if(S.state){const s=ST[S.state];return `<div class="vf"><div class="state">${ic(s[0])}<h3>${s[1]}</h3><p>${s[2]}</p>${s[3]}</div></div>`}
 return `<div class="vf" id="vf">${pv()}${pills()}</div>`}

/* mode, zoom and shutter */
function ctl(){const v=S.cat==='video'||S.mode==='bg',ms=M[S.cat].filter(m=>m[0]!=='slow'||cam().fast);
 const zs=[1,2,5],near=zs.find(z=>Math.abs(z-S.z)<.06);const l=items.find(i=>i.k!=='bg');
 return `<div class="ctl ${S.rec?'busy':''}">
 <div class="zoom">${zs.map(z=>`<button class="${near===z?'on':''}" data-a="z:${z}">${z}×</button>`).join('')}${near?'':`<button class="z on" data-a="z:1" title="Back to 1×">${S.z<10?S.z.toFixed(1):Math.round(S.z)}×</button>`}</div>
 <div class="modes" data-keep="modes">${ms.map(m=>`<button class="${m[0]===S.mode?'on':''}" data-a="mode:${m[0]}">${m[1]}</button>`).join('')}</div>
 <div class="sw2"><button class="${S.cat==='photo'?'on':''}" data-a="cat:photo">Photo</button><button class="${S.cat==='video'?'on':''}" data-a="cat:video">Video</button></div>
 <div class="sh"><button class="rb modebtn" data-a="sheet:modes" title="Mode" aria-label="Mode">${ic(S.cat==='photo'?'photo_camera':'videocam')}</button>
 ${S.rec?`<button class="rb" data-a="pause" title="Pause" aria-label="Pause">${ic(S.rec.pause?'play_arrow':'pause')}</button>`:`<button class="rb th" data-a="go:gal" title="Captures" aria-label="Captures">${l&&!S.lockOn?scene(l.s):ic(S.lockOn?'lock':'photo_library')}</button>`}
 <button class="shut ${v?'v':''} ${S.rec?'r':''}" data-a="shoot" title="${S.rec?'Stop':v?'Start':'Take photo'} (Space)" aria-label="${S.rec?'Stop':v?'Start':'Take photo'}"><i>${S.mode==='bg'&&!S.rec?ic('hide_source'):''}</i></button>
 ${S.cat==='video'&&S.rec?`<button class="rb snap" data-a="snap" title="Take a photo without stopping" aria-label="Take a photo without stopping"><i></i></button>`:S.rec?`<button class="rb" data-a="min" title="Minimise" aria-label="Minimise">${ic('minimize')}</button>`:`<button class="rb" data-a="nextcam" title="Next camera (C)" aria-label="Next camera">${ic('cameraswitch')}</button>`}</div></div>`}

/* camera controls: docked on very wide windows, a popover or bottom sheet elsewhere */
const opt=(a,i,t,sub,on)=>`<button class="opt ${on?'on':''}" data-a="${a}">${ic(i)}<span class="t">${t}${sub?`<small>${sub}</small>`:''}</span>${on?ic('check','s'):''}</button>`;
const camList=()=>CAMS.map((c,i)=>opt('cam:'+i,'videocam',c.n,c.d,S.cam===i)).join('')+`<h4>Quality</h4>`+cam().res.map((r,i)=>opt('res:'+i,'high_quality',r,'',S.res[S.cam]===i)).join('');
const micList=()=>`${MICS.map((m,i)=>opt('setmic:'+i,i===2?'mic_off':'mic',m,'',S.mic===i)).join('')}${S.mic<2?'<div class="meter" title="Microphone level"><i></i></div>':''}`;
const sl=(k,t)=>`<label class="sl"><span>${t}</span><input type="range" id="r-${k}" min="0" max="100" value="${S.adj[k]}" data-r="${k}"><output>${S.adj[k]}</output></label>`;
const ctrl=()=>`<h3>Camera controls</h3>${camList()}${S.cat==='video'?'<h4>Microphone</h4>'+micList():''}<h4>Picture</h4>${sl('b','Brightness')}${sl('c','Contrast')}${sl('w','Warmth')}${S.mode==='pro'?`<h4>Manual</h4>${sl('e','Exposure')}${sl('g','Gain')}${sl('f','Focus')}<p style="font-size:13px;opacity:.75;margin:4px 0">Only the controls this camera offers are shown.</p>`:''}<button class="btn q" data-a="reset" style="margin-top:10px">Reset to automatic</button>`;
const SH={ctrl,cams:()=>`<h3>Camera</h3>${camList()}`,mics:()=>`<h3>Microphone</h3>${micList()}`,
 modes:()=>`<h3>Mode</h3>${['photo','video'].map(c=>`<h4>${c==='photo'?'Photo':'Video'}</h4>`+M[c].filter(m=>m[0]!=='slow'||cam().fast).map(m=>opt(`mc:${c}/${m[0]}`,c==='photo'?'photo_camera':'videocam',m[1],'',S.cat===c&&S.mode===m[0])).join('')).join('')}<h4>Zoom</h4><div class="wrapb">${[1,2,5].map(z=>`<button class="btn q" data-a="z:${z}">${z}×</button>`).join('')}</div>`,
 more:()=>`<h3>More</h3>${tools().map(t=>opt(t[0],t[1],t[2],t[4]?String(t[4]):'',t[3])).join('')}`,
 frames:()=>`<h3>Frames</h3><p style="margin:0 0 10px;font-size:14px;opacity:.8">Saved into the photo exactly as shown.</p><div class="fr3">${FR.map(f=>`<button class="${S.frame===f[0]?'on':''}" data-a="fr:${f[0]}"><i>${scene(cam().s,'transform:none')}${frame(f[0])}</i>${f[1]}</button>`).join('')}</div>${opt('say:A file picker opens for a PNG with a see-through middle','add_photo_alternate','Add your own','PNG with a see-through middle')}`};
const camera=()=>`<div class="cam ${S.light?'lit':''}">${rail()}${vf()}${ctl()}${has('xw')?`<div class="dock" data-keep="dock">${ctrl()}<h4>Latest</h4><div class="strip">${S.lockOn?'<span style="grid-column:1/-1;font-size:14px;opacity:.8">Captures are locked</span>':items.slice(0,6).map((i,n)=>`<button data-a="show:${n}" aria-label="Open capture">${scene(i.s,`transform:scale(${i.z})`)}${i.l?`<span class="tagv">${i.l}</span>`:''}</button>`).join('')}</div></div>`:''}</div>`;

/* captures */
const TABS=[['all','All'],['photo','Photos'],['video','Videos'],['scan','Scans'],['bg','Background']];
const list=()=>items.map((x,i)=>({...x,i})).filter(x=>S.tab==='all'?x.k!=='bg':x.k===S.tab);
const kindName=i=>({photo:'Photo',video:'Video',scan:'Scan',bg:'Background capture'})[i.k];
const fname=i=>({photo:'IMG',video:'VID',scan:'Scan',bg:'BG'})[i.k]+'_2026'+(1000+i.z*37|0)+({photo:'.jpg',video:'.mp4',scan:'.pdf',bg:'.mp4'})[i.k];
/* zooming into a capture: 1x fits the window, up to 10x, kept inside the picture's edges */
const isV=i=>!!i.l&&i.l.includes(':');
const vzc=()=>`transform:translate(${S.vz[1]}px,${S.vz[2]}px) scale(${S.vz[0]})`, vzt=()=>S.vz[0]===1?'Fit':(S.vz[0]<10?S.vz[0].toFixed(1):'10')+'×';
const vzr=()=>{S.vz=[1,0,0]};
function vzTo(z,x=0,y=0){if(!$('#zm'))return;z=Math.max(1,Math.min(10,z));if(z<1.03)z=1;const o=S.vz,k=z/o[0];vzSet(z,x-(x-o[1])*k,y-(y-o[2])*k)}
function vzSet(z,x,y){const im=$('#im'),pv=$('#zm'),mx=Math.max(0,(pv.offsetWidth*z-im.clientWidth)/2),my=Math.max(0,(pv.offsetHeight*z-im.clientHeight)/2);S.vz=[z,Math.max(-mx,Math.min(mx,x)),Math.max(-my,Math.min(my,y))];pv.style.cssText=`--ar:1.778;${vzc()}`;im.classList.toggle('in',z>1);$('#zn').textContent=vzt()}
const vzAt=e=>{const q=$('#im').getBoundingClientRect();return [(e.clientX-q.left-q.width/2)/scale,(e.clientY-q.top-q.height/2)/scale]};
function gallery(){if(S.locked)return lock();
 const L=list(),it=items[S.sel]&&L.some(x=>x.i===S.sel)?items[S.sel]:null,multi=two(),view=it&&(multi||S.open);
 const grid=`<div class="gr ${multi&&view?'half':''}" data-keep="gr">${L.length?L.map(x=>`<button class="${multi&&x.i===S.sel?'on':''}" data-a="pick:${x.i}" aria-label="${kindName(x)}, ${x.d}">${scene(x.s,`transform:scale(${x.z})`)}${x.l?`<span class="tagv">${x.l}</span>`:''}</button>`).join(''):`<p class="empty" style="grid-column:1/-1">Nothing here yet.</p>`}</div>`;
 const acts=it?[...(it.k==='bg'?[['mv','drive_file_move','Move']]:[]),['sheet2:edit','edit','Edit'],['say:Copied. Paste it into any app','content_copy','Copy'],['say:Opens your file manager with this file selected','folder_open','Folder'],['say:Opens your desktop’s share menu','share','Share'],['trash','delete','Trash']]:[];
 const viewer=view?`<div class="view"><div class="im zoomy ${isV(it)?'vid':''}" id="im"><div class="pv" id="zm" style="--ar:1.778;${vzc()}">${scene(it.s,`transform:scale(${it.z})`)}${it.l&&it.l!=='PDF'?`<button class="ib" style="position:absolute;left:50%;top:50%;margin:-28px;width:56px;height:56px;background:#000a" data-a="say:Plays here, in the window" aria-label="Play">${ic('play_arrow','f')}</button>`:''}</div><div class="zb"><button data-a="vz:out" title="Zoom out (−)" aria-label="Zoom out">${ic('remove','s')}</button><button class="n" id="zn" data-a="vz:fit" title="Fit to window (0)">${vzt()}</button><button data-a="vz:in" title="Zoom in (+)" aria-label="Zoom in">${ic('add','s')}</button></div></div><div class="acts">${acts.map(a=>`<button data-a="${a[0]}" title="${a[2]}">${ic(a[1])}<span>${a[2]}</span></button>`).join('')}</div></div>`:'';
 const info=view&&S.w>=BP.wide?`<dl class="info"><dt>Name</dt><dd>${fname(it)}</dd><dt>Taken</dt><dd>${it.d}</dd><dt>Saved in</dt><dd>${it.k==='bg'?S.set.bgto:it.k==='video'?S.set.videos:S.set.photos}</dd><dt>Location</dt><dd>Not saved</dd><dt>Computer and camera name</dt><dd>${S.set.strip?'Removed':'Kept'}</dd></dl>`:'';
 const solo=!multi&&view;
 return `<div class="app"><div class="ab">${bk(solo?'close':'go:cam')}<h2>${solo?it.d:'Captures'}</h2>${S.tab==='bg'&&!solo?'<button class="btn q" data-a="mvall">Move all to Videos</button>':''}</div>${solo?viewer:`<div class="tabs">${TABS.map(t=>`<button class="${S.tab===t[0]?'on':''}" data-a="tab:${t[0]}">${t[1]}</button>`).join('')}</div><div class="cols">${grid}${viewer}${info}</div>`}</div>`}
const bk=a=>`<button class="ib" data-a="${a}" title="Back (Esc)" aria-label="Back">${ic('arrow_back')}</button>`;

/* settings */
const SEC=[['gen','settings','General'],['save','folder','Saving'],['priv','lock','Privacy and lock'],['bg','hide_source','Background capture'],['enh','auto_awesome','Enhancement'],['keys','keyboard','Shortcuts'],['about','info','About and updates']];
const tog=(k,t,s)=>`<button class="row" role="switch" aria-checked="${!!S.set[k]}" data-a="tog:${k}"><span class="t">${t}${s?`<small>${s}</small>`:''}</span><span class="tg ${S.set[k]?'on':''}"></span></button>`;
const sel=(k,t,o,s)=>`<label class="row"><span class="t">${t}${s?`<small>${s}</small>`:''}</span><select id="s-${k}" data-s="${k}">${o.map(x=>`<option${S.set[k]===x?' selected':''}>${x}</option>`).join('')}</select></label>`;
const txt=(t,s,b='')=>`<div class="row"><span class="t">${t}${s?`<small>${s}</small>`:''}</span>${b}</div>`;
const fold=(k,t)=>txt(t,S.set[k],`<button class="btn q" data-a="say:Your desktop’s folder picker opens">Change</button>`);
const EV=['1 s','5 s','10 s','30 s','60 s'];
const PG={gen:()=>sel('open','When FluidCamera opens',['Photo camera','Last used mode'])+tog('sound','Shutter sound','Uses your desktop’s notification volume')+`<button class="row" role="switch" aria-checked="${!!S.mirror}" data-a="mirror"><span class="t">Mirror the preview<small>Saved photos are never mirrored</small></span><span class="tg ${S.mirror?'on':''}"></span></button>`+sel('lang','Language',['English'],'More languages are welcome'),
 save:()=>fold('photos','Photos and scans')+fold('videos','Videos')+fold('bgto','Background captures')+txt('Default editor','FluidCamera has no editor. Edit opens this app','<button class="btn q" data-a="sheet2:edit">Krita</button>'),
 priv:()=>`<button class="row" role="switch" aria-checked="${!!S.lockOn}" data-a="lockset"><span class="t">Lock captures<small>Asks for a PIN or password before showing captures in FluidCamera. The files stay in your folders, where other apps can open them.</small></span><span class="tg ${S.lockOn?'on':''}"></span></button>`+tog('strip','Leave out the computer and camera name','Removed from every photo’s details')+txt('Location','Never saved')+txt('Network use','Update checks only. No accounts, ads, analytics or crash reports'),
 bg:()=>`<h3>Video and photos</h3>${txt('Camera',cam().n,'<button class="btn q" data-a="sheet2:cams">Change</button>')}${txt('Microphone',MICS[S.mic],'<button class="btn q" data-a="sheet2:mics">Change</button>')}${sel('every','Take a photo every',EV)}${tog('loop','Loop recording','Keeps the newest part and deletes older files')}<h3>While running</h3>${own('minStart','Minimise when it starts','A notification stays visible, with Stop and Take photo')}${own('mini','Mini preview','A tiny live view above other windows. Desktops that don’t allow it show the notification only')}<h3>Stopping</h3>${sel('stop','Stop after',['Never','30 min','1 h','4 h'])}${txt('Low storage','Warns at 1 GB left and stops at 100 MB')}${txt('Computer going to sleep','Kept awake while recording. Closing the lid stops and saves')}`,
 enh:()=>tog('enh','Enhance photos on this computer','Combines several frames to cut noise, then evens out the light. Offline')+tog('keep','Keep the original too','Saves the photo as taken next to the enhanced one'),
 keys:()=>`<p>These work while another app is in front. Your desktop asks before it allows them.</p>${KEYS.map(k=>txt(k[0],'',`<button class="btn q" data-a="say:Press the new keys, or Esc to cancel">${k[1]}</button>`)).join('')}`,
 about:()=>txt('FluidCamera 0.6.0 for Linux','Matches the official FluidCamera key · last checked today',S.upd==='done'?'':'<button class="btn" data-a="dlg:upd">Update to 0.6.1</button>')+tog('chk','Check automatically','Checks GitHub once a day when you open FluidCamera')+sel('chan','Update channel',['Stable','Beta'])+txt('Installed from','The .deb package. Flatpak, Snap and AUR copies update through their own store')+txt('Source code','github.com/Lin8x/FluidCamera · Apache-2.0')+txt('Diagnostics','Version and camera support only, no personal data','<button class="btn q" data-a="say:Diagnostics copied">Copy</button>')};
const own=(k,t,s)=>`<button class="row" role="switch" aria-checked="${!!S[k]}" data-a="own:${k}"><span class="t">${t}<small>${s}</small></span><span class="tg ${S[k]?'on':''}"></span></button>`;
function settings(){const m=two(),s=S.sec||(m?'gen':''),n=SEC.find(x=>x[0]===s);
 const nav=`<nav class="nav" data-keep="nav">${SEC.map(x=>`<button class="opt ${x[0]===s?'on':''}" data-a="sec:${x[0]}">${ic(x[1])}<span class="t">${x[2]}</span></button>`).join('')}</nav>`;
 const pane=s?`<div class="pane" data-keep="pane"><div class="in">${m?`<h2 style="margin:8px 0">${n[2]}</h2>`:''}${PG[s]()}</div></div>`:'';
 return `<div class="app"><div class="ab">${bk(!m&&s?'sec:':'go:cam')}<h2>${!m&&s?n[2]:'Settings'}</h2></div><div class="cols">${m?nav+pane:s?pane:nav}</div></div>`}

/* lock: PIN 4 to 12 digits or password 12 to 64 characters */
let pwKind='PIN';
function lock(){return `<div class="app"><div class="ab">${bk('go:cam')}<h2>Captures</h2></div><div class="lock">${ic('lock')}<h3>Enter your ${pwKind==='PIN'?'PIN':'password'}</h3><input id="pin" type="password" aria-label="${pwKind}" autocomplete="off" ${pwKind==='PIN'?'inputmode="numeric" maxlength="12"':'maxlength="64"'} value="${esc(S.pin)}"><p id="cnt">${S.err||cnt(S.pin)}</p><button class="btn" data-a="unlock">Unlock</button><p>In this mockup, any PIN or password that fits the rules works.</p></div></div>`}
const okp=v=>pwKind==='PIN'?/^\d{4,12}$/.test(v):v.length>=12;
const cnt=v=>{const min=pwKind==='PIN'?4:12,max=pwKind==='PIN'?12:64;if(pwKind==='PIN'&&/\D/.test(v))return 'Digits only';return `${v.length} / ${max} ${pwKind==='PIN'?'digits':'characters'}${v.length<min?` · ${min-v.length} more`:''}`};

/* scanned pages */
function doc(){if(!S.pages.length)return `<div class="app"><div class="ab">${bk('go:cam')}<h2>Scan</h2></div><p class="empty">No pages. Go back to scan one.</p></div>`;
 const p=S.pages[S.pg];return `<div class="app"><div class="ab">${bk('go:cam')}<h2>Scan · page ${S.pg+1} of ${S.pages.length}</h2><button class="btn" data-a="dlg:pdf">Save</button></div><div class="doc"><div class="paper"><div class="${p.f}" style="transform:rotate(${p.r}deg) scale(${p.r%180?.7:1})">${[60,95,92,80,97,94,85,96,60].map(w=>`<i style="width:${w}%"></i>`).join('')}</div></div><div class="dt" data-keep="dt"><b>Pages</b><div class="wrapb">${S.pages.map((_,i)=>`<button class="btn ${i===S.pg?'':'q'}" data-a="page:${i}">${i+1}</button>`).join('')}<button class="btn q" data-a="go:cam">${ic('add','s')}Add</button></div><b>Look</b><div class="wrapb">${FILT.map(f=>`<button class="btn ${p.f===f[0]?'':'q'}" data-a="pf:${f[0]}">${f[1]}</button>`).join('')}</div><b>This page</b><div class="wrapb"><button class="btn q" data-a="rot">${ic('rotate_right','s')}Rotate</button><button class="btn q" data-a="say:The corner handles open, as on Android">${ic('crop','s')}Corners</button><button class="btn q" data-a="say:The page’s text is copied, read offline">${ic('text_fields','s')}Copy text</button><button class="btn q" data-a="delpg">${ic('delete','s')}Delete</button></div></div></div></div>`}

/* dialogs */
const DL={close:()=>`<h3>Still recording</h3><p>FluidCamera is recording a ${S.rec?.bg?'background ':''}${S.rec?.kind==='photo'?'photo series':'video'}. What should happen to it?</p><button class="btn" data-a="min">Keep recording, minimised</button><button class="btn q" data-a="stopquit">Stop, save and quit</button><button class="btn q" data-a="dlg:">Go back</button>`,
 upd:()=>S.upd==='get'?`<h3>Getting FluidCamera 0.6.1</h3><p>Checking the download is genuine before anything is installed.</p><progress></progress><button class="btn q" data-a="dlg:">Hide</button>`:`<h3>Update available</h3><p>FluidCamera 0.6.1 is on GitHub. It fixes focus on some USB cameras. The download is checked first, then your desktop asks for your password to install it.</p><button class="btn" data-a="getupd">Update</button><button class="btn q" data-a="dlg:">Later</button>`,
 pdf:()=>`<h3>Save scan</h3><p>${S.pages.length} page${S.pages.length>1?'s':''}, to ${S.set.photos}</p><label>Name<input type="text" id="pname" value="Scan 2026-12-23"></label><div class="wrapb">${['PDF','Images','Both'].map((x,i)=>`<button class="btn ${(S.fmt||0)===i?'':'q'}" style="width:auto" data-a="fmt:${i}">${x}</button>`).join('')}</div><label>PDF password (optional)<input type="password" id="ppass" autocomplete="off"></label><button class="btn" data-a="savepdf">Save</button><button class="btn q" data-a="dlg:">Cancel</button>`,
 edit:()=>`<h3>Edit with</h3><p>FluidCamera opens a copy in the app you pick, so the original stays.</p>${['Krita','GIMP','Gwenview'].map(x=>`<button class="btn q" data-a="say:Opens a copy in ${x}">${x}</button>`).join('')}`,
 cams:()=>camList(),mics:()=>micList(),
 lock:()=>`<h3>Lock captures</h3><p>${S.again?'Type it again to confirm.':'Choose how to unlock. A PIN has 4 to 12 digits, a password 12 to 64 characters.'}</p>${S.again?'':`<div class="wrapb">${['PIN','Password'].map(x=>`<button class="btn ${pwKind===x?'':'q'}" style="width:auto" data-a="pk:${x}">${x}</button>`).join('')}</div>`}<input id="pin" type="password" aria-label="${pwKind}" autocomplete="off" value="${esc(S.pin)}" maxlength="${pwKind==='PIN'?12:64}"><p id="cnt">${S.err||cnt(S.pin)}</p><button class="btn" data-a="locknext">${S.again?'Turn on':'Next'}</button><button class="btn q" data-a="dlg:">Cancel</button>`};

/* render */
const SCR={cam:camera,gal:gallery,set:settings,doc};
const title=()=>S.rec?`${recTxt()} · FluidCamera`:'FluidCamera';
function draw(){const keep={};win.querySelectorAll('[data-keep]').forEach(e=>keep[e.dataset.keep]=[e.scrollTop,e.scrollLeft]);
 const f=document.activeElement,fid=f&&win.contains(f)?(f.id||f.dataset.a):'',vals={};['pname','ppass'].forEach(i=>{const e=document.getElementById(i);if(e)vals[i]=e.value});
 box.className='winbox '+lay().join(' ')+(S.gone?' gone':'')+(S.full?' full':'');
 win.innerHTML=`<div class="deco"><i class="logo"></i><b>${title()}</b><button data-a="min" title="Minimise" aria-label="Minimise">${ic('keyboard_arrow_down','s')}</button><button data-a="max" title="Maximise" aria-label="Maximise">${ic('keyboard_arrow_up','s')}</button><button class="x" data-a="quit" title="Close" aria-label="Close">${ic('close','s')}</button></div><div class="body">${SCR[S.scr]()}${S.sheet?`<div class="scrim" style="background:${S.sheet==='ctrl'&&!has('stack')?'transparent':''}" data-a="sheet:"></div><div class="sheet" role="dialog" data-keep="sheet">${SH[S.sheet]()}</div>`:''}${S.dlg?`<div class="scrim" style="z-index:30" data-a="dlg:"></div><div class="dlg" role="dialog">${DL[S.dlg]()}</div>`:''}${S.snack?`<div class="snack" role="status">${S.snack}</div>`:''}</div>${S.full?'':'<div class="grip" id="grip" title="Drag to resize"></div>'}`;
 win.querySelectorAll('[data-keep]').forEach(e=>{const k=keep[e.dataset.keep];if(k){e.scrollTop=k[0];e.scrollLeft=k[1]}});
 for(const i in vals){const e=document.getElementById(i);if(e)e.value=vals[i]}
 if(fid){const e=document.getElementById(fid)||win.querySelector(`[data-a="${CSS.escape(fid)}"]`);e?.focus({preventScroll:true})}
 const on=win.querySelector('.stack .modes .on,.mid .modes .on,.modes .on');if(on&&!has('side')){const m=on.parentElement;m.scrollLeft=on.offsetLeft-m.offsetLeft-(m.clientWidth-on.offsetWidth)/2}
 if(S.vz[0]>1&&$('#zm'))vzSet(...S.vz);
 desk();shapes()}
function desk(){const r=S.rec;
 $('#desk').innerHTML=(S.gone?`<div class="gonehint">${S.gone==='quit'?'FluidCamera is closed. Click its icon to open it again.':r?'The window is minimised. Click its icon to bring it back.':'Minimised. The camera is switched off until you bring the window back.'}</div>`:'')
 +(S.gone==='min'&&r&&r.bg&&S.mini&&!r.nomini?`<div class="float" id="float" style="${S.pip[0]===null?'':`left:${S.pip[0]}px;top:${S.pip[1]}px;right:auto`}">${scene(cam().s)}<span class="badge red"><i class="dot"></i><span class="tm">${recTxt()}</span></span><button data-a="nomini" title="Hide preview" aria-label="Hide preview">${ic('close','s')}</button></div>`:'')
 +(S.gone==='min'&&r?`<div class="noti" role="status"><b>${r.bg?'Background ':''}${r.kind==='photo'?'photos':'video'} running</b><span class="tm">${recTxt()}</span> · ${cam().n}<div class="wrapb"><button class="btn" data-a="stop">Stop</button>${r.kind==='photo'?'':'<button class="btn q" data-a="snap">Take photo</button>'}<button class="btn q" data-a="restore">Open</button></div></div>`:S.noti?`<div class="noti" role="status"><b>${S.noti}</b>Click to see it.<div class="wrapb"><button class="btn q" data-a="notiopen">Open</button><button class="btn q" data-a="notix">Dismiss</button></div></div>`:'')
 +(S.menu?`<div class="menu">${[['q:photo','photo_camera','Take a photo'],['q:bgv','videocam','Start background video'],['q:bgp','photo_library','Start background photos'],['restore','open_in_new','Open FluidCamera']].map(x=>opt(x[0],x[1],x[2])).join('')}</div>`:'');
 const d=new Date();$('#panel').innerHTML=`<button data-a="menu" title="Quick actions" aria-label="Quick actions">${ic('apps')}</button><button class="${S.gone?'':'on'} ${r?'run':''}" id="task" data-a="${S.gone?'restore':'min'}" title="FluidCamera (right-click for quick actions)"><i class="logo"></i><span>${S.w>0&&stage.clientWidth>520?'FluidCamera':''}</span></button><span style="flex:1"></span>${(!S.gone&&S.scr==='cam'&&!S.state)||r?`<span title="Camera in use" style="display:flex;color:var(--acc)">${ic('videocam','s f')}</span>`:''}<span style="padding:0 8px">${d.getHours()}:${p2(d.getMinutes())}</span>`}
function shapes(){$('#shapes').innerHTML=SHAPES.map((s,i)=>`<button class="${!S.full&&s[1]===S.w&&s[2]===S.h?'on':''}" data-a="shape:${i}">${s[0]}</button>`).join('')}
$('#jumps').innerHTML=[['cam','Camera'],['doc','Scanned page'],['gal','Captures'],['set','Settings'],['bg','Background settings'],['lock','Lock screen'],['perm','Permission'],['busy','Camera in use'],['none','No camera'],['upd','Update']].map(j=>`<button data-a="jump:${j[0]}">${j[1]}</button>`).join('');

/* window size: scaled down only when the made-up desktop is smaller than the window */
let scale=1;
function fit(){const cw=stage.clientWidth,ch=stage.clientHeight-48;
 if(S.full){S.w=Math.max(360,cw);S.h=ch}
 scale=S.full?Math.min(1,cw/S.w):Math.min(1,(cw-16)/S.w,(ch-16)/S.h);place()}
function place(){box.style.width=S.w+'px';box.style.height=S.h+'px';box.style.transform=`translate(-50%,-50%) scale(${scale})`}
new ResizeObserver(()=>{fit();draw()}).observe(stage);

/* actions */
let snT,cT;
function say(t){S.snack=t;clearTimeout(snT);snT=setTimeout(()=>{S.snack='';draw()},2600)}
const flash=()=>{draw();$('#flash')?.classList.add('go')};
function add(k,l){items.unshift({k,s:cam().s,d:'Just now',z:Math.min(S.z,4),l});if(S.scr==='gal')S.sel++}
function photo(){add('photo');if(S.gone)S.noti='Photo saved';flash()}
function start(bg){S.rec={bg,kind:S.cat,t:0,pause:0};S.sheet='';if(bg&&S.minStart)S.gone='min';draw()}
function stop(){const r=S.rec;if(!r)return;add(r.bg?'bg':'video',r.kind==='photo'?'photo':dur(r.t));S.rec=null;if(S.gone)S.noti=r.bg?'Background capture saved':'Video saved';else say(r.bg?'Saved to Background captures':'Video saved')}
function shoot(){if(S.state||S.scr!=='cam')return;if(S.rec){stop();return draw()}
 if(S.count){clearInterval(cT);S.count=0;return draw()}
 const go=()=>{if(S.mode==='doc'){if(S.cam!==1){say('No page in view. Try the desk camera');return draw()}S.pages.push({f:'auto',r:0});S.pg=S.pages.length-1;S.scr='doc';return draw()}
  if(S.mode==='bg')return start(1);if(S.cat==='video')return start(0);
  if(S.mode==='burst'){for(let i=0;i<5;i++)add('photo');say('5 photos saved');return flash()}photo()};
 if(S.timer&&S.mode!=='doc'&&S.mode!=='bg'){S.count=S.timer;draw();cT=setInterval(()=>{S.count--;if(!S.count){clearInterval(cT);go()}else draw()},1000)}else go()}
setInterval(()=>{if(S.rec&&!S.rec.pause){S.rec.t++;document.querySelectorAll('.tm').forEach(e=>e.textContent=recTxt());const t=win.querySelector('.deco b');if(t)t.textContent=title()}},1000);
const zoom=z=>{S.z=Math.min(200,Math.max(1,z));draw()};
function setMode(m){S.mode=m;S.sheet=m==='pro'&&!has('xw')?'ctrl':'';S.man=m==='pro'}
function pickCam(i){S.cam=i;S.z=1;S.state='';if(S.mode==='slow'&&!cam().fast)S.mode='video'}
const A={
 go:v=>{vzr();S.scr=v;S.sheet=S.dlg='';S.open=0;S.err='';S.pin='';if(v==='gal'){S.locked=S.lockOn}if(v==='set'&&!two())S.sec=''},
 cat:v=>{if(S.cat!==v){S.cat=v;setMode(S.mode==='bg'?'bg':v)}},mode:v=>setMode(v),mc:v=>{const[c,m]=v.split('/');S.cat=c;setMode(m)},
 light:()=>{S.light^=1},dual:()=>{S.dual=(S.dual+1)%3;say(['Dual camera off','Picture-in-picture','Side by side'][S.dual])},
 timer:()=>{S.timer={0:3,3:10,10:0}[S.timer]},ratio:()=>{S.ratio=(S.ratio+1)%4},grid:()=>{S.grid^=1},mirror:()=>{S.mirror^=1},hdr:()=>{S.hdr^=1;say(S.hdr?'Enhance on':'Enhance off')},
 frames:()=>{S.sheet='frames'},fr:v=>{S.frame=v},mic:()=>{S.sheet=S.sheet==='mics'?'':'mics'},setmic:v=>{S.mic=+v},cam:v=>pickCam(+v),nextcam:()=>pickCam(1-S.cam),res:v=>{S.res[S.cam]=+v},usedesk:()=>pickCam(1),allow:()=>{S.state=''},
 every:()=>{S.set.every=EV[(EV.indexOf(S.set.every)+1)%EV.length]},z:v=>{S.z=+v},reset:()=>{S.adj={b:50,c:50,w:50,e:50,g:20,f:40}},import:()=>say('Your desktop’s file picker opens'),
 sheet:v=>{S.sheet=S.sheet===v?'':v},sheet2:v=>{S.dlg=v},dlg:v=>{S.dlg=v;S.again='';S.pin='';S.err=''},say:v=>{S.dlg='';say(esc(v))},
 shoot:()=>{shoot();return 1},snap:()=>{photo();if(!S.gone){say('Photo saved, still recording');draw()}return 1},pause:()=>{S.rec.pause^=1},stop:()=>stop(),
 min:()=>{S.gone='min';S.dlg='';S.noti=0},restore:()=>{S.gone='';S.menu=0;S.noti=0},nomini:()=>{S.rec.nomini=1},
 max:()=>{if(S.full){S.full=0;[S.w,S.h]=S.old}else{S.old=[S.w,S.h];S.full=1}fit()},
 quit:()=>{if(S.rec)S.dlg='close';else{S.gone='quit';S.scr='cam';S.sheet=S.dlg=''}},stopquit:()=>{S.gone='quit';S.dlg='';stop()},
 menu:()=>{S.menu^=1},q:v=>{S.menu=0;S.noti=0;if(S.rec){if(v==='photo')photo();else S.noti='Already running';return}S.scr='cam';S.state='';S.gone='min';if(v==='photo'){S.cat='photo';S.mode='photo';photo()}else{S.cat=v==='bgv'?'video':'photo';S.mode='bg';S.rec={bg:1,kind:S.cat,t:0,pause:0}}},
 notiopen:()=>{const t=items[0]?.k==='bg'?'bg':'all';S.gone='';S.noti=0;A.go('gal');S.tab=t;S.sel=0;S.open=1},notix:()=>{S.noti=0},
 vz:v=>{v==='fit'?vzTo(1):vzTo(S.vz[0]*(v==='in'?1.5:1/1.5));return 1},
 tab:v=>{vzr();S.tab=v;S.open=0;const l=list();S.sel=l.length?l[0].i:-1},pick:v=>{vzr();S.sel=+v;S.open=1},show:v=>{A.go('gal');vzr();S.tab=items[v].k==='bg'?'bg':'all';S.sel=+v;S.open=1},close:()=>{vzr();S.open=0},
 trash:()=>{vzr();const i=S.sel;items.splice(i,1);S.open=0;const l=list();S.sel=(l.find(x=>x.i>=i)||l[l.length-1]||{i:-1}).i;say('Moved to the trash')},
 mv:()=>{vzr();items[S.sel].k=items[S.sel].l==='photo'?'photo':'video';S.open=0;const l=list();S.sel=l.length?l[0].i:-1;say('Moved to '+S.set.videos)},mvall:()=>{items.forEach(i=>{if(i.k==='bg')i.k='video'});S.sel=-1;say('Moved to '+S.set.videos)},
 sec:v=>{S.scr='set';S.sheet='';S.sec=v},tog:v=>{S.set[v]=S.set[v]?0:1},own:v=>{S[v]=S[v]?0:1},
 lockset:()=>{if(S.lockOn){S.lockOn=0;say('Lock off')}else{S.dlg='lock';S.pin='';S.again='';S.err=''}},pk:v=>{pwKind=v;S.pin='';S.err=''},
 locknext:()=>{if(!okp(S.pin)){S.err=cnt(S.pin);return}if(!S.again){if(/^(\d)\1+$|^1234/.test(S.pin)||/^password/i.test(S.pin)){S.err='Too common. Pick something harder to guess';return}S.again=S.pin;S.pin='';S.err='';return}if(S.again!==S.pin){S.again='';S.pin='';S.err='They didn’t match. Start again';return}S.lockOn=1;S.dlg='';S.again='';S.pin='';say('Captures are locked')},
 unlock:()=>{if(okp(S.pin)){S.locked=0;S.err=''}else S.err=cnt(S.pin);S.pin=''},
 page:v=>{S.pg=+v},pf:v=>{S.pages[S.pg].f=v},rot:()=>{S.pages[S.pg].r+=90},delpg:()=>{S.pages.splice(S.pg,1);S.pg=Math.max(0,S.pg-1);if(!S.pages.length)S.scr='cam'},fmt:v=>{S.fmt=+v},savepdf:()=>{add('scan',S.fmt===1?'images':'PDF');S.pages=[];S.dlg='';S.scr='cam';say('Scan saved to '+S.set.photos)},
 getupd:()=>{S.upd='get';setTimeout(()=>{S.upd='done';if(S.dlg==='upd')S.dlg='';say('Update verified and installed. It opens next time');draw()},2200)},
 shape:v=>{S.full=0;S.gone='';S.sheet='';[,S.w,S.h]=SHAPES[v];fit()},
 jump:v=>{S.gone='';S.dlg=S.sheet=S.state='';S.noti=0;if(['none','busy','perm'].includes(v)){if(!S.rec){S.cam=0;S.scr='cam';S.state=v}else say('Stop the recording first')}else if(v==='doc'){if(!S.pages.length)S.pages=[{f:'auto',r:0},{f:'gray',r:0}];S.pg=0;S.scr='doc'}else if(v==='bg')A.sec('bg');else if(v==='lock'){S.scr='gal';S.locked=1;S.pin='';S.err=''}else if(v==='upd'){A.sec('about');S.upd='';S.dlg='upd'}else A.go(v);stage.scrollIntoView({block:'nearest'})}};
document.addEventListener('click',e=>{const b=e.target.closest('[data-a]');if(!b){if(S.menu){S.menu=0;desk()}return}const s=b.dataset.a,i=s.indexOf(':'),k=i<0?s:s.slice(0,i);if(k!=='menu')S.menu=0;if(!A[k](i<0?'':s.slice(i+1)))draw()});
document.addEventListener('contextmenu',e=>{if(e.target.closest('#task')){e.preventDefault();S.menu=1;desk()}});
document.addEventListener('input',e=>{const t=e.target;if(t.dataset.r){S.adj[t.dataset.r]=+t.value;t.nextElementSibling.textContent=t.value;const s=win.querySelector('.vf .pv>.sc');if(s&&S.mode!=='night')s.style.cssText=filt()}
 if(t.id==='pin'){S.pin=t.value;S.err='';$('#cnt').textContent=cnt(t.value)}});
document.addEventListener('change',e=>{const t=e.target;if(t.dataset.s){S.set[t.dataset.s]=t.value;draw()}});
stage.addEventListener('wheel',e=>{if(e.target.closest('.zoomy')){e.preventDefault();return vzTo(S.vz[0]*Math.exp(-e.deltaY/400),...vzAt(e))}if(e.target.closest('#vf')){e.preventDefault();zoom(S.z*Math.exp(-e.deltaY/400))}},{passive:false});
stage.addEventListener('dblclick',e=>{if(e.target.closest('.zoomy:not(.vid)')&&!e.target.closest('button'))vzTo(S.vz[0]>1?1:2.5,...vzAt(e))});
document.addEventListener('keydown',e=>{const t=e.target;if(e.ctrlKey||e.metaKey||e.altKey)return;
 if(t.id==='pin'&&e.key==='Enter'){A[S.dlg==='lock'?'locknext':'unlock']();return draw()}
 if(/INPUT|SELECT|TEXTAREA/.test(t.tagName)&&e.key!=='Escape')return;if(t.closest?.('.guide,.hd'))return;
 const k=e.key.toLowerCase();
 if(k==='escape'){if(S.menu)S.menu=0;else if(S.scr==='gal'&&S.vz[0]>1&&!S.dlg)return vzTo(1);else if(S.dlg)A.dlg('');else if(S.sheet)S.sheet='';else if(S.full)A.max();else if(S.open&&!two())S.open=0;else if(S.scr==='set'&&!two()&&S.sec)S.sec='';else S.scr='cam';return draw()}
 if(S.gone||S.dlg)return;
 if(k==='f'){A.max();return draw()}if(k==='o'&&!S.rec){A.go('gal');return draw()}if(k===','){A.go('set');return draw()}
 if(S.scr==='gal'&&!S.locked){if(k==='+'||k==='=')A.vz('in');else if(k==='-')A.vz('out');else if(k==='0')A.vz('fit');return}
 if(S.scr!=='cam'||S.state)return;
 if(k===' '&&(!t.closest?.('[data-a]')||t.closest('.shut'))){e.preventDefault();return shoot()}
 if(k==='+'||k==='=')return zoom(S.z*1.25);if(k==='-')return zoom(S.z/1.25);if(k==='g'){S.grid^=1;return draw()}
 if(S.rec)return;const m={p:()=>A.cat('photo'),v:()=>A.cat('video'),c:A.nextcam,t:A.timer,m:()=>{S.mic=S.mic===2?0:2;say(S.mic===2?'Microphone off':'Microphone on')}}[k];if(m){m();draw()}});

/* dragging: the window corner and the mini preview */
let dr=null;
stage.addEventListener('pointerdown',e=>{if(e.target.closest('#grip')){dr={g:1,x:e.clientX,y:e.clientY,w:S.w,h:S.h};document.body.style.cursor='nwse-resize'}
 else if(e.target.closest('#float')&&!e.target.closest('button')){const f=$('#float');dr={x:e.clientX-f.offsetLeft,y:e.clientY-f.offsetTop};}else if(e.target.closest('.zoomy.in')&&!e.target.closest('button'))dr={v:1,x:e.clientX,y:e.clientY,o:S.vz};else return;e.preventDefault()});
addEventListener('pointermove',e=>{if(!dr)return;if(dr.v)return vzSet(dr.o[0],dr.o[1]+(e.clientX-dr.x)/scale,dr.o[2]+(e.clientY-dr.y)/scale);if(dr.g){const W=(stage.clientWidth-16)/scale,H=(stage.clientHeight-64)/scale;S.w=Math.round(Math.max(360,Math.min(W,dr.w+2*(e.clientX-dr.x)/scale)));S.h=Math.round(Math.max(300,Math.min(H,dr.h+2*(e.clientY-dr.y)/scale)));place();draw()}
 else{const f=$('#float');if(!f)return;S.pip=[Math.max(0,Math.min(stage.clientWidth-f.offsetWidth,e.clientX-dr.x)),Math.max(0,Math.min(stage.clientHeight-48-f.offsetHeight,e.clientY-dr.y))];f.style.right='auto';f.style.left=S.pip[0]+'px';f.style.top=S.pip[1]+'px'}});
for(const n of['pointerup','pointercancel'])addEventListener(n,()=>{if(dr){dr=null;document.body.style.cursor=''}});
if(stage.clientWidth<620)[S.w,S.h]=[Math.max(360,Math.min(400,stage.clientWidth-16)),stage.clientHeight-64];
fit();draw();
window.__S=S;window.__draw=()=>{fit();draw()};
}
