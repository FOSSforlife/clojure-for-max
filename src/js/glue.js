// ---------------------------------------------------------------------------
// clojure-for-max: Max-facing glue. Appended after the compiled SCI engine.
//
// Usage in a patch:   [v8 c4m.js main.cljs ins 2 outs 3]
//
// NOTE: every top-level *function* in a Max js/v8 script becomes a message
// handler, so helpers live inside closures and only Max handlers are top-level.
// ---------------------------------------------------------------------------

autowatch = 0;

var __c4m_opts = (function (args) {
  var opts = { ins: 1, outs: 1, main: null };
  for (var i = 1; i < args.length; i++) {
    var a = String(args[i]);
    if ((a === "ins" || a === "outs") && i + 1 < args.length) opts[a] = Number(args[++i]) | 0;
    else if (opts.main === null) opts.main = a;
  }
  return opts;
})(jsarguments);

inlets = Math.max(1, __c4m_opts.ins);
outlets = Math.max(1, __c4m_opts.outs);

var __c4m = (function () {
  var readFile = function (path) {
    var f = new File(path, "read");
    if (!f.isopen) return null;
    var chunks = [];
    while (f.position < f.eof) {
      var s = f.readstring(4096);
      if (s === null || s === undefined || s.length === 0) break;
      chunks.push(s);
    }
    f.close();
    return chunks.join("");
  };

  var host = {
    post: function (s) { post(s + "\n"); },
    error: function (s) { error(s + "\n"); },
    outlet: function (n, atoms) {
      if (n < 0 || n >= outlets) throw new Error("no outlet " + n + " (this object has " + outlets + ")");
      if (atoms.length === 0) outlet(n, "bang");
      else if (atoms.length === 1) outlet(n, atoms[0]);
      else outlet(n, atoms);
    },
    send: function (name, atoms) { messnamed.apply(null, [name].concat(atoms)); },
    schedule: function (ms, repeat, fn) {
      var t = new Task(fn);
      if (repeat) { t.interval = ms; t.repeat(); }
      else t.schedule(ms);
      return t;
    },
    cancel: function (t) { t.cancel(); },
    readFile: readFile
  };

  var engine = globalThis.__clojureForMax.create(host);
  if (__c4m_opts.main) engine.loadFile(__c4m_opts.main);
  return engine;
})();

function bang() { __c4m.dispatch(inlet, "bang", []); }
function msg_int(v) { __c4m.dispatch(inlet, "int", [v]); }
function msg_float(v) { __c4m.dispatch(inlet, "float", [v]); }
function list() { __c4m.dispatch(inlet, "list", Array.prototype.slice.call(arguments)); }
function anything() { __c4m.dispatch(inlet, messagename, Array.prototype.slice.call(arguments)); }
