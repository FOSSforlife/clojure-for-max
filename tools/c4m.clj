#!/usr/bin/env bb
;; Send OSC messages to a [udpreceive 7400] -> [v8 c4m.js ...] chain.
;;
;;   bb tools/c4m.clj eval '(out 0 :hello)'
;;   bb tools/c4m.clj eval < some-file.cljs      ; code from stdin
;;   bb tools/c4m.clj reload
;;   bb tools/c4m.clj note 60 100                ; calls (note 60 100)
;;
;; Env: C4M_HOST (default 127.0.0.1), C4M_PORT (default 7400)
(ns c4m
  (:import [java.net DatagramSocket DatagramPacket InetAddress]
           [java.nio ByteBuffer]))

(defn- osc-str [^String s]
  (let [b (.getBytes s "UTF-8")
        padded (* 4 (inc (quot (count b) 4)))]   ; always >= 1 null terminator
    (byte-array padded b)))

(defn- parse-arg [s]
  (cond (re-matches #"-?\d+" s) (Integer/parseInt s)
        (re-matches #"-?\d*\.\d+" s) (Float/parseFloat s)
        :else s))

(defn- osc-message [address args]
  (let [tags (apply str "," (map #(cond (int? %) "i" (float? %) "f" :else "s") args))
        enc (fn [a] (cond (int? a) (.array (.putInt (ByteBuffer/allocate 4) a))
                          (float? a) (.array (.putFloat (ByteBuffer/allocate 4) a))
                          :else (osc-str a)))]
    (byte-array (mapcat seq (concat [(osc-str address) (osc-str tags)] (map enc args))))))

(defn send! [address args]
  (let [host (or (System/getenv "C4M_HOST") "127.0.0.1")
        port (parse-long (or (System/getenv "C4M_PORT") "7400"))
        msg (osc-message address args)]
    (with-open [sock (DatagramSocket.)]
      (.send sock (DatagramPacket. msg (count msg) (InetAddress/getByName host) port)))))

(let [[cmd & args] *command-line-args*]
  (when-not cmd
    (binding [*out* *err*] (println "usage: c4m.clj <selector> [args...]  (eval reads stdin when no code given)"))
    (System/exit 1))
  (send! (str "/" cmd)
         (cond (and (= cmd "eval") (empty? args)) [(slurp *in*)]
               (= cmd "eval") [(clojure.string/join " " args)]
               :else (map parse-arg args))))
