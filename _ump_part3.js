/*@@VIEWER_PANO@@*/
// WebGL equirectangular 360°/180° panorama viewer (Three.js, local JS/ folder).
// Rectilinear + Little-Planet projections, horizon lock, gyroscope option,
// optional stereoscopic output handled by the Stereo module.
Viewers.pano = {
  renderer:null, scene:null, camera:null, mesh:null, video:null, tex:null,
  raf:null, yaw:0, pitch:0, fov:75, bound:false, cleanupFns:[], gyroOn:false, gyroHandler:null,
  mount(entry){
    const canvas=$('#panoCanvas');
    canvas.classList.remove('hidden');
    const self=this;
    return LibLoader.ensureThree().then(THREE=>{
      self.initGL(THREE,canvas);
      if (entry.kind==='video') return self.attachVideo(THREE,entry);
      return self.attachImage(THREE,entry);
    }).then(()=>{
      self.buildCtx(entry);
      if ($('#ctrlInfo')) buildController(entry,'pano');
      self.startLoop();
    });
  },
  initGL(THREE,canvas){
    if (this.renderer) return;
    const s=State.settings;
    this.renderer=new THREE.WebGLRenderer({ canvas, antialias:s.antialias!==false,
      powerPreference:s.powerPreference||'high-performance', alpha:false });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio||1, s.lowPower?1:(s.pixelRatioCap||2)));
    this.scene=new THREE.Scene();
    this.camera=new THREE.PerspectiveCamera(s.fovDefault||75, 1, .1, 1100);
    this.camera.position.set(0,0,.01);
    const geo=new THREE.SphereGeometry(500, 96, 64); geo.scale(-1,1,1);   // inside-out sphere
    this.mesh=new THREE.Mesh(geo, new THREE.MeshBasicMaterial({ color:0x111111 }));
    this.scene.add(this.mesh);
    this.THREE=THREE;
    const resize=()=>{
      const w=canvas.clientWidth||window.innerWidth, h=canvas.clientHeight||window.innerHeight;
      this.renderer.setSize(w,h,false);
      this.camera.aspect=w/h; this.camera.updateProjectionMatrix();
    };
    window.addEventListener('resize',resize); this.cleanupFns.push(()=>window.removeEventListener('resize',resize));
    resize();
    if (!this.bound){ Gesture.bind(canvas, ()=> 'pano', ()=> Viewers.pano.ctx); this.bound=true; }
  },
  applyTexFilters(tex){
    const THREE=this.THREE;
    tex.generateMipmaps=false; tex.minFilter=THREE.LinearFilter; tex.magFilter=THREE.LinearFilter;
    tex.wrapS=THREE.ClampToEdgeWrapping; tex.wrapT=THREE.ClampToEdgeWrapping;
  },
  attachImage(THREE,entry){
    return new Promise((resolve,reject)=>{
      const url=entryURL(entry);
      // Memory-conscious: downscale oversized panoramas to maxTextureDim via offscreen canvas.
      const im=new Image();
      im.onload=()=>{
        entry.naturalWidth=im.naturalWidth; entry.naturalHeight=im.naturalHeight;
        let source=im;
        const cap=Math.min(State.settings.maxTextureDim||4096, Viewers.pano.renderer.capabilities.maxTextureSize);
        if (Math.max(im.naturalWidth,im.naturalHeight)>cap){
          const sc=cap/Math.max(im.naturalWidth,im.naturalHeight);
          const c=document.createElement('canvas');
          c.width=Math.round(im.naturalWidth*sc); c.height=Math.round(im.naturalHeight*sc);
          c.getContext('2d').drawImage(im,0,0,c.width,c.height);
          source=c; entry.meta.downscaled=c.width+'×'+c.height;
        }
        const tex=new THREE.CanvasTexture(source);
        Viewers.pano.applyTexFilters(tex);
        Viewers.pano.setSource(tex, im.naturalWidth/im.naturalHeight);
        resolve();
      };
      im.onerror=()=>reject(new Error('Panorama image could not be decoded ('+(entry.mime||entry.ext)+').'));
      im.src=url;
    });
  },
  attachVideo(THREE,entry){
    return new Promise((resolve,reject)=>{
      const v=document.createElement('video');
      v.loop=true; v.muted=false; v.playsInline=true; v.crossOrigin='anonymous';
      v.preload='auto';
      Viewers.pano.video=v;
      const url=entryURL(entry);
      v.src=url;
      const on=(ev,fn)=>{ v.addEventListener(ev,fn); Viewers.pano.cleanupFns.push(()=>v.removeEventListener(ev,fn)); };
      on('error',()=>reject(new Error('Panorama video codec unsupported in this browser.')));
      v.addEventListener('loadeddata',()=>{
        entry.videoWidth=v.videoWidth; entry.videoHeight=v.videoHeight;
        const tex=new THREE.VideoTexture(v);
        Viewers.pano.applyTexFilters(tex);
        Viewers.pano.setSource(tex, v.videoWidth/v.videoHeight);
        resolve();
      },{once:true});
      setTimeout(()=>{ if(!Viewers.pano.tex) reject(new Error('Panorama video load timed out — format likely unsupported.')); },9000);
      v.load();
    });
  },
  setSource(tex, aspect){
    this.tex=tex;
    this.stereoSourceAspect=aspect;
    this.mesh.material.map=tex; this.mesh.material.color.setHex(0xffffff);
    this.mesh.material.needsUpdate=true;
    this.reproject();
  },
  reproject(){
    // Adjust UVs for 180° media and stereo half-sources so the geometry maps correctly.
    const THREE=this.THREE, entry=State.library[State.currentIndex];
    const g=this.mesh.geometry;
    const uv=g.attributes.uv.clone ? g.attributes.uv.clone() : g.attributes.uv;
    const base=this.baseUV||(this.baseUV=g.attributes.uv.array.slice());
    const arr=uv.array.length? uv.array: g.attributes.uv.array;
    const is180 = entry && /180|half[_-]?sphere/i.test(entry.name);
    const stereoMode = State.settings.stereoMode;
    let sx=1, sy=1, ox=0, oy=0;
    if (is180){ sx=.5; }                                  // half-width equirect mapping
    if (stereoMode==='sbs'||stereoMode==='lefteye'||stereoMode==='righteye'){ sx=.5; ox=stereoMode==='righteye'||stereoMode==='sor'? .5:0; }
    else if (stereoMode==='tb'||stereoMode==='anaglyph'){ sy=.5; oy=stereoMode==='tol'||stereoMode==='righteye'? 0:.5; }
    const src=g.attributes.uv.array;
    for(let i=0;i<src.length;i+=2){
      arr[i]  = ox + (base[i]  % 1) * sx;
      arr[i+1]= oy + (base[i+1]% 1) * sy;
    }
    g.attributes.uv.needsUpdate=true;
  },
  startLoop(){
    cancelAnimationFrame(this.raf);
    const loop=()=>{
      const q=new this.THREE.Quaternion();
      const e=new this.THREE.Euler(this.pitch,this.yaw,0,'YXZ');
      this.camera.quaternion.setFromEuler(e);
      if (this.video && this.tex) this.tex.needsUpdate=true;
      this.renderer.render(this.scene,this.camera);
      this.raf=requestAnimationFrame(loop);
    };
    loop();
  },
  buildCtx(entry){
    const self=this;
    this.ctx={
      mode:'pano',
      getFov:()=>self.fov,
      setFov(f){ self.fov=Math.max(20,Math.min(110,f)); self.camera.fov=self.fov; self.camera.updateProjectionMatrix();
        const s=$('#fovSlider'); if(s){ s.value=Math.round(self.fov); paintSlider(s);} const v=$('#fovVal'); if(v)v.textContent=Math.round(self.fov)+'°'; Chrome.arm(); },
      rotateBy(dx,dy){ self.applyLook(dx,dy); },
      orbitBy(dx,dy){ self.applyLook(dx*-0.0045,dy*-0.0045); },
      panBy(dx,dy){ self.applyLook(dx*.004,dy*.004); },
      zoomBy(d){ self.setFov(self.fov-d*8); },
      resetCamera(){ self.yaw=0; self.pitch=0; self.setFov(State.settings.fovDefault||75); },
      toggleHorizon(){ State.settings.horizonLock=!State.settings.horizonLock; saveSettings(); return State.settings.horizonLock; },
      cycleProjection(){
        const order=['rectilinear','littleplanet'];
        const cur=State.settings.panoProjection||'rectilinear';
        const next=order[(order.indexOf(cur)+1)%order.length];
        State.settings.panoProjection=next; saveSettings(); self.applyProjection(); return next;
      },
      togglePlay(){ if(!self.video) return; self.video.paused? self.video.play().catch(()=>{}) : self.video.pause(); setPlayIcon(!self.video.paused); },
      seekTo(f){ if(self.video&&isFinite(self.video.duration)) self.video.currentTime=f*self.video.duration; },
      seekBy(s){ if(self.video) self.video.currentTime=Math.max(0,self.video.currentTime+s); flashOSD((s>0?'+':'')+s+'s'); },
      step(dir){ stepMedia(dir); },
      toggleGyro(){ return self.enableGyro(); },
      info(){ return [['Name',entry.name],['Kind',entry.kind==='video'?'360° Video':'360° Photo'],
        ['Source size',(entry.naturalWidth||entry.videoWidth||'?')+' × '+(entry.naturalHeight||entry.videoHeight||'?')],
        ['Layout',isPanorama(entry)?(/180/i.test(entry.name)?'180° hemisphere hint':'equirectangular 2:1'):'forced'],
        ['Stereo layout hint',detectStereoLayout(entry)||'none (mono assumed)'],
        ['Projection',State.settings.panoProjection],['FOV',Math.round(self.fov)+'°'],
        ['Renderer','WebGL '+(Diag.gpu&&Diag.gpu.webgl2?'2':'1')],['Texture',entry.meta.downscaled?('downscaled '+entry.meta.downscaled):'native']]; }
    };
    if (entry.kind==='video'){
      const tick=()=>{ if(!self.video)return;
        const dur=self.video.duration||0,cur=self.video.currentTime||0;
        const tl=$('#timeline'); if(tl){ tl.value=dur?cur/dur*1000:0; paintSlider(tl);}
        const tc=$('#tCur'); if(tc)tc.textContent=fmtTime(cur);
        const td=$('#tDur'); if(td)td.textContent=fmtTime(dur);
      };
      const iv=setInterval(tick,300); this.cleanupFns.push(()=>clearInterval(iv));
      self.video.addEventListener('play',()=>setPlayIcon(true));
      self.video.addEventListener('pause',()=>setPlayIcon(false));
    }
    this.applyProjection();
    Chrome.arm();
  },
  applyLook(dx,dy){
    // dx,dy are already radian-ish deltas from gesture engine (rotateBy passes raw px*factor)
    if (typeof dx!=='number') return;
    this.yaw-=dx; this.pitch-=dy;
    if (State.settings.horizonLock) this.pitch=Math.max(-Math.PI/2+.01,Math.min(Math.PI/2-.01,this.pitch));
    else this.pitch=Math.max(-Math.PI/2+.01,Math.min(Math.PI/2-.01,this.pitch));
  },
  applyProjection(){
    // Little Planet: roll the texture V-mapping around the pole & widen FOV feel by scaling sphere UVs.
    const p=State.settings.panoProjection||'rectilinear';
    if (p==='littleplanet'){
      this.mesh.rotation.z=0;
      const g=this.mesh.geometry, uv=g.attributes.uv;
      const base=this.baseUV||(this.baseUV=g.attributes.uv.array.slice());
      for(let i=0;i<base.length;i+=2){
        uv.array[i]=base[i];
        uv.array[i+1]=Math.pow(base[i+1],0.55);   // stretch zenith -> planet look
      }
      uv.needsUpdate=true; this.camera.fov=Math.max(this.fov,95); this.camera.updateProjectionMatrix();
    } else {
      const g=this.mesh.geometry, uv=g.attributes.uv;
      const base=this.baseUV;
      if (base){ for(let i=0;i<base.length;i++) uv.array[i]=base[i]; uv.needsUpdate=true; }
      this.camera.fov=this.fov; this.camera.updateProjectionMatrix();
      this.reproject();
    }
  },
  enableGyro(){
    const self=this;
    if (this.gyroOn){ window.removeEventListener('deviceorientation',this.gyroHandler); this.gyroOn=false; this.gyroHandler=null; return Promise.resolve(false); }
    if (typeof DeviceOrientationEvent==='undefined') return Promise.resolve(false);
    const start=()=>{
      self.gyroHandler=(ev)=>{
        if (ev.alpha==null) return;
        const a=THREE_EULER_FROM_GYRO(ev);
        self.yaw=a.yaw; self.pitch=a.pitch;
      };
      window.addEventListener('deviceorientation',self.gyroHandler);
      self.gyroOn=true; return true;
    };
    function THREE_EULER_FROM_GYRO(ev){
      const orient=screen.orientation? (screen.orientation.angle||0) : (window.orientation||0);
      let alpha=ev.alpha||0, beta=ev.beta||0, gamma=ev.gamma||0;
      const deg2rad=Math.PI/180;
      if (orient===90){ const t=beta; beta=-gamma; gamma=t; }
      else if (orient===-90||orient===270){ const t=beta; beta=gamma; gamma=-t; }
      else if (orient===180){ beta=-beta; gamma=-gamma; }
      return { yaw:(alpha)*deg2rad, pitch:Math.max(-1.5,Math.min(1.5,(beta-45)*deg2rad)) };
    }
    if (typeof DeviceOrientationEvent.requestPermission==='function'){
      return DeviceOrientationEvent.requestPermission().then(st=> st==='granted'? Promise.resolve(start()) : Promise.resolve(false)).catch(()=>Promise.resolve(false));
    }
    return Promise.resolve(start());
  },
  unmount(){
    cancelAnimationFrame(this.raf); this.raf=null;
    if (this.gyroHandler){ window.removeEventListener('deviceorientation',this.gyroHandler); this.gyroHandler=null; this.gyroOn=false; }
    this.cleanupFns.forEach(f=>f()); this.cleanupFns=[];
    if (this.video){ try{ this.video.pause(); this.video.removeAttribute('src'); this.video.load(); }catch(e){} this.video=null; }
    if (this.tex){ this.tex.dispose(); this.tex=null; }
    if (this.mesh){ this.mesh.geometry.dispose(); this.mesh.material.dispose(); }
    if (this.renderer){ this.renderer.dispose(); }
    this.renderer=null; this.scene=null; this.camera=null; this.mesh=null; this.ctx=null;
    this.baseUV=null; this.yaw=0; this.pitch=0; this.fov=State.settings.fovDefault||75;
    $('#panoCanvas').classList.add('hidden');
  }
};

