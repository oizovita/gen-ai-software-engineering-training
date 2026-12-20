(ns support.importers.csv
  "CSV → raw ticket maps. RFC 4180 quoting via clojure.data.csv.

  Layout: header row first, column order free, unknown columns ignored.
  `tags` is one column with `;`-separated values; metadata is flattened into
  `metadata_source`, `metadata_browser`, `metadata_device_type`.
  Empty cells count as absent so model defaults apply."
  (:require [clojure.data.csv :as csv]
            [clojure.string :as str]))

(def ^:private metadata-columns
  {"metadata_source" :source
   "metadata_browser" :browser
   "metadata_device_type" :device_type})

(defn- parse-error [msg]
  (ex-info msg {:type :parse-error}))

(defn- row->ticket [header row]
  (reduce (fn [acc [col value]]
            (let [value (str/trim value)]
              (cond
                (str/blank? value) acc
                (= col "tags") (assoc acc :tags (->> (str/split value #";")
                                                     (map str/trim)
                                                     (remove str/blank?)
                                                     vec))
                (metadata-columns col) (assoc-in acc [:metadata (metadata-columns col)] value)
                :else (assoc acc (keyword col) value))))
          {}
          (map vector header row)))

(defn parse
  "Returns a vector of {:record n :line n :data map} or {:record n :line n
  :errors [...]} for rows with the wrong column count. `:record` is the
  1-based data row; `:line` assumes one physical line per row (header = 1).
  Throws ex-info {:type :parse-error} for files that cannot be read at all."
  [^String text]
  (let [rows (try
               (doall (csv/read-csv (str/replace text #"^﻿" "")))
               (catch Exception e
                 (throw (parse-error (str "Malformed CSV: " (ex-message e))))))
        rows (remove #(every? str/blank? %) rows)]
    (when (empty? rows)
      (throw (parse-error "CSV file is empty")))
    (let [header (mapv (comp str/lower-case str/trim) (first rows))]
      (when-not (some #{"customer_email" "subject"} header)
        (throw (parse-error "CSV header row is missing or does not contain ticket columns")))
      (vec
       (map-indexed
        (fn [i row]
          (let [base {:record (inc i) :line (+ i 2)}]
            (if (not= (count row) (count header))
              (assoc base :errors [{:field "row"
                                    :message (format "expected %d columns, got %d"
                                                     (count header) (count row))}])
              (assoc base :data (row->ticket header row)))))
        (rest rows))))))
