// JSON messaging with BeyondGlance Watch Android companion (Wear Engine P2P, service 0x34).
// Rules for GT 2 Pro / LiteOS:
// - Never import '@system.wearengine' statically (webpack emits code that crashes on launch).
// - Call start() only after leaving the splash page so the UI renders before BLE P2P initializes.
// - Keep every message well below 1 KB.
var PHONE_PACKAGE = '__BEYONDGLANCE_PHONE_PACKAGE__';
var PHONE_FINGERPRINT = 'CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E';
var STEP_DELAY = 50;

var wearengine = null;
var api = null;
var ready = false;
var starting = false;
var listener = null;
var queue = [];
var diagInfo = 'init';
var lastErrDetail = '';

function noop() {}

function fmtErr(data, code) {
    var c = (code !== undefined && code !== null && code !== '') ? String(code) : '';
    var d = '';
    if (data !== undefined && data !== null) {
        if (typeof data === 'object') {
            try { d = JSON.stringify(data); } catch (e) { d = String(data); }
        } else {
            d = String(data);
        }
    }
    if (c && d && d !== c) { return c + ':' + d; }
    return c || d || 'fail';
}

function receive(data) {
    if (!data || data.isRegister || data.isFileType || !listener) {
        return;
    }
    var message;
    try {
        message = JSON.parse(typeof data === 'string' ? data : data.message);
    } catch (e) {
        return;
    }
    if (message && message.t) {
        listener(message);
    }
}

function later(fn) {
    setTimeout(fn, STEP_DELAY);
}

function tryDetect(onDone) {
    var targets = [];
    if (api && api.detect) { targets.push(api); }
    if (wearengine && wearengine !== api && wearengine.detect) { targets.push(wearengine); }
    var lastD = 'noDet';
    function next(i) {
        if (i >= targets.length) {
            onDone(false, lastD);
            return;
        }
        try {
            targets[i].detect({
                bundleName: PHONE_PACKAGE,
                success: function () {
                    onDone(true, 'D:OK');
                },
                fail: function (data, code) {
                    lastD = 'D:' + fmtErr(data, code);
                    next(i + 1);
                }
            });
        } catch (e) {
            lastD = 'D:ex:' + (e && e.message ? e.message : 'e');
            next(i + 1);
        }
    }
    next(0);
}

function deliver(item) {
    var payload = JSON.stringify(item.message);
    tryDetect(function (detectOk, detectRes) {
        var attempts = [
            { target: api, dev: 'remote', ab: '' }
        ];
        if (wearengine && wearengine !== api && wearengine.sendMsg) {
            attempts.push({ target: wearengine, dev: 'remote', ab: '' });
        }

        var lastErr = detectRes;
        function runNext(idx) {
            if (idx >= attempts.length) {
                lastErrDetail = lastErr;
                if (item.done) {
                    item.done(false, lastErr);
                }
                return;
            }
            var a = attempts[idx];
            if (!a.target || !a.target.sendMsg) {
                runNext(idx + 1);
                return;
            }
            try {
                a.target.sendMsg({
                    deviceId: a.dev,
                    bundleName: PHONE_PACKAGE,
                    abilityName: a.ab,
                    message: payload,
                    success: function () {
                        lastErrDetail = 'S:OK';
                        if (item.done) {
                            item.done(true, lastErrDetail);
                        }
                    },
                    fail: function (data, code) {
                        lastErr = fmtErr(data, code);
                        runNext(idx + 1);
                    }
                });
            } catch (e) {
                lastErr = 'ex:' + (e && e.message ? e.message : 'e');
                runNext(idx + 1);
            }
        }
        runNext(0);
    });
}

function start(report) {
    report = report || noop;
    if (ready || starting) {
        return;
    }
    starting = true;
    later(function () {
        try {
            wearengine = requireModule('@system.wearengine');
        } catch (e) {
            wearengine = null;
        }
        var version = 0;
        if (wearengine && wearengine.getWearEngineVersion) {
            try {
                wearengine.getWearEngineVersion({
                    sdkVersion: '3',
                    complete: function (text) {
                        var parts = String(text || '').split('.');
                        version = parseInt(parts[parts.length - 1], 10) || 0;
                    }
                });
            } catch (e) {}
        }
        later(function () {
            var pkgOk = '-';
            var certOk = '-';
            function finishStart() {
                diagInfo = 'v' + version + ' P:' + pkgOk + ' C:' + certOk;
                api = version >= 401 && wearengine ? wearengine : (typeof FeatureAbility !== 'undefined' ? FeatureAbility : wearengine);
                if (!api) {
                    starting = false;
                    report('Kein WearEngine');
                    return;
                }
                if (wearengine && wearengine.setPackageName && version > 302) {
                    try {
                        wearengine.setPackageName({ appName: PHONE_PACKAGE, complete: noop, fail: noop });
                    } catch (e) {}
                }
                try {
                    api.subscribeMsg({
                        success: function (data) {
                            receive(data);
                        },
                        fail: function (d, c) {
                            diagInfo = diagInfo + ' sub:' + fmtErr(d, c);
                        }
                    });
                } catch (e) {
                    starting = false;
                    report('Subscribe Fehler');
                    return;
                }
                later(function () {
                    ready = true;
                    starting = false;
                    var pending = queue;
                    queue = [];
                    for (var i = 0; i < pending.length; i++) {
                        deliver(pending[i]);
                    }
                    report('');
                });
            }

            function stepCert() {
                if (!wearengine || !wearengine.setFingerprint) {
                    finishStart();
                    return;
                }
                var doneCert = false;
                var nextCert = function () {
                    if (doneCert) { return; }
                    doneCert = true;
                    later(finishStart);
                };
                try {
                    wearengine.setFingerprint({
                        appName: PHONE_PACKAGE,
                        appCert: PHONE_FINGERPRINT,
                        complete: function (d) {
                            if (certOk === '-') { certOk = '1'; }
                            nextCert();
                        },
                        fail: function (d, c) {
                            certOk = 'F' + fmtErr(d, c);
                            nextCert();
                        }
                    });
                } catch (e) {
                    certOk = 'E';
                    nextCert();
                }
                setTimeout(nextCert, 250);
            }

            if (wearengine && wearengine.setPackageName) {
                var donePkg = false;
                var nextPkg = function () {
                    if (donePkg) { return; }
                    donePkg = true;
                    later(stepCert);
                };
                try {
                    wearengine.setPackageName({
                        appName: PHONE_PACKAGE,
                        complete: function (d) {
                            if (pkgOk === '-') { pkgOk = '1'; }
                            nextPkg();
                        },
                        fail: function (d, c) {
                            pkgOk = 'F' + fmtErr(d, c);
                            nextPkg();
                        }
                    });
                } catch (e) {
                    pkgOk = 'E';
                    nextPkg();
                }
                setTimeout(nextPkg, 250);
            } else {
                stepCert();
            }
        });
    });
}

export default {
    start: start,
    diag: function () {
        return diagInfo;
    },
    errDetail: function () {
        return lastErrDetail;
    },
    listen: function (fn) {
        listener = fn;
    },
    send: function (message, done) {
        if (ready) {
            deliver({ message: message, done: done });
        } else {
            queue.push({ message: message, done: done });
        }
    }
};
