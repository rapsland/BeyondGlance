import bridge from '../../common/bridge.js';

function colorForSoc(soc) {
    if (soc < 20) {
        return 0xF87171;
    }
    if (soc < 60) {
        return 0xFBBF24;
    }
    return 0x34D399;
}

var LAST_FILE = 'internal://app/last_marstek.json';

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

function applySocBars(vm, sbars, fallbackSoc) {
    var src = (sbars && sbars.length > 0) ? sbars : (fallbackSoc >= 0 ? [fallbackSoc] : []);
    var count = src.length;
    var i;
    var val;
    var h;
    var col;
    for (i = 0; i < 8; i++) {
        if (count === 0) {
            h = 10;
            col = 0x374151;
        } else {
            var idx = count >= 8 ? (count - 8 + i) : (i - (8 - count));
            if (idx < 0) {
                h = 6;
                col = 0x1F2937;
            } else {
                val = parseInt(src[idx], 10);
                if (isNaN(val)) { val = 0; }
                if (val < 0) { val = 0; }
                if (val > 100) { val = 100; }
                h = Math.round((val / 100) * 124);
                if (h < 8) { h = 8; }
                col = colorForSoc(val);
            }
        }
        vm['s' + i + 'h'] = h;
        vm['s' + i + 'c'] = col;
    }
}

