import bridge from '../../common/bridge.js';

var LAST_FILE = 'internal://app/last_sleep.json';

function colorForScore(score) {
    if (score >= 80) {
        return 0x34D399;
    }
    if (score >= 60) {
        return 0xFBBF24;
    }
    return 0xF87171;
}

function fmtHM(mins) {
    var m = parseInt(mins, 10);
    if (isNaN(m) || m < 0) {
        return '--:--';
    }
    var h = Math.floor(m / 60);
    var r = m % 60;
    return h + ':' + (r < 10 ? '0' + r : '' + r);
}

function todayIsoLocal() {
    var d = new Date();
    var y = d.getFullYear();
    var m = d.getMonth() + 1;
    var day = d.getDate();
    return y + '-' + (m < 10 ? '0' + m : '' + m) + '-' + (day < 10 ? '0' + day : '' + day);
}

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
                    } else {
                        done(null);
                    }
                },
                fail: function () {
                    done(null);
                }
            });
            return;
        }
    } catch (e) {}
    done(null);
}

function saveLast(m) {
    try {
        var file = requireModule('@system.file');
        if (file && file.writeText) {
            file.writeText({ uri: LAST_FILE, text: JSON.stringify(m) });
        }
    } catch (e) {}
}

function applyNightBars(vm, segStr) {
    var s = segStr ? String(segStr) : '';
    var i;
    var ch;
    var h;
    var col;
    for (i = 0; i < 16; i++) {
        ch = i < s.length ? s.charAt(i) : '0';
        if (ch === '1') {
            // Wach (Awake)
            h = 122;
            col = 0xF87171;
        } else if (ch === '2') {
            // REM
            h = 92;
            col = 0x34D399;
        } else if (ch === '3') {
            // Leicht (Light)
            h = 64;
            col = 0x38BDF8;
        } else if (ch === '4') {
            // Tief (Deep)
            h = 36;
            col = 0x818CF8;
        } else {
            h = 8;
            col = 0x1F2937;
        }
        vm['n' + i + 'h'] = h;
        vm['n' + i + 'c'] = col;
    }
}

function applyWeekBars(vm, w7, w7s, w7l) {
    var mins = (w7 && w7.length) ? w7 : [];
    var scores = (w7s && w7s.length) ? w7s : [];
    var labels = (w7l && w7l.length) ? w7l : [];
    var sumMin = 0;
    var sumSc = 0;
    var cntMin = 0;
    var cntSc = 0;
    var i;
    var m;
    var sc;
    var h;
    var col;
    for (i = 0; i < 7; i++) {
        m = i < mins.length ? parseInt(mins[i], 10) : 0;
        if (isNaN(m) || m < 0) { m = 0; }
        sc = i < scores.length ? parseInt(scores[i], 10) : 0;
        if (isNaN(sc) || sc < 0) { sc = 0; }

        if (m <= 0) {
            h = 8;
            col = 0x1F2937;
        } else {
            sumMin += m;
            cntMin += 1;
            if (sc > 0) {
                sumSc += sc;
                cntSc += 1;
            }
            // Scale 0..600 min (10h) -> 10..118 px
            var clamped = m > 600 ? 600 : m;
            h = Math.round((clamped / 600) * 118);
            if (h < 10) { h = 10; }
            col = sc > 0 ? colorForScore(sc) : 0x38BDF8;
        }
        vm['w' + i + 'h'] = h;
        vm['w' + i + 'c'] = col;
        var rawLbl = (i < labels.length && labels[i]) ? String(labels[i]) : '-';
        vm['w' + i + 'l'] = rawLbl.length > 0 ? rawLbl.charAt(0) : '-';
    }

    if (cntMin > 0) {
        var avgM = Math.round(sumMin / cntMin);
        var avgSc = cntSc > 0 ? Math.round(sumSc / cntSc) : 0;
        vm.weekSub = avgSc > 0 ? ('Avg ' + fmtHM(avgM) + ' | Sc ' + avgSc) : ('Avg ' + fmtHM(avgM));
    } else {
        vm.weekSub = 'Keine 7-Tage-Daten';
    }
}

