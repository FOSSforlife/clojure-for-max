// Runs javascript/c4m.js inside a node vm context with fake Max globals.
import { readFileSync, existsSync } from "node:fs";
import { join } from "node:path";
import vm from "node:vm";
import assert from "node:assert/strict";

const examples = new URL("../examples/", import.meta.url).pathname;
const log = { post: [], error: [], out: [], sent: [] };
const tasks = [];

class File {
  constructor(name) {
    const p = join(examples, name);
    this.isopen = existsSync(p);
    this.data = this.isopen ? readFileSync(p, "utf8") : "";
    this.position = 0;
    this.eof = this.data.length;
  }
  readstring(n) { const s = this.data.slice(this.position, this.position + n); this.position += s.length; return s; }
  close() {}
}
class Task {
  constructor(fn) { this.fn = fn; tasks.push(this); }
  schedule(ms) { this.ms = ms; this.once = true; }
  repeat() { this.repeating = true; }
  cancel() { this.cancelled = true; }
}

const ctx = vm.createContext({
  jsarguments: ["c4m.js", "hello.cljs", "ins", "2", "outs", "2"],
  post: (s) => log.post.push(s.trimEnd()),
  error: (s) => log.error.push(s.trimEnd()),
  outlet: (n, ...a) => log.out.push([n, ...a.flat()]),
  messnamed: (name, ...a) => log.sent.push([name, ...a]),
  File, Task, inlet: 0, messagename: "",
});
vm.runInContext(readFileSync(new URL("../javascript/c4m.js", import.meta.url), "utf8"), ctx);

const send = (inlet, sel, ...args) => {
  ctx.inlet = inlet; ctx.messagename = sel;
  if (sel === "bang") ctx.bang();
  else if (sel === "int") ctx.msg_int(args[0]);
  else if (sel === "list") ctx.list(...args);
  else ctx.anything(...args);
};
const lastOut = () => log.out.at(-1);

assert.equal(ctx.inlets, 2); assert.equal(ctx.outlets, 2);
assert.match(log.post[0], /hello from Clojure!/);
assert.match(log.post.at(-1), /loaded hello.cljs/);

send(0, "note", 60, 100);            assert.deepEqual(lastOut(), [0, 60, 100]);
send(0, "mode", "fast");             assert.equal(log.post.at(-1), "speed is now 100");
send(1, "int", 21);                  assert.deepEqual(lastOut(), [0, 42]);
send(1, "list", 1, 2, 3);            assert.deepEqual(lastOut(), [0, 6]);

send(0, "scale", 60);
const scaleTasks = tasks.filter((t) => t.once);
assert.equal(scaleTasks.length, 8);
assert.deepEqual(scaleTasks.map((t) => t.ms), [0, 100, 200, 300, 400, 500, 600, 700]);
scaleTasks.forEach((t) => t.fn());
assert.deepEqual(lastOut(), [1, "note", 72, 100]);

send(0, "eval-string", "(+ 1 2)");   assert.equal(log.post.at(-1), "c4m> 3");
send(0, "(out", "0", "(str", "\"a\"", ":b))"); assert.deepEqual(lastOut(), [0, "a:b"]);
send(0, "eval-string", '(println "line1\\nline2")');
assert.deepEqual(log.post.slice(-3), ["line1", "line2", "c4m> nil"]);
send(0, "eval-string", "(send \"foo\" :bar 1)"); assert.deepEqual(log.sent.at(-1), ["foo", "bar", 1]);
send(0, "eval-string", "(js/Math.round 2.6)"); assert.equal(log.post.at(-1), "c4m> 3");

send(0, "start");
const metro = tasks.at(-1); assert.ok(metro.repeating); metro.fn(); assert.deepEqual(lastOut(), [1, "tick"]);
send(0, "stop"); assert.ok(metro.cancelled);

// errors are reported, not thrown
send(0, "eval-string", "(throw (ex-info \"boom\" {}))"); assert.match(log.error.at(-1), /^boom \(<eval>:1:1\)$/);
send(0, "nope");                     assert.match(log.error.at(-1), /no handler for message 'nope'/);
send(2, "bang");                     assert.match(log.error.at(-1), /no listener for 'bang' on inlet 2/);
send(0, "eval-string", "(out 5 1)"); assert.match(log.error.at(-1), /no outlet 5/);

// reload resets state and re-reads the file
send(0, "start"); const m2 = tasks.at(-1);
send(0, "reload"); assert.ok(m2.cancelled); assert.match(log.post.at(-1), /loaded hello.cljs/);
send(0, "eval-string", "@speed"); assert.equal(log.post.at(-1), "c4m> 500");

console.log("all smoke tests passed");
console.log("errors seen:", log.error);

// OSC-style selectors from [udpreceive]
send(0, "/eval", "(+ 40 2)");        assert.equal(log.post.at(-1), "c4m> 42");
send(0, "/note", 61, 99);            assert.deepEqual(lastOut(), [0, 61, 99]);
console.log("osc tests passed");
