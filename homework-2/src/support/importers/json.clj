(ns support.importers.json
  "JSON → raw ticket maps. Accepts a top-level array of ticket objects or an
  object with a `tickets` array."
  (:require [jsonista.core :as j]))

(def ^:private mapper (j/object-mapper {:decode-key-fn true}))

(defn- parse-error [msg]
  (ex-info msg {:type :parse-error}))

(defn parse
  "Returns a vector of {:record n :data map} or {:record n :errors [...]}.
  Throws ex-info {:type :parse-error} for invalid JSON or an unexpected shape."
  [^String text]
  (let [doc (try
              (j/read-value text mapper)
              (catch Exception e
                (throw (parse-error (str "Malformed JSON: " (ex-message e))))))
        records (cond
                  (sequential? doc) doc
                  (and (map? doc) (sequential? (:tickets doc))) (:tickets doc)
                  :else (throw (parse-error "JSON must be an array of tickets or an object with a \"tickets\" array")))]
    (vec
     (map-indexed
      (fn [i rec]
        (if (map? rec)
          {:record (inc i) :data rec}
          {:record (inc i) :errors [{:field "record" :message "must be a JSON object"}]}))
      records))))
