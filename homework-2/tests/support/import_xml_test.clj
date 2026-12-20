(ns support.import-xml-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [support.importers :as importers]
            [support.importers.xml :as xml]
            [support.test-helpers :refer [fixture]]))

(defn- parse-error-message [text]
  (try (xml/parse text) nil
       (catch clojure.lang.ExceptionInfo e
         (is (= :parse-error (:type (ex-data e))))
         (ex-message e))))

(deftest sample-file-imports-all-30-tickets
  (let [{:keys [summary tickets]} (importers/import-text :xml (fixture "sample_tickets.xml"))
        t (first tickets)]
    (is (= [30 30 0] ((juxt :total :successful :failed) summary)))
    (is (vector? (:tags t)))
    (is (seq (:tags t)))
    (is (contains? (:metadata t) :source))
    (is (= (str/trim (:subject t)) (:subject t)) "element text is trimmed")))

(deftest invalid-records-and-foreign-elements-are-reported
  (let [{:keys [summary]} (importers/import-text :xml (fixture "invalid_tickets.xml"))
        by-record (into {} (map (juxt :record identity)) (:errors summary))]
    (is (= [3 1 2] ((juxt :total :successful :failed) summary)))
    (is (= #{"customer_email" "description" "priority"} (set (map :field (:errors (by-record 2))))))
    (is (re-find #"unexpected element <note>" (-> (by-record 3) :errors first :message)))))

(deftest malformed-xml-raises-parse-error
  (is (re-find #"^Malformed XML" (parse-error-message (fixture "malformed.xml")))))

(deftest wrong-root-element-raises-parse-error
  (is (= "XML root element must be <tickets>, got <orders>" (parse-error-message (fixture "wrong_root.xml")))))

(deftest external-entities-are-never-resolved
  (let [msg (parse-error-message (fixture "xxe.xml"))]
    (is (some? msg) "DTD processing is off, so the entity is undeclared and parsing fails")
    (is (not (str/includes? msg "root:")) "nothing from /etc/passwd leaks into the error"))
  (is (= 1 (count (xml/parse "<!DOCTYPE tickets><tickets><ticket/></tickets>")))
      "a benign DOCTYPE is ignored, not rejected"))
