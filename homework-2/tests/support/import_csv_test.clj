(ns support.import-csv-test
  (:require [clojure.test :refer [deftest is testing]]
            [support.importers :as importers]
            [support.importers.csv :as csv]
            [support.test-helpers :refer [fixture]]))

(defn- parse-error-message [text]
  (try (csv/parse text) nil
       (catch clojure.lang.ExceptionInfo e
         (is (= :parse-error (:type (ex-data e))))
         (ex-message e))))

(deftest sample-file-imports-all-50-tickets
  (let [{:keys [summary tickets]} (importers/import-text :csv (fixture "sample_tickets.csv"))]
    (is (= {:format "csv" :total 50 :successful 50 :failed 0 :errors []} summary))
    (is (= 50 (count tickets)))
    (let [first-ticket (first tickets)]
      (is (= "CUST-1000" (:customer_id first-ticket)))
      (is (= ["account" "vip"] (:tags first-ticket)))
      (is (= {:source "web_form" :browser "Chrome 120" :device_type "desktop"} (:metadata first-ticket)))
      (is (= "2026-01-01T00:15:00Z" (:created_at first-ticket))))))

(deftest quoted-fields-follow-rfc-4180
  (let [text (str "customer_id,customer_email,customer_name,subject,description\n"
                  "C1,a@example.com,\"Doe, Jane\",\"Say \"\"hi\"\"\",\"Line one\nline two of the description\"\n")
        [{:keys [data]}] (csv/parse text)]
    (is (= "Doe, Jane" (:customer_name data)))
    (is (= "Say \"hi\"" (:subject data)))
    (is (= "Line one\nline two of the description" (:description data)))))

(deftest invalid-rows-are-reported-and-valid-rows-kept
  (let [{:keys [summary tickets]} (importers/import-text :csv (fixture "invalid_tickets.csv"))
        by-record (into {} (map (juxt :record identity)) (:errors summary))
        fields (fn [n] (set (map :field (:errors (by-record n)))))]
    (is (= [6 1 5] [(:total summary) (:successful summary) (:failed summary)]))
    (is (= "CUST-1" (:customer_id (first tickets))))
    (is (= #{"customer_email"} (fields 2)))
    (is (= 3 (:line (by-record 2))) "line counts the header as line 1")
    (is (= #{"description"} (fields 3)))
    (is (= #{"priority" "status" "metadata.source"} (fields 4)))
    (is (= #{"customer_id" "customer_name"} (fields 5)))))

(deftest rows-with-wrong-column-count-fail-individually
  (let [rows (csv/parse (fixture "invalid_tickets.csv"))
        row6 (nth rows 5)]
    (is (= 6 (:record row6)))
    (is (= [{:field "row" :message "expected 8 columns, got 9"}] (:errors row6)))
    (is (nil? (:data row6)))))

(deftest unreadable-files-raise-parse-errors
  (testing "unterminated quote"
    (is (re-find #"Malformed CSV" (parse-error-message (fixture "malformed.csv")))))
  (testing "empty file"
    (is (= "CSV file is empty" (parse-error-message (fixture "empty.csv")))))
  (testing "no ticket header"
    (is (re-find #"header" (parse-error-message (fixture "no_header.csv"))))))

(deftest blank-cells-bom-and-unknown-columns
  (let [text (str "﻿Customer_ID, customer_email ,customer_name,subject,description,priority,tags,favourite_color\n"
                  "C1,a@example.com,Ann,Hello,Description long enough,,  ;  ,blue\n")
        [{:keys [data]}] (csv/parse text)]
    (is (= "C1" (:customer_id data)) "BOM stripped, header trimmed and lower-cased")
    (is (not (contains? data :priority)) "blank cell is treated as absent")
    (is (= [] (:tags data)))
    (is (= "blue" (:favourite_color data)) "parser keeps it...")
    (is (not (contains? (-> (importers/import-text :csv text) :tickets first) :favourite_color))
        "...but the built ticket drops unknown columns")))
