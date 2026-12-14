/*@@VIEWER_IMAGE@@*/
// Pan / zoom / rotate image viewer with EXIF orientation correction.
Viewers.image = {
  ctx:null, bound:false, cleanup:null,
  mount(entry){
    return new Promise((resolve,reject)=>{
      const stage=$('#imgStage'), holder=$('#imgHolder'), img=$('#imgEl');
      stage.classList.remove('hidden');
      if (!this.bound){ this.bindStage(stage); this.bound=true; }
      const url=entryURL(entry);
      const prev=this.ctx;
      const view={ scale:1, x:0, y:0, rot:(entry.meta.orientation>=5?90:0) };
      let natW=0, natH=0, fitScale=1;
      const apply=()=>{
        holder.style.transform='translate('+view.x+'px,'+view.y+'px) scale('+view.scale+') rotate('+view.rot+'deg)';
        const zp=$('#zoomPct'), zs=$('#zoomSlider');
        if (zp) zp.textContent=Math.round(view.scale*100)+'%';
        if (zs){ zs.value=Math.max(10,Math.min(800, Math.round(view.scale*100))); paintSlider(zs); }
      };
      const measure=()=>{ // effective footprint after rotation
        const r=view.rot*Math.PI/180, c=Math.abs(Math.cos(r)), s=Math.abs(Math.sin(r));
        return { w:natW*c+natH*s, h:natW*s+natH*c };
      };
      const fit=()=>{ const m=measure();
        fitScale=Math.min(1,(stage.clientWidth-32)/m.w,(stage.clientHeight-160)/m.h);
        view.scale=fitScale; view.x=0; view.y=0; apply(); };
      const ready=new Promise((res,rej)=>{
        img.onload=res; img.onerror=()=>rej(new Error('Image decoder rejected this file ('+(entry.mime||entry.ext)+').'));
      });
      img.src=url;
      ready.then(()=>{
        natW=img.naturalWidth; natH=img.naturalHeight;
        entry.naturalWidth=natW; entry.naturalHeight=natH;
        img.alt=entry.name;
        fit();
        this.ctx={
          mode:'image',
          getZoom:()=>view.scale,
          setZoom(z){ view.scale=Math.max(.05,Math.min(8,z)); apply(); Chrome.arm(); },
          zoomBy(d){ this.setZoom(view.scale*(1+d)); },
          panBy(dx,dy){ view.x+=dx; view.y+=dy; apply(); },
          rotateBy(){},
          rotate90(){ view.rot=(view.rot+90)%360; fit(); },
          fit(){ fit(); },
          actualSize(){ view.scale=1; view.x=0; view.y=0; apply(); },
          resetCamera(){ view.rot=(entry.meta.orientation>=5?90:0); fit(); },
          togglePlay(){}, step(dir){ stepMedia(dir); },
          info(){ return [['Name',entry.name],['Kind','Image'],
            ['Dimensions',natW+' × '+natH],['Aspect',(natW/natH).toFixed(3)],
            ['Bytes',fmtBytes(entry.size)],['Type',entry.mime||entry.ext.toUpperCase()],
            ['EXIF orientation',entry.meta.orientation||1],
            ['Panorama hint',isPanorama(entry)?'yes (2:1 or name)':'no']]; }
        };
        if ($('#ctrlInfo')) buildController(entry,'image');
        resolve();
      }).catch(rej);
    });
  },
  unmount(){
    if (this.cleanup){ this.cleanup(); this.cleanup=null; }
    $('#imgStage').classList.add('hidden');
    $('#imgEl').removeAttribute('src');
    this.ctx=null;
  },
  bindStage(stage){
    // Gesture engine bindings come from settings.gestures.image
    Gesture.bind(stage, ()=> 'image', ()=> Viewers.image.ctx);
    // Mouse drag pan (independent of touch config, for desktop convenience)
    let dragging=false,lx=0,ly=0;
    stage.addEventListener('pointerdown',e=>{ if(e.pointerType==='mouse'&&e.button===0){ dragging=true; lx=e.clientX; ly=e.clientY; stage.classList.add('dragging'); }});
    window.addEventListener('pointermove',e=>{ if(dragging&&Viewers.image.ctx) Viewers.image.ctx.panBy(e.clientX-lx,e.clientY-ly), lx=e.clientX, ly=e.clientY; });
    window.addEventListener('pointerup',()=>{ dragging=false; stage.classList.remove('dragging'); });
    this.cleanup=()=>{};
  }
};

