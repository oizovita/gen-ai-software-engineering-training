(ns support.importers
  "Format detection and the shared validate-and-build step for bulk import."
  (:require [clojure.string :as str]
            [support.importers.csv :as csv]
            [support.importers.json :as json]
            [support.importers.xml :as xml]
            [support.model :as model]))

(def parsers {:csv csv/parse :json json/parse :xml xml/parse})

(defn detect-format
  "Picks the format from an explicit override, the file extension, then the
  content type. Returns :csv, :json, :xml or nil."
  [{:keys [format filename content-type]}]
  (let [by-name {"csv" :csv "json" :json "xml" :xml}]
    (or (some-> format str/lower-case by-name)
        (some->> filename str/lower-case (re-find #"\.(csv|json|xml)$") second by-name)
        (when content-type
          (let [ct (str/lower-case content-type)]
            (cond
              (str/includes? ct "csv") :csv
              (str/includes? ct "json") :json
              (str/includes? ct "xml") :xml))))))

(defn import-text
  "Parses `text` as `fmt` and validates every record. Returns
  {:summary {:total :successful :failed :errors} :tickets [built tickets]}.
  Throws ex-info {:type :parse-error} when the file itself is unreadable."
  [fmt text]
  (let [results (for [{:keys [data errors] :as rec} ((parsers fmt) text)]
                  (let [errors (or errors (model/validate model/TicketInput data))]
                    (if errors
                      {:error (-> rec (dissoc :data) (assoc :errors errors))}
                      {:ticket (model/build-ticket data)})))
        tickets (vec (keep :ticket results))
        errors (vec (keep :error results))]
    {:tickets tickets
     :summary {:format (name fmt)
               :total (count results)
               :successful (count tickets)
               :failed (count errors)
               :errors errors}}))
