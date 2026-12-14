/* ============================================================
   SimWeaver Rift - kinematics strip (0.14.8).

   Four instruments for an object with an RPR Spatial, drawn from its dead-reckoned value
   (DRSpatial, pushed about once per second):
     HEADING   compass, north up: heading needle, course mark, turn trend (heading in 10 s)
     ROLL      the entity from behind against a level horizon, bank scale
     PITCH     the entity from the side, pitch scale, flight path (aircraft)
     SPEED     dial with its own range per kind of entity, ground speed mark; unit per kind
   The header says how fresh the picture is: the last update's age, extrapolating, or held
   at the server's 30 s limit. Between pushes the needles ease to the new value; a rotating
   dead-reckoning algorithm (DRM_RPW, RVW, RPB, RVB) is extrapolated with its angular velocity.

   var strip = new Rift.KinematicsStrip();  body.appendChild(strip.el);  strip.update(fullObject);
   Rift.KinematicsStrip.applies(fullObject)   true when the object has a dead-reckoned Spatial
   Rift.kinematics.rowChip(listObject)        the row's heading arrow and speed, or null

   Angles: heading degrees true; roll positive right side down; pitch positive nose up
   (local north-east-down, as Rift's decoder gives them).
   ============================================================ */

(function (window, document) {
	'use strict';

	var Rift = window.Rift;
	var el = Rift.ui.el;
	var SVG = 'http://www.w3.org/2000/svg';
	var R = Math.PI / 180;

	var UNITS = { 'kt': 1.943844, 'km/h': 3.6, 'm/s': 1 };
	var UNIT_ORDER = ['kt', 'km/h', 'm/s'];
	var NICE = [10, 20, 30, 40, 50, 60, 80, 100, 120, 150, 200, 250, 300, 400, 500, 600, 800, 1000, 1200, 1500, 2000, 3000, 5000, 8000];
	var ROTATING = { DRM_RPW: true, DRM_RVW: true, DRM_RPB: true, DRM_RVB: true };
	var KEY_UNIT = 'simweaver-rift-kin-unit.';
	var KEY_FOLD = 'simweaver-rift-kin-folded';
	var OLD = 12;   // s without an update before the header turns amber (HLA federates may send only on change)

	/* The kinds of entity: silhouette, horizon, pivot, default unit, speed range (m/s). */
	var KINDS = {
		air:   { name: 'air',   horizon: 90,  pivot: 90, unit: 'kt',   vmax: 205 },
		land:  { name: 'land',  horizon: 109, pivot: 96, unit: 'km/h', vmax: 27.7 },
		sea:   { name: 'sea',   horizon: 100, pivot: 98, unit: 'kt',   vmax: 20.5 },
		other: { name: 'other', horizon: 90,  pivot: 90, unit: 'm/s',  vmax: 25 }
	};

	var reduceMotion = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

	function store(key, value) {
		try {
			if (value === undefined) { return window.localStorage.getItem(key); }
			window.localStorage.setItem(key, value);
		} catch (e) { /* storage blocked: not remembered */ }
		return null;
	}

	/* ---------- reading the values ---------- */

	function attr(o, name) {
		var a = (o.attributes || []).filter(function (x) { return x.name === name; })[0];
		return a ? a.value : null;
	}

	function derived(node) {
		var m = {};
		((node && node.derived) || []).forEach(function (d) {
			if (typeof d.value === 'number') { m[d.name] = d.value; }
			else if (d.derived) { m[d.name] = derived(d); }
		});
		return m;
	}

	/** air, land, sea or other: from the entity type (kind 1 platform, its domain), else the class. */
	function kindOf(o) {
		var et = attr(o, 'EntityType');
		var t = et && /^\s*(\d+)\.(\d+)\./.exec(et.text || '');
		if (t) {
			if (t[1] === '1') { return t[2] === '1' ? 'land' : t[2] === '2' ? 'air' : t[2] === '3' ? 'sea' : 'other'; }
			return 'other';
		}
		var c = o.classnameq || o.classname || '';
		if (/\.Aircraft(\.|$)/.test(c)) { return 'air'; }
		if (/\.GroundVehicle(\.|$)/.test(c)) { return 'land'; }
		if (/\.SurfaceVessel(\.|$)/.test(c)) { return 'sea'; }
		return 'other';
	}

	function unitFor(kind) {
		var u = store(KEY_UNIT + kind);
		return UNITS[u] ? u : KINDS[kind].unit;
	}

	function norm360(a) { a %= 360; return a < 0 ? a + 360 : a; }
	function norm180(a) { a = norm360(a); return a > 180 ? a - 360 : a; }
	function sgn(v, d) { var s = v.toFixed(d); return (s.charAt(0) === '-' ? '' : '+') + (s === '-0.0' ? '0.0' : s); }
	function hdg3(v) { return ('00' + (Math.round(norm360(v)) % 360)).slice(-3); }
	function f1(v) { return Math.round(v * 10) / 10; }

	/* ---------- drawing ---------- */

	function svg(tag, attrs, kids) {
		var n = document.createElementNS(SVG, tag);
		Object.keys(attrs || {}).forEach(function (k) { n.setAttribute(k, attrs[k]); });
		(kids || []).forEach(function (k) { if (k) { n.appendChild(k); } });
		return n;
	}

	function pt(a, r) { return [90 + r * Math.sin(a * R), 90 - r * Math.cos(a * R)]; }

	function ticks(angles, r0, r1) {
		return angles.map(function (a) {
			var p = pt(a, r0), q = pt(a, r1);
			return 'M' + f1(p[0]) + ' ' + f1(p[1]) + 'L' + f1(q[0]) + ' ' + f1(q[1]);
		}).join('');
	}

	function arc(a0, a1, r) {
		if (Math.abs(a1 - a0) < 0.1) { return ''; }
		var p = pt(a0, r), q = pt(a1, r);
		return 'M' + f1(p[0]) + ' ' + f1(p[1]) + 'A' + r + ' ' + r + ' 0 ' + (Math.abs(a1 - a0) > 180 ? 1 : 0) + ' '
			+ (a1 > a0 ? 1 : 0) + ' ' + f1(q[0]) + ' ' + f1(q[1]);
	}

	function text(x, y, s, cls) {
		var t = svg('text', { x: x, y: y, 'class': cls || 'kin-lbl' });
		t.textContent = s;
		return t;
	}

	var SILHOUETTES = {
		behind: {
			air: '<path d="M30 92L84 86.5L96 86.5L150 92L150 95L96 91.5L84 91.5L30 95Z"/><circle cx="90" cy="89" r="8"/>'
				+ '<path d="M88.6 82L91.4 82L91 61L89 61Z"/><rect x="71" y="78" width="38" height="2.6"/>'
				+ '<circle class="kin-cut" cx="90" cy="89" r="3.2"/>',
			land: '<rect class="kin-dim" x="44" y="95" width="18" height="14" rx="3"/><rect class="kin-dim" x="118" y="95" width="18" height="14" rx="3"/>'
				+ '<rect x="46" y="70" width="88" height="29" rx="4"/><rect class="kin-cut" x="58" y="76" width="64" height="8" rx="1"/>',
			sea: '<path d="M54 90L126 90L117 112L63 112Z"/><rect x="73" y="72" width="34" height="18"/>'
				+ '<rect x="88.5" y="50" width="3" height="22"/><rect x="79" y="57" width="22" height="2"/>',
			other: '<rect x="40" y="88" width="100" height="4"/><rect x="88" y="66" width="4" height="24"/>'
		},
		side: {
			air: '<path d="M38 90Q38 84.5 50 84.5L126 84.5Q145 85.5 152 90Q145 94.5 126 95.5L50 95.5Q39 95.5 38 90Z"/>'
				+ '<path d="M42 85L56 85L50 64L41 64Z"/><path class="kin-canopy" d="M118 84.8Q127 77 138 85Z"/>'
				+ '<path class="kin-dim" d="M80 92L112 92L104 96L86 96Z"/>',
			land: '<path d="M38 97L148 97L148 86L136 72L42 72L38 77Z"/><path class="kin-canopy" d="M121 75L134 75L144 86L121 86Z"/>'
				+ '<circle class="kin-dim" cx="58" cy="99" r="9"/><circle class="kin-dim" cx="84" cy="99" r="9"/><circle class="kin-dim" cx="128" cy="99" r="9"/>',
			sea: '<path d="M26 88L158 86L144 110L36 110Z"/><rect x="68" y="72" width="42" height="16"/><rect x="96" y="65" width="16" height="8"/>'
				+ '<rect x="58" y="75" width="8" height="13"/><rect x="82" y="48" width="3" height="24"/>',
			other: '<rect x="40" y="88" width="96" height="4"/><path d="M150 90L134 82L134 98Z"/>'
		}
	};

	var clipSeq = 0;

	/** The background, horizon and silhouette group of the two attitude views. */
	function attitudeView(view, label) {
		var id = 'kin-clip-' + (++clipSeq);
		var g = svg('g', { 'class': 'kin-body' });
		var ground = svg('rect', { x: 0, y: 90, width: 180, height: 180, 'class': 'kin-ground' });
		var line = svg('line', { x1: 0, y1: 90, x2: 180, y2: 90, 'class': 'kin-horizon' });
		var water = svg('rect', { x: 0, y: 90, width: 180, height: 180, 'class': 'kin-water' });
		var root = svg('svg', { viewBox: '0 0 180 180', role: 'img', 'aria-label': label, 'class': 'kin-dial' }, [
			svg('defs', null, [svg('clipPath', { id: id }, [svg('circle', { cx: 90, cy: 90, r: 84 })])]),
			svg('g', { 'clip-path': 'url(#' + id + ')' }, [
				svg('rect', { x: 0, y: 0, width: 180, height: 180, 'class': 'kin-sky' }), ground, line, g, water
			]),
			svg('circle', { cx: 90, cy: 90, r: 84, 'class': 'kin-rim' })
		]);
		return { svg: root, body: g, ground: ground, line: line, water: water, view: view, kind: null };
	}

	function setKind(v, kind) {
		if (v.kind === kind) { return; }
		v.kind = kind;
		var k = KINDS[kind];
		v.body.innerHTML = SILHOUETTES[v.view][kind];
		[v.ground, v.water].forEach(function (r) { r.setAttribute('y', k.horizon); });
		v.line.setAttribute('y1', k.horizon);
		v.line.setAttribute('y2', k.horizon);
		v.water.style.display = kind === 'sea' ? '' : 'none';
		v.ground.setAttribute('class', 'kin-ground' + (kind === 'sea' ? ' kin-sea' : ''));
	}

	/* ---------- the strip ---------- */

	function KinematicsStrip() {
		var self = this;
		this.kind = null;
		this.unit = null;
		this.target = null;       // the last push: values, rates, time
		this.shown = null;        // what the needles show now
		this.history = [];        // [time, heading] when the heading changed (turn rate without angular velocity)
		this.raf = 0;
		this.drawn = {};
		this.build();
		this.frame = function (t) { self.step(t); };
	}

	KinematicsStrip.prototype.build = function () {
		var self = this;
		var folded = store(KEY_FOLD) === '1';
		this.statusText = el('span.kin-status-text', { text: '—' });
		this.status = el('span.kin-status', null, [el('span.kin-lamp', { 'aria-hidden': 'true' }), this.statusText]);
		this.algText = el('span.kin-alg', { text: '' });
		this.foldBtn = el('button.kin-fold', {
			type: 'button', 'aria-expanded': folded ? 'false' : 'true', title: 'Fold or unfold the instruments (remembered)',
			on: { click: function () { self.setFolded(!self.el.classList.contains('folded')); } }
		}, folded ? '▸' : '▾');
		var head = el('div.kin-head', null, [
			this.foldBtn, el('span.kin-idx', { text: 'DR' }), el('span.kin-title', { text: 'Kinematics' }), this.algText, this.status
		]);

		// heading
		var cMinor = [], cTen = [], cMajor = [];
		for (var i = 0; i < 72; i++) { (i % 6 === 0 ? cMajor : i % 2 === 0 ? cTen : cMinor).push(i * 5); }
		this.turnArc = svg('path', { 'class': 'kin-trend', d: '' });
		this.crsMark = svg('g', null, [svg('path', { d: 'M90 20L85 10L95 10Z', 'class': 'kin-mark' })]);
		this.hdgNeedle = svg('g', null, [
			svg('path', { d: 'M86 90L90 146L94 90Z', 'class': 'kin-tail' }),
			svg('path', { d: 'M90 26L95.5 90L84.5 90Z', 'class': 'kin-needle' })
		]);
		var labels = [[0, 'N', 'kin-lbl kin-north'], [30, '3'], [60, '6'], [90, 'E', 'kin-lbl kin-cardinal'], [120, '12'], [150, '15'],
			[180, 'S', 'kin-lbl kin-cardinal'], [210, '21'], [240, '24'], [270, 'W', 'kin-lbl kin-cardinal'], [300, '30'], [330, '33']];
		this.hdgSvg = svg('svg', { viewBox: '0 0 180 180', role: 'img', 'aria-label': 'Heading', 'class': 'kin-dial' }, [
			svg('circle', { cx: 90, cy: 90, r: 84, 'class': 'kin-face' }),
			svg('path', { d: ticks(cMinor, 84, 80), 'class': 'kin-tick' }),
			svg('path', { d: ticks(cTen, 84, 77), 'class': 'kin-tick' }),
			svg('path', { d: ticks(cMajor, 84, 73), 'class': 'kin-tick kin-major' }),
			svg('g', null, labels.map(function (l) { var p = pt(l[0], 54); return text(f1(p[0]), f1(p[1]), l[1], l[2]); })),
			this.turnArc, this.crsMark, this.hdgNeedle,
			svg('circle', { cx: 90, cy: 90, r: 5, 'class': 'kin-hub' })
		]);

		// roll, from behind
		this.rollView = attitudeView('behind', 'Roll');
		this.rollPointer = svg('g', null, [svg('path', { d: 'M90 16L85 25L95 25Z', 'class': 'kin-needle' })]);
		this.rollView.svg.appendChild(svg('path', { d: ticks([-60, -30, 0, 30, 60], 84, 74) + ticks([-45, -20, -10, 10, 20, 45], 84, 79), 'class': 'kin-tick kin-major' }));
		this.rollView.svg.appendChild(svg('g', null, [[-30, '30'], [30, '30'], [-60, '60'], [60, '60']].map(function (l) {
			var p = pt(l[0], 63); return text(f1(p[0]), f1(p[1]), l[1], 'kin-lbl kin-small');
		})));
		this.rollView.svg.appendChild(this.rollPointer);

		// pitch, from the side (angles from the right horizontal, up positive)
		this.pitchView = attitudeView('side', 'Pitch');
		this.fpa = svg('g', null, [
			svg('line', { x1: 96, y1: 90, x2: 150, y2: 90, 'class': 'kin-path' }),
			svg('circle', { cx: 154, cy: 90, r: 4, 'class': 'kin-mark' })
		]);
		this.pitchView.svg.firstChild.nextSibling.appendChild(this.fpa);   // inside the clip
		this.pitchPointer = svg('g', null, [svg('path', { d: 'M164 90L155 85L155 95Z', 'class': 'kin-needle' })]);
		this.pitchView.svg.appendChild(svg('path', { d: ticks([30, 60, 90, 120, 150], 84, 74) + ticks([45, 70, 80, 100, 110, 135], 84, 79), 'class': 'kin-tick kin-major' }));
		this.pitchView.svg.appendChild(svg('g', null, [[60, '30'], [30, '60'], [120, '30'], [150, '60']].map(function (l) {
			var p = pt(l[0], 63); return text(f1(p[0]), f1(p[1]), l[1], 'kin-lbl kin-small');
		})));
		this.pitchView.svg.appendChild(this.pitchPointer);

		// speed
		var sMinor = [], sMajor = [];
		for (i = 0; i <= 20; i++) { (i % 4 === 0 ? sMajor : sMinor).push(-120 + 12 * i); }
		this.spdArc = svg('path', { 'class': 'kin-spd-arc', d: '' });
		this.spdLabels = [];
		for (i = 0; i < 6; i++) { var p = pt(-120 + 48 * i, 57); this.spdLabels.push(text(f1(p[0]), f1(p[1]), '', 'kin-lbl')); }
		this.gsMark = svg('g', null, [svg('path', { d: 'M90 3L85 12L95 12Z', 'class': 'kin-mark' })]);
		this.spdNeedle = svg('g', null, [svg('path', { d: 'M90 22L93.5 90L86.5 90Z', 'class': 'kin-needle' })]);
		this.spdDigits = text(90, 128, '', 'kin-digits');
		this.spdUnit = text(90, 149, '', 'kin-lbl kin-unit');
		this.spdSvg = svg('svg', { viewBox: '0 0 180 180', role: 'img', 'aria-label': 'Speed', 'class': 'kin-dial' }, [
			svg('circle', { cx: 90, cy: 90, r: 84, 'class': 'kin-face' }),
			svg('path', { d: arc(-120, 120, 68), 'class': 'kin-spd-track' }), this.spdArc,
			svg('path', { d: ticks(sMinor, 84, 79), 'class': 'kin-tick' }),
			svg('path', { d: ticks(sMajor, 84, 73), 'class': 'kin-tick kin-major' }),
			svg('g', null, this.spdLabels), this.gsMark, this.spdNeedle,
			svg('circle', { cx: 90, cy: 90, r: 5, 'class': 'kin-hub' }), this.spdDigits, this.spdUnit
		]);
		this.unitBtn = el('button.kin-unit', {
			type: 'button', title: 'Speed unit: click for the next (remembered per kind of entity)',
			on: { click: function () { self.nextUnit(); } }
		}, '');

		function tile(title, right, dial) {
			var big = el('div.kin-big'), sub = el('div.kin-sub');
			return { el: el('div.kin-tile', null, [el('div.kin-tile-head', null, [el('span', { text: title }), right]), dial, big, sub]), big: big, sub: sub };
		}
		this.tHdg = tile('Heading', el('span', { text: 'true' }), this.hdgSvg);
		this.tRoll = tile('Roll', el('span', { text: 'behind' }), this.rollView.svg);
		this.tPitch = tile('Pitch', el('span', { text: 'side' }), this.pitchView.svg);
		this.tSpd = tile('Speed', this.unitBtn, this.spdSvg);
		this.grid = el('div.kin-grid', null, [this.tHdg.el, this.tRoll.el, this.tPitch.el, this.tSpd.el]);
		this.el = el('section.kin' + (folded ? '.folded' : ''), { 'aria-label': 'Kinematics, dead reckoned' }, [head, this.grid]);
	};

	KinematicsStrip.prototype.setFolded = function (folded) {
		this.el.classList.toggle('folded', folded);
		this.foldBtn.textContent = folded ? '▸' : '▾';
		this.foldBtn.setAttribute('aria-expanded', folded ? 'false' : 'true');
		store(KEY_FOLD, folded ? '1' : '0');
		if (!folded) { this.drawn = {}; this.start(); }
	};

	KinematicsStrip.prototype.nextUnit = function () {
		this.unit = UNIT_ORDER[(UNIT_ORDER.indexOf(this.unit) + 1) % UNIT_ORDER.length];
		store(KEY_UNIT + this.kind, this.unit);
		this.drawn = {};
		this.start();
	};

	/** True when the object's full view has a dead-reckoned Spatial (or a decoded Spatial with a heading). */
	KinematicsStrip.applies = function (o) {
		var d = derived(attr(o, 'DRSpatial') || attr(o, 'Spatial'));
		return typeof d.Heading === 'number';
	};

	/**
	 * New values: the object's full view (after a push of DRSpatial, a Spatial update or a
	 * new full view).
	 */
	KinematicsStrip.prototype.update = function (o) {
		var node = attr(o, 'DRSpatial'), live = !!node;
		node = node || attr(o, 'Spatial');
		var d = derived(node);
		if (typeof d.Heading !== 'number') { return; }
		var kind = kindOf(o);
		if (kind !== this.kind) {
			this.kind = kind;
			this.unit = unitFor(kind);
			setKind(this.rollView, kind);
			setKind(this.pitchView, kind);
			this.drawn = {};
		}
		var now = performance.now();
		var alg = String((node && node.text) || '').split(' ')[0];
		var moving = typeof d.Speed === 'number';
		var t = {
			at: now, alg: alg, live: live, removed: o.state === 'removed',
			held: ((node && node.warnings) || []).some(function (w) { return /capped/.test(w); }),
			age: typeof d.Age === 'number' ? d.Age : null,
			hdg: d.Heading, roll: d.Roll || 0, pitch: d.Pitch || 0,
			moving: moving, speed: moving ? d.Speed : 0, gs: d.GroundSpeed, crs: d.Course,
			vs: d.VerticalSpeed, hdgRate: null, rollRate: null, pitchRate: null
		};
		// Euler angle rates from the body angular velocity (rotating algorithms)
		var w = d.AngularVelocityDeg;
		if (ROTATING[alg] && w && typeof w.X === 'number') {
			var ph = t.roll * R, th = t.pitch * R, c = Math.cos(th);
			if (Math.abs(c) > 0.05) {
				t.hdgRate = (w.Y * Math.sin(ph) + w.Z * Math.cos(ph)) / c;
				t.rollRate = w.X + (w.Y * Math.sin(ph) + w.Z * Math.cos(ph)) * Math.tan(th);
			}
			t.pitchRate = w.Y * Math.cos(ph) - w.Z * Math.sin(ph);
		} else {
			// heading rate from the heading's changes between updates (a non-rotating algorithm keeps it fixed in between)
			var h = this.history, last = h[h.length - 1];
			if (!last || Math.abs(norm180(t.hdg - last[1])) > 0.05) { h.push([now, t.hdg]); if (h.length > 3) { h.shift(); } }
			if (h.length >= 2 && now - h[h.length - 1][0] < 10000) {
				var a = h[h.length - 2], b = h[h.length - 1];
				var dt = (b[0] - a[0]) / 1000;
				if (dt > 0.2 && dt < 15) { t.hdgRate = norm180(b[1] - a[1]) / dt; }
			}
		}
		this.target = t;
		if (!this.shown || reduceMotion) { this.shown = this.goal(now); }
		this.start();
	};

	/** Where the needles should be at time now: the push, extrapolated with its rates for at most 1.5 s. */
	KinematicsStrip.prototype.goal = function (now) {
		var t = this.target;
		var dt = (t.held || t.removed || !ROTATING[t.alg]) ? 0 : Math.min(1.5, (now - t.at) / 1000);
		return {
			hdg: t.hdg + (t.hdgRate || 0) * dt,
			roll: t.roll + (t.rollRate || 0) * dt,
			pitch: Math.max(-90, Math.min(90, t.pitch + (t.pitchRate || 0) * dt)),
			speed: t.speed, gs: typeof t.gs === 'number' ? t.gs : t.speed,
			crs: typeof t.crs === 'number' ? t.crs + (t.hdgRate || 0) * dt : null
		};
	};

	KinematicsStrip.prototype.start = function () {
		if (!this.raf) { this.raf = window.requestAnimationFrame(this.frame); }
	};

	KinematicsStrip.prototype.step = function (now) {
		this.raf = 0;
		if (!this.el.isConnected || !this.target) { return; }          // the object was closed: stop
		if (this.el.classList.contains('folded') || document.hidden) { return; }   // update() or unfolding restarts it
		var g = this.goal(now), s = this.shown;
		var k = reduceMotion ? 1 : 1 - Math.exp(-(Math.min(100, now - (this.lastFrame || now)) || 16) / 180);
		this.lastFrame = now;
		s.hdg += norm180(g.hdg - s.hdg) * k;
		s.roll += norm180(g.roll - s.roll) * k;
		s.pitch += (g.pitch - s.pitch) * k;
		s.speed += (g.speed - s.speed) * k;
		s.gs += (g.gs - s.gs) * k;
		s.crs = g.crs === null ? null : (s.crs === null ? g.crs : s.crs + norm180(g.crs - s.crs) * k);
		this.draw(s, now);
		var settled = Math.abs(norm180(g.hdg - s.hdg)) < 0.02 && Math.abs(norm180(g.roll - s.roll)) < 0.02
			&& Math.abs(g.pitch - s.pitch) < 0.02 && Math.abs(g.speed - s.speed) < 0.005;
		var extrapolating = ROTATING[this.target.alg] && !this.target.held && (now - this.target.at) < 1500;
		if (!settled || extrapolating || this.target.age !== null) {
			// keep going while moving; otherwise only the age text changes: a few frames a second are enough
			if (settled && !extrapolating) { var self = this; setTimeout(function () { self.start(); }, 250); }
			else { this.start(); }
		}
	};

	/** Sets an attribute or text only when it changed (the strip redraws up to 60 times a second). */
	KinematicsStrip.prototype.put = function (key, node, attrName, value) {
		if (this.drawn[key] === value) { return; }
		this.drawn[key] = value;
		if (attrName) { node.setAttribute(attrName, value); } else { node.textContent = value; }
	};

	KinematicsStrip.prototype.draw = function (s, now) {
		var t = this.target, K = KINDS[this.kind];
		var age = t.age === null ? null : t.age + (t.held ? 0 : (now - t.at) / 1000);

		// header: green while updates come (or the entity does not move), amber when the picture is an
		// extrapolation of an update more than OLD s old, red when the server holds it (30 s) or it was removed
		var still = !t.moving || t.speed < 0.1;
		var ago = age === null ? '' : age < 60 ? age.toFixed(1) + ' S' : Math.floor(age / 60) + ' MIN';
		var state = t.removed ? 'removed' : !t.live ? 'ok' : still ? 'still' : t.held ? 'held' : (age !== null && age > OLD) ? 'old' : 'ok';
		var words = t.removed ? 'REMOVED \u00b7 LAST KNOWN'
			: !t.live ? 'AS LAST RECEIVED'
			: still ? 'NOT MOVING' + (age !== null ? ' \u00b7 LAST UPDATE ' + ago + ' AGO' : '')
			: t.held ? 'NO UPDATE ' + ago + ' \u00b7 HELD AT THE 30 S LIMIT'
			: age === null ? 'DEAD RECKONED TO NOW'
			: age > OLD ? 'NO UPDATE ' + ago + ' \u00b7 EXTRAPOLATING'
			: 'LAST UPDATE ' + ago + ' AGO';
		this.put('status', this.statusText, null, words);
		this.put('state', this.el, 'data-state', state);
		this.put('alg', this.algText, null, t.alg);

		// heading
		var hdg = norm360(s.hdg);
		this.put('hdgN', this.hdgNeedle, 'transform', 'rotate(' + f1(hdg) + ' 90 90)');
		var showCrs = t.moving && s.crs !== null && t.speed > 0.5;
		this.put('crsV', this.crsMark, 'display', showCrs ? 'inline' : 'none');
		if (showCrs) { this.put('crs', this.crsMark, 'transform', 'rotate(' + f1(norm360(s.crs)) + ' 90 90)'); }
		// a turn rate taken from earlier updates says nothing once they stop: dead reckoning does not turn
		var rate = ROTATING[t.alg] || age === null || age <= OLD ? t.hdgRate : null;
		if (t.removed || t.held) { rate = null; }
		this.put('trend', this.turnArc, 'd', rate !== null && Math.abs(rate) > 0.05 ? arc(hdg, hdg + Math.max(-120, Math.min(120, rate * 10)), 66) : '');
		this.put('hdgBig', this.tHdg.big, null, hdg3(hdg) + '°');
		this.put('hdgSub', this.tHdg.sub, null, (showCrs ? 'CRS ' + hdg3(s.crs) + '°' : '')
			+ (rate !== null ? (showCrs ? ' · ' : '') + 'TURN ' + sgn(rate, 1) + '°/s' : '') || ' ');
		this.put('hdgAria', this.hdgSvg, 'aria-label', 'Heading ' + Math.round(hdg) + ' degrees');

		// roll
		var roll = norm180(s.roll);
		this.put('roll', this.rollView.body, 'transform', 'rotate(' + f1(roll) + ' 90 ' + K.pivot + ')');
		this.put('rollP', this.rollPointer, 'transform', 'rotate(' + f1(roll) + ' 90 90)');
		var rollWord = Math.abs(roll) < 1 ? 'level' : roll > 0 ? 'right side down' : 'left side down';
		this.put('rollBig', this.tRoll.big, null, 'R ' + sgn(roll, 1) + '°');
		this.put('rollSub', this.tRoll.sub, null, rollWord + (t.rollRate !== null ? ' · ' + sgn(t.rollRate, 1) + '°/s' : ''));
		this.put('rollAria', this.rollView.svg, 'aria-label', 'Roll ' + roll.toFixed(1) + ' degrees, ' + rollWord);

		// pitch
		this.put('pitch', this.pitchView.body, 'transform', 'rotate(' + f1(-s.pitch) + ' 90 ' + K.pivot + ')');
		this.put('pitchP', this.pitchPointer, 'transform', 'rotate(' + f1(-s.pitch) + ' 90 90)');
		var gs = typeof t.gs === 'number' ? t.gs : null, vs = typeof t.vs === 'number' ? t.vs : null;
		var showPath = this.kind === 'air' && t.moving && gs !== null && vs !== null && t.speed > 1;
		var path = showPath ? Math.atan2(vs, Math.max(0.01, gs)) / R : 0;
		this.put('fpaV', this.fpa, 'display', showPath ? 'inline' : 'none');
		if (showPath) { this.put('fpa', this.fpa, 'transform', 'rotate(' + f1(-path) + ' 90 90)'); }
		this.put('pitchBig', this.tPitch.big, null, 'P ' + sgn(s.pitch, 1) + '°');
		this.put('pitchSub', this.tPitch.sub, null, (showPath ? 'PATH ' + sgn(path, 1) + '° · ' : '')
			+ (vs !== null ? 'VS ' + sgn(vs, 1) + ' m/s' : ' '));
		this.put('pitchAria', this.pitchView.svg, 'aria-label', 'Pitch ' + s.pitch.toFixed(1) + ' degrees, nose ' + (s.pitch >= 0 ? 'up' : 'down'));

		// speed
		var unit = this.unit, uf = UNITS[unit];
		this.put('unitBtn', this.unitBtn, null, unit + ' ↻');
		this.put('unit', this.spdUnit, null, unit.toUpperCase());
		this.put('spdV', this.tSpd.el, 'data-static', t.moving ? 'no' : 'yes');
		if (!t.moving) {
			this.put('spdBig', this.tSpd.big, null, 'STATIC');
			this.put('spdSub', this.tSpd.sub, null, 'no velocity (' + t.alg + ')');
			this.put('digits', this.spdDigits, null, '—');
			this.put('spdArc', this.spdArc, 'd', '');
			this.put('needle', this.spdNeedle, 'transform', 'rotate(-120 90 90)');
			this.put('gsV', this.gsMark, 'display', 'none');
			this.put('spdAria', this.spdSvg, 'aria-label', 'Static: no velocity');
			for (var j = 0; j < 6; j++) { this.put('sl' + j, this.spdLabels[j], null, ''); }
			return;
		}
		var need = Math.max(K.vmax * uf, (Math.max(s.speed, t.speed) / 0.92) * uf), max = NICE[NICE.length - 1];
		for (var i = 0; i < NICE.length; i++) { if (NICE[i] >= need) { max = NICE[i]; break; } }
		for (i = 0; i < 6; i++) {
			var v = max * i / 5;
			this.put('sl' + i, this.spdLabels[i], null, v >= 1000 ? (v / 1000) + 'k' : String(Math.round(v)));
		}
		var ang = function (x) { return -120 + 240 * Math.min(1, Math.max(0, x * uf / max)); };
		var shown = function (x) { return (x * uf).toFixed(unit === 'm/s' ? 1 : 0); };
		this.put('spdArc', this.spdArc, 'd', arc(-120, ang(s.speed), 68));
		this.put('needle', this.spdNeedle, 'transform', 'rotate(' + f1(ang(s.speed)) + ' 90 90)');
		var showGs = Math.abs(s.gs - s.speed) * uf > max / 200;
		this.put('gsV', this.gsMark, 'display', showGs ? 'inline' : 'none');
		if (showGs) { this.put('gs', this.gsMark, 'transform', 'rotate(' + f1(ang(s.gs)) + ' 90 90)'); }
		this.put('digits', this.spdDigits, null, shown(s.speed));
		this.put('spdBig', this.tSpd.big, null, shown(s.speed) + ' ' + unit);
		this.put('spdSub', this.tSpd.sub, null, 'GROUND ' + shown(s.gs) + ' · ' + s.speed.toFixed(1) + ' m/s');
		this.put('spdAria', this.spdSvg, 'aria-label', 'Speed ' + shown(s.speed) + ' ' + unit);
	};

	/* ---------- the row's chip ---------- */

	/** A heading arrow and the speed for a list row (its motion summary), or null. */
	function rowChip(o) {
		var m = o.motion;
		if (!m || typeof m.heading !== 'number') { return null; }
		var kind = kindOf(o), unit = unitFor(kind);
		var arrow = svg('svg', { width: 12, height: 12, viewBox: '0 0 14 14', 'aria-hidden': 'true', 'class': 'kin-arrow' }, [
			svg('path', { d: 'M7 1L11 12L7 9.5L3 12Z', transform: 'rotate(' + m.heading + ' 7 7)' })
		]);
		var speed = typeof m.speed === 'number' ? ' · ' + (m.speed * UNITS[unit]).toFixed(unit === 'm/s' ? 1 : 0) + ' ' + unit : '';
		var words = hdg3(m.heading) + '°' + speed;
		return el('span.obj-motion', { title: 'Heading and speed at the last update' }, [arrow, el('span', { text: words })]);
	}

	Rift.KinematicsStrip = KinematicsStrip;
	Rift.kinematics = { rowChip: rowChip, kindOf: kindOf };
})(window, document);