/*@@VIEWER_AV@@*/
// Conventional video + audio playback (browser-native decoders only —
// codec availability is probed and reported, never assumed).
Viewers.video = {
  v:null, raf:null, cleanupFns:[],
  mount(entry){
    const stage=$('#vidStage'), v=$('#videoEl');
    stage.classList.remove('hidden');
    this.v=v;
    v.src=entryURL(entry);
    v.volume=State.settings.defaultVolume; v.playbackRate=1;
    entry.videoWidth=v.videoWidth; entry.videoHeight=v.videoHeight;
    const self=this;
    const on=(t,ev,fn)=>{ t.addEventListener(ev,fn); this.cleanupFns.push(()=>t.removeEventListener(ev,fn)); };
    return new Promise((resolve,reject)=>{
      const ok=()=>{
        entry.videoWidth=v.videoWidth; entry.videoHeight=v.videoHeight;
        $('#reviewMeta').textContent='Video · '+fmtBytes(entry.size)+' · '+(v.videoWidth||'?')+'×'+(v.videoHeight||'?');
        self.buildCtx(entry);
        resolve();
      };
      on(v,'loadedmetadata',ok);
      on(v,'error',()=>reject(new Error(self.decodeErrorText(v,entry))));
      setTimeout(()=>{ if(!self.ctx) reject(new Error(self.decodeErrorText(v,entry))); }, 8000);
      v.load();
    });
  },
  decodeErrorText(v,entry){
    const ms=v.error && MediaError[v.error.code];
    const codecProbe = Diag.codecs || Diag.probeCodecs();
    const guess={ mp4:codecProbe['MP4 / H.264'], webm:codecProbe['WebM / VP9']||codecProbe['WebM / VP8'],
                  ogg:codecProbe['Ogg / Theora'], mov:codecProbe['MP4 / H.264'], mkv:codecProbe['MP4 / H.264'] }[entry.ext];
    return 'Browser cannot decode this container/codec ('+(ms||'unknown error')+'). Codec probe: '+
      (guess?'container family appears supported — the inner codec may not be.':'container not supported by this browser.')+
      ' Try MP4/H.264, WebM/VP9 or Ogg/Theora.';
  },
  buildCtx(entry){
    const v=this.v, self=this;
    let boostTimer=null, savedRate=1;
    this.ctx={
      mode:'video',
      togglePlay(){ v.paused? v.play().catch(()=>{}) : v.pause(); },
      seekTo(frac){ if(isFinite(v.duration)) v.currentTime=frac*v.duration; },
      seekBy(sec){ v.currentTime=Math.max(0,Math.min(v.duration||0,v.currentTime+sec)); flashOSD((sec>0?'+':'')+sec+'s'); },
      getVolume:()=>v.muted?0:v.volume,
      setVolume(vol){ v.volume=Math.max(0,Math.min(1,vol)); v.muted=vol<=0; State.settings.defaultVolume=vol||State.settings.defaultVolume; saveSettings(); updateVolUI(); },
      toggleMute(){ v.muted=!v.muted; updateVolUI(); },
      setRate(r){ savedRate=r; v.playbackRate=r; markSpeed(r); },
      getRate:()=>v.playbackRate,
      speedBoost(){ const cur=v.playbackRate; $('#speedPopup').classList.add('show');
        if(cur<2){ v.playbackRate=2; $('#speedPopup').textContent='×2 (hold)'; }
        boostTimer=setTimeout(()=>{},50); },
      endSpeedBoost(){ v.playbackRate=savedRate||1; $('#speedPopup').classList.remove('show'); clearTimeout(boostTimer); },
      step(dir){ stepMedia(dir); },
      zoomBy(d){ v.style.transform='scale('+(Math.max(1,Math.min(6,(parseFloat(v.dataset.z)||1)*(1+d))))+')'; v.dataset.z=v.style.match(/scale\(([\d.]+)\)/)?.[1]||1; },
      info(){ return [['Name',entry.name],['Kind','Video'],['Resolution',(v.videoWidth||'?')+' × '+(v.videoHeight||'?')],
        ['Duration',fmtTime(v.duration)],['Volume',Math.round(v.volume*100)+'%'],['Playback rate','×'+v.playbackRate.toFixed(2)],
        ['Network state',['empty','idle','loading','no source','busy'][v.networkStatus]||v.networkStatus],
        ['Ready state',['nothing','metadata','current data','enough future data'][v.readyState]||v.readyState]]; }
    };
    const tick=()=>{
      const dur=v.duration||0, cur=v.currentTime||0;
      const tl=$('#timeline'); if(tl){ tl.value=dur?cur/dur*1000:0; paintSlider(tl); }
      const tc=$('#tCur'); if(tc) tc.textContent=fmtTime(cur);
      const td=$('#tDur'); if(td) td.textContent=fmtTime(dur);
      setPlayIcon(!v.paused && !v.ended);
      self.raf=requestAnimationFrame(tick);
    };
    tick();
    const on=(ev,fn)=>{ v.addEventListener(ev,fn); this.cleanupFns.push(()=>v.removeEventListener(ev,fn)); };
    on('play',()=>setPlayIcon(true)); on('pause',()=>setPlayIcon(false));
    on('volumechange',updateVolUI);
    function updateVolUI(){
      const b=$('#btnVol'); if(b) b.innerHTML='<span class="icn">'+iconSVG(v.muted||v.volume===0?'VOLMUTE':'VOLHI')+'</span>';
      const s=$('#volSlider'); if(s){ s.value=Math.round((v.muted?0:v.volume)*100); paintSlider(s); }
    }
    updateVolUI();
    if (State.settings.rememberPosition!==false){}
    Chrome.arm();
  },
  unmount(){
    cancelAnimationFrame(this.raf); this.raf=null;
    this.cleanupFns.forEach(f=>f()); this.cleanupFns=[];
    const v=$('#videoEl'); try{ v.pause(); v.removeAttribute('src'); v.load(); }catch(e){}
    v.style.transform=''; delete v.dataset.z;
    this.ctx=null; this.v=null;
    $('#vidStage').classList.add('hidden');
  }
};
Viewers.audio = {
  a:null, actx:null, analyser:null, raf:null, srcNode:null, cleanupFns:[],
  mount(entry){
    const stage=$('#audStage'); stage.classList.remove('hidden');
    $('#audName').textContent=entry.name;
    const a=document.createElement('audio');
    a.src=entryURL(entry); a.volume=State.settings.defaultVolume;
    this.a=a; stage.insertBefore(a, stage.firstChild);
    const self=this;
    return new Promise((resolve,reject)=>{
      const ok=()=>{ self.setupGraph(entry); self.buildCtx(entry); resolve(); };
      a.addEventListener('loadedmetadata',ok,{once:true});
      a.addEventListener('error',()=>reject(new Error('Audio decoder could not open this file ('+(entry.mime||entry.ext)+').')), {once:true});
      setTimeout(()=>{ if(!self.ctx) reject(new Error('Audio load timed out — format likely unsupported by this browser.')); },8000);
      a.load();
    });
  },
  setupGraph(entry){
    // WebAudio graph powers the visualiser; created lazily on first play to respect autoplay policies.
    this._graphPending=true;
  },
  ensureGraph(){
    if (!this._graphPending || this.actx) return;
    this._graphPending=false;
    try{
      const AC=window.AudioContext||window.webkitAudioContext; if(!AC) return;
      this.actx=new AC();
      this.srcNode=this.actx.createMediaElementSource(this.a);
      this.analyser=this.actx.createAnalyser(); this.analyser.fftSize=256;
      this.srcNode.connect(this.analyser); this.analyser.connect(this.actx.destination);
    }catch(e){ console.warn('WebAudio graph unavailable:',e); }
  },
  drawWave(){
    const c=$('#audioWave'); if(!c) return;
    const g=c.getContext('2d');
    const loop=()=>{
      g.clearRect(0,0,c.width,c.height);
      if (this.analyser){
        const n=this.analyser.frequencyBinCount, d=new Uint8Array(n);
        this.analyser.getByteFrequencyData(d);
        g.fillStyle='#5ac8fa';
        for(let i=0;i<n;i++){ const h=d[i]/255*c.height*.92;
          g.fillRect(i/n*c.width, c.height-h, Math.max(1,c.width/n-1), h); }
      } else { g.strokeStyle='#1e2532'; g.beginPath(); g.moveTo(0,c.height/2); g.lineTo(c.width,c.height/2); g.stroke(); }
      this.raf=requestAnimationFrame(loop);
    };
    loop();
  },
  buildCtx(entry){
    const a=this.a, self=this; let savedRate=1;
    this.drawWave();
    this.ctx={
      mode:'audio',
      togglePlay(){ self.ensureGraph(); if(self.actx&&self.actx.state==='suspended') self.actx.resume();
        a.paused? a.play().catch(()=>{}) : a.pause(); },
      seekTo(f){ if(isFinite(a.duration)) a.currentTime=f*a.duration; },
      seekBy(s){ a.currentTime=Math.max(0,Math.min(a.duration||0,a.currentTime+s)); flashOSD((s>0?'+':'')+s+'s'); },
      getVolume:()=>a.muted?0:a.volume,
      setVolume(v){ a.volume=Math.max(0,Math.min(1,v)); a.muted=v<=0; updateVol(); },
      toggleMute(){ a.muted=!a.muted; updateVol(); },
      setRate(r){ savedRate=r; a.playbackRate=r; markSpeed(r); },
      getRate:()=>a.playbackRate,
      speedBoost(){ $('#speedPopup').classList.add('show'); $('#speedPopup').textContent='×2 (hold)'; if(a.playbackRate<2)a.playbackRate=2; },
      endSpeedBoost(){ a.playbackRate=savedRate||1; $('#speedPopup').classList.remove('show'); },
      step(dir){ stepMedia(dir); },
      info(){ return [['Name',entry.name],['Kind','Audio'],['Duration',fmtTime(a.duration)],
        ['Sample-rate context',self.actx? self.actx.sampleRate+' Hz':'on resume'],['Volume',Math.round(a.volume*100)+'%']]; }
    };
    const tick=()=>{ const dur=a.duration||0,cur=a.currentTime||0;
      const tl=$('#timeline'); if(tl){ tl.value=dur?cur/dur*1000:0; paintSlider(tl);}
      const tc=$('#tCur'); if(tc)tc.textContent=fmtTime(cur);
      const td=$('#tDur'); if(td)td.textContent=fmtTime(dur);
      setPlayIcon(!a.paused&&!a.ended);
      $('#audArt').classList.toggle('playing',!a.paused&&!a.ended);
    };
    const iv=setInterval(tick,250); this.cleanupFns.push(()=>clearInterval(iv)); tick();
    const on=(ev,fn)=>{ a.addEventListener(ev,fn); this.cleanupFns.push(()=>a.removeEventListener(ev,fn)); };
    on('play',()=>{ self.ensureGraph(); setPlayIcon(true); }); on('pause',()=>setPlayIcon(false));
    function updateVol(){ const b=$('#btnVol'); if(b)b.innerHTML='<span class="icn">'+iconSVG(a.muted||a.volume===0?'VOLMUTE':'VOLHI')+'</span>';
      const s=$('#volSlider'); if(s){ s.value=Math.round((a.muted?0:a.volume)*100); paintSlider(s);} }
    updateVol();
    Chrome.arm();
  },
  unmount(){
    cancelAnimationFrame(this.raf); this.raf=null;
    this.cleanupFns.forEach(f=>f()); this.cleanupFns=[];
    if (this.a){ try{ this.a.pause(); this.a.removeAttribute('src'); this.a.load(); }catch(e){} this.a.remove(); }
    if (this.actx){ try{ this.actx.close(); }catch(e){} this.actx=null; this.analyser=null; this.srcNode=null; }
    this.ctx=null; this.a=null; this._graphPending=false;
    $('#audStage').classList.add('hidden');
  }
};
let osdTimer=null;
function flashOSD(text){
  const p=$('#speedPopup'); p.textContent=text; p.classList.add('show');
  clearTimeout(osdTimer); osdTimer=setTimeout(()=>p.classList.remove('show'),900);
}

/*__END_PART2__*/
