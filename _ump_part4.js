/*@@PLAYER_CORE@@*/
// Open / navigate orchestration shared by pickers, drag&drop and keyboard.
const PlayerCore = {
  openFiles(files){
    const added=addToLibrary(files);
    if (!added.length){ toast('No supported media found in that selection.'); return; }
    switchHome('browser');
    setQueue(State.library.slice(), State.library.indexOf(added[0]));
  },
  togglePlayCurrent(){
    const ctx=Viewers[State.activeViewer] && Viewers[State.activeViewer].ctx;
    if (ctx && ctx.togglePlay) ctx.togglePlay();
  },
  seekBy(sec){
    const ctx=Viewers[State.activeViewer] && Viewers[State.activeViewer].ctx;
    if (ctx && ctx.seekBy) ctx.seekBy(sec);
  },
  currentEntry(){ return State.library[State.currentIndex]; }
};

/*@@DIALOGS@@*/
const Dialogs = {
  open(title, bodyNode, footNodes){
    const box=$('#dialogBox'); box.innerHTML='';
    const head=el('div',{class:'dlgHead'},[ el('span',{class:'icn','data-icon':'SETTINGS'}), el('h2',{text:title}) ]);
    const x=el('button',{class:'iconBtn',title:'Close',onclick:()=>Dialogs.close()},[el('span',{class:'icn','data-icon':'CLOSE'})]);
    head.append(x);
    box.append(head, el('div',{class:'dlgBody'},[bodyNode]), footNodes? el('div',{class:'dlgFoot'},footNodes):'');
    $('#dialogLayer').classList.add('active');
    hydrateIcons(box);
    this._onClose=null;
  },
  close(){ $('#dialogLayer').classList.remove('active'); $('#dialogBox').innerHTML=''; if(this._onClose)this._onClose(); },
  field(labelText, control, hint){
    return el('div',{class:'fld'},[ el('label',{text:labelText}), control, hint?el('div',{class:'hintLine',text:hint}):'' ]);
  },
  switchCtl(key, onchange){
    const w=el('label',{class:'switch'});
    const i=el('input',{type:'checkbox'}); i.checked=!!State.settings[key];
    i.addEventListener('change',()=>{ State.settings[key]=i.checked; saveSettings(); onchange&&onchange(i.checked); });
    w.append(i, el('span',{class:'track'}), el('span',{class:'knob'}));
    return w;
  },

  uiScale(){
    const b=el('div');
    const val=el('span',{id:'uiScalePctVal',text:State.settings.uiScale+'%'});
    const sl=el('input',{type:'range',class:'slider',id:'uiScaleSlider',min:UIScale.min,max:UIScale.max,step:1,value:State.settings.uiScale});
    sl.addEventListener('input',()=>UIScale.apply(+sl.value,true)); // live preview + persist
    paintSlider(sl);
    b.append(
      el('div',{class:'fld'},[ el('label',{text:'Interface scale — live preview applied immediately'}),
        el('div',{class:'inline'},[ el('span',{class:'tiny',text:UIScale.min+'%'}), sl, el('span',{class:'tiny',text:UIScale.max+'%'}), val ]) ]),
      el('div',{class:'fld'},[ el('label',{text:'Presets'}),
        (()=>{ const row=el('div',{class:'pillRow'});
          [80,90,100,110,125,140].forEach(p=>{
            const pill=el('button',{class:'pill scalePill'+(State.settings.uiScale===p?' on':''),text:p+'%',
              onclick:()=>UIScale.apply(p,true)}); pill.dataset.pct=p; row.append(pill); });
          return row; })() ]),
      el('div',{class:'hintLine',text:'Scaling affects text, icons, menu dimensions, playback controls, dialogs, touch targets, floating panels and tooltips (all EM-based). The viewing canvas is deliberately independent of interface scaling. Touch targets keep a 40px floor even at small scales.'})
    );
    this.open('UI Scale', b, [ el('button',{class:'btn',text:'Reset to default',onclick:()=>UIScale.reset()}),
      el('button',{class:'btn primary',text:'Done',onclick:()=>Dialogs.close()}) ]);
  },

  interface(){
    const b=el('div');
    b.append(
      el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:'Auto-hide lower-third controller'}), this.switchCtl('controllerAutohide',v=>{ v?Chrome.arm():Chrome.show(); }) ]),
      el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:'Skip unsupported items when navigating'}), this.switchCtl('skipIncompatible') ]),
      this.field('Default volume',(()=>{ const s=el('input',{type:'range',class:'slider',min:0,max:100,value:Math.round((State.settings.defaultVolume||1)*100)});
        s.addEventListener('input',()=>{ State.settings.defaultVolume=+s.value/100; saveSettings(); paintSlider(s); }); paintSlider(s); return s; })()),
      el('div',{class:'hintLine',text:'Persisted settings are stored locally via localStorage only — media files and object URLs are never persisted or uploaded.'})
    );
    this.open('Interface Settings', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  display(){
    const b=el('div');
    b.append(
      this.field('3D viewer background colour',(()=>{ const c=el('input',{type:'color',value:State.settings.bgModel,style:'width:4em;height:2.4em;border:none;background:none;cursor:pointer'});
        c.addEventListener('input',()=>{ State.settings.bgModel=c.value; saveSettings();
          if(Viewers.model.scene) Viewers.model.scene.background.set(c.value); }); return c; })()),
      this.field('Panorama sphere colour',(()=>{ const c=el('input',{type:'color',value:'#000000',style:'width:4em;height:2.4em;border:none;background:none;cursor:pointer'});
        c.addEventListener('input',()=>{ if(Viewers.pano.mesh) Viewers.pano.mesh.material.color.set(c.value); }); return c; })()),
      el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:'Anti-aliasing (applies to new viewer sessions)'}), this.switchCtl('antialias') ]),
      this.field('Default panorama field of view',(()=>{ const s=el('input',{type:'range',class:'slider',min:30,max:110,value:State.settings.fovDefault});
        const t=el('span',{class:'timeLbl',text:State.settings.fovDefault+'°'});
        s.addEventListener('input',()=>{ State.settings.fovDefault=+s.value; t.textContent=s.value+'°'; saveSettings(); paintSlider(s); }); paintSlider(s);
        return el('div',{class:'inline'},[s,t]); })())
    );
    this.open('Display Settings', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  gestures(){
    const b=el('div');
    const modes=[['video','Video'],['image','Images'],['pano','360° / panoramic'],['model','3D models']];
    const actions={ hswipe:['seek|Seek ±10s','rotate|Rotate look','orbit|Orbit camera','prevNext|Prev/next media','pan|Pan view','none|Disabled'],
      pinch:['zoom|Zoom','fov|Field of view','none|Disabled'], twoFinger:['pan|Pan','none|Disabled'],
      tap:['toggleControls|Show/hide controls','playPause|Play/pause','none|Disabled'],
      doubleTap:['playPause|Play/pause','actualSize|Actual size','resetCamera|Reset camera','fitScreen|Fit screen','none|Disabled'],
      longPress:['speedBoost|Temporary ×2 speed','none|Disabled'] };
    modes.forEach(([m,label])=>{
      b.append(el('div',{class:'rowTitle',text:label}));
      Object.keys(actions).forEach(gk=>{
        const sel=el('select');
        actions[gk].forEach(opt=>{ const [v,l]=opt.split('|'); const o=el('option',{value:v,text:l});
          if ((State.settings.gestures[m][gk]||'none')===v) o.selected=true; sel.append(o); });
        sel.addEventListener('change',()=>{ State.settings.gestures[m][gk]=sel.value; saveSettings(); toast(label+' · '+gk+' → '+sel.value); });
        b.append(el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:gLabel(gk)}), sel ]));
      });
    });
    function gLabel(k){ return { hswipe:'Horizontal swipe/drag', pinch:'Pinch', twoFinger:'Two-finger drag', tap:'Single tap', doubleTap:'Double tap', longPress:'Long press' }[k]; }
    b.append(el('div',{class:'hintLine',text:'Gesture behaviour adapts to the active viewer; each media class is configured independently and persisted locally.'}));
    this.open('Touch & Gesture Settings', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  stereo(){
    const entry=PlayerCore.currentEntry();
    const b=el('div');
    const hint=detectStereoLayout(entry||{});
    b.append(el('div',{class:'hintLine',text:'Stereoscopic viewing is optional and never automatic.'+(hint?(' A “'+hint+'” layout was guessed from the filename.'):' No stereo layout detected in the filename — mono is assumed.')}));
    const row=el('div',{class:'pillRow'});
    [['off','Mono (default)'],['sbs','Side-by-side'],['tb','Top-and-bottom'],['lefteye','Left eye only'],['righteye','Right eye only'],['anaglyph','Anaglyph red/cyan']]
      .forEach(([m,l])=>{
        row.append(el('button',{class:'pill'+(State.settings.stereoMode===m?' on':''),text:l,onclick:()=>{
          Stereo.open(m); $$('#dialogBox .pill').forEach(p=>p.classList.remove('on')); event.currentTarget.classList.add('on');
          buildController(PlayerCore.currentEntry(), State.activeViewer);
        }}));
      });
    b.append(row);
    b.append(el('div',{class:'hintLine',text:'SBS/TAB/single-eye crop the equirectangular source mapping in the WebGL panorama. Anaglyph composites a red/cyan pair for passive glasses. Full VR headset output requires WebXR, listed as an outstanding feature.'}));
    this.open('Stereoscopic Viewing (optional)', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  performance(){
    const b=el('div');
    b.append(
      el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:'Low-power mode (pixel ratio 1, smaller textures)'}), this.switchCtl('lowPower',()=>toast('Applies to next viewer session.')) ]),
      el('div',{class:'gestureRow'},[ el('span',{class:'gn',text:'Adaptive rendering quality'}), this.switchCtl('adaptiveQuality') ]),
      this.field('Maximum texture dimension',(()=>{ const s=el('select',{class:'ddl'});
        [2048,4096,8192].forEach(v=>{ const o=el('option',{value:v,text:v+' px'}); if(State.settings.maxTextureDim===v)o.selected=true; s.append(o); });
        s.addEventListener('change',()=>{ State.settings.maxTextureDim=+s.value; saveSettings(); }); return s; })()),
      this.field('GPU pixel-ratio cap',(()=>{ const s=el('select',{class:'ddl'});
        [1,1.5,2,3].forEach(v=>{ const o=el('option',{value:v,text:'×'+v}); if((State.settings.pixelRatioCap||2)===v)o.selected=true; s.append(o); });
        s.addEventListener('change',()=>{ State.settings.pixelRatioCap=+s.value; saveSettings(); toast('Applies to next viewer session.'); }); return s; })()),
      (()=>{ const m=Diag.memory();
        return el('div',{class:'hintLine',text:'JS heap: '+(m? fmtBytes(m.used)+' / '+fmtBytes(m.total)+' (limit '+fmtBytes(m.limit)+')':'not reported by this browser')+
          '. Active object URLs: '+State.urlRegistry.size+'. WebGL contexts are disposed on every viewer exit.'}); })()
    );
    this.open('Performance Settings', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  diagnostics(){
    Diag.probeCodecs();
    const s=Diag.summary(), c=Diag.codecs, f=Diag.formats||{};
    const rows=[
      ['Application','Universal Media Player (Replay) v'+VERSION],
      ['Protocol',s.secure],
      ['WebGL', s.webgl + (s.webgl==='None'?' — 3D/360 disabled':'')],
      ['GPU renderer',s.gpu],
      ['Max texture size',s.maxTexSize?s.maxTexSize.toLocaleString()+' px':'?'],
      ['Three.js',s.three],
      ['CPU cores',s.cores],['Device memory',s.ram],
      ['Folder picker (FS Access API)',s.dirPicker?'supported':'fallback multi-file'],
      ['Fullscreen API',s.fsApi?'supported':'limited'],
      ['Device orientation',s.gyro?(s.gyroPerm?'available (iOS permission flow)':'available'):'not available'],
      ['Media codecs…','']
    ].concat(Object.keys(c).map(k=>['· '+k, c[k]?'✓ decodable':'✗ not decodable']));
    const t=el('table',{class:'diagTable'});
    rows.forEach(([k,v])=> t.append(el('tr',{},[el('td',{text:k}), el('td',{class:/^✓/.test(v)?'okTxt':(/^✗/.test(v)?'noTxt':''), text:v})])));
    const tf=el('table',{class:'diagTable'});
    tf.append(el('tr',{},[el('td',{text:'Image format probes'}),el('td',{text:Object.keys(f).map(k=>k+(f[k]?' ✓':' ✗')).join(' · ')})]));
    this.open('Browser Diagnostics', el('div',{},[t,tf,
      el('div',{class:'hintLine',text:'Unsupported files are reported with the exact failing layer (container, codec, decoder or parser) instead of being silently mis-rendered.'})]),
      [ el('button',{class:'btn',text:'Copy report',onclick:()=>{ try{ navigator.clipboard.writeText(JSON.stringify({summary:s,codecs:c,formats:f},null,2)); toast('Report copied'); }catch(e){ toast('Clipboard blocked by browser'); } }}),
        el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  about(){
    const b=el('div');
    b.append(
      el('div',{style:'display:flex;gap:1em;align-items:center'},[
        el('img',{alt:'',src:'data:image/svg+xml;base64,'+ICONS.__LOGO_B64__,style:'width:3.4em;height:3.4em'}),
        el('div',{},[ el('b',{text:'Universal Media Player “Replay”'}), el('div',{class:'tiny',text:'Version '+VERSION+' · '+BUILD_DATE+' · single-file HTML5 app'}) ]) ]),
      el('div',{class:'hintLine',text:'A local-first universal viewer: images, video, audio, 360°/180° equirectangular media (mono & stereo) and 3D models. Built as one HTML file with third-party libraries (Three.js r149 UMD builds) loaded from the neighbouring JS folder. No media ever leaves the device.'}),
      el('div',{class:'hintLine',text:'Format support is honest: browser decoders handle image/video/audio containers; bundled parsers cover GLB/glTF/OBJ/STL/PLY. FBX, 3DS, LWO and USDZ are detected and reported as needing additional parsers (see docs/AGENTIC_HANDOVER.md).'}),
      el('div',{class:'hintLine',text:'Documentation: docs/README.md · IMPLEMENTATION.md · CODE_BOOKMARKS.md · CHANGELOG.md · AGENTIC_HANDOVER.md'})
    );
    this.open('About', b, [ el('button',{class:'btn primary',text:'Close',onclick:()=>Dialogs.close()}) ]);
  },

  newPlaylist(){
    const inp=el('input',{type:'text',placeholder:'Playlist name',id:'plNameInput'});
    this.open('New Playlist', el('div',{class:'fld'},[el('label',{text:'Name'}),inp]),
      [ el('button',{class:'btn',text:'Cancel',onclick:()=>Dialogs.close()}),
        el('button',{class:'btn primary',text:'Create',onclick:()=>{
          const n=(inp.value||'').trim(); if(!n) return;
          State.settings.playlists[n]=State.settings.playlists[n]||[]; saveSettings(); renderPlaylists(); renderHomeExtras();
          Dialogs.close(); toast('Playlist “'+n+'” created'); } }) ]);
    setTimeout(()=>inp.focus(),50);
  },
  addCurrentToPlaylist(){
    const entry=PlayerCore.currentEntry();
    if (!entry){ toast('Open some media first.'); return; }
    const names=Object.keys(State.settings.playlists||{});
    if (!names.length){ this.newPlaylist(); this._afterPlaylist=(n)=>{ State.settings.playlists[n].push(entry.id); saveSettings(); toast('Added to “'+n+'”'); }; return; }
    const list=el('div');
    names.forEach(n=> list.append(el('button',{class:'mi',onclick:()=>{
      if(!State.settings.playlists[n].includes(entry.id)){ State.settings.playlists[n].push(entry.id); saveSettings(); toast('Added “'+entry.name+'” to “'+n+'”'); }
      else toast('Already in “'+n+'”.'); renderPlaylists(); Dialogs.close(); }},
      [ el('span',{class:'icn','data-icon':'PLAYLIST'}), el('span',{class:'nm',text:n}) ])));
    this.open('Add “'+entry.name+'” to playlist', list, [ el('button',{class:'btn',text:'Cancel',onclick:()=>Dialogs.close()}) ]);
    hydrateIcons(list);
  }
};

/*@@BOOT@@*/
function wireGlobalEvents(){
  // File pickers
  $('#filePicker').addEventListener('change',e=>{ PlayerCore.openFiles(e.target.files); e.target.value=''; });
  $('#folderPicker').addEventListener('change',e=>{
    const files=e.target.files, paths=[]; Array.from(files).forEach(f=>paths.push(f.webkitRelativePath||f.name));
    const added=addToLibrary(files,paths);
    if (added.length){ switchHome('browser'); openFromLibrary(added[0]); toast('Folder loaded: '+added.length+' media items'); }
    e.target.value='';
  });
  // Hero buttons
  $('#heroOpenFiles').addEventListener('click',()=>$('#filePicker').click());
  $('#heroOpenFolder').addEventListener('click',()=>MenuActions.openFolder());
  $('#heroBrowser').addEventListener('click',()=>switchHome('browser'));
  // Browser toolbar
  $('#searchInput').addEventListener('input',debounce(renderBrowser,160));
  $('#sortSel').addEventListener('change',e=>{ State.settings.sort=e.target.value; saveSettings(); renderBrowser(); });
  $('#btnGridView').addEventListener('click',()=>{ State.settings.view='grid'; saveSettings(); renderBrowser(); });
  $('#btnListView').addEventListener('click',()=>{ State.settings.view='list'; saveSettings(); renderBrowser(); });
  $('#btnAddFiles').addEventListener('click',()=>$('#filePicker').click());
  $('#btnAddFolder').addEventListener('click',()=>MenuActions.openFolder());
  $('#btnClearAll').addEventListener('click',()=>{
    if (State.reviewing) exitReview();
    State.library.forEach(releaseEntry);
    State.library=[]; State.currentIndex=-1; State.navQueue=null;
    renderBrowser(); renderHomeExtras();
  });
  // Review chrome
  $('#btnBack').addEventListener('click',exitReview);
  $('#btnFullscreen').addEventListener('click',Fullscreen.toggle);
  $('#btnInfo').addEventListener('click',()=>{
    const e=PlayerCore.currentEntry(); if(!e) return;
    const V=Viewers[State.activeViewer];
    const rows=(V&&V.ctx&&V.ctx.info)? V.ctx.info() :
      [['Name',e.name],['Kind',FORMAT_LABEL[e.kind]],['Size',fmtBytes(e.size)],['Type',e.mime||e.ext.toUpperCase()],
       ['Path',e.path],['Modified',e.lastModified?new Date(e.lastModified).toLocaleString():'?']];
    SidePanel.show(rows,'Media info');
  });
  $('#btnSpClose').addEventListener('click',SidePanel.hide);
  $('#btnStereo').addEventListener('click',Dialogs.stereo);
  // Keep chrome visible while interacting with it
  ['#controller','#reviewTop'].forEach(sel=> $(sel).addEventListener('pointerenter',Chrome.arm));
  $('#controller').addEventListener('pointerdown',Chrome.arm);
  // Keyboard shortcuts
  window.addEventListener('keydown',e=>{
    if ($('#dialogLayer').classList.contains('active')){ if(e.key==='Escape') Dialogs.close(); return; }
    if (e.ctrlKey||e.metaKey){
      if (e.key.toLowerCase()==='o'){ e.preventDefault(); e.shiftKey? MenuActions.openFolder() : $('#filePicker').click(); }
      return;
    }
    if (!State.reviewing){ return; }
    switch(e.key){
      case 'Escape': exitReview(); break;
      case ' ': e.preventDefault(); PlayerCore.togglePlayCurrent(); break;
      case 'ArrowRight': PlayerCore.seekBy(5); break;
      case 'ArrowLeft': PlayerCore.seekBy(-5); break;
      case 'PageDown': stepMedia(1); break;
      case 'PageUp': stepMedia(-1); break;
      case 'f': case 'F': Fullscreen.toggle(); break;
      case 'i': case 'I': $('#btnInfo').click(); break;
      case 'm': case 'M': { const ctx=Viewers[State.activeViewer]&&Viewers[State.activeViewer].ctx; ctx&&ctx.toggleMute&&ctx.toggleMute(); break; }
    }
  });
  // Drag & drop anywhere
  let dragDepth=0;
  window.addEventListener('dragover',e=>{ e.preventDefault(); });
  window.addEventListener('dragenter',e=>{ e.preventDefault(); if(++dragDepth===1) $('#dropHint').classList.add('show'); });
  window.addEventListener('dragleave',()=>{ if(--dragDepth<=0){ dragDepth=0; $('#dropHint').classList.remove('show'); } });
  window.addEventListener('drop',e=>{
    e.preventDefault(); dragDepth=0; $('#dropHint').classList.remove('show');
    const dt=e.dataTransfer; if(!dt) return;
    if (dt.items && dt.items.length && dt.items[0].webkitGetAsEntry){
      const roots=[]; for(const it of dt.items){ const en=it.webkitGetAsEntry&&it.webkitGetAsEntry(); if(en) roots.push(en); }
      scanEntries(roots).then(({files,paths})=>{ if(files.length) PlayerCore.openFiles(zip(files,paths)); else toast('No files found in drop.'); });
      return;
    }
    if (dt.files.length) PlayerCore.openFiles(dt.files);
  });
  function zip(files,paths){ const holder={length:files.length}; for(let i=0;i<files.length;i++){ holder[i]=files[i]; }
    holder.__paths=paths; return holder; }
  async function scanEntries(entries){
    const files=[],paths=[];
    async function walkDir(dirHandle,prefix){
      const rd=dirHandle.createReader();
      let batch; do { batch=await new Promise(r=>rd.readEntries(r,()=>r([]))); 
        for(const en of batch){ if(en.isFile){ const f=await new Promise(r=>en.file(r,()=>r(null))); if(f){files.push(f);paths.push(prefix+en.name);} }
          else if (en.isDirectory) await walkDir(en, prefix+en.name+'/'); }
      } while(batch.length);
    }
    for(const en of entries){
      if (en.isFile){ const f=await new Promise(r=>en.file(r,()=>r(null))); if(f){files.push(f);paths.push(f.name);} }
      else if (en.isDirectory) await walkDir(en, en.name+'/');
    }
    return {files,paths};
  }
  // Patch addToLibrary to honour dropped relative paths
  const _add=addToLibrary;
  window.addToLibraryPatched=_add;
  // Visibility: pause heavy loops when tab hidden (memory/CPU conscious)
  document.addEventListener('visibilitychange',()=>{
    if (document.hidden){
      if (Viewers.pano.raf){ cancelAnimationFrame(Viewers.pano.raf); Viewers.pano.raf=null; }
      if (Viewers.model.raf){ cancelAnimationFrame(Viewers.model.raf); Viewers.model.raf=null; }
    } else {
      if (State.activeViewer==='pano'&&Viewers.pano.renderer) Viewers.pano.startLoop();
      if (State.activeViewer==='model'&&Viewers.model.renderer) Viewers.model.startLoop();
    }
  });
  window.addEventListener('beforeunload',()=>{ State.library.forEach(releaseEntry); });
}

function boot(){
  loadSettings();
  Diag.probe();
  UIScale.apply(State.settings.uiScale,false);
  $('#sortSel').value=State.settings.sort;
  $('#searchInput').value='';
  hydrateIcons(document);
  wireMenu();
  wireGlobalEvents();
  renderRecentLists(); renderPlaylists(); renderHomeExtras(); renderBrowser();
  Diag.probeCodecs();
  Diag.probeImageFormats().then(f=>{
    const bad=['AVIF','WebP'].filter(k=>f[k]===false);
    if (bad.length) console.warn('Image formats without browser decoder:',bad.join(', '));
  });
  // Pre-warm nothing: Three.js stays lazy-loaded until 360/model media is opened.
  console.log('%cUniversal Media Player (Replay) v'+VERSION+' ready','color:#5ac8fa;font-weight:bold');
}
document.addEventListener('DOMContentLoaded',boot);
if (document.readyState!=='loading') boot();

/*__END_PART4__*/
