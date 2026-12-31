import bridge from '../../common/bridge.js';

var LAST_FILE = 'internal://app/last_market.json';

function pad2(n) {
    return n < 10 ? ('0' + n) : ('' + n);
}

function fmtBp(bp) {
    if (bp === undefined || bp === null || isNaN(bp)) {
        return '-';
    }
    var tenths = Math.round(bp / 10);
    if (tenths === 0) {
        return '0,0%';
    }
    var sign = tenths > 0 ? '+' : '-';
    var absT = tenths < 0 ? -tenths : tenths;
    return sign + Math.floor(absT / 10) + ',' + (absT % 10) + '%';
}

function colorForBp(bp) {
    if (bp === undefined || bp === null || isNaN(bp)) {
        return 0xD1D5DB;
    }
    var tenths = Math.round(bp / 10);
    if (tenths > 0) {
        return 0x34D399;
    }
    if (tenths < 0) {
        return 0xF87171;
    }
    return 0xD1D5DB;
}

function fmtRowTime(tsSec, refSec) {
    if (!tsSec || tsSec <= 0) {
        return '-';
    }
    var d = new Date(tsSec * 1000);
    var ref = refSec && refSec > 0 ? new Date(refSec * 1000) : new Date();
    var sameDay = d.getFullYear() === ref.getFullYear() &&
        d.getMonth() === ref.getMonth() &&
        d.getDate() === ref.getDate();
    if (sameDay) {
        return pad2(d.getHours()) + ':' + pad2(d.getMinutes());
    }
    var prev = new Date(ref.getTime() - 86400000);
    var isYesterday = d.getFullYear() === prev.getFullYear() &&
        d.getMonth() === prev.getMonth() &&
        d.getDate() === prev.getDate();
    if (isYesterday) {
        return 'Vortag';
    }
    return pad2(d.getDate()) + '.' + pad2(d.getMonth() + 1) + '.';
}

function fmtStand(tsSec) {
    if (!tsSec || tsSec <= 0) {
        return 'Stand -';
    }
    var d = new Date(tsSec * 1000);
    return 'Stand ' + pad2(d.getDate()) + '.' + pad2(d.getMonth() + 1) + '. ' + pad2(d.getHours()) + ':' + pad2(d.getMinutes());
}

function statusNote(st) {
    if (st === 'P') { return 'vorlaeufig'; }
    if (st === 'S') { return 'letzter Stand'; }
    if (st === 'C') { return 'Schluss'; }
    if (st === 'E') { return 'Fehler'; }
    if (st === 'N') { return 'Keine Quelle'; }
    return '';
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
                        try { done(JSON.parse(txt)); } catch (e) { done(null); }
                    } else {
                        done(null);
                    }
                },
                fail: function () { done(null); }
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