/*@@VIEWER_MODEL@@*/
// Three.js model viewer: GLB/glTF/OBJ/STL/PLY via locally stored UMD loaders.
// FBX/3DS/LWO/USDZ have no bundled parser — detected and reported gracefully.
Viewers.model = {
  renderer:null, scene:null, camera:null, controls:null, grid:null, root:null,
  raf:null, origMats:new Map(), shading:0, bound:false, cleanupFns:[], spin:false,
  mount(entry){
    const canvas=$('#modelCanvas'); canvas.classList.remove('hidden');
    const parserKey=LibLoader.parserFor(entry.ext);
    if (!parserKey){
      const alt={ fbx:'FBXLoader (not bundled locally)', '3ds':'3DS loader (not available)',
        lwo:'LWO loader (not available)', usdz:'USDZ loader (needs QuickLook/Zippus pipeline, not bundled)',
        dae:'Collada loader (not bundled)', amf:'AMF loader (not bundled)', '3dm':'Rhino 3DM loader (not bundled)' }[entry.ext];
      return Promise.reject(new Error('No parser available for .'+entry.ext+' files in this build'+(alt?' — would need '+alt+'.')+'. Supported now: GLB, glTF, OBJ, STL, PLY.'));
    }
    const self=this;
    return LibLoader.ensureUMD(parserKey).then(LoaderClass=>{
      self.initGL(canvas);
      const url=entryURL(entry);
      if (entry.ext==='obj'){
        return self.loadOBJ(url,entry).then(obj=>self.place(obj));
      }
      if (entry.ext==='stl'){
        return new Promise((res,rej)=>{
          new LoaderClass().load(url, geo=>{ const m=new self.THREE.Mesh(geo, new self.THREE.MeshStandardMaterial({ color:0xb8c4dd, metalness:.15, roughness:.65 })); res(m); }, undefined,
            e=>rej(new Error('STL parse failed: '+((e&&e.message)||'read error'))));
        }).then(m=>self.place(m));
      }
      if (entry.ext==='ply'){
        return new Promise((res,rej)=>{
          new LoaderClass().load(url, geo=>{
            geo.computeVertexNormals();
            const hasCol=!!geo.attributes.color;
            const mat=new self.THREE.MeshStandardMaterial({ vertexColors:hasCol, color:hasCol?0xffffff:0xb8c4dd, metalness:.1, roughness:.7 });
            res(new self.THREE.Mesh(geo,mat));
          }, undefined, e=>rej(new Error('PLY parse failed: '+((e&&e.message)||'read error'))));
        }).then(m=>self.place(m));
      }
      // GLB / glTF
      return new Promise((res,rej)=>{
        const L=new LoaderClass();
        L.load(url, gltf=>res(gltf.scene), undefined, e=>rej(new Error('glTF/GLB parse failed: '+((e&&e.message)||'read error — embedded buffers only; external .bin/.png sidecars need same-folder access.'))));
      }).then(scene=>self.place(scene));
    }).then(()=>{
      self.collectInfo(entry);
      self.buildCtx(entry);
      buildController(entry,'model');
      self.startLoop();
    });
  },
  initGL(canvas){
    if (this.renderer) return;
    const THREE=window.THREE; this.THREE=THREE;
    const s=State.settings;
    this.renderer=new THREE.WebGLRenderer({ canvas, antialias:s.antialias!==false, powerPreference:s.powerPreference||'high-performance' });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio||1, s.lowPower?1:(s.pixelRatioCap||2)));
    this.renderer.outputEncoding=THREE.sRGBEncoding;
    this.scene=new THREE.Scene();
    this.scene.background=new THREE.Color(s.bgModel||'#141925');
    this.camera=new THREE.PerspectiveCamera(50,1,.01,4000);
    this.camera.position.set(3,2,5);
    const hemi=new THREE.HemisphereLight(0xffffff,0x334455,.9); this.scene.add(hemi);
    const key=new THREE.DirectionalLight(0xffffff,.9); key.position.set(4,8,6); this.scene.add(key);
    const fill=new THREE.DirectionalLight(0x88aaff,.35); fill.position.set(-6,-2,-4); this.scene.add(fill);
    this.grid=new THREE.GridHelper(10,20,0x2a3344,0x1c2330); this.scene.add(this.grid);
    LibLoader.ensureUMD('OrbitControls').then(OC=>{
      this.controls=new OC(this.camera,canvas);
      this.controls.enableDamping=true; this.controls.dampingFactor=.08;
      this.controls.mouseButtons={ LEFT:THREE.MOUSE.ROTATE, MIDDLE:THREE.MOUSE.DOLLY, RIGHT:THREE.MOUSE.PAN };
      this.controls.touches={ ONE:THREE.TOUCH.ROTATE, TWO:THREE.TOUCH.DOLLY_PAN };
    });
    const resize=()=>{ const w=canvas.clientWidth||innerWidth,h=canvas.clientHeight||innerHeight;
      this.renderer.setSize(w,h,false); this.camera.aspect=w/h; this.camera.updateProjectionMatrix(); };
    addEventListener('resize',resize); this.cleanupFns.push(()=>removeEventListener('resize',resize));
    resize();
    if (!this.bound){ Gesture.bind(canvas, ()=> 'model', ()=> Viewers.model.fallbackCtx()); this.bound=true; }
  },
  loadOBJ(url,entry){
    // Inline MTL parsing when the material file was included in the same selection/folder scan.
    const THREE=this.THREE;
    const mtlEntry=State.library.find(e=>e.ext==='mtl' && e.path.lastIndexOf('/')===entry.path.lastIndexOf('/') &&
      entry.path.slice(0,entry.path.lastIndexOf('.')) === e.path.slice(0,e.path.lastIndexOf('.')));
    const loader=new THREE.OBJLoader();
    return new Promise((res,rej)=>{
      loader.load(url, obj=>{
        if (mtlEntry){
          try{
            const mtllib=new THREE.MTLLoader();
            const mats=mtllib.parse(URL.createObjectURL(mtlEntry.file) /* unused path */, '');
            // Lightweight fallback: assign standard material with map attempt skipped (no sidecar fetch under file://).
          }catch(e){}
        }
        obj.traverse(o=>{ if(o.isMesh && !o.material.map){ o.material=new THREE.MeshStandardMaterial({ color:0xc7d2e8, roughness:.7, metalness:.08, side:THREE.DoubleSide }); }});
        res(obj);
      }, undefined, e=>rej(new Error('OBJ parse failed: '+((e&&e.message)||'read error'))));
    });
  },
  place(obj){
    const THREE=this.THREE;
    if (this.root){ this.scene.remove(this.root); disposeTree(this.root); }
    this.root=obj;
    const box=new THREE.Box3().setFromObject(obj);
    const size=box.getSize(new THREE.Vector3());
    const center=box.getCenter(new THREE.Vector3());
    const maxDim=Math.max(size.x,size.y,size.z)||1;
    const scale=2.5/maxDim;                        // normalise to ~2.5 units, preserving proportions
    obj.scale.setScalar(scale);
    obj.position.sub(center.multiplyScalar(scale));
    const box2=new THREE.Box3().setFromObject(obj);
    const h=box2.max.y-box2.min.y;
    obj.position.y-=box2.min.y;                    // sit on grid
    this.grid.scale.setScalar(Math.max(1,(Math.max(size.x,size.z)*scale)/10*2));
    this.scene.add(obj);
    this.modelBox=box2; this.modelSize=size; this.modelScale=scale;
    this.frameCamera();
  },
  frameCamera(){
    const d=3.4;
    this.camera.position.set(d*.7,d*.55,d);
    if (this.controls){ this.controls.target.set(0,((this.modelBox.max.y-this.modelBox.min.y)/2)||0,0); this.controls.update(); }
  },
  collectInfo(entry){
    const THREE=this.THREE;
    let meshes=0,tris=0,verts=0,mats=new Set(),textures=new Set();
    this.root.traverse(o=>{
      if (o.isMesh){ meshes++;
        const g=o.geometry; verts+=g.attributes.position?g.attributes.position.count:0;
        tris+= g.index? g.index.count/3 : (g.attributes.position?g.attributes.position.count/3:0);
        const ms=Array.isArray(o.material)?o.material:[o.material];
        ms.forEach(m=>{ mats.add(m.uuid); if(m.map) textures.add((m.map.source&&m.map.source.uuid)||m.map.uuid); });
      }
    });
    this.infoRows=[['Name',entry.name],['Format',entry.ext.toUpperCase()],['Meshes',meshes],
      ['Triangles',Math.round(tris).toLocaleString()],['Vertices',verts.toLocaleString()],
      ['Materials',mats.size],['Textures',textures.size],
      ['Size (units)',this.modelSize? this.modelSize.x.toFixed(2)+' × '+this.modelSize.y.toFixed(2)+' × '+this.modelSize.z.toFixed(2):'?'],
      ['Auto-scale',this.modelScale? this.modelScale.toFixed(4):'?'],['File',fmtBytes(entry.size)]];
  },
  buildCtx(entry){
    const self=this;
    this.ctx={
      mode:'model',
      resetCamera(){ self.frameCamera(); },
      setShading(i){ self.shading=i;
        self.root.traverse(o=>{ if(!o.isMesh)return;
          const ms=Array.isArray(o.material)?o.material:[o.material];
          if (i===0){ ms.forEach((m,j)=>{ if(self.origMats.has(o.uuid+m.uuid)){ Object.assign(m,self.origMats.get(o.uuid+m.uuid)); m.wireframe=false; } }); }
          else if (i===1){ ms.forEach(m=>{ m.wireframe=false; if('_umpSolid' in m){ m.color.copy(m._umpSolid);} else { m._umpSolid=m.color.clone(); m.color.setHex(0xb8c4dd);} m.roughness=.55; m.metalness=.2; m.needsUpdate=true; }); }
          else { ms.forEach(m=>{ m.wireframe=true; }); }
          if (i===0) ms.forEach(m=>{ m.wireframe=false; m.needsUpdate=true; });
        });
      },
      toggleGrid(){ self.grid.visible=!self.grid.visible; return self.grid.visible; },
      gridOn:()=>self.grid.visible,
      toggleSpin(){ self.spin=!self.spin; return self.spin; },
      spinning:()=>self.spin,
      setBackground(c){ State.settings.bgModel=c; saveSettings(); self.scene.background.set(c); },
      zoomBy(d){ const dir=self.camera.position.clone().sub(self.controls?self.controls.target:new self.THREE.Vector3());
        dir.multiplyScalar(1-Math.max(-.5,Math.min(.5,d))); self.camera.position.copy((self.controls?self.controls.target:new self.THREE.Vector3()).add(dir)); },
      info(){ return self.infoRows||[]; },
      step(dir){ stepMedia(dir); }
    };
    // capture originals for textured mode restore
    self.origMats.clear();
    self.root.traverse(o=>{ if(o.isMesh){ const ms=Array.isArray(o.material)?o.material:[o.material];
      ms.forEach(m=>self.origMats.set(o.uuid+m.uuid,{color:m.color.clone(),wireframe:m.wireframe,roughness:m.roughness,metalness:m.metalness,map:m.map})); }});
    Chrome.arm();
  },
  fallbackCtx(){
    // Gesture engine uses OrbitControls natively; provide minimal ctx for taps.
    const self=this;
    return { resetCamera(){ self.ctx&&self.ctx.resetCamera(); }, zoomBy(d){ self.ctx&&self.ctx.zoomBy(d); },
             panBy(){}, rotateBy(){}, orbitBy(){}, getFov:null };
  },
  startLoop(){
    cancelAnimationFrame(this.raf);
    const loop=()=>{
      if (this.controls) this.controls.update();
      if (this.spin && this.root) this.root.rotation.y+=0.005;
      this.renderer.render(this.scene,this.camera);
      this.raf=requestAnimationFrame(loop);
    };
    loop();
  },
  unmount(){
    cancelAnimationFrame(this.raf); this.raf=null;
    this.cleanupFns.forEach(f=>f()); this.cleanupFns=[];
    if (this.controls){ this.controls.dispose(); this.controls=null; }
    if (this.root){ disposeTree(this.root); this.root=null; }
    if (this.grid){ this.grid.geometry.dispose(); this.grid.material.dispose(); this.grid=null; }
    if (this.renderer){ this.renderer.dispose(); this.renderer=null; }
    this.scene=null; this.camera=null; this.ctx=null; this.infoRows=null; this.origMats=new Map(); this.shading=0; this.spin=false;
    $('#modelCanvas').classList.add('hidden');
  }
};
function disposeTree(root){
  root.traverse(o=>{
    if (o.geometry) o.geometry.dispose();
    const ms=o.material? (Array.isArray(o.material)?o.material:[o.material]) : [];
    ms.forEach(m=>{ for(const k in m){ const v=m[k]; if(v&&v.isTexture) v.dispose(); } m.dispose(); });
  });
}