export default {
    data: {
        view: 'main',
        syncText: 'Warte auf Sync',
        syncColor: 0x9CA3AF,
        scoreText: '--',
        scorePercent: 0,
        scoreColor: 0x818CF8,
        totalText: '--:--',
        deepLine: 'Tief: --:--',
        lightLine: 'Leicht: --:--',
        remLine: 'REM: --:--',
        awakeLine: 'Wach: --:--',
        nightSub: '--:-- - --:--',
        sStart: '--:--',
        sMid: '',
        sEnd: '--:--',
        n0h: 8, n0c: 0x1F2937,
        n1h: 8, n1c: 0x1F2937,
        n2h: 8, n2c: 0x1F2937,
        n3h: 8, n3c: 0x1F2937,
        n4h: 8, n4c: 0x1F2937,
        n5h: 8, n5c: 0x1F2937,
        n6h: 8, n6c: 0x1F2937,
        n7h: 8, n7c: 0x1F2937,
        n8h: 8, n8c: 0x1F2937,
        n9h: 8, n9c: 0x1F2937,
        n10h: 8, n10c: 0x1F2937,
        n11h: 8, n11c: 0x1F2937,
        n12h: 8, n12c: 0x1F2937,
        n13h: 8, n13c: 0x1F2937,
        n14h: 8, n14c: 0x1F2937,
        n15h: 8, n15c: 0x1F2937,
        weekSub: 'Letzte 7 Tage',
        w0h: 8, w0c: 0x1F2937, w0l: '-',
        w1h: 8, w1c: 0x1F2937, w1l: '-',
        w2h: 8, w2c: 0x1F2937, w2l: '-',
        w3h: 8, w3c: 0x1F2937, w3l: '-',
        w4h: 8, w4c: 0x1F2937, w4l: '-',
        w5h: 8, w5c: 0x1F2937, w5l: '-',
        w6h: 8, w6c: 0x1F2937, w6l: '-',
        lastDateIso: '',
        lastTimeStr: '--:--',
        syncPending: false,
        syncTimer: null
    },
    onInit() {
        var that = this;
        bridge.listen(function (msg) {
            if (msg && msg.t === 'sl') {
                that.applyPayload(msg, false);
            }
        });
        loadSaved(function (cached) {
            var hasToday = false;
            if (cached && cached.t === 'sl') {
                that.applyPayload(cached, true);
                if (cached.d && cached.d === todayIsoLocal()) {
                    hasToday = true;
                }
            }
            bridge.start(function (problem) {
                if (problem) {
                    if (!that.lastDateIso) {
                        that.finishUpdatingState(problem);
                    }
                    return;
                }
                // Energy-efficient: only ask BeyondGlance if today's morning sleep data is not yet cached.
                if (!hasToday) {
                    that.beginUpdatingState();
                    that.sendSync(0);
                }
            });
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
        this.syncText = 'Sync...';
        this.syncColor = 0x38BDF8;
        this.syncTimer = setTimeout(function () {
            that.syncTimer = null;
            if (that.syncPending) {
                that.syncPending = false;
                that.syncText = that.lastTimeStr && that.lastTimeStr !== '--:--'
                    ? ('Stand: ' + that.lastTimeStr)
                    : 'Bereit';
                that.syncColor = 0x9CA3AF;
            }
        }, 8000);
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
        }
        var sc = parseInt(m.sc, 10);
        if (isNaN(sc) || sc < 0) { sc = 0; }
        if (sc > 100) { sc = 100; }

        this.scorePercent = sc;
        this.scoreText = sc > 0 ? ('' + sc) : '--';
        this.scoreColor = sc > 0 ? colorForScore(sc) : 0x818CF8;
        this.totalText = (m.tot !== undefined && m.tot > 0) ? fmtHM(m.tot) : '--:--';

        this.deepLine = 'Tief: ' + fmtHM(m.dp);
        this.lightLine = 'Leicht: ' + fmtHM(m.lt);
        this.remLine = 'REM: ' + fmtHM(m.rm);
        this.awakeLine = 'Wach: ' + fmtHM(m.aw);

        this.sStart = m.s0 || '--:--';
        this.sMid = m.s1 || '';
        this.sEnd = m.s2 || '--:--';
        this.nightSub = this.sStart + ' - ' + this.sEnd + ' | ' + this.totalText;

        applyNightBars(this, m.seg);
        applyWeekBars(this, m.w7, m.w7s, m.w7l);

        if (m.d) {
            this.lastDateIso = String(m.d);
        }
        this.lastTimeStr = m.tm || '--:--';
        this.finishUpdatingState('Stand: ' + this.lastTimeStr);
    },
    sendSync(force) {
        bridge.send({ t: 'sync', app: 'sleep', ver: '1.0.2', f: force ? 1 : 0 }, function () {});
    },
    requestSync() {
        this.beginUpdatingState();
        this.sendSync(1);
    },
    toggleView() {
        if (this.view === 'main') {
            this.view = 'night';
        } else if (this.view === 'night') {
            this.view = 'week';
        } else {
            this.view = 'main';
        }
    },
    prevView() {
        if (this.view === 'main') {
            this.view = 'week';
        } else if (this.view === 'week') {
            this.view = 'night';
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
