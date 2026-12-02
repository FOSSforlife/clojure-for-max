(ns scales)

(def intervals {:major [0 2 4 5 7 9 11 12]
                :minor [0 2 3 5 7 8 10 12]})

(defn major [root] (map #(+ root %) (:major intervals)))
(defn minor [root] (map #(+ root %) (:minor intervals)))
