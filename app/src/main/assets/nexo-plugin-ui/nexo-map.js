(function (global) {
  'use strict';
  if (global.NexoMap) return;

  const TILE_SIZE = 256, PI = Math.PI, EARTH_R = 6371008.8, EARTH_A = 6378245.0, EARTH_EE = 0.00669342162296594323;
  const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));
  const toRad = (deg) => deg * PI / 180;
  const toDeg = (rad) => rad * 180 / PI;
  const isInChinaBBox = (lat, lng) => lng >= 72.004 && lng <= 137.8347 && lat >= 0.8293 && lat <= 55.8271;

  function gcjDelta(lat, lng) {
    const x = lng - 105.0, y = lat - 35.0;
    let dLat = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
    dLat += (20 * Math.sin(6 * x * PI) + 20 * Math.sin(2 * x * PI)) * 2 / 3;
    dLat += (20 * Math.sin(y * PI) + 40 * Math.sin(y / 3 * PI)) * 2 / 3;
    dLat += (160 * Math.sin(y / 12 * PI) + 320 * Math.sin(y * PI / 30)) * 2 / 3;
    let dLng = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
    dLng += (20 * Math.sin(6 * x * PI) + 20 * Math.sin(2 * x * PI)) * 2 / 3;
    dLng += (20 * Math.sin(x * PI) + 40 * Math.sin(x / 3 * PI)) * 2 / 3;
    dLng += (150 * Math.sin(x / 12 * PI) + 300 * Math.sin(x / 30 * PI)) * 2 / 3;
    const r = toRad(lat), magic = 1 - EARTH_EE * Math.sin(r) ** 2, sm = Math.sqrt(magic);
    return {
      dLat: (dLat * 180) / ((EARTH_A * (1 - EARTH_EE)) / (magic * sm) * PI),
      dLng: (dLng * 180) / (EARTH_A / sm * Math.cos(r) * PI)
    };
  }

  function wgs84ToGcj02(lat, lng) {
    if (!isInChinaBBox(lat, lng)) return { lat, lng };
    const d = gcjDelta(lat, lng);
    return { lat: lat + d.dLat, lng: lng + d.dLng };
  }

  function gcj02ToWgs84(lat, lng) {
    if (!isInChinaBBox(lat, lng)) return { lat, lng };
    let wLat = lat, wLng = lng;
    for (let i = 0; i < 3; i++) {
      const m = wgs84ToGcj02(wLat, wLng);
      wLat += lat - m.lat; wLng += lng - m.lng;
    }
    return { lat: wLat, lng: wLng };
  }

  function haversineMeters(lat1, lng1, lat2, lng2) {
    const dLat = toRad(lat2 - lat1), dLng = toRad(lng2 - lng1);
    const a = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
    return 2 * EARTH_R * Math.asin(Math.sqrt(clamp(a, 0, 1)));
  }

  function bearingDegrees(lat1, lng1, lat2, lng2) {
    const p1 = toRad(lat1), p2 = toRad(lat2), dl = toRad(lng2 - lng1);
    const y = Math.sin(dl) * Math.cos(p2);
    const x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
    return (toDeg(Math.atan2(y, x)) + 360) % 360;
  }

  function formatDistance(meters) {
    if (!Number.isFinite(meters) || meters < 0) return '0 m';
    return meters >= 1000 ? (meters / 1000).toFixed(meters >= 10000 ? 1 : 2) + ' km' : Math.round(meters) + ' m';
  }

  function normLatLng(input) {
    if (Array.isArray(input)) return { lat: Number(input[0]), lng: Number(input[1]) };
    if (input && typeof input === 'object') return { lat: Number(input.lat), lng: Number(input.lng != null ? input.lng : input.lon) };
    return { lat: 39.9087, lng: 116.3975 };
  }

  function project(lat, lng, zoom) {
    const s = TILE_SIZE * Math.pow(2, zoom), sinL = Math.sin(toRad(clamp(lat, -85.05112878, 85.05112878)));
    return { x: ((lng + 180) / 360) * s, y: (0.5 - Math.log((1 + sinL) / (1 - sinL)) / (4 * PI)) * s };
  }

  function unproject(x, y, zoom) {
    const s = TILE_SIZE * Math.pow(2, zoom), lng = (x / s) * 360 - 180;
    const lat = toDeg(Math.atan(Math.sinh(PI - (2 * PI * y) / s)));
    return { lat: clamp(lat, -85.05112878, 85.05112878), lng: ((lng + 540) % 360) - 180 };
  }

  function makeOfflineTileDataUri(x, y, z) {
    const c = unproject((x + 0.5) * TILE_SIZE, (y + 0.5) * TILE_SIZE, z);
    const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256"><rect width="256" height="256" fill="#edf2f7"/>' +
      '<path d="M0 0H256V256M64 0V256M128 0V256M192 0V256M0 64H256M0 128H256M0 192H256" stroke="#cbd5e1" stroke-width="1" fill="none"/>' +
      '<circle cx="128" cy="128" r="2" fill="#94a3b8"/><text x="8" y="20" font-size="10" font-family="monospace" fill="#64748b">Z' +
      z + ' ' + c.lat.toFixed(3) + ',' + c.lng.toFixed(3) + '</text></svg>';
    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
  }

  const PRESETS = {
    amap: {
      url: 'https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}',
      subdomains: ['1', '2', '3', '4'], coordSystem: 'gcj02', attribution: '© 高德地图'
    },
    amapSatellite: {
      url: 'https://webst0{s}.is.autonavi.com/appmaptile?style=6&x={x}&y={y}&z={z}',
      subdomains: ['1', '2', '3', '4'], coordSystem: 'gcj02', attribution: '© 高德影像'
    },
    osm: {
      url: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
      subdomains: ['a', 'b', 'c'], coordSystem: 'wgs84', attribution: '© OpenStreetMap'
    },
    offline: { url: null, subdomains: [], coordSystem: 'wgs84', attribution: '离线坐标网格' }
  };

  class NexoMapInstance {
    constructor(container, opts) {
      const el = typeof container === 'string' ? document.querySelector(container) : container;
      if (!el) throw new Error('NexoMap container not found');
      this.el = el;
      this.el.classList.add('nexo-map', 'nexo-map-grid-bg');
      this.el.innerHTML = '';
      const o = opts || {};
      this.minZoom = clamp(Number(o.minZoom != null ? o.minZoom : 2), 1, 18);
      this.maxZoom = clamp(Number(o.maxZoom != null ? o.maxZoom : 18), this.minZoom, 19);
      this.center = normLatLng(o.center || [39.9087, 116.3975]);
      this.zoom = clamp(Number(o.zoom != null ? o.zoom : 13), this.minZoom, this.maxZoom);
      this.listeners = Object.create(null);
      this.markers = []; this.circles = []; this.polylines = [];
      this.tileNodes = new Map(); this.tileErrors = 0; this.tileLoaded = 0;
      this.offlineFallback = false; this.activePopup = null;

      this.tilePane = this._mkDiv('nexo-map-pane nexo-map-tiles');
      this.svgPane = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      this.svgPane.setAttribute('class', 'nexo-map-svg');
      this.markerPane = this._mkDiv('nexo-map-pane nexo-map-markers');
      this.popupPane = this._mkDiv('nexo-map-pane');
      this.statusEl = this._mkDiv('nexo-map-status'); this.statusEl.style.display = 'none';
      this.attrEl = this._mkDiv('nexo-map-attr');
      this.el.append(this.tilePane, this.svgPane, this.markerPane, this.popupPane, this.statusEl, this.attrEl);
      if (o.scaleBar !== false) { this.scaleEl = this._mkDiv('nexo-map-scale'); this.el.appendChild(this.scaleEl); }
      if (o.zoomControl !== false) this._buildControls(o.compass !== false);

      this.tileConfig = Object.assign({}, PRESETS[o.preset] || PRESETS.amap);
      if (o.tileUrl !== undefined) this.tileConfig.url = o.tileUrl;
      if (Array.isArray(o.subdomains)) this.tileConfig.subdomains = o.subdomains;
      if (o.coordSystem) this.tileConfig.coordSystem = o.coordSystem;
      if (o.attribution !== undefined) this.tileConfig.attribution = o.attribution;
      if (!this.tileConfig.url) this.offlineFallback = true;

      this._bindInteractions();
      this._render();
    }

    _mkDiv(cls) { const d = document.createElement('div'); d.className = cls; return d; }

    _buildControls(withCompass) {
      const box = this._mkDiv('nexo-map-controls');
      const add = (txt, title, fn) => {
        const b = document.createElement('button');
        b.type = 'button'; b.className = 'nexo-map-btn'; b.textContent = txt; b.title = title;
        b.addEventListener('click', (e) => { e.stopPropagation(); fn(); });
        box.appendChild(b);
      };
      add('+', '放大', () => this.zoomIn());
      add('−', '缩小', () => this.zoomOut());
      if (withCompass) add('◎', '定位当前位置', () => { this.locate().catch(() => {}); });
      this.el.appendChild(box);
    }

    _bindInteractions() {
      const pts = new Map();
      let lastC = null, lastDist = 0, dragging = false;
      const centerOf = () => { let sx = 0, sy = 0; pts.forEach((p) => { sx += p.x; sy += p.y; }); return { x: sx / pts.size, y: sy / pts.size }; };
      const distOf = () => { const a = Array.from(pts.values()); return a.length < 2 ? 0 : Math.hypot(a[0].x - a[1].x, a[0].y - a[1].y); };
      this._onDown = (e) => {
        if (e.target && e.target.closest && e.target.closest('.nexo-map-controls,.nexo-map-popup')) return;
        pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
        if (this.el.setPointerCapture) { try { this.el.setPointerCapture(e.pointerId); } catch (_) {} }
        dragging = true; lastC = centerOf(); lastDist = distOf();
      };
      this._onMove = (e) => {
        if (!pts.has(e.pointerId)) return;
        pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
        const cur = centerOf();
        if (lastC) {
          const dx = cur.x - lastC.x, dy = cur.y - lastC.y;
          if (Math.abs(dx) > 0.2 || Math.abs(dy) > 0.2) {
            const p = project(this.center.lat, this.center.lng, this.zoom);
            this.center = unproject(p.x - dx, p.y - dy, this.zoom);
          }
        }
        if (pts.size >= 2) {
          const d = distOf();
          if (lastDist > 8 && d > 8) this.zoom = clamp(this.zoom + Math.log2(d / lastDist), this.minZoom, this.maxZoom);
          lastDist = d;
        }
        lastC = cur; this._render(); this._emit('move', { center: this.getCenter(), zoom: this.zoom });
      };
      this._onUp = (e) => {
        pts.delete(e.pointerId);
        if (pts.size === 0) {
          if (dragging) this._emit('moveend', { center: this.getCenter(), zoom: this.zoom });
          dragging = false; lastC = null; lastDist = 0;
        } else { lastC = centerOf(); lastDist = distOf(); }
      };
      this._onWheel = (e) => { e.preventDefault(); this.setZoom(Math.round(this.zoom) + (e.deltaY < 0 ? 1 : -1)); };
      this._onClick = (e) => {
        if (e.target && e.target.closest && e.target.closest('.nexo-map-controls,.nexo-map-marker,.nexo-map-popup')) return;
        const r = this.el.getBoundingClientRect();
        this._emit('click', { latlng: this.containerPointToLatLng(e.clientX - r.left, e.clientY - r.top) });
      };
      this.el.addEventListener('pointerdown', this._onDown);
      this.el.addEventListener('pointermove', this._onMove);
      this.el.addEventListener('pointerup', this._onUp);
      this.el.addEventListener('pointercancel', this._onUp);
      this.el.addEventListener('wheel', this._onWheel, { passive: false });
      this.el.addEventListener('click', this._onClick);
      if (typeof ResizeObserver === 'function') { this._ro = new ResizeObserver(() => this._render()); this._ro.observe(this.el); }
    }

    _toMapCoords(lat, lng, cs) {
      const target = this.tileConfig.coordSystem || 'wgs84', src = cs || target;
      if (src === target) return { lat, lng };
      return target === 'gcj02' ? wgs84ToGcj02(lat, lng) : gcj02ToWgs84(lat, lng);
    }

    latLngToContainerPoint(lat, lng, cs) {
      const w = this.el.clientWidth || 360, h = this.el.clientHeight || 360;
      const c = this._toMapCoords(lat, lng, cs), cp = project(this.center.lat, this.center.lng, this.zoom);
      const tp = project(c.lat, c.lng, this.zoom);
      return { x: tp.x - cp.x + w / 2, y: tp.y - cp.y + h / 2 };
    }

    containerPointToLatLng(x, y) {
      const w = this.el.clientWidth || 360, h = this.el.clientHeight || 360;
      const cp = project(this.center.lat, this.center.lng, this.zoom);
      return unproject(cp.x + (x - w / 2), cp.y + (y - h / 2), this.zoom);
    }

    setTileLayer(urlOrPreset, opts) {
      const preset = typeof urlOrPreset === 'string' && PRESETS[urlOrPreset] ? PRESETS[urlOrPreset] : null;
      this.tileConfig = Object.assign({ url: null, subdomains: ['a', 'b', 'c'], coordSystem: 'wgs84', attribution: '' }, preset || { url: urlOrPreset }, opts || {});
      this.tileErrors = 0; this.tileLoaded = 0; this.offlineFallback = !this.tileConfig.url;
      this.tileNodes.forEach((n) => n.remove()); this.tileNodes.clear();
      this._render();
      return this;
    }

    setView(center, zoom) {
      this.center = normLatLng(center);
      if (zoom != null) this.zoom = clamp(Number(zoom), this.minZoom, this.maxZoom);
      this._render(); this._emit('moveend', { center: this.getCenter(), zoom: this.zoom });
      return this;
    }
    panTo(c) { return this.setView(c, this.zoom); }
    setZoom(z) { this.zoom = clamp(Number(z), this.minZoom, this.maxZoom); this._render(); this._emit('zoomend', { zoom: this.zoom }); return this; }
    zoomIn() { return this.setZoom(Math.round(this.zoom) + 1); }
    zoomOut() { return this.setZoom(Math.round(this.zoom) - 1); }
    getCenter() { return { lat: this.center.lat, lng: this.center.lng }; }
    getZoom() { return this.zoom; }
    invalidateSize() { this._render(); return this; }

    getBounds() {
      const nw = this.containerPointToLatLng(0, 0), se = this.containerPointToLatLng(this.el.clientWidth || 360, this.el.clientHeight || 360);
      return { north: nw.lat, west: nw.lng, south: se.lat, east: se.lng };
    }

    fitBounds(points, pad) {
      if (!Array.isArray(points) || !points.length) return this;
      const p = Number(pad != null ? pad : 40), pts = points.map(normLatLng);
      let minLa = 90, maxLa = -90, minLn = 180, maxLn = -180;
      pts.forEach((q) => { minLa = Math.min(minLa, q.lat); maxLa = Math.max(maxLa, q.lat); minLn = Math.min(minLn, q.lng); maxLn = Math.max(maxLn, q.lng); });
      const w = Math.max(80, (this.el.clientWidth || 360) - p * 2), h = Math.max(80, (this.el.clientHeight || 360) - p * 2);
      let z = this.maxZoom;
      for (let k = this.maxZoom; k >= this.minZoom; k--) {
        const a = project(maxLa, minLn, k), b = project(minLa, maxLn, k);
        if (Math.abs(b.x - a.x) <= w && Math.abs(b.y - a.y) <= h) { z = k; break; }
      }
      return this.setView([(minLa + maxLa) / 2, (minLn + maxLn) / 2], z);
    }

    addMarker(ll, opts) { const m = new MarkerHandle(this, normLatLng(ll), opts || {}); this.markers.push(m); this.markerPane.appendChild(m.el); this._renderOverlays(); return m; }
    addCircle(ll, opts) { const c = new CircleHandle(this, normLatLng(ll), opts || {}); this.circles.push(c); this._renderOverlays(); return c; }
    addPolyline(pts, opts) { const p = new PolylineHandle(this, (pts || []).map(normLatLng), opts || {}); this.polylines.push(p); this._renderOverlays(); return p; }

    openPopup(ll, html, cs) {
      this.closePopup();
      const box = this._mkDiv('nexo-map-popup'), btn = document.createElement('button'), body = document.createElement('div');
      btn.type = 'button'; btn.className = 'nexo-map-popup-close'; btn.textContent = '×';
      btn.onclick = (e) => { e.stopPropagation(); this.closePopup(); };
      body.innerHTML = String(html == null ? '' : html);
      box.append(btn, body); this.popupPane.appendChild(box);
      this.activePopup = { latLng: normLatLng(ll), coordSystem: cs, el: box };
      this._renderOverlays();
      return this;
    }
    closePopup() { if (this.activePopup && this.activePopup.el) this.activePopup.el.remove(); this.activePopup = null; return this; }

    async locate(opts) {
      if (!global.nexo || !global.nexo.location || typeof global.nexo.location.get !== 'function') throw new Error('NEXO_LOCATION_UNAVAILABLE');
      const loc = await global.nexo.location.get(opts || {});
      const gcj = this.tileConfig.coordSystem === 'gcj02';
      const lat = gcj && Number.isFinite(loc.gcj02Lat) ? loc.gcj02Lat : loc.lat;
      const lng = gcj && Number.isFinite(loc.gcj02Lng) ? loc.gcj02Lng : loc.lng;
      this.setView([lat, lng], Math.max(this.zoom, 15));
      if (this._uDot) this._uDot.remove();
      if (this._uAcc) this._uAcc.remove();
      if (loc.accuracyMeters > 0) this._uAcc = this.addCircle([lat, lng], { radius: loc.accuracyMeters, color: '#2563eb', fillColor: '#3b82f6', fillOpacity: 0.16, weight: 1.5 });
      this._uDot = this.addMarker([lat, lng], { title: '当前位置', color: '#2563eb' });
      this._emit('locationfound', loc);
      return loc;
    }

    on(ev, fn) { if (typeof fn === 'function') (this.listeners[ev] = this.listeners[ev] || []).push(fn); return this; }
    off(ev, fn) { if (this.listeners[ev]) this.listeners[ev] = fn ? this.listeners[ev].filter((f) => f !== fn) : []; return this; }
    _emit(ev, detail) { (this.listeners[ev] || []).forEach((fn) => { try { fn(detail); } catch (_) {} }); }

    _tileUrl(x, y, z) {
      if (this.offlineFallback || !this.tileConfig.url) return makeOfflineTileDataUri(x, y, z);
      const subs = this.tileConfig.subdomains || [];
      const s = subs.length ? subs[Math.abs(x + y) % subs.length] : '';
      return this.tileConfig.url.replace('{s}', s).replace('{x}', String(x)).replace('{y}', String(y)).replace('{z}', String(z));
    }

    _render() {
      const w = this.el.clientWidth || 360, h = this.el.clientHeight || 360;
      const tz = clamp(Math.round(this.zoom), this.minZoom, this.maxZoom);
      const sc = Math.pow(2, this.zoom - tz), st = TILE_SIZE * sc, cp = project(this.center.lat, this.center.lng, tz);
      const hw = w / 2 / sc, hh = h / 2 / sc, maxI = Math.pow(2, tz);
      const minX = Math.floor((cp.x - hw) / TILE_SIZE) - 1, maxX = Math.floor((cp.x + hw) / TILE_SIZE) + 1;
      const minY = clamp(Math.floor((cp.y - hh) / TILE_SIZE) - 1, 0, maxI - 1);
      const maxY = clamp(Math.floor((cp.y + hh) / TILE_SIZE) + 1, 0, maxI - 1);
      const keep = new Set();
      for (let ty = minY; ty <= maxY; ty++) {
        for (let tx = minX; tx <= maxX; tx++) {
          const wx = ((tx % maxI) + maxI) % maxI, key = (this.offlineFallback ? 'off:' : 'on:') + tz + ':' + tx + ':' + ty;
          keep.add(key);
          let img = this.tileNodes.get(key);
          if (!img) {
            img = document.createElement('img');
            img.className = 'nexo-map-tile'; img.alt = ''; img.draggable = false; img.style.opacity = '0';
            img.onload = () => { img.style.opacity = '1'; this.tileLoaded++; };
            img.onerror = () => {
              this.tileErrors++;
              if (!this.offlineFallback && this.tileLoaded === 0 && this.tileErrors >= 3) {
                this.offlineFallback = true; this.tileNodes.forEach((n) => n.remove()); this.tileNodes.clear(); this._render();
              } else { img.src = makeOfflineTileDataUri(wx, ty, tz); img.style.opacity = '1'; }
            };
            img.src = this._tileUrl(wx, ty, tz);
            this.tileNodes.set(key, img); this.tilePane.appendChild(img);
          }
          const left = (tx * TILE_SIZE - cp.x) * sc + w / 2, top = (ty * TILE_SIZE - cp.y) * sc + h / 2;
          img.style.width = (st + 0.5) + 'px'; img.style.height = (st + 0.5) + 'px';
          img.style.transform = 'translate3d(' + left.toFixed(1) + 'px,' + top.toFixed(1) + 'px,0)';
        }
      }
      this.tileNodes.forEach((img, k) => { if (!keep.has(k)) { img.remove(); this.tileNodes.delete(k); } });
      this.attrEl.textContent = this.offlineFallback ? '离线坐标网格' : (this.tileConfig.attribution || '');
      this.statusEl.style.display = (this.offlineFallback && this.tileConfig.url) ? 'block' : 'none';
      if (this.offlineFallback && this.tileConfig.url) this.statusEl.textContent = '离线网格模式（开启网络权限后加载地图瓦片）';
      if (this.scaleEl) {
        const mpp = 156543.03392 * Math.cos(toRad(this.center.lat)) / Math.pow(2, this.zoom);
        let chosen = 10;
        for (const n of [10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000, 500000]) { if (n / mpp <= 100) chosen = n; }
        this.scaleEl.style.width = Math.max(36, Math.round(chosen / mpp)) + 'px';
        this.scaleEl.textContent = formatDistance(chosen);
      }
      this._renderOverlays();
    }

    _renderOverlays() {
      this.markers.forEach((m) => { const p = this.latLngToContainerPoint(m.latLng.lat, m.latLng.lng, m.opts.coordSystem); m.el.style.left = p.x.toFixed(1) + 'px'; m.el.style.top = p.y.toFixed(1) + 'px'; });
      if (this.activePopup) { const p = this.latLngToContainerPoint(this.activePopup.latLng.lat, this.activePopup.latLng.lng, this.activePopup.coordSystem); this.activePopup.el.style.left = p.x.toFixed(1) + 'px'; this.activePopup.el.style.top = p.y.toFixed(1) + 'px'; }
      const mpp = 156543.03392 * Math.cos(toRad(this.center.lat)) / Math.pow(2, this.zoom), frag = [];
      this.circles.forEach((c) => {
        const p = this.latLngToContainerPoint(c.latLng.lat, c.latLng.lng, c.opts.coordSystem), r = Math.max(2, (c.opts.radius || 50) / mpp);
        frag.push('<circle cx="' + p.x.toFixed(1) + '" cy="' + p.y.toFixed(1) + '" r="' + r.toFixed(1) + '" stroke="' + (c.opts.color || '#2563eb') + '" stroke-width="' + (c.opts.weight || 2) + '" fill="' + (c.opts.fillColor || c.opts.color || '#3b82f6') + '" fill-opacity="' + (c.opts.fillOpacity != null ? c.opts.fillOpacity : 0.2) + '"/>');
      });
      this.polylines.forEach((pl) => {
        if (pl.points.length < 2) return;
        const pts = pl.points.map((q) => { const pt = this.latLngToContainerPoint(q.lat, q.lng, pl.opts.coordSystem); return pt.x.toFixed(1) + ',' + pt.y.toFixed(1); }).join(' ');
        frag.push('<polyline points="' + pts + '" fill="none" stroke="' + (pl.opts.color || '#2563eb') + '" stroke-width="' + (pl.opts.weight || 3) + '" stroke-opacity="' + (pl.opts.opacity != null ? pl.opts.opacity : 0.9) + '" stroke-linecap="round" stroke-linejoin="round"' + (pl.opts.dashArray ? ' stroke-dasharray="' + pl.opts.dashArray + '"' : '') + '/>');
      });
      this.svgPane.innerHTML = frag.join('');
    }

    destroy() {
      ['pointerdown', 'pointermove', 'pointerup', 'pointercancel'].forEach((t, i) => this.el.removeEventListener(t, [this._onDown, this._onMove, this._onUp, this._onUp][i]));
      this.el.removeEventListener('wheel', this._onWheel);
      this.el.removeEventListener('click', this._onClick);
      if (this._ro) this._ro.disconnect();
      this.el.innerHTML = '';
    }
  }

  class MarkerHandle {
    constructor(map, latLng, opts) {
      this.map = map; this.latLng = latLng; this.opts = opts; this.popupHtml = opts.popup || null; this.listeners = Object.create(null);
      this.el = document.createElement('div'); this.el.className = 'nexo-map-marker';
      const pin = document.createElement('div'); pin.className = 'nexo-map-pin';
      if (opts.color) pin.style.background = opts.color;
      this.el.appendChild(pin);
      if (opts.title) { const lbl = document.createElement('div'); lbl.className = 'nexo-map-marker-label'; lbl.textContent = String(opts.title); this.el.appendChild(lbl); }
      this.el.addEventListener('click', (e) => {
        e.stopPropagation();
        if (this.popupHtml) this.openPopup();
        (this.listeners.click || []).forEach((fn) => { try { fn({ latlng: this.latLng, target: this }); } catch (_) {} });
      });
    }
    setLatLng(ll) { this.latLng = normLatLng(ll); this.map._renderOverlays(); return this; }
    getLatLng() { return { lat: this.latLng.lat, lng: this.latLng.lng }; }
    bindPopup(html) { this.popupHtml = html; return this; }
    openPopup() { if (this.popupHtml) this.map.openPopup(this.latLng, this.popupHtml, this.opts.coordSystem); return this; }
    on(ev, fn) { (this.listeners[ev] = this.listeners[ev] || []).push(fn); return this; }
    remove() { this.el.remove(); this.map.markers = this.map.markers.filter((x) => x !== this); return this; }
  }

  class CircleHandle {
    constructor(map, latLng, opts) { this.map = map; this.latLng = latLng; this.opts = opts; }
    setLatLng(ll) { this.latLng = normLatLng(ll); this.map._renderOverlays(); return this; }
    setRadius(r) { this.opts.radius = Number(r); this.map._renderOverlays(); return this; }
    remove() { this.map.circles = this.map.circles.filter((x) => x !== this); this.map._renderOverlays(); return this; }
  }

  class PolylineHandle {
    constructor(map, points, opts) { this.map = map; this.points = points; this.opts = opts; }
    setLatLngs(pts) { this.points = (pts || []).map(normLatLng); this.map._renderOverlays(); return this; }
    addLatLng(pt) { this.points.push(normLatLng(pt)); this.map._renderOverlays(); return this; }
    remove() { this.map.polylines = this.map.polylines.filter((x) => x !== this); this.map._renderOverlays(); return this; }
  }

  const NexoMap = {
    version: '1.0.0', PRESETS,
    create: (container, opts) => new NexoMapInstance(container, opts),
    wgs84ToGcj02, gcj02ToWgs84, haversineMeters, bearingDegrees, formatDistance
  };
  global.NexoMap = NexoMap;

  if (!global.L) {
    global.L = {
      map: (el, opts) => NexoMap.create(el, opts),
      latLng: (lat, lng) => ({ lat: Number(lat), lng: Number(lng) }),
      tileLayer: (url, opts) => ({ addTo: (map) => map.setTileLayer(url, opts) }),
      marker: (ll, opts) => {
        let popup = null;
        return {
          bindPopup(html) { popup = html; return this; },
          addTo(map) { const h = map.addMarker(ll, opts); if (popup) h.bindPopup(popup); return h; }
        };
      },
      circle: (ll, opts) => ({ addTo: (map) => map.addCircle(ll, opts) }),
      polyline: (pts, opts) => ({ addTo: (map) => map.addPolyline(pts, opts) }),
      util: { wgs84ToGcj02, gcj02ToWgs84, haversineMeters, bearingDegrees, formatDistance }
    };
  }
})(window);
