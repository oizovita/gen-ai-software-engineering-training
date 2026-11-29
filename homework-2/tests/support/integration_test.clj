(ns support.integration-test
  "End-to-end workflows against a real Jetty server on a random port."
  (:require [clojure.test :refer [deftest is testing]]
            [support.http-client :as http :refer [with-server]]
            [support.test-helpers :refer [fixture valid-ticket]]))

(deftest complete-ticket-lifecycle
  (with-server
    (fn [base]
      (let [created (http/request :post (str base "/tickets") (valid-ticket {:description "I cannot access my account, 2FA is broken"}))
            id (get-in created [:body :id])
            url (str base "/tickets/" id)]
        (is (= 201 (:status created)))
        (testing "classify → assign → work → resolve → close"
          (is (= "account_access" (get-in (http/request :post (str url "/auto-classify")) [:body :category])))
          (is (= "agent.kim" (get-in (http/request :put url {:assigned_to "agent.kim" :status "in_progress"}) [:body :assigned_to])))
          (is (= "waiting_customer" (get-in (http/request :put url {:status "waiting_customer"}) [:body :status])))
          (let [resolved (:body (http/request :put url {:status "resolved"}))]
            (is (some? (:resolved_at resolved)))
            (is (= (:resolved_at resolved)
                   (get-in (http/request :put url {:status "closed"}) [:body :resolved_at]))
                "closing keeps the original resolution time")))
        (is (= "closed" (get-in (http/request :get url) [:body :status])))
        (is (= 204 (:status (http/request :delete url))))
        (is (= 404 (:status (http/request :get url))))))))

(deftest bulk-import-with-auto-classification
  (with-server
    (fn [base]
      (let [{:keys [status body]} (http/upload (str base "/tickets/import") "sample_tickets.csv"
                                               (fixture "sample_tickets.csv") {"auto_classify" "true"})
            tickets (:tickets body)]
        (is (= 201 status))
        (is (= 50 (:successful body)))
        (is (every? #(false? (get-in % [:classification :manual_override])) tickets))
        (is (= #{"account_access" "technical_issue" "billing_question" "feature_request" "bug_report" "other"}
               (set (map :category tickets)))
            "the sample set exercises every category")
        (is (every? #(= "billing_question" (:category %))
                    (filter #(= "Charged twice this month" (:subject %)) tickets)))
        (let [log (http/request :get (str base "/tickets/" (:id (first tickets)) "/classification-log"))]
          (is (= ["auto"] (map :type (get-in log [:body :entries])))))))))

(deftest concurrent-operations
  (with-server
    (fn [base]
      (let [creates (doall (for [i (range 25)]
                             (future (http/request :post (str base "/tickets")
                                                   (valid-ticket {:customer_id (str "C-" i)})))))
            created (mapv deref creates)
            ids (map #(get-in % [:body :id]) created)]
        (is (every? #(= 201 (:status %)) created))
        (is (= 25 (count (set ids))))
        (let [updates (doall (for [id ids]
                               (future (http/request :put (str base "/tickets/" id) {:status "in_progress"}))))
              reads (doall (for [_ (range 20)] (future (http/request :get (str base "/tickets")))))]
          (is (every? #(= 200 (:status @%)) updates))
          (is (every? #(= 200 (:status @%)) reads)))
        (is (= 25 (get-in (http/request :get (str base "/tickets?status=in_progress")) [:body :count]))
            "no update was lost")))))

(deftest combined-filtering-by-category-and-priority
  (with-server
    (fn [base]
      (doseq [[file fmt] [["sample_tickets.csv" "csv"] ["sample_tickets.json" "json"] ["sample_tickets.xml" "xml"]]]
        (is (= 201 (:status (http/upload (str base "/tickets/import") file (fixture file)
                                         {"auto_classify" "true" "format" fmt})))))
      (let [all (get-in (http/request :get (str base "/tickets")) [:body :tickets])]
        (is (= 100 (count all)))
        (doseq [category ["account_access" "technical_issue" "billing_question"]
                priority ["urgent" "medium"]]
          (let [expected (set (map :id (filter #(and (= category (:category %)) (= priority (:priority %))) all)))
                actual (get-in (http/request :get (str base "/tickets?category=" category "&priority=" priority)) [:body :tickets])]
            (is (= expected (set (map :id actual))) (str category "/" priority))))
        (testing "three filters plus text search"
          (let [actual (get-in (http/request :get (str base "/tickets?category=technical_issue&priority=urgent&status=new&q=crash")) [:body :tickets])]
            (is (every? #(and (= "technical_issue" (:category %)) (= "urgent" (:priority %)) (= "new" (:status %))) actual))))))))

(deftest ui-is-served-next-to-the-api
  (with-server
    (fn [base]
      (let [page (http/request :get (str base "/index.html"))]
        (is (= 200 (:status page)))
        (is (re-find #"<title>Support Desk</title>" (:body page))))
      (is (= 200 (:status (http/request :get (str base "/app.js")))))
      (is (= 404 (:status (http/request :get (str base "/missing.html"))))))))
