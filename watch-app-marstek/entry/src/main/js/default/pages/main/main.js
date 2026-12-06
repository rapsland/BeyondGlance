import bridge from '../../common/bridge.js';

function colorForSoc(soc) {
    if (soc < 20) {
        return 0xF87171;
    }
    if (soc < 40) {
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

export default {
    data: {
        syncText: 'Sync...',
        socText: '--%',
        socBarW: 20,
        socColor: 0x34D399,
        pvLine: 'PV: -- W',
        outLine: 'Out: -- W',
        gridLine: 'Grid: -- W',
        dailyLine: 'Today: -- kWh'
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
        if (m.soc !== undefined && m.soc !== null && m.soc >= 0) {
            var soc = parseInt(m.soc, 10);
            if (soc < 0) { soc = 0; }
            if (soc > 100) { soc = 100; }
            var barW = Math.round((soc / 100) * 280);
            if (barW < 10 && soc > 0) { barW = 10; }
            this.socText = soc + '%';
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
        }
        this.syncText = (fromCache ? 'Cache ' : 'Sync ') + (m.tm || 'OK');
    },
    sendSync(force) {
        var that = this;
        bridge.send({ t: 'sync', app: 'marstek', f: force ? 1 : 0 }, function (ok) {
            if (!ok && force) {
                that.syncText = 'Sync';
            }
        });
    },
    requestSync() {
        this.syncText = 'Sync...';
        this.sendSync(1);
    }
};
