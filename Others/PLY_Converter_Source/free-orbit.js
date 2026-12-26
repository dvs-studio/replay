/* FreeOrbit: drop-in replacement for THREE.OrbitControls with NO polar clamp.
   The elevation angle is unbounded and the camera up-vector is derived from it,
   so the view passes smoothly over both poles (no gimbal lock) and stays level.
   Left drag orbit · right / Shift+left drag pan · middle drag or wheel zoom · touch: 1 finger orbit, 2 pinch+pan */
(function () {
  class FreeOrbit extends THREE.EventDispatcher {
    constructor(camera, dom) {
      super();
      this.object = camera; this.domElement = dom;
      this.target = new THREE.Vector3();
      this.enabled = true; this.enableDamping = false; this.dampingFactor = 0.12;
      this.rotateSpeed = 1; this.panSpeed = 1; this.zoomSpeed = 1;
      this.minDistance = 1e-6; this.maxDistance = Infinity;
      this.worldUp = camera.up.clone().normalize();
      this._toY = new THREE.Quaternion().setFromUnitVectors(this.worldUp, new THREE.Vector3(0, 1, 0));
      this._fromY = this._toY.clone().invert();
      this.theta = 0; this.phi = Math.PI / 2; this.radius = 1;
      this._dT = 0; this._dP = 0; this._lastPos = new THREE.Vector3(NaN, NaN, NaN); this._lastTarget = new THREE.Vector3();
      this._ptr = new Map(); this._btn = 0;
      this._h = { down: e => this._down(e), move: e => this._move(e), up: e => this._up(e), wheel: e => this._wheel(e), menu: e => e.preventDefault() };
      dom.addEventListener('pointerdown', this._h.down); dom.addEventListener('pointermove', this._h.move);
      dom.addEventListener('pointerup', this._h.up); dom.addEventListener('pointercancel', this._h.up);
      dom.addEventListener('wheel', this._h.wheel, { passive: false }); dom.addEventListener('contextmenu', this._h.menu);
      dom.style.touchAction = 'none';
      this.update();
    }
    /* adopt a camera position that other code has set */
    _sync() {
      const v = this.object.position.clone().sub(this.target).applyQuaternion(this._toY);
      this.radius = v.length() || 1;
      this.phi = Math.acos(Math.max(-1, Math.min(1, v.y / this.radius)));
      if (Math.hypot(v.x, v.z) > this.radius * 1e-6) this.theta = Math.atan2(v.x, v.z);
    }
    update() {
      const c = this.object;
      if (!c.position.equals(this._lastPos)) this._sync();
      const k = this.enableDamping ? this.dampingFactor : 1;
      this.theta += this._dT * k; this.phi += this._dP * k;
      this._dT *= 1 - k; this._dP *= 1 - k;
      const st = Math.sin(this.theta), ct = Math.cos(this.theta), sp = Math.sin(this.phi), cp = Math.cos(this.phi);
      c.position.set(sp * st, cp, sp * ct).multiplyScalar(this.radius).applyQuaternion(this._fromY).add(this.target);
      c.up.set(-cp * st, sp, -cp * ct).applyQuaternion(this._fromY).normalize();
      c.lookAt(this.target);
      const moved = !c.position.equals(this._lastPos) || !this.target.equals(this._lastTarget);
      this._lastPos.copy(c.position); this._lastTarget.copy(this.target);
      if (moved) this.dispatchEvent({ type: 'change' });
      return moved;
    }
    _down(e) {
      if (!this.enabled) return;
      try { this.domElement.setPointerCapture(e.pointerId); } catch (_) {}
      this._ptr.set(e.pointerId, { x: e.clientX, y: e.clientY });
      this._btn = e.button === 2 || (e.button === 0 && (e.shiftKey || e.ctrlKey || e.metaKey)) ? 2 : e.button;
      /* keep the drag direction constant for the whole gesture, even across a pole */
      this._flip = Math.sin(this.phi) < 0 ? -1 : 1;
      this.dispatchEvent({ type: 'start' });
    }
    _move(e) {
      const p = this._ptr.get(e.pointerId);
      if (!p || !this.enabled) return;
      const dx = e.clientX - p.x, dy = e.clientY - p.y, h = this.domElement.clientHeight || 1;
      if (this._ptr.size === 2) {
        const o = [...this._ptr.entries()].find(([id]) => id !== e.pointerId)[1];
        const before = Math.hypot(p.x - o.x, p.y - o.y), after = Math.hypot(e.clientX - o.x, e.clientY - o.y);
        if (before > 1 && after > 1) this._dolly(before / after);
        this._pan(dx / 2, dy / 2);
      } else if (this._btn === 2) this._pan(dx, dy);
      else if (this._btn === 1) this._dolly(Math.pow(1.01, dy));
      else {
        const s = 2 * Math.PI * this.rotateSpeed / h;
        this._dT -= dx * s * this._flip; this._dP -= dy * s;
      }
      p.x = e.clientX; p.y = e.clientY;
    }
    _up(e) { if (this._ptr.delete(e.pointerId)) this.dispatchEvent({ type: 'end' }); }
    _wheel(e) { if (!this.enabled) return; e.preventDefault(); this._dolly(Math.pow(0.95, -Math.sign(e.deltaY) * this.zoomSpeed)); }
    _dolly(f) { this.radius = Math.max(this.minDistance, Math.min(this.maxDistance, this.radius * f)); }
    _pan(dx, dy) {
      const c = this.object, h = this.domElement.clientHeight || 1;
      const per = 2 * this.radius * Math.tan((c.fov || 50) * Math.PI / 360) / h * this.panSpeed;
      c.updateMatrix();
      const x = new THREE.Vector3().setFromMatrixColumn(c.matrix, 0), y = new THREE.Vector3().setFromMatrixColumn(c.matrix, 1);
      const move = x.multiplyScalar(-dx * per).add(y.multiplyScalar(dy * per));
      this.target.add(move); c.position.add(move); this._lastPos.add(move);
    }
    dispose() {
      const d = this.domElement, h = this._h;
      d.removeEventListener('pointerdown', h.down); d.removeEventListener('pointermove', h.move);
      d.removeEventListener('pointerup', h.up); d.removeEventListener('pointercancel', h.up);
      d.removeEventListener('wheel', h.wheel); d.removeEventListener('contextmenu', h.menu);
    }
  }
  THREE.OrbitControls = FreeOrbit;
})();