export default {
    data: {
        view: 'main',
        syncText: 'Updating...',
        syncColor: 0x38BDF8,
        socText: '--%',
        socPercent: 0,
        socBarW: 20,
        socColor: 0x34D399,
        pvLine: 'PV: -- W',
        outLine: 'Out: -- W',
        gridLine: 'Grid: -- W',
        dailyLine: 'Today: -- kWh',
        chartSub: 'Akku Verlauf',
        tStart: '--:--',
        tMid: '',
        tEnd: '--:--',
        s0h: 10, s0c: 0x374151,
        s1h: 10, s1c: 0x374151,
        s2h: 10, s2c: 0x374151,
        s3h: 10, s3c: 0x374151,
        s4h: 10, s4c: 0x374151,
        s5h: 10, s5c: 0x374151,
        s6h: 10, s6c: 0x374151,
        s7h: 10, s7c: 0x374151,
        lastMts: 0,
        lastTimeStr: '--:--',
        appVersion: 'v1.3.6',
        appBuild: 'Build 1000306',
        syncMode: 'On-Demand',
        lastSyncInfo: 'Bereit',
        lastSyncInfo2: '',
        syncPending: false,
        pendingBaseMts: 0,
        syncStartedAt: 0,
        syncTimer: null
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
        this.beginUpdatingState();
        bridge.start(function (problem) {
            that.syncMode = bridge.diag();
            if (problem) {
                that.finishUpdatingState(problem);
            } else {
                that.sendSync(1);
            }
        });
    },
    onDestroy() {
        if (this.syncTimer) {
            clearTimeout(this.syncTimer);
            this.syncTimer = null;
        }
        bridge.listen(null);
    },
    beginUpdatingState() {
        var that = this;
        if (this.syncTimer) {
            clearTimeout(this.syncTimer);
        }
        this.syncPending = true;
        this.pendingBaseMts = this.lastMts || 0;
        this.syncStartedAt = Date.now();
        this.syncText = 'Updating...';
        this.syncColor = 0x38BDF8;
        this.syncTimer = setTimeout(function () {
            that.syncTimer = null;
            if (that.syncPending) {
                that.syncPending = false;
                that.syncText = 'Stand: ' + (that.lastTimeStr || '--:--');
                that.syncColor = 0x9CA3AF;
            }
        }, 9000);
    },
    finishUpdatingState(label) {
        this.syncPending = false;
        if (this.syncTimer) {
            clearTimeout(this.syncTimer);
            this.syncTimer = null;
        }
        this.syncText = label;
        this.syncColor = 0x9CA3AF;
    },
    applyPayload(m, fromCache) {
        if (!fromCache) {
            saveLast(m);
            this.lastSyncInfo = 'RX: ' + (m.mtm || m.tm || 'OK');
        }
        var soc = -1;
        if (m.soc !== undefined && m.soc !== null && m.soc >= 0) {
            soc = parseInt(m.soc, 10);
            if (soc < 0) { soc = 0; }
            if (soc > 100) { soc = 100; }
            var barW = Math.round((soc / 100) * 280);
            if (barW < 10 && soc > 0) { barW = 10; }
            this.socText = soc + '%';
            this.socPercent = soc;
            this.socBarW = barW;
            this.socColor = colorForSoc(soc);

            var pv = parseInt(m.pv || 0, 10);
            var outW = parseInt(m.out || 0, 10);
            var grid = parseInt(m.grid || 0, 10);
            var sm = parseInt(m.sm || 0, 10);
            var bat = parseInt(m.bat || 0, 10);

            this.pvLine = 'PV: ' + pv + ' W';
            this.outLine = 'Out: ' + outW + ' W';
            if (sm === 1) {
                this.gridLine = grid < 0 ? ('Feed: ' + (-grid) + ' W') : ('Grid: +' + grid + ' W');
            } else {
                this.gridLine = 'Bat: ' + (bat >= 0 ? '+' : '') + bat + ' W';
            }
            this.dailyLine = 'Today: ' + (m.kwh || '0.0') + ' kWh';
            this.chartSub = 'SoC ' + soc + '% | PV ' + pv + 'W';
        }

        applySocBars(this, m.sbars, soc);
        this.tStart = m.st0 || '--:--';
        this.tMid = m.st1 || '';
        this.tEnd = m.st2 || m.mtm || m.tm || '--:--';

        var mts = parseInt(m.mts || 0, 10) || 0;
        var tsLabel = m.mtm || m.tm || '--:--';
        if (mts > 0) {
            this.lastMts = mts;
        }
        this.lastTimeStr = tsLabel;

        if (fromCache) {
            if (!this.syncPending) {
                this.syncText = 'Cache: ' + tsLabel;
                this.syncColor = 0x9CA3AF;
            }
            return;
        }

        if (this.syncPending) {
            var elapsed = Date.now() - (this.syncStartedAt || 0);
            // Keep showing Updating... for the immediate cached echo (same mts within first 1.5s)
            if (mts > 0 && this.pendingBaseMts > 0 && mts <= this.pendingBaseMts && elapsed < 1500) {
                return;
            }
            this.finishUpdatingState('Stand: ' + tsLabel);
            return;
        }
        this.syncText = 'Stand: ' + tsLabel;
        this.syncColor = 0x9CA3AF;
    },
    sendSync(force) {
        var that = this;
        bridge.send({ t: 'sync', app: 'marstek', ver: '1.3.6', f: force ? 1 : 0 }, function (ok, info) {
            var full = info ? String(info) : (ok ? 'TX: OK' : 'TX: fail');
            that.syncMode = ok ? 'P2P OK' : 'Auto-Push';
            that.lastSyncInfo = full.slice(0, 15);
            that.lastSyncInfo2 = full.length > 15 ? full.slice(15, 30) : '';
            // Do not cancel Updating... early on 2060: Android detects the open watch app
            // via silent P2P.DATA probe and pushes live values within 1-4 seconds.
        });
    },
    requestSync() {
        this.beginUpdatingState();
        this.sendSync(1);
    },
    toggleView() {
        if (this.view === 'main') {
            this.view = 'chart';
        } else if (this.view === 'chart') {
            this.view = 'info';
        } else {
            this.view = 'main';
        }
    },
    prevView() {
        if (this.view === 'main') {
            this.view = 'info';
        } else if (this.view === 'info') {
            this.view = 'chart';
        } else {
            this.view = 'main';
        }
    },
    onSwipe(e) {
        if (!e || !e.direction) {
            return;
        }
        if (e.direction === 'left') {
            this.toggleView();
        } else if (e.direction === 'right') {
            this.prevView();
        }
    }
};
