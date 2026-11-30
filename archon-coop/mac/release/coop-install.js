// The file and JSON edits behind "Install Starsector Coop.command" and "Uninstall Starsector
// Coop.command" (issue #148). A player's Mac has no python3 without Xcode's command line tools, so
// the installer cannot run the python that coop-mac.sh uses for these edits. Every Mac has
// osascript, and osascript runs JavaScript (JXA), so the same edits live here:
//
//   osascript -l JavaScript coop-install.js COMMAND ARGS...
//
// The edits are the ones coop-mac.sh makes (enable_mods, patch_classpath, mod_dir, forks_entry), and
// archon-coop/test-bot/tests/test_mac_release.py runs both on the same input and checks they agree.
// The same file runs under node for those tests: only readText, writeText, listDir and isDir differ.
//
// Output goes to stdout as the return value of run(); a failure throws "STOP: ..." and osascript
// exits non-zero with that text on stderr.

var IO = (function () {
    if (typeof require === 'function' && typeof process !== 'undefined') {
        var fs = require('fs');
        return {
            readText: function (p) { return fs.readFileSync(p, 'utf8'); },
            writeText: function (p, s) { fs.writeFileSync(p + '.coop-tmp', s, 'utf8'); fs.renameSync(p + '.coop-tmp', p); },
            exists: function (p) { return fs.existsSync(p); },
            isDir: function (p) { try { return fs.statSync(p).isDirectory(); } catch (e) { return false; } },
            listDir: function (p) { return fs.readdirSync(p); }
        };
    }
    ObjC.import('Foundation');
    var fm = $.NSFileManager.defaultManager;
    return {
        readText: function (p) {
            var s = $.NSString.alloc.initWithContentsOfFileEncodingError($(p).stringByStandardizingPath, $.NSUTF8StringEncoding, null);
            if (s.isNil()) { throw new Error('STOP: could not read ' + p + ' as text'); }
            return s.js;
        },
        writeText: function (p, s) {
            var ok = $(s).writeToFileAtomicallyEncodingError($(p).stringByStandardizingPath, true, $.NSUTF8StringEncoding, null);
            if (!ok) { throw new Error('STOP: could not write ' + p); }
        },
        exists: function (p) { return fm.fileExistsAtPath($(p).stringByStandardizingPath); },
        isDir: function (p) {
            var flag = Ref();
            return fm.fileExistsAtPathIsDirectory($(p).stringByStandardizingPath, flag) && flag[0] === true;
        },
        listDir: function (p) {
            var a = fm.contentsOfDirectoryAtPathError($(p).stringByStandardizingPath, null);
            if (a.isNil()) { return []; }
            return ObjC.deepUnwrap(a);
        }
    };
})();

function stop(msg) { throw new Error('STOP: ' + msg); }

function join(a, b) { return a.replace(/\/+$/, '') + '/' + b; }

// Starsector's own JSON (mod_info.json, *.version files): # comments and trailing commas are allowed.
// Strips both outside strings, then parses strictly.
function parseLooseJson(text) {
    var out = '', i = 0, n = text.length, inStr = false;
    while (i < n) {
        var c = text.charAt(i);
        if (inStr) {
            out += c;
            if (c === '\\' && i + 1 < n) { out += text.charAt(i + 1); i += 2; continue; }
            if (c === '"') { inStr = false; }
            i++;
            continue;
        }
        if (c === '"') { inStr = true; out += c; i++; continue; }
        if (c === '#' || (c === '/' && text.charAt(i + 1) === '/')) {
            while (i < n && text.charAt(i) !== '\n') { i++; }
            continue;
        }
        out += c;
        i++;
    }
    out = out.replace(/,(\s*[}\]])/g, '$1');
    return JSON.parse(out);
}

// The mod's id, version and gameVersion from its mod_info.json, or null. The id is read the way
// coop-mac.sh's mod_dir reads it (a dependency's id is not the mod's) when the file will not parse.
function modInfo(folder) {
    var path = join(folder, 'mod_info.json');
    if (!IO.exists(path)) { return null; }
    var text;
    try { text = IO.readText(path); } catch (e) { return null; }
    try {
        var j = parseLooseJson(text);
        var v = j.version;
        if (v && typeof v === 'object') { v = [v.major, v.minor, v.patch].filter(function (x) { return x !== undefined && x !== ''; }).join('.'); }
        return { id: String(j.id || ''), version: v === undefined ? '' : String(v), gameVersion: String(j.gameVersion || '') };
    } catch (e) {
        var s = text.replace(/"dependencies"\s*:\s*\[[\s\S]*?\]/g, '');
        var m = /"id"\s*:\s*"([^"]+)"/.exec(s);
        return m ? { id: m[1], version: '', gameVersion: '' } : null;
    }
}

// The folder in MODS holding the mod with this id (case-insensitive), as coop-mac.sh's mod_dir, or ''.
function modDir(mods, want) {
    want = String(want).toLowerCase();
    var names = IO.listDir(mods).slice().sort();
    for (var i = 0; i < names.length; i++) {
        var d = join(mods, names[i]);
        if (!IO.isDir(d)) { continue; }
        var info = modInfo(d);
        if (info && info.id.toLowerCase() === want) { return d; }
    }
    return '';
}

