(ns support.import-json-test
  (:require [clojure.test :refer [deftest is]]
            [support.importers :as importers]
            [support.importers.json :as json]
            [support.test-helpers :refer [fixture]]))

(defn- parse-error-message [text]
  (try (json/parse text) nil
       (catch clojure.lang.ExceptionInfo e
         (is (= :parse-error (:type (ex-data e))))
         (ex-message e))))

(deftest sample-file-imports-all-20-tickets
  (let [{:keys [summary tickets]} (importers/import-text :json (fixture "sample_tickets.json"))]
    (is (= [20 20 0] ((juxt :total :successful :failed) summary)))
    (is (every? :id tickets))
    (is (every? #(contains? #{"web_form" "email" "api" "chat" "phone"} (get-in % [:metadata :source])) tickets))))

(deftest object-with-tickets-array-is-accepted
  (let [records (json/parse "{\"tickets\": [{\"subject\": \"a\"}, {\"subject\": \"b\"}]}")]
    (is (= [1 2] (map :record records)))
    (is (= ["a" "b"] (map (comp :subject :data) records)))))

(deftest invalid-records-are-reported-per-record
  (let [{:keys [summary]} (importers/import-text :json (fixture "invalid_tickets.json"))
        fields (into {} (map (juxt :record #(set (map :field (:errors %))))) (:errors summary))]
    (is (= [5 1 4] ((juxt :total :successful :failed) summary)))
    (is (= #{"customer_email"} (fields 2)))
    (is (= #{"subject"} (fields 3)))
    (is (= #{"tags" "metadata.device_type"} (fields 4)))
    (is (= #{"record"} (fields 5)))))

(deftest malformed-json-raises-parse-error
  (is (re-find #"^Malformed JSON" (parse-error-message (fixture "malformed.json"))))
  (is (re-find #"^Malformed JSON" (parse-error-message ""))))

(deftest unexpected-top-level-shape-raises-parse-error
  (is (re-find #"array of tickets" (parse-error-message (fixture "wrong_shape.json"))))
  (is (re-find #"array of tickets" (parse-error-message "42"))))
