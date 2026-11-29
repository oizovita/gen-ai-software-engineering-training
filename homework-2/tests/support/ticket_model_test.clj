(ns support.ticket-model-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [support.model :as model]
            [support.test-helpers :refer [valid-ticket]]))

(defn- errors-for [schema data]
  (into {} (map (juxt :field :message)) (model/validate schema data)))

(deftest valid-ticket-passes
  (is (nil? (model/validate model/TicketInput (valid-ticket))))
  (is (nil? (model/validate model/TicketInput
                            (valid-ticket {:category "billing_question" :priority "urgent" :status "in_progress"
                                           :assigned_to "agent.kim" :resolved_at nil :tags ["a" "b"]
                                           :created_at "2026-01-01T10:00:00Z"
                                           :metadata {:source "chat" :browser "Firefox" :device_type "tablet"}})))))

(deftest missing-required-fields-are-reported
  (let [errors (errors-for model/TicketInput {})]
    (is (= #{"customer_id" "customer_email" "customer_name" "subject" "description"} (set (keys errors))))
    (is (every? #(= "is required" %) (vals errors))))
  (testing "empty strings count as missing for id and name"
    (is (= "is required" (get (errors-for model/TicketInput (valid-ticket {:customer_id ""})) "customer_id")))))

(deftest email-format-is-validated
  (doseq [bad ["plain" "no-at.example.com" "a@b" "a b@example.com" "@example.com"]]
    (is (= "must be a valid email address"
           (get (errors-for model/TicketInput (valid-ticket {:customer_email bad})) "customer_email"))
        bad))
  (is (nil? (model/validate model/TicketInput (valid-ticket {:customer_email "first.last+tag@sub.example.co"})))))

(deftest subject-length-bounds
  (is (contains? (errors-for model/TicketInput (valid-ticket {:subject ""})) "subject"))
  (is (nil? (model/validate model/TicketInput (valid-ticket {:subject "x"}))))
  (is (nil? (model/validate model/TicketInput (valid-ticket {:subject (str/join (repeat 200 "x"))}))))
  (is (= "must be 1-200 characters"
         (get (errors-for model/TicketInput (valid-ticket {:subject (str/join (repeat 201 "x"))})) "subject"))))

(deftest description-length-bounds
  (is (contains? (errors-for model/TicketInput (valid-ticket {:description "123456789"})) "description"))
  (is (nil? (model/validate model/TicketInput (valid-ticket {:description "1234567890"}))))
  (is (nil? (model/validate model/TicketInput (valid-ticket {:description (str/join (repeat 2000 "d"))}))))
  (is (contains? (errors-for model/TicketInput (valid-ticket {:description (str/join (repeat 2001 "d"))})) "description")))

(deftest enum-fields-reject-unknown-values
  (let [errors (errors-for model/TicketInput (valid-ticket {:category "sales" :priority "p0" :status "open"}))]
    (is (str/starts-with? (get errors "category") "must be one of: account_access"))
    (is (str/starts-with? (get errors "priority") "must be one of: urgent"))
    (is (str/starts-with? (get errors "status") "must be one of: new"))))

(deftest nested-metadata-and-types-are-validated
  (let [errors (errors-for model/TicketInput (valid-ticket {:metadata {:source "fax" :device_type "watch"}
                                                            :tags "not-a-list"
                                                            :created_at "yesterday"}))]
    (is (contains? errors "metadata.source"))
    (is (contains? errors "metadata.device_type"))
    (is (contains? errors "tags"))
    (is (str/includes? (get errors "created_at") "ISO-8601"))))

(deftest build-ticket-applies-defaults
  (let [t (model/build-ticket (assoc (valid-ticket) :unknown "dropped" :id "client-id"))]
    (is (re-matches #"[0-9a-f-]{36}" (:id t)))
    (is (not= "client-id" (:id t)))
    (is (= ["other" "medium" "new" [] {} nil nil nil]
           ((juxt :category :priority :status :tags :metadata :resolved_at :assigned_to :classification) t)))
    (is (= (:created_at t) (:updated_at t)))
    (is (not (contains? t :unknown))))
  (testing "a provided created_at (e.g. from an import) is kept"
    (is (= "2025-05-01T00:00:00Z" (:created_at (model/build-ticket (valid-ticket {:created_at "2025-05-01T00:00:00Z"})))))))

(deftest apply-update-merges-and-stamps-resolution
  (let [t (model/build-ticket (valid-ticket {:metadata {:source "email"}}))
        u (model/apply-update t {:status "resolved" :metadata {:device_type "mobile"} :id "hijack" :created_at "2000-01-01T00:00:00Z"})]
    (is (= (:id t) (:id u)))
    (is (= (:created_at t) (:created_at u)))
    (is (= {:source "email" :device_type "mobile"} (:metadata u)))
    (is (= "resolved" (:status u)))
    (is (some? (:resolved_at u)))
    (testing "partial update schema accepts a single field but still validates it"
      (is (nil? (model/validate model/TicketUpdate {:priority "low"})))
      (is (some? (model/validate model/TicketUpdate {:customer_email "nope"}))))))
