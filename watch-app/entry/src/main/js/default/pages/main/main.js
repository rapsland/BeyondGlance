import bridge from '../../common/bridge.js';

var VIEWS = ['dual', 'libre', 'marstek'];

function colorForLevel(lvl) {
    if (lvl === 2) {
        return 0xF87171;
    }
    if (lvl === 1) {
        return 0xFBBF24;
    }
    return 0x34D399;
}

function colorForSoc(soc) {
    if (soc < 20) {
        return 0xF87171;
    }
    if (soc < 40) {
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

var LAST_FILE = 'internal://app/last.json';

function loadFromStorage(done) {
    try {
        var storage = requireModule('@system.storage');
        if (storage && storage.get) {
            storage.get({
                key: 'last',
                default: '',
                success: function (v) {
                    if (v) {
                        try { done(JSON.parse(v)); } catch (e) {}
                    }
                }
            });
        }
    } catch (e) {}
}

function loadSaved(done) {
    var handled = false;
    try {
        var file = requireModule('@system.file');
        if (file && file.readText) {
            handled = true;
            file.readText({
                uri: LAST_FILE,
                success: function (res) {
                    var txt = res && res.text ? res.text : '';
                    if (txt) {
                        try {
                            done(JSON.parse(txt));
                            return;
                        } catch (e) {}
                    }
                    loadFromStorage(done);
                },
                fail: function () {
                    loadFromStorage(done);
                }
            });
        }
    } catch (e) {}
    if (!handled) {
        loadFromStorage(done);
    }
}

function saveLast(m) {
    var raw = JSON.stringify(m);
    try {
        var file = requireModule('@system.file');
        if (file && file.writeText) {
            file.writeText({ uri: LAST_FILE, text: raw });
        }
    } catch (e) {}
    try {
        var storage = requireModule('@system.storage');
        if (storage && storage.set) {
            storage.set({ key: 'last', value: raw });
        }
    } catch (e) {}
}

function applyBars(vm, bars, low, high) {
    var i;
    var val;
    var clamped;
    var h;
    var col;
    var srcIdx;
    for (i = 0; i < 5; i++) {
        srcIdx = (bars && bars.length > 5) ? (i * 2 + 1) : i;
        val = (bars && srcIdx < bars.length) ? parseInt(bars[srcIdx], 10) : 0;
        if (!val || val <= 0) {
            h = 8;
            col = 0x374151;
        } else {
            clamped = val;
            if (clamped < 20) {
                clamped = 20;
            }
            if (clamped > 200) {
                clamped = 200;
            }
            h = Math.round((clamped / 200) * 120);
            if (h < 8) {
                h = 8;
            }
            if (val < low || val > high) {
                col = 0xFBBF24;
            } else {
                col = 0x34D399;
            }
            if (val < 60 || val > 240) {
                col = 0xF87171;
            }
        }
        vm['b' + i + 'h'] = h;
        vm['b' + i + 'c'] = col;
    }
}

export default {
    data: {
        view: 'dual',
        syncText: 'Verbinde...',
        bgVal: '--',
        bgTrend: '->',
        bgDelta: '--',
        bgAge: '--',
        bgStatus: 'Warte auf Handy',
        bgRange: '70-180',
        bgColor: 0x9CA3AF,
        socText: '--%',
        socBarW: 20,
        socColor: 0x34D399,
        pvText: 'PV -- W',
        gridShort: 'Netz --',
        outText: 'Out -- W',
        pvLine: 'PV: -- W',
        outLine: 'Out: -- W',
        gridLine: 'Netz: -- W',
        dailyLine: 'Heute: -- kWh',
        marstekTimeText: 'Stand: --:--',
        b0h: 20, b0c: 0x374151,
        b1h: 20, b1c: 0x374151,
        b2h: 20, b2c: 0x374151,
        b3h: 20, b3c: 0x374151,
        b4h: 20, b4c: 0x374151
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
                if (that.syncText === 'Verbinde...') {
                    that.syncText = 'Auto-Push aktiv';
                }
                that.sendSync(0);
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
            this.bgStatus = m.st || 'mg/dL';
            this.bgRange = m.rng || '70-180';
            this.bgColor = colorForLevel(m.lvl || 0);
        }

        if (m.soc !== undefined && m.soc !== null && m.soc >= 0) {
            var soc = parseInt(m.soc, 10);
            if (soc < 0) { soc = 0; }
            if (soc > 100) { soc = 100; }
            var barW = Math.round((soc / 100) * 268);
            if (barW < 10 && soc > 0) { barW = 10; }
            this.socText = soc + '%';
            this.socBarW = barW;
            this.socColor = colorForSoc(soc);

            var pv = parseInt(m.pv || 0, 10);
            var outW = parseInt(m.out || 0, 10);
            var grid = parseInt(m.grid || 0, 10);
            var house = parseInt(m.house || outW, 10);
            var sm = parseInt(m.sm || 0, 10);
            var bat = parseInt(m.bat || 0, 10);

            this.pvText = 'PV ' + pv + 'W';
            if (sm === 1) {
                if (grid < 0) {
                    this.gridShort = 'Einsp ' + (-grid) + 'W';
                    this.gridLine = 'Einsp: ' + (-grid) + ' W';
                } else {
                    this.gridShort = 'Netz +' + grid + 'W';
                    this.gridLine = 'Netz: +' + grid + ' W';
                }
                this.outText = 'Out ' + outW + 'W | Haus ' + house + 'W';
            } else {
                this.gridShort = (bat >= 0 ? '+' : '') + bat + 'W Akku';
                this.gridLine = 'Akku: ' + (bat >= 0 ? '+' : '') + bat + ' W';
                this.outText = 'Ausgang ' + outW + ' W';
            }

            this.pvLine = 'PV Solar: ' + pv + ' W';
            this.outLine = 'Ausgang: ' + outW + ' W';
            this.dailyLine = 'Heute PV: ' + (m.kwh || '0.0') + ' kWh';
            this.marstekTimeText = 'Stand: ' + (m.mtm || m.tm || '--:--');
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
        this.syncText = (fromCache ? 'Cache ' : 'Live ') + (m.tm || 'Sync');
    },
    sendSync(force) {
        var that = this;
        bridge.send({ t: 'sync', f: force ? 1 : 0 }, function (ok, code) {
            if (!ok && force) {
                that.syncText = code ? ('Auto-Push (' + code + ')') : 'Auto-Push';
            }
        });
    },
    requestSync() {
        this.syncText = 'Aktualisiere...';
        this.sendSync(1);
    },
    openDual() {
        this.view = 'dual';
    },
    openLibre() {
        this.view = 'libre';
    },
    openMarstek() {
        this.view = 'marstek';
    },
    nextView() {
        var idx = VIEWS.indexOf(this.view);
        this.view = VIEWS[(idx + 1) % VIEWS.length];
    },
    prevView() {
        var idx = VIEWS.indexOf(this.view);
        this.view = VIEWS[(idx + VIEWS.length - 1) % VIEWS.length];
    },
    onSwipe(e) {
        if (!e || !e.direction) {
            return;
        }
        if (e.direction === 'left') {
            this.nextView();
        } else if (e.direction === 'right') {
            this.prevView();
        }
    }
};
