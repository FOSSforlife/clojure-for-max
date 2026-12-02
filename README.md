# Clojure for Max

Clojure inside Max's `v8` object, built on [SCI](https://github.com/babashka/sci).
Inspired by [Scheme for Max](https://github.com/iainctduncan/scheme-for-max).

```
[v8 c4m.js main.cljs ins 2 outs 3]
```

Your Clojure file is loaded when the object is created. Messages into the
object call your functions, and your functions send messages out of the outlets.

## Install

Requires Max 9 (for the `v8` object).

```sh
pnpm install
pnpm build        # -> javascript/c4m.js
pnpm test         # runs the bundle in node with Max's globals faked
```

Then copy or symlink this repo into your Max packages folder
(`~/Documents/Max 9/Packages/clojure-for-max`). Max adds `javascript/` to its search path,
so `[v8 c4m.js]` works from any patch. Open `examples/c4m-demo.maxpat` to try it.

## Object arguments

`[v8 c4m.js <file> ins <n> outs <n>]`. All arguments are optional.

| arg      | meaning                                                                  |
|----------|--------------------------------------------------------------------------|
| `<file>` | `.cljs` file to load. It is looked up in Max's search path, including the patch's own folder. |
| `ins N`  | number of inlets (default 1)                                             |
| `outs N` | number of outlets (default 1)                                            |

## Messages into the object

| message                     | effect                                                            |
|-----------------------------|-------------------------------------------------------------------|
| `foo 1 2 bar` (inlet 0)     | calls `(foo 1 2 :bar)` in the namespace of the loaded file         |
| `eval-string "(+ 1 2)"`     | evaluates the code and posts the result                           |
| `(post :hi)`                | a message that starts with `(` is evaluated as code               |
| `load other.cljs`           | resets the interpreter and loads the file                         |
| `reload`                    | resets the interpreter and loads the last file again              |
| `reset`                     | gives you a fresh interpreter and cancels all timers              |
| `/foo ...` (OSC)            | same as `foo ...`, so `[udpreceive]` works directly (see below)    |
| anything else               | goes to listeners you registered with `listen`                    |

**Conversions.** Max symbols become **keywords**, so `[mode fast(` calls `(mode :fast)`.
On the way out, keywords and symbols become Max symbols, booleans become `1`/`0`,
seqs are flattened into lists, and `nil` is dropped.

## Functions available to Clojure

These functions work in every namespace. They also live in the `max` namespace, so
you can write `(:require [max :as m])` if you prefer explicit names.

| fn                              | does                                                       |
|---------------------------------|------------------------------------------------------------|
| `(out n & xs)`                  | sends to outlet `n`; `(out 0)` sends a bang, `(out 0 :foo 1)` sends the message `foo 1` |
| `(send "name" & xs)`            | sends to a `[receive name]`                                 |
| `(post & xs)` / `(error & xs)`  | prints to the Max console (`println` also works)            |
| `(after ms f)`                  | calls `f` once after `ms` and returns a handle              |
| `(every ms f)`                  | calls `f` every `ms` and returns a handle                   |
| `(cancel handle)`               | stops a timer started with `after` or `every`               |
| `(listen inlet sel f)`          | registers a handler. `sel` is `:bang`, `:int`, `:float`, `:list`, a message name like `:note`, or `:any`, which calls `(f sel & args)` |
| `(unlisten inlet sel)`          | removes that handler                                        |

`require` loads other namespaces from the search path: `my.lib` is looked up as
`my/lib.cljs`, then `lib.cljs` (`.cljc` and `.clj` are tried too).

Everything in the v8 global scope is available through `js/`, so you can use the
rest of Max's JS API:

```clojure
(def d (js/Dict. "settings"))
(.set d "tempo" 120)
(.peek (js/Buffer. "drums") 1 0 64)
```

## Live coding

The demo patch has `[udpreceive 7400]` wired into inlet 0. Send code to it from a
terminal or an editor with the babashka script:

```sh
bb tools/c4m.clj eval '(out 0 :hello)'
bb tools/c4m.clj eval < examples/hello.cljs
bb tools/c4m.clj reload
bb tools/c4m.clj note 60 100        # calls (note 60 100)
```

`C4M_HOST` and `C4M_PORT` set the destination. Any other OSC sender works too
(TouchOSC, etc.): the OSC address `/note` calls your `note` function.

From Nushell:

```nu
# eval the current selection / a snippet
def c4m [code: string] { bb tools/c4m.clj eval $code }

# hot-reload whenever a .cljs file changes
watch examples --glob=**/*.cljs {|| bb tools/c4m.clj reload }
```

## How it's built

- `src/clojure_for_max/engine.cljs`: the SCI context, the Max-facing functions, and message
  dispatch. It touches nothing Max-specific directly. Max's globals come in as a `host` object.
- `src/js/glue.js`: the Max side. It reads the object's arguments, sets up inlets
  and outlets, defines the `bang`/`msg_int`/`list`/`anything` handlers, and implements
  `host` with `outlet`, `messnamed`, `Task` and `File`.
- `shadow-cljs release` compiles the engine with advanced optimizations, and
  `scripts/bundle.mjs` concatenates it with the glue into one `javascript/c4m.js`.

## Caveats

- Timers use Max's `Task`, which runs on the low-priority (UI) thread, so timing
  is not sample-accurate. Use `[metro]`/transport and messages when timing matters.
- Message names that are JS globals in the v8 context (`post`, `outlet`, `eval`...)
  may be handled by Max before they reach Clojure. That's why evaluation uses
  `eval-string` rather than `eval`.
- Typing code straight into a message box is lossy, because Max tokenizes it (quotes and
  commas get eaten). For anything non-trivial, use `eval-string "..."`, files, or OSC.
