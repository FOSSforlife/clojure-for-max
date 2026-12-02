;; [v8 c4m.js hello.cljs ins 2 outs 2]
(ns hello
  (:require [scales :refer [major]]))

(post "hello from Clojure!" {:answer (* 6 7)})

;; inlet 0 messages call functions by name: [note 60 100( -> (note 60 100)
(defn note [pitch vel]
  (out 0 pitch vel))

;; Max symbols arrive as keywords: [mode fast(
(def speed (atom 500))
(defn mode [m]
  (reset! speed (case m :fast 100 :slow 1000 500))
  (post "speed is now" @speed))

;; plays a major scale up from root out outlet 1
(defn scale [root]
  (doseq [[i p] (map-indexed vector (major root))]
    (after (* i @speed) #(out 1 :note p 100))))

;; listen for numbers on inlet 1
(listen 1 :int (fn [n] (out 0 (* n 2))))
(listen 1 :list (fn [& xs] (out 0 (reduce + xs))))

;; a metronome you can start/stop: [start( [stop(
(def metro (atom nil))
(defn start [] (reset! metro (every @speed #(out 1 :tick))))
(defn stop [] (some-> @metro cancel))
