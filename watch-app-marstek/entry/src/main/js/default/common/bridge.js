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

function noop() {}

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

function deliver(item) {
    try {
        api.sendMsg({
            deviceId: 'remote',
            bundleName: PHONE_PACKAGE,
            abilityName: '',
            message: JSON.stringify(item.message),
            success: function () {
                if (item.done) {
                    item.done(true, 0);
                }
            },
            fail: function (data, code) {
                if (item.done) {
                    item.done(false, code !== undefined ? code : data);
                }
            }
        });
    } catch (e) {
        if (item.done) {
            item.done(false, 'ex');
        }
    }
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
            } catch (e) {
                report('version unknown');
            }
        }
        later(function () {
            if (wearengine && wearengine.setPackageName) {
                try {
                    wearengine.setPackageName({ appName: PHONE_PACKAGE, complete: noop, fail: noop });
                    wearengine.setFingerprint({ appName: PHONE_PACKAGE, appCert: PHONE_FINGERPRINT, complete: noop, fail: noop });
                } catch (e) {
                    report('pkg config');
                }
            }
            later(function () {
                api = version >= 401 && wearengine ? wearengine : (typeof FeatureAbility !== 'undefined' ? FeatureAbility : wearengine);
                if (!api) {
                    starting = false;
                    report('Kein WearEngine');
                    return;
                }
                try {
                    api.subscribeMsg({ success: receive, fail: noop });
                } catch (e) {
                    starting = false;
                    report('Subscribe Fehler');
                    return;
                }
                ready = true;
                starting = false;
                var pending = queue;
                queue = [];
                for (var i = 0; i < pending.length; i++) {
                    deliver(pending[i]);
                }
                report('');
            });
        });
    });
}

export default {
    start: start,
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
