(ns support.ticket-api-test
  (:require [clojure.test :refer [deftest is testing]]
            [support.test-helpers :refer [call call-raw fixture new-app upload valid-ticket]]))

(deftest create-ticket-returns-201-with-defaults
  (let [[app] (new-app)
        {:keys [status body]} (call app :post "/tickets" (valid-ticket {:tags ["login"]}))]
    (is (= 201 status))
    (is (string? (:id body)))
    (is (= ["new" "other" "medium" ["login"]] ((juxt :status :category :priority :tags) body)))
    (is (nil? (:classification body)) "classification only runs when requested")))

(deftest create-ticket-rejects-invalid-data
  (let [[app] (new-app)
        {:keys [status body]} (call app :post "/tickets" {:customer_email "bad" :subject ""})]
    (is (= 400 status))
    (is (= "validation_failed" (:error body)))
    (is (= #{"customer_id" "customer_email" "customer_name" "subject" "description"}
           (set (map :field (:details body)))))))

(deftest create-ticket-rejects-malformed-and-non-object-bodies
  (let [[app] (new-app)]
    (is (= {:status 400 :body {:error "malformed_json" :message "Request body is not valid JSON"}}
           (call-raw app :post "/tickets" "application/json" "{oops")))
    (is (= "invalid_body" (get-in (call app :post "/tickets" [1 2]) [:body :error])))))

(deftest create-ticket-with-auto-classify-flag
  (let [[app] (new-app)
        {:keys [status body]} (call app :post "/tickets?auto_classify=true"
                                    (valid-ticket {:subject "Production down" :description "Critical error, the app crashes for all users"}))]
    (is (= 201 status))
    (is (= ["technical_issue" "urgent"] ((juxt :category :priority) body)))
    (is (= false (get-in body [:classification :manual_override])))
    (is (< 0 (get-in body [:classification :confidence]) 1.01))))

(deftest list-tickets-supports-filters
  (let [[app] (new-app)]
    (call app :post "/tickets" (valid-ticket {:category "billing_question" :priority "high" :subject "Invoice copy"}))
    (call app :post "/tickets" (valid-ticket {:category "billing_question" :priority "low" :customer_id "CUST-2"}))
    (call app :post "/tickets" (valid-ticket {:category "bug_report" :priority "high" :assigned_to "agent.kim"}))
    (is (= 3 (get-in (call app :get "/tickets") [:body :count])))
    (is (= 1 (get-in (call app :get "/tickets?category=billing_question&priority=high") [:body :count])))
    (is (= 1 (get-in (call app :get "/tickets?customer_id=CUST-2") [:body :count])))
    (is (= 1 (get-in (call app :get "/tickets?assigned_to=agent.kim") [:body :count])))
    (is (= "Invoice copy" (get-in (call app :get "/tickets?q=INVOICE") [:body :tickets 0 :subject])))
    (is (= 3 (get-in (call app :get "/tickets?status=") [:body :count])) "blank filters are ignored")))

(deftest get-ticket-by-id
  (let [[app] (new-app)
        id (get-in (call app :post "/tickets" (valid-ticket)) [:body :id])]
    (is (= id (get-in (call app :get (str "/tickets/" id)) [:body :id])))
    (is (= {:status 404 :body {:error "not_found" :message "Ticket missing not found"}}
           (select-keys (call app :get "/tickets/missing") [:status :body])))))

(deftest update-ticket-applies-partial-changes
  (let [[app] (new-app)
        created (:body (call app :post "/tickets" (valid-ticket)))
        {:keys [status body]} (call app :put (str "/tickets/" (:id created)) {:status "closed" :assigned_to "agent.alex"})]
    (is (= 200 status))
    (is (= ["closed" "agent.alex" (:subject created)] ((juxt :status :assigned_to :subject) body)))
    (is (some? (:resolved_at body)))
    (is (not= (:updated_at created) (:updated_at body)))))

(deftest update-ticket-errors
  (let [[app] (new-app)
        id (get-in (call app :post "/tickets" (valid-ticket)) [:body :id])]
    (is (= 400 (:status (call app :put (str "/tickets/" id) {:priority "p0"}))))
    (is (= "invalid_body" (get-in (call app :put (str "/tickets/" id) ["x"]) [:body :error])))
    (is (= 404 (:status (call app :put "/tickets/missing" {:priority "low"}))))))

(deftest delete-ticket
  (let [[app] (new-app)
        id (get-in (call app :post "/tickets" (valid-ticket)) [:body :id])]
    (is (= 204 (:status (call app :delete (str "/tickets/" id)))))
    (is (= 404 (:status (call app :get (str "/tickets/" id)))))
    (is (= 404 (:status (call app :delete (str "/tickets/" id)))))))

(deftest import-endpoint
  (let [[app] (new-app)]
    (testing "valid file → 201 with summary and stored tickets"
      (let [{:keys [status body]} (upload app "/tickets/import" "sample_tickets.csv" (fixture "sample_tickets.csv"))]
        (is (= 201 status))
        (is (= [50 50 0] ((juxt :total :successful :failed) body)))
        (is (= 50 (get-in (call app :get "/tickets") [:body :count])))))
    (testing "explicit format field overrides the extension"
      (is (= 201 (:status (upload app "/tickets/import" "export.txt" (fixture "sample_tickets.json") {"format" "json"})))))
    (testing "error cases"
      (is (= "unsupported_format" (get-in (upload app "/tickets/import" "tickets.txt" "hello") [:body :error])))
      (is (= "malformed_file" (get-in (upload app "/tickets/import" "bad.xml" (fixture "malformed.xml")) [:body :error])))
      (is (= {:status 400 :body {:error "missing_file" :message "Upload the file as multipart/form-data field \"file\""}}
             (select-keys (call app :post "/tickets/import") [:status :body]))))))

(deftest auto-classify-endpoint-log-and-routing
  (let [[app] (new-app)
        id (get-in (call app :post "/tickets" (valid-ticket {:description "Please refund my last payment asap"})) [:body :id])
        {:keys [status body]} (call app :post (str "/tickets/" id "/auto-classify"))]
    (is (= 200 status))
    (is (= ["billing_question" "high"] ((juxt :category :priority) body)))
    (is (every? #(contains? body %) [:confidence :reasoning :keywords :ticket]))
    (call app :put (str "/tickets/" id) {:category "other"})
    (is (= 409 (:status (call app :post (str "/tickets/" id "/auto-classify")))))
    (is (= 200 (:status (call app :post (str "/tickets/" id "/auto-classify?force=true")))))
    (is (= ["auto" "manual" "auto"] (map :type (get-in (call app :get (str "/tickets/" id "/classification-log")) [:body :entries]))))
    (is (= 404 (:status (call app :post "/tickets/missing/auto-classify"))))
    (is (= 404 (:status (call app :get "/tickets/missing/classification-log"))))
    (testing "unknown routes and methods"
      (is (= 404 (:status (call app :get "/nope"))))
      (is (= 405 (:status (call app :patch "/tickets")))))))
