import bridge from '../../common/bridge.js';

function colorForLevel(lvl) {
    if (lvl === 2) {
        return 0xF87171;
    }
    if (lvl === 1) {
        return 0xFBBF24;
    }
    return 0x34D399;
}

function mapTrend(tr) {
    if (!tr) {
        return '->';
    }
    if (tr === '\u2191' || tr === '\u21c8') {
        return '^';
    }
    if (tr === '\u2197') {
        return '/';
    }
    if (tr === '\u2192') {
        return '->';
    }
    if (tr === '\u2198') {
        return '\\';
    }
    if (tr === '\u2193' || tr === '\u21ca') {
        return 'v';
    }
    return String(tr);
}

var LAST_FILE = 'internal://app/last_libre.json';

function loadSaved(done) {
    try {
        var file = requireModule('@system.file');
        if (file && file.readText) {
            file.readText({
                uri: LAST_FILE,
                success: function (res) {
                    var txt = res && res.text ? res.text : '';
                    if (txt) {
                        try { done(JSON.parse(txt)); } catch (e) {}
                    }
                }
            });
        }
    } catch (e) {}
}

function saveLast(m) {
    try {
        var file = requireModule('@system.file');
        if (file && file.writeText) {
            file.writeText({ uri: LAST_FILE, text: JSON.stringify(m) });
        }
    } catch (e) {}
}

function barColor(val, low, high) {
    if (val < 60 || val > 240) { return 0xF87171; }
    if (val < low || val > high) { return 0xFBBF24; }
    return 0x34D399;
}

function applyBars(vm, bars, low, high) {
    var i;
    var val;
    var clamped;
    var h;
    var col;
    var srcIdx;
    var len = bars ? bars.length : 0;

    // Page 1: 5 summary bars
    for (i = 0; i < 5; i++) {
        if (len > 5) {
            srcIdx = Math.round((i * (len - 1)) / 4);
        } else {
            srcIdx = i;
        }
        val = (bars && srcIdx < len) ? parseInt(bars[srcIdx], 10) : 0;
        if (!val || val <= 0) {
            h = 8;
            col = 0x374151;
        } else {
            clamped = val < 20 ? 20 : (val > 200 ? 200 : val);
            h = Math.round((clamped / 200) * 120);
            if (h < 8) { h = 8; }
            col = barColor(val, low, high);
        }
        vm['b' + i + 'h'] = h;
        vm['b' + i + 'c'] = col;
    }

    // Page 2: 12-point 3h curve
    var startIdx = len > 12 ? (len - 12) : 0;
    for (i = 0; i < 12; i++) {
        srcIdx = startIdx + i;
        val = (bars && srcIdx < len) ? parseInt(bars[srcIdx], 10) : 0;
        if (!val || val <= 0) {
            h = 10;
            col = 0x374151;
        } else {
            clamped = val < 40 ? 40 : (val > 260 ? 260 : val);
            h = Math.round(((clamped - 30) / 230) * 196);
            if (h < 10) { h = 10; }
            col = barColor(val, low, high);
        }
        vm['c' + i + 'h'] = h;
        vm['c' + i + 'c'] = col;
    }
}

export default {
    data: {
        view: 'main',
        syncText: 'Sync...',
        bgVal: '--',
        bgTrend: '->',
        bgDelta: '--',
        bgAge: '--',
        bgColor: 0x9CA3AF,
        b0h: 20, b0c: 0x374151,
        b1h: 20, b1c: 0x374151,
        b2h: 20, b2c: 0x374151,
        b3h: 20, b3c: 0x374151,
        b4h: 20, b4c: 0x374151,
        c0h: 16, c0c: 0x374151,
        c1h: 16, c1c: 0x374151,
        c2h: 16, c2c: 0x374151,
        c3h: 16, c3c: 0x374151,
        c4h: 16, c4c: 0x374151,
        c5h: 16, c5c: 0x374151,
        c6h: 16, c6c: 0x374151,
        c7h: 16, c7c: 0x374151,
        c8h: 16, c8c: 0x374151,
        c9h: 16, c9c: 0x374151,
        c10h: 16, c10c: 0x374151,
        c11h: 16, c11c: 0x374151
    },
    onInit() {
        var that = this;
        loadSaved(function (cached) {
            if (cached && cached.t === 'd') {
                that.applyPayload(cached, true);
            }
        });
        bridge.listen(function (msg) {
            if (msg.t === 'd') {
                that.applyPayload(msg, false);
            }
        });
        bridge.start(function (problem) {
            if (problem) {
                that.syncText = problem;
            } else {
                // Libre opened -> sync immediately
                that.sendSync(1);
            }
        });
    },
    onDestroy() {
        bridge.listen(null);
    },
    applyPayload(m, fromCache) {
        if (!fromCache) {
            saveLast(m);
        }
        if (m.bg !== undefined && m.bg !== null && m.bg > 0) {
            this.bgVal = String(m.bg);
            this.bgTrend = mapTrend(m.tr);
            this.bgDelta = m.dt || '--';
            this.bgAge = m.age || '';
            this.bgColor = colorForLevel(m.lvl || 0);
        }
        var lo = 70;
        var hi = 180;
        if (m.rng) {
            var parts = String(m.rng).split('-');
            if (parts.length === 2) {
                lo = parseInt(parts[0], 10) || 70;
                hi = parseInt(parts[1], 10) || 180;
            }
        }
        applyBars(this, m.bars, lo, hi);
        this.syncText = (fromCache ? 'Cache ' : 'Sync ') + (m.tm || 'OK');
    },
    sendSync(force) {
        var that = this;
        bridge.send({ t: 'sync', app: 'libre', f: force ? 1 : 0 }, function (ok) {
            if (!ok && force) {
                that.syncText = 'Sync';
            }
        });
    },
    requestSync() {
        this.syncText = 'Sync...';
        this.sendSync(1);
    },
    openChart() {
        this.view = 'chart';
    },
    openMain() {
        this.view = 'main';
    },
    onSwipe(e) {
        if (!e || !e.direction) {
            return;
        }
        if (e.direction === 'left' || e.direction === 'right') {
            this.view = (this.view === 'main') ? 'chart' : 'main';
        }
    }
};