// coop-mac.sh enable_mods, with the ids passed in. Never writes an empty list over a file it cannot read.
function enableMods(text, want) {
    var data = { enabledMods: [] };
    if (text !== null) {
        try { data = JSON.parse(text); } catch (e) {
            stop('enabled_mods.json is not plain JSON, so it was left alone. Tick the mods in the game\'s launcher, or fix that file');
        }
        if (data === null || typeof data !== 'object' || Array.isArray(data)
                || (data.enabledMods !== undefined && !Array.isArray(data.enabledMods))) {
            stop('enabled_mods.json has no enabledMods list, so it was left alone');
        }
    }
    if (data.enabledMods === undefined) { data.enabledMods = []; }
    var mods = data.enabledMods;
    var wanted = want.slice();
    var lower = mods.map(function (m) { return String(m).toLowerCase(); });
    if (lower.indexOf('nexerelin') >= 0) { wanted.push('MagicLib'); }
    wanted.forEach(function (m) { if (mods.indexOf(m) < 0) { mods.push(m); } });
    return { text: JSON.stringify(data, null, 2), enabled: mods };
}

// coop-mac.sh patch_classpath's edit: drop an old coop-forks.jar entry, put ENTRY first after -classpath/-cp.
function patchClasspath(text, entry) {
    var s = text.replace(/[^\s:"']*coop-forks\.jar:/g, '');
    var done = false;
    s = s.replace(/(-classpath|-cp)(\s+"?)/, function (all, flag, gap) { done = true; return flag + gap + entry + ':'; });
    if (!done) { stop('no -classpath or -cp found in the file that starts the game'); }
    return s;
}

// os.path.relpath for two absolute, already-resolved paths (coop-mac.sh forks_entry).
function relPath(target, base) {
    var t = target.split('/').filter(Boolean), b = base.split('/').filter(Boolean), i = 0;
    while (i < t.length && i < b.length && t[i] === b[i]) { i++; }
    var up = [];
    for (var k = i; k < b.length; k++) { up.push('..'); }
    var rel = up.concat(t.slice(i)).join('/');
    return rel === '' ? '.' : rel;
}

// The co-op role in saves/common/coop_options.json.data, the file the mod reads before -D flags
// (CoopOptionsStore). host: coop.hostPort; guest: coop.connectHost and coop.connectPort; off: none
// of the three. A seed, when given, goes in coop.newGameSeed. Every other key stays as it was. A file
// that is not plain JSON is left alone, as coop-mac.sh set_password does.
var ROLE_KEYS = ['coop.hostPort', 'coop.connectHost', 'coop.connectPort'];
function setRole(text, role, address, seed, port) {
    var data = {};
    if (text !== null && text.trim() !== '') {
        try { data = JSON.parse(text); } catch (e) {
            stop('coop_options.json.data is not plain JSON, so it was left alone. Fix or delete it, then run the installer again');
        }
        if (data === null || typeof data !== 'object' || Array.isArray(data)) {
            stop('coop_options.json.data is not a JSON object, so it was left alone');
        }
    }
    port = String(port || '7777');
    if (!/^[0-9]+$/.test(port) || +port < 1 || +port > 65535) { stop('"' + port + '" is not a port'); }
    ROLE_KEYS.forEach(function (k) { delete data[k]; });
    if (role === 'host') {
        data['coop.hostPort'] = port;
    } else if (role === 'guest') {
        if (!address || /[^A-Za-z0-9.:\-]/.test(address)) { stop('"' + (address || '') + '" is not an address'); }
        data['coop.connectHost'] = address;
        data['coop.connectPort'] = port;
    } else if (role !== 'off') {
        stop('role must be host, guest or off');
    }
    if (seed) {
        if (!validSeed(seed)) { stop('"' + seed + '" is not a sector seed: MN- and digits, at most 9223372036854775807'); }
        data['coop.newGameSeed'] = seed;
    }
    return JSON.stringify(data, null, 2) + '\n';
}

// CoopNetStartupConfig.validateNewGameSeed: MN- and digits that fit a signed 64-bit long.
function validSeed(seed) {
    var m = /^MN-([0-9]{1,19})$/.exec(String(seed));
    if (!m) { return false; }
    var d = m[1].replace(/^0+(?=.)/, '');
    var max = '9223372036854775807';
    return d.length < max.length || (d.length === max.length && d <= max);
}

// A Version Checker file (masterVersionFile / directDownloadURL / modVersion) as published by the
// library's author: the version as "major.minor.patch" and the direct download link.
function versionFile(text) {
    var j = parseLooseJson(text);
    var v = j.modVersion || {};
    var version = [v.major, v.minor, v.patch].filter(function (x) { return x !== undefined && String(x) !== ''; }).join('.');
    return { version: version, url: String(j.directDownloadURL || ''), name: String(j.modName || '') };
}

// Mod versions compare equal when "3.0" and "3.0.0" name the same release.
function sameVersion(a, b) {
    function norm(x) { return String(x).trim().toLowerCase().replace(/^v/, '').replace(/(\.0)+$/, ''); }
    return norm(a) === norm(b);
}

// The game versions the installer and the mod's own check treat as the same (CoopGameVersionCheck
// compares the whole string; so does this, ignoring case and spaces).
function sameGameVersion(a, b) {
    return String(a).trim().toLowerCase() === String(b).trim().toLowerCase() && String(a).trim() !== '';
}

// The first folder at or below DIR (two levels) holding mod_info.json with this id, or ''.
function findUnpackedMod(dir, id) {
    var info = modInfo(dir);
    if (info && info.id.toLowerCase() === id.toLowerCase()) { return dir; }
    var names = IO.listDir(dir).slice().sort();
    for (var i = 0; i < names.length; i++) {
        var d = join(dir, names[i]);
        if (names[i] === '__MACOSX' || !IO.isDir(d)) { continue; }
        info = modInfo(d);
        if (info && info.id.toLowerCase() === id.toLowerCase()) { return d; }
        var inner = IO.listDir(d).slice().sort();
        for (var k = 0; k < inner.length; k++) {
            var e = join(d, inner[k]);
            if (!IO.isDir(e)) { continue; }
            info = modInfo(e);
            if (info && info.id.toLowerCase() === id.toLowerCase()) { return e; }
        }
    }
    return '';
}

// Only the libraries' own homes: their GitHub repositories and the raw files in them.
function officialUrl(url) {
    return /^https:\/\/(github\.com|raw\.githubusercontent\.com|objects\.githubusercontent\.com)\//.test(url);
}

function run(argv) {
    var cmd = argv[0], a = argv.slice(1);
    switch (cmd) {
    case 'moddir':
        return modDir(a[0], a[1]);
    case 'modinfo': {
        var info = modInfo(a[0]);
        if (!info) { stop('no readable mod_info.json in ' + a[0]); }
        return [info.id, info.version, info.gameVersion].join('\t');
    }
    case 'enable': {
        var path = a[0], ids = a[1].split(',').filter(Boolean);
        var r = enableMods(IO.exists(path) ? IO.readText(path) : null, ids);
        IO.writeText(path, r.text);
        return 'Enabled:      ' + r.enabled.join(', ');
    }
    case 'classpath':
        IO.writeText(a[0], patchClasspath(IO.readText(a[0]), a[1]));
        return 'Classpath:    ' + a[1] + ' is first';
    case 'relpath':
        return relPath(a[0], a[1]);
    case 'role':
        IO.writeText(a[0], setRole(IO.exists(a[0]) ? IO.readText(a[0]) : null, a[1], a[2] || '', a[3] || '', a[4] || ''));
        return 'Role:         ' + a[1];
    case 'validseed':
        return validSeed(a[0]) ? 'yes' : 'no';
    case 'versionfile': {
        var v = versionFile(IO.readText(a[0]));
        if (!v.version || !v.url) { stop(a[0] + ' has no modVersion or directDownloadURL'); }
        if (!officialUrl(v.url) && a[1] !== 'any') { stop('the download link ' + v.url + ' is not on GitHub, so it was not used'); }
        return v.version + '\t' + v.url;
    }
    case 'findmod':
        return findUnpackedMod(a[0], a[1]);
    case 'sameversion':
        return sameVersion(a[0], a[1]) ? 'yes' : 'no';
    case 'samegame':
        return sameGameVersion(a[0], a[1]) ? 'yes' : 'no';
    case 'json': {
        var j = JSON.parse(IO.readText(a[0])), keys = a[1].split('.');
        for (var i = 0; i < keys.length; i++) { j = j === undefined || j === null ? undefined : j[keys[i]]; }
        if (j === undefined || j === null) { return ''; }
        if (Array.isArray(j)) { return j.map(function (x) { return typeof x === 'object' ? JSON.stringify(x) : String(x); }).join('\n'); }
        return typeof j === 'object' ? JSON.stringify(j) : String(j);
    }
    default:
        stop('unknown command ' + cmd);
    }
}

if (typeof module !== 'undefined' && typeof require === 'function') {
    module.exports = { parseLooseJson: parseLooseJson, modInfo: modInfo, modDir: modDir, enableMods: enableMods,
        patchClasspath: patchClasspath, relPath: relPath, setRole: setRole, validSeed: validSeed,
        versionFile: versionFile, sameVersion: sameVersion, sameGameVersion: sameGameVersion,
        findUnpackedMod: findUnpackedMod, officialUrl: officialUrl, run: run };
    if (require.main === module) {
        try {
            var out = run(process.argv.slice(2));
            if (out !== undefined && out !== '') { process.stdout.write(String(out) + '\n'); }
        } catch (e) {
            process.stderr.write(String(e.message || e) + '\n');
            process.exit(1);
        }
    }
}