export default {
    data: {
        view: 'markets',
        syncText: 'Sync...',
        syncColor: 0x38BDF8,
        r0Name: 'Nasdaq', r0Time: '-', r0Val: '-', r0Color: 0xD1D5DB,
        r1Name: 'Dow', r1Time: '-', r1Val: '-', r1Color: 0xD1D5DB,
        r2Name: 'S&P 500', r2Time: '-', r2Val: '-', r2Color: 0xD1D5DB,
        r3Name: 'DAX', r3Time: '-', r3Val: '-', r3Color: 0xD1D5DB,
        p2Title: 'MSCI World', p2Cur: 'USD', p2Val: '-', p2Color: 0xD1D5DB, p2Stand: 'Stand -', p2Note: '',
        p3Title: 'MSCI Semi', p3Cur: 'USD', p3Val: '-', p3Color: 0xD1D5DB, p3Stand: 'Stand -', p3Note: '',
        lastFaSec: 0,
        syncPending: false,
        syncTimer: null
    },
    onInit() {
        var that = this;
        bridge.listen(function (msg) {
            if (msg && msg.t === 'mk') {
                that.applyPayload(msg, false);
            }
        });
        loadSaved(function (cached) {
            if (cached && cached.t === 'mk') {
                that.applyPayload(cached, true);
            }
            that.beginUpdatingState();
            bridge.start(function (problem) {
                if (problem) {
                    that.finishUpdatingState(that.lastFaSec > 0 ? that.fmtAge() : problem);
                } else {
                    that.sendSync();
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
    fmtAge() {
        if (!this.lastFaSec) {
            return 'Bereit';
        }
        var d = new Date(this.lastFaSec * 1000);
        return 'Stand ' + pad2(d.getHours()) + ':' + pad2(d.getMinutes());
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
                that.syncText = that.fmtAge();
                that.syncColor = 0x9CA3AF;
            }
        }, 7000);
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
        var fa = parseInt(m.fa || 0, 10) || 0;
        if (fa > 0) {
            this.lastFaSec = fa;
        }
        var items = m.i && m.i.length ? m.i : [];
        var p1 = [];
        var p2 = null;
        var p3 = null;
        var idx;
        for (idx = 0; idx < items.length; idx++) {
            var it = items[idx];
            if (!it) { continue; }
            if (it.p === 2 || it.id === 'mw') {
                p2 = it;
            } else if (it.p === 3 || it.id === 'ms') {
                p3 = it;
            } else {
                p1.push(it);
            }
        }
        for (idx = 0; idx < 4; idx++) {
            var row = idx < p1.length ? p1[idx] : null;
            if (row) {
                var bp = (row.bp !== undefined && row.bp !== null) ? parseInt(row.bp, 10) : null;
                this['r' + idx + 'Name'] = row.lb || '-';
                var tm = fmtRowTime(row.ts, fa);
                this['r' + idx + 'Time'] = row.st === 'S' ? (tm + ' alt') : tm;
                this['r' + idx + 'Val'] = fmtBp(bp);
                this['r' + idx + 'Color'] = colorForBp(bp);
            }
        }
        this.applySinglePage('p2', p2, 'MSCI World');
        this.applySinglePage('p3', p3, 'MSCI Semi');

        if (!fromCache || !this.syncPending) {
            this.finishUpdatingState(this.fmtAge());
        }
    },
    applySinglePage(prefix, item, defaultTitle) {
        if (!item || item.st === 'N') {
            this[prefix + 'Title'] = (item && item.lb) ? item.lb : defaultTitle;
            this[prefix + 'Cur'] = (item && item.c) ? item.c : '';
            this[prefix + 'Val'] = '-';
            this[prefix + 'Color'] = 0x9CA3AF;
            this[prefix + 'Stand'] = 'Keine Kursquelle';
            this[prefix + 'Note'] = '';
            return;
        }
        var bp = (item.bp !== undefined && item.bp !== null) ? parseInt(item.bp, 10) : null;
        this[prefix + 'Title'] = item.lb || defaultTitle;
        this[prefix + 'Cur'] = (item.k === 'E' ? 'ETF ' : '') + (item.c || 'USD');
        this[prefix + 'Val'] = fmtBp(bp);
        this[prefix + 'Color'] = colorForBp(bp);
        this[prefix + 'Stand'] = fmtStand(item.ts);
        this[prefix + 'Note'] = statusNote(item.st);
    },
    sendSync() {
        bridge.send({ t: 'sync', app: 'market', ver: '1.0.0', f: 1 }, function () {});
    },
    requestSync() {
        this.beginUpdatingState();
        this.sendSync();
    },
    toggleView() {
        if (this.view === 'markets') {
            this.view = 'world';
        } else if (this.view === 'world') {
            this.view = 'semi';
        } else {
            this.view = 'markets';
        }
    },
    prevView() {
        if (this.view === 'markets') {
            this.view = 'semi';
        } else if (this.view === 'semi') {
            this.view = 'world';
        } else {
            this.view = 'markets';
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
