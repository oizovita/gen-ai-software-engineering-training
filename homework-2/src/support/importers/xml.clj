(ns support.importers.xml
  "XML → raw ticket maps.

    <tickets>
      <ticket>
        <customer_id>C-1</customer_id> ...
        <tags><tag>login</tag><tag>2fa</tag></tags>
        <metadata><source>email</source><device_type>mobile</device_type></metadata>
      </ticket>
    </tickets>

  DTD processing and external entities are disabled to rule out XXE: a
  DOCTYPE is ignored, and entity references fail to parse."
  (:require [clojure.data.xml :as xml]
            [clojure.string :as str]))

(defn- parse-error [msg]
  (ex-info msg {:type :parse-error}))

(defn- elements [node] (filter map? (:content node)))

(defn- text [node] (str/trim (apply str (filter string? (:content node)))))

(defn- element->ticket [node]
  (reduce (fn [acc child]
            (case (:tag child)
              :tags (assoc acc :tags (->> (elements child) (map text) (remove str/blank?) vec))
              :metadata (let [m (into {} (for [c (elements child)
                                               :let [v (text c)]
                                               :when (not (str/blank? v))]
                                           [(:tag c) v]))]
                          (cond-> acc (seq m) (assoc :metadata m)))
              (let [v (text child)]
                (cond-> acc (not (str/blank? v)) (assoc (:tag child) v)))))
          {}
          (elements node)))

(defn parse
  "Returns a vector of {:record n :data map} or {:record n :errors [...]}.
  Throws ex-info {:type :parse-error} for malformed XML or a wrong root."
  [^String text]
  (let [root (try
               (let [doc (xml/parse-str text :support-dtd false :supporting-external-entities false)]
                 ;; parse is lazy; force the whole tree so syntax errors surface here
                 (doall (tree-seq map? :content doc))
                 doc)
               (catch Exception e
                 (throw (parse-error (str "Malformed XML: " (ex-message e))))))]
    (when-not (= :tickets (:tag root))
      (throw (parse-error (str "XML root element must be <tickets>, got <" (name (:tag root)) ">"))))
    (vec
     (map-indexed
      (fn [i node]
        (if (= :ticket (:tag node))
          {:record (inc i) :data (element->ticket node)}
          {:record (inc i) :errors [{:field "record"
                                     :message (str "unexpected element <" (name (:tag node)) ">, expected <ticket>")}]}))
      (elements root)))))
