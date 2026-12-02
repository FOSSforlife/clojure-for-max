(ns clojure-for-max.engine
  "SCI-based Clojure interpreter for Max's v8 object.

  This namespace knows nothing about Max's globals. Everything Max-specific
  (post, outlet, Task, File...) is passed in as a `host` JS object by
  javascript/glue.js, which keeps the engine testable under plain node."
  (:require [clojure.string :as str]
            [sci.core :as sci]))

;; ---------------------------------------------------------------------------
;; Value conversion

(defn- ->clj
  "Max atom -> Clojure value. Max symbols become keywords."
  [x]
  (if (string? x) (keyword x) x))

(defn- ->atoms
  "Clojure value -> flat JS array of Max atoms."
  [x]
  (let [atom* (fn [v]
                (cond
                  (number? v) v
                  (string? v) v
                  (keyword? v) (if-let [n (namespace v)] (str n "/" (name v)) (name v))
                  (symbol? v) (str v)
                  (true? v) 1
                  (false? v) 0
                  :else (pr-str v)))]
    (->> (if (sequential? x) (flatten x) [x])
         (remove nil?)
         (map atom*)
         (into-array))))

(defn- show [x] (if (string? x) x (pr-str x)))

;; ---------------------------------------------------------------------------
;; Instance state

(defn- error-message [e]
  (let [{:keys [file line column]} (ex-data e)
        loc (when line (str " (" (or file "<eval>") ":" line ":" column ")"))]
    (str (or (ex-message e) (str e)) loc)))

(defn- make-instance [^js host]
  (let [state (atom {:ctx nil :ns nil :listeners {} :tasks #{} :main nil})
        post! (fn [s] (.post host s))
        err!  (fn [s] (.error host s))

        ;; println & friends: each print call becomes one or more Max posts
        print-fn (fn [s]
                   (when-not (= s "\n")
                     (run! post! (str/split-lines s))))

        ;; --- functions exposed to Clojure code -------------------------------
        out (fn [n & xs] (.outlet host n (->atoms xs)) nil)
        send (fn [receiver & xs] (.send host (first (->atoms receiver)) (->atoms xs)) nil)
        post (fn [& xs] (post! (str/join " " (map show xs))) nil)
        error (fn [& xs] (err! (str/join " " (map show xs))) nil)

        schedule (fn [ms repeat? f]
                   (let [task (volatile! nil)
                         run (fn []
                               (when-not repeat? (swap! state update :tasks disj @task))
                               (try (f) (catch :default e (err! (error-message e)))))]
                     (vreset! task (.schedule host ms repeat? run))
                     (swap! state update :tasks conj @task)
                     @task))
        cancel (fn [task]
                 (.cancel host task)
                 (swap! state update :tasks disj task)
                 nil)

        listen (fn [inlet selector f]
                 (swap! state assoc-in [:listeners [inlet (keyword selector)]] f)
                 nil)
        unlisten (fn [inlet selector]
                   (swap! state update :listeners dissoc [inlet (keyword selector)])
                   nil)

        max-ns {'out out
                'send send
                'post post
                'error error
                'after (fn [ms f] (schedule ms false f))
                'every (fn [ms f] (schedule ms true f))
                'cancel cancel
                'listen listen
                'unlisten unlisten}

        load-source!
        (fn [file]
          (let [src (.readFile host file)]
            (when (nil? src)
              (throw (ex-info (str "can't find file: " file " (is it in Max's search path?)") {})))
            src))

        load-fn
        (fn [{:keys [namespace]}]
          (let [path (str/replace (munge (str namespace)) "." "/")
                base (last (str/split path #"/"))
                candidates (for [p [path base] ext [".cljs" ".cljc" ".clj"]] (str p ext))]
            (some (fn [f] (when-let [src (.readFile host f)] {:file f :source src}))
                  candidates)))

        new-ctx (fn []
                  (sci/init {:namespaces {'clojure.core max-ns 'max max-ns}
                             :classes {'js js/globalThis :allow :all}
                             :load-fn load-fn}))

        eval! (fn [code file]
                (let [{:keys [ctx ns]} @state
                      {:keys [val ns]} (sci/binding [sci/file file]
                                         (sci/eval-string+ ctx code (when ns {:ns ns})))]
                  (swap! state assoc :ns ns)
                  val))

        reset-state! (fn []
                       (run! #(.cancel host %) (:tasks @state))
                       (swap! state assoc :ctx (new-ctx) :ns nil :listeners {} :tasks #{}))

        load-file! (fn [file]
                     (eval! (load-source! file) file)
                     (swap! state assoc :main file)
                     (post! (str "c4m: loaded " file)))

        call-fn (fn [sel args]
                  (let [{:keys [ctx ns]} @state
                        v (sci/binding [sci/ns (or ns @sci/ns)]
                            (sci/resolve ctx (symbol sel)))]
                    (if (and v (ifn? @v))
                      (apply @v args)
                      (err! (str "c4m: no handler for message '" sel "'")))))

        dispatch
        (fn [inlet sel args]
          (let [args (vec args)
                ;; OSC from [udpreceive]: "/note 60" behaves like "note 60"
                sel (if (and (zero? inlet) (str/starts-with? sel "/")) (subs sel 1) sel)
                code (fn [] (str/join " " (map str args)))]
            (cond
              (and (zero? inlet) (#{"eval-string" "eval"} sel))
              (post! (str "c4m> " (pr-str (eval! (code) nil))))

              (and (zero? inlet) (str/starts-with? sel "("))
              (post! (str "c4m> " (pr-str (eval! (str/join " " (cons sel args)) nil))))

              (and (zero? inlet) (= "load" sel)) (do (reset-state!) (load-file! (first args)))
              (and (zero? inlet) (= "reload" sel)) (if-let [f (:main @state)]
                                                     (do (reset-state!) (load-file! f))
                                                     (err! "c4m: nothing to reload"))
              (and (zero? inlet) (= "reset" sel)) (do (reset-state!) (post! "c4m: reset"))

              :else
              (let [cargs (map ->clj args)
                    {:keys [listeners]} @state]
                (if-let [f (get listeners [inlet (keyword sel)])]
                  (apply f cargs)
                  (if-let [f (get listeners [inlet :any])]
                    (apply f (keyword sel) cargs)
                    (if (and (zero? inlet) (not (#{"bang" "int" "float" "list"} sel)))
                      (call-fn sel cargs)
                      (err! (str "c4m: no listener for '" sel "' on inlet " inlet)))))))))

        guard (fn [f] (fn [& xs]
                        (try (apply f xs)
                             (catch :default e (err! (error-message e)) nil))))]

    (sci/alter-var-root sci/print-fn (constantly print-fn))
    (sci/alter-var-root sci/print-err-fn (constantly print-fn))
    (reset-state!)
    #js {:dispatch (guard (fn [inlet sel args] (dispatch inlet sel args) nil))
         :evalString (guard (fn [code] (eval! code nil)))
         :loadFile (guard load-file!)
         :reset (guard reset-state!)}))

(defn init []
  (set! (.-__clojureForMax js/globalThis) #js {:create make-instance}))