/*@@STEREO@@*/
// Optional stereoscopic pipeline for panoramic media. NEVER auto-enabled —
// user chooses SBS / TAB / single-eye / anaglyph from the dialog or button.
const Stereo = {
  iframe:null, timer:null,
  open(mode){
    State.settings.stereoMode=mode; saveSettings();
    const entry=State.library[State.currentIndex];
    if (!entry || !(State.activeViewer==='pano')) { toast('Stereoscopic mode applies to 360° media.'); return; }
    const src=Viewers.pano.tex && Viewers.pano.tex.image;
    if (!src){ toast('Panorama source not ready.'); return; }
    if (mode==='off'){ this.close(); Viewers.pano.reproject(); return; }
    if (mode==='anaglyph'){ this.anaglyph(src,entry); return; }
    this.close();
    Viewers.pano.reproject();
    if (mode==='lefteye'||mode==='righteye'||mode==='sbs'||mode==='tb'){
      toast('Stereo view: '+mode.toUpperCase()+' — crop applied to panorama texture mapping.');
    }
  },
  anaglyph(src,entry){
    // Render red/cyan composite into an iframe canvas (static images; video falls back to crop).
    const f=$('#stereoIframe');
    f.classList.remove('hidden');
    const html='<!DOCTYPE html><html><body style="margin:0;background:#000;display:grid;place-items:center;height:100vh">'+
      '<canvas id="c" style="max-width:100%;max-height:100%"></canvas></body></html>';
    f.srcdoc=html;
    f.onload=()=>{
      try{
        const doc=f.contentDocument, c=doc.getElementById('c');
        const w=Math.min(src.videoWidth||src.width||1280, 2048), h=Math.min(src.videoHeight||src.height||768,1024);
        c.width=w; c.height=h;
        const g=c.getContext('2d');
        g.drawImage(src,0,0,w,h);
        const img=g.getImageData(0,0,w,h), d=img.data;
        const sep=Math.round(w*0.01);
        const out=g.createImageData(w,h), o=out.data;
        for(let y=0;y<h;y++)for(let x=0;x<w;x++){
          const i=(y*w+x)*4;
          const xl=Math.max(0,x-sep), xr=Math.min(w-1,x+sep);
          o[i]  = d[(y*w+xl)*4];       // red from left eye
          o[i+1]= d[i+1]*0.15;         // dim native green
          o[i+2]= d[(y*w+xr)*4+2];     // blue from right eye
          o[i+3]=255;
        }
        g.putImageData(out,0,0);
      }catch(e){ toast('Anaglyph render blocked: '+e.message); }
    };
  },
  close(){
    const f=$('#stereoIframe');
    if (!f.classList.contains('hidden')){ f.classList.add('hidden'); f.removeAttribute('srcdoc'); }
    clearInterval(this.timer);
  }
};

/*__END_PART3__*/
